package dev.husoelrey.kernelsight.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Single source of truth for Guard profiles, persisted as JSON in SharedPreferences.
 * Used by both GuardSession (app + ForegroundService) and GuardProfileTileService (Quick Settings).
 */
object GuardProfileStore {
    const val PREFS_NAME = "kernelsight_guard_prefs"
    const val KEY_PROFILES_JSON = "profiles_json"
    const val KEY_ACTIVE_PROFILE_ID = "active_profile_id"
    private const val KEY_LEGACY_RULES_JSON = "rules_json"
    private const val KEY_LEGACY_WIFI_MBPS = "wifi_download_mbps"
    private const val KEY_LEGACY_MOBILE_MBPS = "mobile_download_mbps"

    const val DEFAULT_PROFILE_ID = "default"
    const val MOBILE_SAVER_PROFILE_ID = "mobile_saver"
    const val GAMING_PROFILE_ID = "gaming"

    @Volatile
    private var initialized = false
    private lateinit var prefs: SharedPreferences

    private val _profiles = MutableStateFlow<List<GuardProfile>>(emptyList())
    val profiles: StateFlow<List<GuardProfile>> = _profiles.asStateFlow()

    private val _activeProfileId = MutableStateFlow(DEFAULT_PROFILE_ID)
    val activeProfileId: StateFlow<String> = _activeProfileId.asStateFlow()

    fun ensureInit(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val appCtx = context.applicationContext
            prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val uidResolver: (String, Int) -> Int = { pkg, fallback ->
                try {
                    appCtx.packageManager.getPackageUid(pkg, 0)
                } catch (_: Exception) {
                    fallback
                }
            }
            val rawProfiles = prefs.getString(KEY_PROFILES_JSON, null)
            val loaded = if (rawProfiles.isNullOrBlank()) {
                val migrated = migrateLegacyState(
                    legacyRulesJson = prefs.getString(KEY_LEGACY_RULES_JSON, null),
                    legacyWifiMbps = prefs.getInt(KEY_LEGACY_WIFI_MBPS, 0),
                    legacyMobileMbps = prefs.getInt(KEY_LEGACY_MOBILE_MBPS, 0),
                    uidResolver = uidResolver
                )
                prefs.edit()
                    .putString(KEY_PROFILES_JSON, profilesToJson(migrated))
                    .putString(KEY_ACTIVE_PROFILE_ID, DEFAULT_PROFILE_ID)
                    .apply()
                migrated
            } else {
                val parsed = profilesFromJson(rawProfiles, uidResolver)
                if (parsed.isEmpty()) {
                    val fallback = starterProfiles(emptyList(), DeviceDownloadLimits())
                    prefs.edit().putString(KEY_PROFILES_JSON, profilesToJson(fallback)).apply()
                    fallback
                } else {
                    parsed
                }
            }
            val savedActiveId = prefs.getString(KEY_ACTIVE_PROFILE_ID, DEFAULT_PROFILE_ID).orEmpty()
            val validActiveId = loaded.firstOrNull { it.id == savedActiveId }?.id ?: loaded.first().id
            _profiles.value = loaded
            _activeProfileId.value = validActiveId
            initialized = true
        }
    }

    fun activeProfile(): GuardProfile {
        val list = _profiles.value
        val id = _activeProfileId.value
        return list.firstOrNull { it.id == id }
            ?: list.firstOrNull()
            ?: GuardProfile(id = DEFAULT_PROFILE_ID, name = "Default")
    }

    fun selectProfile(context: Context, profileId: String): GuardProfile? {
        ensureInit(context)
        val target = _profiles.value.firstOrNull { it.id == profileId } ?: return null
        synchronized(this) {
            _activeProfileId.value = target.id
            prefs.edit().putString(KEY_ACTIVE_PROFILE_ID, target.id).apply()
        }
        return target
    }

    fun updateActiveProfile(context: Context, transform: (GuardProfile) -> GuardProfile): GuardProfile {
        ensureInit(context)
        synchronized(this) {
            val currentId = _activeProfileId.value
            val updatedList = _profiles.value.map { profile ->
                if (profile.id == currentId) transform(profile) else profile
            }
            persistProfiles(updatedList)
            return activeProfile()
        }
    }

    fun createProfile(
        context: Context,
        name: String,
        copyFromCurrent: Boolean,
        privateDnsId: String? = null
    ): GuardProfile {
        ensureInit(context)
        val cleanName = name.trim().ifBlank { "Profile" }
        synchronized(this) {
            val current = activeProfile()
            val id = generateUniqueId(cleanName, _profiles.value)
            val created = if (copyFromCurrent) {
                GuardProfile(
                    id = id,
                    name = cleanName,
                    deviceLimits = current.deviceLimits,
                    rules = current.rules,
                    privateDnsId = privateDnsId ?: current.privateDnsId
                )
            } else {
                GuardProfile(
                    id = id,
                    name = cleanName,
                    deviceLimits = DeviceDownloadLimits(),
                    rules = emptyList(),
                    privateDnsId = privateDnsId
                )
            }
            val updatedList = _profiles.value + created
            persistProfiles(updatedList)
            _activeProfileId.value = created.id
            prefs.edit().putString(KEY_ACTIVE_PROFILE_ID, created.id).apply()
            return created
        }
    }

    fun renameProfile(context: Context, profileId: String, newName: String) {
        ensureInit(context)
        val clean = newName.trim()
        if (clean.isEmpty()) return
        synchronized(this) {
            val updated = _profiles.value.map { p ->
                if (p.id == profileId) p.copy(name = clean) else p
            }
            persistProfiles(updated)
        }
    }

    fun duplicateProfile(context: Context, profileId: String, newName: String? = null): GuardProfile? {
        ensureInit(context)
        synchronized(this) {
            val source = _profiles.value.firstOrNull { it.id == profileId } ?: return null
            val targetName = newName?.trim()?.takeIf { it.isNotEmpty() } ?: "${source.name} Copy"
            val id = generateUniqueId(targetName, _profiles.value)
            val copy = source.copy(id = id, name = targetName)
            persistProfiles(_profiles.value + copy)
            _activeProfileId.value = copy.id
            prefs.edit().putString(KEY_ACTIVE_PROFILE_ID, copy.id).apply()
            return copy
        }
    }

    fun updateProfilePrivateDns(context: Context, profileId: String, privateDnsId: String?) {
        ensureInit(context)
        synchronized(this) {
            val updated = _profiles.value.map { p ->
                if (p.id == profileId) p.copy(privateDnsId = privateDnsId) else p
            }
            persistProfiles(updated)
        }
    }

    fun deleteProfile(context: Context, profileId: String): Boolean {
        ensureInit(context)
        synchronized(this) {
            val list = _profiles.value
            if (list.size <= 1) return false
            val remaining = list.filterNot { it.id == profileId }
            if (remaining.size == list.size) return false
            persistProfiles(remaining)
            if (_activeProfileId.value == profileId) {
                val nextId = remaining.first().id
                _activeProfileId.value = nextId
                prefs.edit().putString(KEY_ACTIVE_PROFILE_ID, nextId).apply()
            }
            return true
        }
    }

    fun nextProfileId(currentList: List<GuardProfile> = _profiles.value, currentId: String = _activeProfileId.value): String? {
        if (currentList.isEmpty()) return null
        val idx = currentList.indexOfFirst { it.id == currentId }
        val nextIdx = if (idx < 0) 0 else (idx + 1) % currentList.size
        return currentList[nextIdx].id
    }

    private fun persistProfiles(list: List<GuardProfile>) {
        _profiles.value = list
        prefs.edit().putString(KEY_PROFILES_JSON, profilesToJson(list)).apply()
    }

    private fun generateUniqueId(name: String, existing: List<GuardProfile>): String {
        val base = name.lowercase()
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .ifBlank { "profile" }
            .take(24)
        val used = existing.map { it.id }.toSet()
        if (base !in used) return base
        var idx = 2
        while ("${base}_$idx" in used) idx++
        return "${base}_$idx"
    }

    // ---- Pure serialization & migration helpers (unit-testable on JVM) ----

    fun starterProfiles(
        defaultRules: List<AppGuardRule>,
        defaultLimits: DeviceDownloadLimits
    ): List<GuardProfile> = listOf(
        GuardProfile(
            id = DEFAULT_PROFILE_ID,
            name = "Default",
            deviceLimits = defaultLimits,
            rules = defaultRules.sortedBy { it.label.lowercase() },
            privateDnsId = null
        ),
        GuardProfile(
            id = MOBILE_SAVER_PROFILE_ID,
            name = "Mobile Saver",
            deviceLimits = DeviceDownloadLimits(wifiMbps = 0, mobileMbps = 5),
            rules = emptyList(),
            privateDnsId = null
        ),
        GuardProfile(
            id = GAMING_PROFILE_ID,
            name = "Gaming",
            deviceLimits = DeviceDownloadLimits(wifiMbps = 0, mobileMbps = 0),
            rules = emptyList(),
            privateDnsId = null
        )
    )

    fun migrateLegacyState(
        legacyRulesJson: String?,
        legacyWifiMbps: Int,
        legacyMobileMbps: Int,
        uidResolver: (pkg: String, fallbackUid: Int) -> Int = { _, uid -> uid }
    ): List<GuardProfile> {
        val rules = rulesFromLegacyJson(legacyRulesJson, uidResolver)
        val limits = DeviceDownloadLimits(
            wifiMbps = legacyWifiMbps.coerceIn(0, DeviceDownloadLimits.MAX_MBPS),
            mobileMbps = legacyMobileMbps.coerceIn(0, DeviceDownloadLimits.MAX_MBPS)
        )
        return starterProfiles(rules, limits)
    }

    fun profilesToJson(profiles: List<GuardProfile>): String {
        val root = profiles.map { p ->
            linkedMapOf<String, Any?>(
                "id" to p.id,
                "name" to p.name,
                "wifi_mbps" to p.deviceLimits.wifiMbps.coerceIn(0, DeviceDownloadLimits.MAX_MBPS),
                "mobile_mbps" to p.deviceLimits.mobileMbps.coerceIn(0, DeviceDownloadLimits.MAX_MBPS),
                "private_dns_id" to p.privateDnsId,
                "rules" to p.rules.map { r -> ruleToMap(r) }
            )
        }
        return SimpleJson.stringify(root)
    }

    fun profilesFromJson(
        raw: String?,
        uidResolver: (pkg: String, fallbackUid: Int) -> Int = { _, uid -> uid }
    ): List<GuardProfile> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = SimpleJson.parse(raw) as? List<*> ?: return emptyList()
            val out = ArrayList<GuardProfile>(arr.size)
            for (item in arr) {
                val obj = item as? Map<*, *> ?: continue
                val id = (obj["id"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                val name = (obj["name"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: id
                val wifi = (obj["wifi_mbps"] as? Number)?.toInt()?.coerceIn(0, DeviceDownloadLimits.MAX_MBPS) ?: 0
                val mobile = (obj["mobile_mbps"] as? Number)?.toInt()?.coerceIn(0, DeviceDownloadLimits.MAX_MBPS) ?: 0
                val dnsId = (obj["private_dns_id"] as? String)?.takeIf { it.isNotBlank() }
                val rulesRaw = obj["rules"] as? List<*>
                val rules = parseRuleMaps(rulesRaw, uidResolver)
                out += GuardProfile(
                    id = id,
                    name = name,
                    deviceLimits = DeviceDownloadLimits(wifi, mobile),
                    rules = rules,
                    privateDnsId = dnsId
                )
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun rulesFromLegacyJson(
        raw: String?,
        uidResolver: (pkg: String, fallbackUid: Int) -> Int = { _, uid -> uid }
    ): List<AppGuardRule> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = SimpleJson.parse(raw) as? List<*> ?: return emptyList()
            parseRuleMaps(arr, uidResolver)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun ruleToMap(r: AppGuardRule): Map<String, Any?> = linkedMapOf(
        "uid" to r.uid,
        "pkg" to r.packageName,
        "label" to r.label,
        "block_bg" to r.blockBackground,
        "block_always" to r.blockAlways,
        "limit_fg" to r.limitForeground,
        "fg_kbps" to r.fgLimitKbps,
        "limit_scope" to r.limitScope.id
    )

    private fun parseRuleMaps(
        list: List<*>?,
        uidResolver: (pkg: String, fallbackUid: Int) -> Int
    ): List<AppGuardRule> {
        if (list == null) return emptyList()
        val out = ArrayList<AppGuardRule>(list.size)
        for (item in list) {
            val o = item as? Map<*, *> ?: continue
            val pkg = (o["pkg"] as? String)?.takeIf { it.isNotBlank() } ?: continue
            val fallbackUid = (o["uid"] as? Number)?.toInt() ?: -1
            val uid = uidResolver(pkg, fallbackUid)
            if (uid <= 0) continue
            out += AppGuardRule(
                uid = uid,
                packageName = pkg,
                label = (o["label"] as? String)?.ifBlank { pkg } ?: pkg,
                blockBackground = (o["block_bg"] as? Boolean) ?: true,
                blockAlways = (o["block_always"] as? Boolean) ?: false,
                limitForeground = (o["limit_fg"] as? Boolean) ?: true,
                fgLimitKbps = (o["fg_kbps"] as? Number)?.toInt() ?: 1024,
                limitScope = SpeedLimitScope.fromId(o["limit_scope"] as? String)
            )
        }
        return out.sortedBy { it.label.lowercase() }
    }
}

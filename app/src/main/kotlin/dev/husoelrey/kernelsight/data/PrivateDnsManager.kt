package dev.husoelrey.kernelsight.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Manages Android system Private DNS (DNS-over-TLS) via root `settings` commands,
 * with built-in providers and validated custom hostnames.
 */
object PrivateDnsManager {
    private const val PREFS_NAME = GuardProfileStore.PREFS_NAME
    private const val KEY_CUSTOM_DNS_JSON = "custom_private_dns_json"

    val HOSTNAME_REGEX = Regex(
        """^[a-zA-Z0-9]([a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?(\.[a-zA-Z0-9]([a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?)+$"""
    )

    val builtInEntries: List<PrivateDnsEntry> = listOf(
        PrivateDnsEntry(id = "off", label = "Off", mode = PrivateDnsMode.OFF, isBuiltIn = true),
        PrivateDnsEntry(id = "auto", label = "Auto", mode = PrivateDnsMode.AUTO, isBuiltIn = true),
        PrivateDnsEntry(id = "adguard", label = "AdGuard", mode = PrivateDnsMode.HOSTNAME, hostname = "dns.adguard-dns.com", isBuiltIn = true),
        PrivateDnsEntry(id = "cloudflare", label = "Cloudflare", mode = PrivateDnsMode.HOSTNAME, hostname = "one.one.one.one", isBuiltIn = true),
        PrivateDnsEntry(id = "quad9", label = "Quad9", mode = PrivateDnsMode.HOSTNAME, hostname = "dns.quad9.net", isBuiltIn = true)
    )

    @Volatile
    private var initialized = false
    private lateinit var prefs: SharedPreferences

    private val _entries = MutableStateFlow(builtInEntries)
    val entries: StateFlow<List<PrivateDnsEntry>> = _entries.asStateFlow()

    private val _systemStatus = MutableStateFlow(PrivateDnsSystemStatus())
    val systemStatus: StateFlow<PrivateDnsSystemStatus> = _systemStatus.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    fun ensureInit(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val custom = customEntriesFromJson(prefs.getString(KEY_CUSTOM_DNS_JSON, null))
            _entries.value = builtInEntries + custom
            initialized = true
        }
    }

    fun isValidHostname(raw: String): Boolean {
        val host = raw.trim()
        if (host.isEmpty() || host.length > 253) return false
        return HOSTNAME_REGEX.matches(host)
    }

    fun addCustomDns(context: Context, label: String, rawHostname: String): Result<PrivateDnsEntry> {
        ensureInit(context)
        val host = rawHostname.trim().lowercase()
        if (!isValidHostname(host)) {
            return Result.failure(IllegalArgumentException("Invalid DoT hostname"))
        }
        val cleanLabel = label.trim().ifBlank { host }
        synchronized(this) {
            val currentCustom = _entries.value.filterNot { it.isBuiltIn }
            val usedIds = _entries.value.map { it.id }.toSet()
            var id = "custom_${host.replace(Regex("[^a-z0-9]+"), "_").take(20)}"
            if (id in usedIds) {
                var i = 2
                while ("${id}_$i" in usedIds) i++
                id = "${id}_$i"
            }
            val entry = PrivateDnsEntry(
                id = id,
                label = cleanLabel,
                mode = PrivateDnsMode.HOSTNAME,
                hostname = host,
                isBuiltIn = false
            )
            val updatedCustom = currentCustom + entry
            prefs.edit().putString(KEY_CUSTOM_DNS_JSON, customEntriesToJson(updatedCustom)).apply()
            _entries.value = builtInEntries + updatedCustom
            return Result.success(entry)
        }
    }

    fun removeCustomDns(context: Context, id: String): Boolean {
        ensureInit(context)
        synchronized(this) {
            val currentCustom = _entries.value.filterNot { it.isBuiltIn }
            val updatedCustom = currentCustom.filterNot { it.id == id }
            if (updatedCustom.size == currentCustom.size) return false
            prefs.edit().putString(KEY_CUSTOM_DNS_JSON, customEntriesToJson(updatedCustom)).apply()
            _entries.value = builtInEntries + updatedCustom
            return true
        }
    }

    fun findEntryById(id: String?): PrivateDnsEntry? {
        if (id.isNullOrBlank()) return null
        return _entries.value.firstOrNull { it.id == id }
    }

    suspend fun refreshSystemStatus(): PrivateDnsSystemStatus {
        val res = RootShell.execRoot(
            "settings get global private_dns_mode; echo '@@SEP@@'; settings get global private_dns_specifier",
            timeoutSec = 4L
        )
        if (res.exitCode != 0) return _systemStatus.value
        val parsed = parseSystemStatusOutput(res.stdout)
        _systemStatus.value = parsed
        return parsed
    }

    suspend fun applyEntryById(id: String): Result<Unit> {
        val entry = findEntryById(id) ?: return Result.failure(IllegalArgumentException("Unknown Private DNS entry: $id"))
        return applyEntry(entry)
    }

    suspend fun applyEntry(entry: PrivateDnsEntry): Result<Unit> {
        val cmd = buildApplyCommand(entry)
            ?: return Result.failure(IllegalArgumentException("Invalid DoT hostname"))
        _busy.value = true
        return try {
            val res = RootShell.execRoot(cmd, timeoutSec = 5L)
            if (res.exitCode == 0) {
                _systemStatus.value = PrivateDnsSystemStatus(
                    mode = entry.mode,
                    specifier = if (entry.mode == PrivateDnsMode.HOSTNAME) entry.hostname.orEmpty() else ""
                )
                Result.success(Unit)
            } else {
                Result.failure(IllegalStateException(res.stderr.ifBlank { "Private DNS update failed (${res.exitCode})" }))
            }
        } finally {
            _busy.value = false
        }
    }

    // ---- Pure helpers (unit-testable on JVM) ----

    fun buildApplyCommand(entry: PrivateDnsEntry): String? = when (entry.mode) {
        PrivateDnsMode.OFF -> "settings put global private_dns_mode off"
        PrivateDnsMode.AUTO -> "settings put global private_dns_mode opportunistic"
        PrivateDnsMode.HOSTNAME -> {
            val host = entry.hostname?.trim()?.lowercase().orEmpty()
            if (!isValidHostname(host)) null
            else "settings put global private_dns_specifier '$host' && settings put global private_dns_mode hostname"
        }
    }

    fun parseSystemStatusOutput(stdout: String): PrivateDnsSystemStatus {
        val parts = stdout.split("@@SEP@@", limit = 2)
        val rawMode = parts.getOrNull(0)?.trim()
        val rawSpec = parts.getOrNull(1)?.trim().orEmpty()
        val mode = PrivateDnsMode.fromAndroidSetting(rawMode)
        val spec = if (rawSpec.equals("null", ignoreCase = true)) "" else rawSpec
        return PrivateDnsSystemStatus(mode = mode, specifier = spec)
    }

    fun findMatchingEntry(entries: List<PrivateDnsEntry>, status: PrivateDnsSystemStatus): PrivateDnsEntry? {
        return when (status.mode) {
            PrivateDnsMode.OFF -> entries.firstOrNull { it.mode == PrivateDnsMode.OFF }
            PrivateDnsMode.AUTO -> entries.firstOrNull { it.mode == PrivateDnsMode.AUTO }
            PrivateDnsMode.HOSTNAME -> {
                val spec = status.specifier.trim().lowercase()
                if (spec.isEmpty()) null
                else entries.firstOrNull {
                    it.mode == PrivateDnsMode.HOSTNAME && it.hostname?.trim()?.lowercase() == spec
                }
            }
        }
    }

    fun nextEntry(entries: List<PrivateDnsEntry>, current: PrivateDnsSystemStatus): PrivateDnsEntry {
        if (entries.isEmpty()) return builtInEntries.first()
        val matched = findMatchingEntry(entries, current) ?: return entries.first()
        val idx = entries.indexOfFirst { it.id == matched.id }
        return entries[(idx + 1) % entries.size]
    }

    fun customEntriesToJson(entries: List<PrivateDnsEntry>): String {
        val list = entries.filterNot { it.isBuiltIn }.map { e ->
            linkedMapOf<String, Any?>(
                "id" to e.id,
                "label" to e.label,
                "hostname" to e.hostname.orEmpty()
            )
        }
        return SimpleJson.stringify(list)
    }

    fun customEntriesFromJson(raw: String?): List<PrivateDnsEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = SimpleJson.parse(raw) as? List<*> ?: return emptyList()
            val out = ArrayList<PrivateDnsEntry>(arr.size)
            for (item in arr) {
                val obj = item as? Map<*, *> ?: continue
                val id = (obj["id"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                val host = (obj["hostname"] as? String)?.trim()?.lowercase().orEmpty()
                if (!isValidHostname(host)) continue
                val label = (obj["label"] as? String)?.trim()?.ifBlank { host } ?: host
                out += PrivateDnsEntry(
                    id = id,
                    label = label,
                    mode = PrivateDnsMode.HOSTNAME,
                    hostname = host,
                    isBuiltIn = false
                )
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }
}

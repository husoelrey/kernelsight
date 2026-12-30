package dev.husoelrey.kernelsight.service

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.PowerManager
import dev.husoelrey.kernelsight.data.ActiveNetworkType
import dev.husoelrey.kernelsight.data.AppGuardLiveStat
import dev.husoelrey.kernelsight.data.AppGuardRule
import dev.husoelrey.kernelsight.data.AppUidResolver
import dev.husoelrey.kernelsight.data.DeviceDownloadLimits
import dev.husoelrey.kernelsight.data.GuardProfile
import dev.husoelrey.kernelsight.data.GuardProfileStore
import dev.husoelrey.kernelsight.data.GuardRuntimeStatus
import dev.husoelrey.kernelsight.data.PrivateDnsManager
import dev.husoelrey.kernelsight.data.RootShell
import dev.husoelrey.kernelsight.data.SpeedLimitScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.BufferedReader
import java.io.InputStreamReader

/**
 * Per-App Background Internet Blocker + True Kernel Traffic Shaper (v5.8).
 *
 * 1. Background Blocker (Per-App):
 *    Isolated iptables/ip6tables chains (KS_GUARD_OUT / KS_GUARD_IN) using `-m owner` +
 *    masked upper CONNMARK bits `0x7ff00000` (zero collision with Android netd `0x000fffff`).
 *    Drops outbound + inbound traffic the instant a guarded app leaves the foreground.
 *
 * 2. Foreground Download Speed Cap (True Router-Grade Queueing — Zero Retransmit Waste):
 *    When a speed-limited app is on screen, redirects active data interfaces (`wlan*`, `ccmni*`,
 *    `rmnet*`) clsact ingress (`pref 50`, preserving netd's pref 2/3) into `ifb0` shaped by
 *    `tc qdisc replace dev ifb0 root tbf rate <K*8>kbit burst 64kb latency 100ms`.
 *    Queueing smoothly slows remote TCP & QUIC/BBR servers to the exact target KB/s on the wire
 *    without chaotic packet loss or 2x retransmission spikes.
 *    The moment the user leaves the app (or stops Guard), `pref 50` is removed so all other apps
 *    immediately get 100% full speed.
 */
object GuardSession {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val applyMutex = Mutex()

    @Volatile
    private var initialized = false
    @Volatile
    private var batteryWhitelisted = false
    @Volatile
    private var stopping = false
    private lateinit var appCtx: Context
    private lateinit var uidResolver: AppUidResolver

    val profiles: StateFlow<List<GuardProfile>> = GuardProfileStore.profiles
    val activeProfileId: StateFlow<String> = GuardProfileStore.activeProfileId

    private val _rules = MutableStateFlow<List<AppGuardRule>>(emptyList())
    val rules: StateFlow<List<AppGuardRule>> = _rules.asStateFlow()

    private val _deviceLimits = MutableStateFlow(DeviceDownloadLimits())
    val deviceLimits: StateFlow<DeviceDownloadLimits> = _deviceLimits.asStateFlow()

    private val _status = MutableStateFlow(GuardRuntimeStatus())
    val status: StateFlow<GuardRuntimeStatus> = _status.asStateFlow()

    private val _liveStats = MutableStateFlow<Map<Int, AppGuardLiveStat>>(emptyMap())
    val liveStats: StateFlow<Map<Int, AppGuardLiveStat>> = _liveStats.asStateFlow()

    private val basePassed = HashMap<Int, Long>()
    private val baseDroppedBg = HashMap<Int, Long>()
    private val baseThrottled = HashMap<Int, Long>()
    private val lastSnapPassed = HashMap<Int, Long>()

    private var fgWatcherProc: Process? = null
    @Volatile
    private var fgWatcherPid: Int = -1
    private var fgWatcherJob: Job? = null
    private var statsJob: Job? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var internetNetworkCallback: ConnectivityManager.NetworkCallback? = null
    private var netReapplyJob: Job? = null
    private var appliedDeviceRates = Pair(0, 0)

    /** The networks the current kernel rules were built for; null when they have to be applied again. */
    @Volatile
    private var appliedNetworks: NetworkKey? = null

    private data class NetworkKey(
        val active: ActiveNetworkType,
        val wifi: Set<String>,
        val mobile: Set<String>,
        val handles: Set<Long>
    )

    private val pkgRegex = Regex("""u\d+\s+([a-zA-Z0-9_.]+)/""")
    private val eventPkgRegex = Regex("""\[\d+,([a-zA-Z0-9_.]+)/""")
    private val markHexRegex = Regex("""0x([0-9a-fA-F]+)/0x7ff00000""")
    private val uidOwnerRegex = Regex("""owner UID match (\d+)""")
    private val tcDropBytesRegex = Regex("""dropped\s+(\d+)""")

    fun ensureInit(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            appCtx = context.applicationContext
            uidResolver = AppUidResolver(appCtx)
            GuardProfileStore.ensureInit(appCtx)
            PrivateDnsManager.ensureInit(appCtx)
            syncFromActiveProfile()
            initialized = true
        }
    }

    private fun syncFromActiveProfile() {
        val active = GuardProfileStore.activeProfile()
        _rules.value = active.rules
        _deviceLimits.value = active.deviceLimits
    }

    fun selectProfile(context: Context, profileId: String) {
        ensureInit(context)
        val profile = GuardProfileStore.selectProfile(appCtx, profileId) ?: return
        _rules.value = profile.rules
        _deviceLimits.value = profile.deviceLimits
        _liveStats.value = emptyMap()
        lastSnapPassed.clear()
        if (profile.privateDnsId != null) {
            scope.launch {
                PrivateDnsManager.applyEntryById(profile.privateDnsId)
            }
        }
        if (_status.value.ready) {
            scope.launch { applyRulesToKernel() }
        }
    }

    fun cycleNextProfile(context: Context): GuardProfile {
        ensureInit(context)
        val nextId = GuardProfileStore.nextProfileId() ?: GuardProfileStore.activeProfileId.value
        selectProfile(appCtx, nextId)
        return GuardProfileStore.activeProfile()
    }

    fun createProfile(
        context: Context,
        name: String,
        copyFromCurrent: Boolean,
        privateDnsId: String? = null
    ) {
        ensureInit(context)
        val created = GuardProfileStore.createProfile(appCtx, name, copyFromCurrent, privateDnsId)
        _rules.value = created.rules
        _deviceLimits.value = created.deviceLimits
        if (created.privateDnsId != null) {
            scope.launch { PrivateDnsManager.applyEntryById(created.privateDnsId) }
        }
        if (_status.value.ready) {
            scope.launch { applyRulesToKernel() }
        }
    }

    fun renameProfile(context: Context, profileId: String, newName: String) {
        ensureInit(context)
        GuardProfileStore.renameProfile(appCtx, profileId, newName)
    }

    fun duplicateProfile(context: Context, profileId: String, newName: String? = null) {
        ensureInit(context)
        val copy = GuardProfileStore.duplicateProfile(appCtx, profileId, newName) ?: return
        _rules.value = copy.rules
        _deviceLimits.value = copy.deviceLimits
        if (_status.value.ready) {
            scope.launch { applyRulesToKernel() }
        }
    }

    fun updateProfilePrivateDns(context: Context, profileId: String, privateDnsId: String?) {
        ensureInit(context)
        GuardProfileStore.updateProfilePrivateDns(appCtx, profileId, privateDnsId)
        if (profileId == GuardProfileStore.activeProfileId.value && privateDnsId != null) {
            scope.launch { PrivateDnsManager.applyEntryById(privateDnsId) }
        }
    }

    fun deleteProfile(context: Context, profileId: String): Boolean {
        ensureInit(context)
        val prevActive = GuardProfileStore.activeProfileId.value
        val deleted = GuardProfileStore.deleteProfile(appCtx, profileId)
        if (!deleted) return false
        if (prevActive == profileId) {
            val nowActive = GuardProfileStore.activeProfile()
            _rules.value = nowActive.rules
            _deviceLimits.value = nowActive.deviceLimits
            if (nowActive.privateDnsId != null) {
                scope.launch { PrivateDnsManager.applyEntryById(nowActive.privateDnsId) }
            }
            if (_status.value.ready) {
                scope.launch { applyRulesToKernel() }
            }
        }
        return true
    }

    fun saveDeviceLimits(context: Context, limits: DeviceDownloadLimits) {
        ensureInit(context)
        val updated = GuardProfileStore.updateActiveProfile(appCtx) { it.copy(deviceLimits = limits) }
        _deviceLimits.value = updated.deviceLimits
        if (_status.value.ready) scope.launch { applyRulesToKernel() }
    }

    fun upsertRule(context: Context, rule: AppGuardRule) {
        ensureInit(context)
        val updated = GuardProfileStore.updateActiveProfile(appCtx) { profile ->
            val nextRules = (profile.rules.filterNot { it.uid == rule.uid } + rule)
                .sortedBy { it.label.lowercase() }
            profile.copy(rules = nextRules)
        }
        _rules.value = updated.rules
        if (_status.value.active) {
            scope.launch { applyRulesToKernel() }
        }
    }

    fun removeRule(context: Context, uid: Int) {
        ensureInit(context)
        val updated = GuardProfileStore.updateActiveProfile(appCtx) { profile ->
            profile.copy(rules = profile.rules.filterNot { it.uid == uid })
        }
        _rules.value = updated.rules
        _liveStats.update { it - uid }
        if (_status.value.active) {
            scope.launch { applyRulesToKernel() }
        }
    }

    fun startGuard(context: Context) {
        ensureInit(context)
        if (_status.value.active || stopping) return

        _status.value = GuardRuntimeStatus(active = true, ready = false)

        scope.launch {
            applyMutex.withLock {
                if (stopping) return@launch
                val initRes = RootShell.execRoot(buildInitChainsScript(), timeoutSec = 6L)
                if (stopping) return@launch
                if (initRes.exitCode != 0) {
                    _status.value = GuardRuntimeStatus(
                        error = initRes.stderr.ifBlank { "iptables/ip6tables init failed (check Root)" }
                    )
                    return@launch
                }

                // Apply active profile's optional Private DNS if configured
                GuardProfileStore.activeProfile().privateDnsId?.let { dnsId ->
                    runCatching { PrivateDnsManager.applyEntryById(dnsId) }
                }

                val initialFg = detectForegroundUidOnce()
                val initialNet = detectActiveNetwork()
                val fgLabel = if (initialFg > 0) uidResolver.resolve(initialFg).label else ""
                if (stopping) return@launch
                _status.value = GuardRuntimeStatus(
                    active = true,
                    ready = true,
                    foregroundUid = initialFg,
                    foregroundAppLabel = fgLabel,
                    activeNetwork = initialNet
                )
                registerNetworkWatcher()
                startForegroundWatcher(initialFg)
                startStatsLoop()
            }
            if (!batteryWhitelisted) {
                batteryWhitelisted = true
                scope.launch {
                    runCatching { RootShell.execRoot(buildBatteryWhitelistScript(), timeoutSec = 4L) }
                }
            }
            applyRulesToKernel()
        }
    }

    fun stopGuard() {
        if (stopping) return
        stopping = true
        _status.update { it.copy(ready = false) }

        scope.launch {
            applyMutex.withLock {
                try {
                    unregisterNetworkWatcher()
                    stopForegroundWatcher()
                    statsJob?.cancel()
                    statsJob = null
                    RootShell.execRoot(buildTeardownScript(), timeoutSec = 6L)
                    appliedDeviceRates = Pair(0, 0)
                    appliedNetworks = null
                    basePassed.clear()
                    baseDroppedBg.clear()
                    baseThrottled.clear()
                    lastSnapPassed.clear()
                    _liveStats.value = emptyMap()
                    _status.value = GuardRuntimeStatus()
                } finally {
                    stopping = false
                }
            }
        }
    }

    private fun slotMarkHex(slotIndex: Int): String {
        val shifted = ((slotIndex and 0xFF) shl 20)
        return "0x${shifted.toString(16)}/0x7ff00000"
    }

    private fun buildCleanupOrphanWatchersSnippet(): String = """
        pkill -9 -f "wm_set_resumed_activity|mFocusedApp" 2>/dev/null || true
    """.trimIndent()

    private fun buildBatteryWhitelistScript(): String = """
        dumpsys deviceidle whitelist +dev.husoelrey.kernelsight 2>/dev/null || true
        cmd appops set dev.husoelrey.kernelsight RUN_IN_BACKGROUND allow 2>/dev/null || true
        cmd appops set dev.husoelrey.kernelsight RUN_ANY_IN_BACKGROUND allow 2>/dev/null || true
    """.trimIndent()

    private fun buildInitChainsScript(): String = """
        set -e
        ${buildCleanupOrphanWatchersSnippet()}
        for ipt in iptables ip6tables; do
          ${'$'}ipt -w -N KS_GUARD_OUT 2>/dev/null || true
          ${'$'}ipt -w -N KS_GUARD_IN 2>/dev/null || true
          ${'$'}ipt -w -C OUTPUT -j KS_GUARD_OUT 2>/dev/null || ${'$'}ipt -w -I OUTPUT 1 -j KS_GUARD_OUT
          ${'$'}ipt -w -C INPUT -j KS_GUARD_IN 2>/dev/null || ${'$'}ipt -w -I INPUT 1 -j KS_GUARD_IN
        done
        ip link set dev ifb0 up 2>/dev/null || true
    """.trimIndent()

    private fun buildClearIfbSnippet(): String = """
        for dev in $(ip -o link show 2>/dev/null | awk -F': ' '{print ${'$'}2}' | cut -d'@' -f1); do
          case "${'$'}dev" in
            wlan*|ccmni*|rmnet*)
              tc filter del dev "${'$'}dev" ingress pref 50 2>/dev/null || true
              ;;
          esac
        done
        tc qdisc del dev ifb0 root 2>/dev/null || true
    """.trimIndent()

    private fun buildApplyIfbSnippet(rateKb: Int, scope: SpeedLimitScope): String {
        val rateKbit = (rateKb.coerceIn(64, 16384) * 8)
        // Burst >= 64KB handles MediaTek GRO super-packets smoothly without drops; 100ms latency gives tight pacing
        val burstKb = (rateKb / 4).coerceIn(64, 192)
        val targetPattern = when (scope) {
            SpeedLimitScope.MOBILE_ONLY -> "ccmni*|rmnet*"
            SpeedLimitScope.WIFI_ONLY -> "wlan*"
            SpeedLimitScope.BOTH -> "wlan*|ccmni*|rmnet*"
        }
        return """
            ip link set dev ifb0 up 2>/dev/null || true
            tc qdisc replace dev ifb0 root tbf rate ${rateKbit}kbit burst ${burstKb}kb latency 100ms
            for dev in $(ip -o link show 2>/dev/null | awk -F': ' '{print ${'$'}2}' | cut -d'@' -f1); do
              case "${'$'}dev" in
                $targetPattern)
                  ;;
                wlan*|ccmni*|rmnet*)
                  tc filter del dev "${'$'}dev" ingress pref 50 2>/dev/null || true
                  ;;
              esac
            done
            for dev in $(ip -o link show up 2>/dev/null | awk -F': ' '{print ${'$'}2}' | cut -d'@' -f1); do
              case "${'$'}dev" in
                $targetPattern)
                  tc qdisc add dev "${'$'}dev" clsact 2>/dev/null || true
                  tc filter replace dev "${'$'}dev" ingress pref 50 protocol all u32 match u32 0 0 action mirred egress redirect dev ifb0 2>/dev/null || true
                  ;;
              esac
            done
        """.trimIndent()
    }

    private fun buildTeardownScript(): String = """
        ${buildCleanupOrphanWatchersSnippet()}
        ${DeviceDownloadShaper.clearScript}
        ${buildClearIfbSnippet()}
        for ipt in iptables ip6tables; do
          while ${'$'}ipt -w -D OUTPUT -j KS_GUARD_OUT 2>/dev/null; do :; done
          while ${'$'}ipt -w -D INPUT -j KS_GUARD_IN 2>/dev/null; do :; done
          ${'$'}ipt -w -F KS_GUARD_OUT 2>/dev/null || true
          ${'$'}ipt -w -F KS_GUARD_IN 2>/dev/null || true
          ${'$'}ipt -w -X KS_GUARD_OUT 2>/dev/null || true
          ${'$'}ipt -w -X KS_GUARD_IN 2>/dev/null || true
        done
        rm -f /sys/fs/bpf/ks_limiter 2>/dev/null || true
    """.trimIndent()

    private suspend fun applyRulesToKernel() = applyMutex.withLock {
        if (stopping || !_status.value.ready) return@withLock
        val fgUid = _status.value.foregroundUid
        val currentRules = _rules.value
        val limits = _deviceLimits.value
        val networks = networkKey()
        appliedNetworks = null

        snapshotCountersIntoBase(currentRules)

        val sb = StringBuilder()
        sb.appendLine("for ipt in iptables ip6tables; do")
        sb.appendLine("  \$ipt -w -F KS_GUARD_OUT 2>/dev/null || true")
        sb.appendLine("  \$ipt -w -F KS_GUARD_IN 2>/dev/null || true")
        sb.appendLine("done")

        var activeFgLimitKbps = 0
        var activeFgLimitScope = SpeedLimitScope.BOTH
        val currentNet = detectActiveNetwork()
        if (_status.value.activeNetwork != currentNet) {
            _status.update { it.copy(activeNetwork = currentNet) }
        }

        currentRules.forEachIndexed { idx, r ->
            val slot = (idx + 1).coerceAtMost(254)
            val mark = slotMarkHex(slot)
            val inFg = (fgUid > 0 && r.uid == fgUid)
            val blocked = r.blockAlways || (!inFg && r.blockBackground)

            if (!blocked && inFg && r.limitForeground && r.fgLimitKbps > 0 && r.appliesTo(currentNet)) {
                activeFgLimitKbps = r.fgLimitKbps
                activeFgLimitScope = r.limitScope
            }

            for (ipt in listOf("iptables", "ip6tables")) {
                if (blocked) {
                    sb.appendLine("$ipt -w -A KS_GUARD_OUT -m owner --uid-owner ${r.uid} -j DROP")
                    sb.appendLine("$ipt -w -A KS_GUARD_IN -m connmark --mark $mark -j DROP")
                } else {
                    sb.appendLine("$ipt -w -A KS_GUARD_OUT -m owner --uid-owner ${r.uid} -j CONNMARK --set-xmark $mark")
                    sb.appendLine("$ipt -w -A KS_GUARD_IN -m connmark --mark $mark -j RETURN")
                }
            }
        }

        val rates = if (limits.enabled) {
            val foregroundRate = if (activeFgLimitKbps > 0) activeFgLimitKbps.coerceIn(64, 16384) * 8 else 0
            DeviceDownloadShaper.effectiveRates(limits, foregroundRate, activeFgLimitScope)
        } else {
            Pair(0, 0)
        }
        if (limits.enabled) {
            val (wifi, mobile) = internetInterfaces()
            sb.appendLine(buildClearIfbSnippet())
            sb.appendLine(DeviceDownloadShaper.applyScript(rates, appliedDeviceRates, wifi, mobile))
        } else {
            sb.appendLine(DeviceDownloadShaper.clearScript)
            sb.appendLine(if (activeFgLimitKbps > 0) {
                buildApplyIfbSnippet(activeFgLimitKbps, activeFgLimitScope)
            } else {
                buildClearIfbSnippet()
            })
        }

        val res = RootShell.execRoot(sb.toString(), timeoutSec = 6L)
        appliedDeviceRates = if (res.exitCode == 0) rates else Pair(0, 0)
        if (res.exitCode != 0) {
            val error = res.stderr.lineSequence().firstOrNull { it.isNotBlank() }
                ?: "Download speed rule failed (${res.exitCode})"
            _status.update { it.copy(error = error) }
        } else {
            appliedNetworks = networks
            _status.update { it.copy(error = null) }
        }
    }

    private suspend fun snapshotCountersIntoBase(currentRules: List<AppGuardRule>) {
        val snap = readKernelCounters(currentRules)
        for ((uid, st) in snap) {
            basePassed[uid] = (basePassed[uid] ?: 0L) + st.passedBytes
            baseDroppedBg[uid] = (baseDroppedBg[uid] ?: 0L) + st.bgDroppedBytes
            baseThrottled[uid] = (baseThrottled[uid] ?: 0L) + st.throttledBytes
        }
    }

    private fun startStatsLoop() {
        statsJob?.cancel()
        statsJob = scope.launch {
            val pm = appCtx.getSystemService(PowerManager::class.java)
            while (isActive && _status.value.active) {
                delay(2500L)
                if (pm?.isInteractive == false) continue
                val currentRules = _rules.value
                if (currentRules.isEmpty()) continue
                val cur = applyMutex.withLock { readKernelCounters(currentRules) }
                val merged = HashMap<Int, AppGuardLiveStat>(currentRules.size)
                for (r in currentRules) {
                    val c = cur[r.uid] ?: AppGuardLiveStat(r.uid)
                    val totalPassed = (basePassed[r.uid] ?: 0L) + c.passedBytes
                    val totalBg = (baseDroppedBg[r.uid] ?: 0L) + c.bgDroppedBytes
                    val totalThr = (baseThrottled[r.uid] ?: 0L) + c.throttledBytes
                    val prevP = lastSnapPassed[r.uid] ?: totalPassed
                    val deltaBps = ((totalPassed - prevP).coerceAtLeast(0L) * 1000L) / 2500L
                    lastSnapPassed[r.uid] = totalPassed
                    merged[r.uid] = AppGuardLiveStat(
                        uid = r.uid,
                        liveBps = deltaBps,
                        passedBytes = totalPassed,
                        bgDroppedBytes = totalBg,
                        throttledBytes = totalThr
                    )
                }
                _liveStats.value = merged
            }
        }
    }

    private suspend fun readKernelCounters(currentRules: List<AppGuardRule>): Map<Int, AppGuardLiveStat> {
        if (currentRules.isEmpty()) return emptyMap()
        val slotToUid = HashMap<Int, Int>(currentRules.size)
        currentRules.forEachIndexed { idx, r -> slotToUid[(idx + 1).coerceAtMost(254)] = r.uid }

        val res = RootShell.execRoot(
            """
            echo "@@IN4"; iptables -w -nvxL KS_GUARD_IN 2>/dev/null
            echo "@@IN6"; ip6tables -w -nvxL KS_GUARD_IN 2>/dev/null
            echo "@@OUT4"; iptables -w -nvxL KS_GUARD_OUT 2>/dev/null
            echo "@@OUT6"; ip6tables -w -nvxL KS_GUARD_OUT 2>/dev/null
            echo "@@IFB"; tc -s qdisc show dev ifb0 2>/dev/null
            """.trimIndent(),
            timeoutSec = 4L
        )
        if (res.exitCode != 0) return emptyMap()

        val accPassed = HashMap<Int, Long>()
        val accBgDrop = HashMap<Int, Long>()
        val accThrottle = HashMap<Int, Long>()

        var mode = "IN"
        val fgUid = _status.value.foregroundUid
        for (rawLine in res.stdout.lineSequence()) {
            val line = rawLine.trim()
            if (line.startsWith("@@OUT")) { mode = "OUT"; continue }
            if (line.startsWith("@@IN")) { mode = "IN"; continue }
            if (line.startsWith("@@IFB")) { mode = "IFB"; continue }
            if (line.isEmpty() || line.startsWith("Chain") || line.startsWith("pkts")) continue

            if (mode == "IFB") {
                if (fgUid > 0 && line.contains("dropped")) {
                    val droppedPkts = tcDropBytesRegex.find(line)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                    if (droppedPkts > 0) {
                        accThrottle[fgUid] = droppedPkts * 1400L
                    }
                }
                continue
            }

            val parts = line.split(Regex("\\s+"), limit = 4)
            if (parts.size < 4) continue
            val bytes = parts[1].toLongOrNull() ?: continue
            val target = parts[2]
            val rest = parts[3]

            if (mode == "OUT") {
                if (target == "DROP") {
                    val uid = uidOwnerRegex.find(rest)?.groupValues?.get(1)?.toIntOrNull() ?: continue
                    accBgDrop[uid] = (accBgDrop[uid] ?: 0L) + bytes
                }
            } else {
                val markHex = markHexRegex.find(rest)?.groupValues?.get(1) ?: continue
                val markInt = markHex.toLongOrNull(16) ?: continue
                val slot = ((markInt ushr 20) and 0xFFL).toInt()
                val uid = slotToUid[slot] ?: continue
                if (target == "DROP") {
                    accBgDrop[uid] = (accBgDrop[uid] ?: 0L) + bytes
                } else if (target == "RETURN") {
                    accPassed[uid] = (accPassed[uid] ?: 0L) + bytes
                }
            }
        }

        val out = HashMap<Int, AppGuardLiveStat>()
        for (r in currentRules) {
            out[r.uid] = AppGuardLiveStat(
                uid = r.uid,
                passedBytes = accPassed[r.uid] ?: 0L,
                bgDroppedBytes = accBgDrop[r.uid] ?: 0L,
                throttledBytes = accThrottle[r.uid] ?: 0L
            )
        }
        return out
    }

    private suspend fun detectForegroundUidOnce(): Int {
        val res = RootShell.execRoot(
            "dumpsys window displays 2>/dev/null | grep -m1 -E 'mFocusedApp|mCurrentFocus'",
            timeoutSec = 3L
        )
        val pkg = pkgRegex.find(res.stdout)?.groupValues?.get(1) ?: return 0
        return resolvePackageUid(pkg).coerceAtLeast(0)
    }

    private fun startForegroundWatcher(initialUid: Int) {
        stopForegroundWatcher()
        fgWatcherJob = scope.launch {
            // Event-driven zero-polling watcher via logd events buffer; exec replaces sh with logcat
            // so `echo $$` gives the exact PID to kill cleanly on stop without leaving orphan shells.
            val watchCmd = "echo \$\$; exec logcat -b events -v raw -T 1 wm_set_resumed_activity:I '*:S'"
            var lastUid = initialUid
            while (isActive && _status.value.active && !stopping) {
                var proc: Process? = null
                try {
                    proc = ProcessBuilder("su", "-c", watchCmd).start()
                    fgWatcherProc = proc
                    BufferedReader(InputStreamReader(proc.inputStream)).use { br ->
                        val pidLine = br.readLine()?.trim()
                        val parsedPid = pidLine?.toIntOrNull()
                        if (parsedPid != null && parsedPid > 0) {
                            fgWatcherPid = parsedPid
                        }
                        var line: String? = null
                        while (isActive && br.readLine().also { line = it } != null) {
                            val raw = line.orEmpty()
                            val pkg = eventPkgRegex.find(raw)?.groupValues?.get(1) ?: continue
                            val uid = resolvePackageUid(pkg)
                            if (uid > 0 && uid != lastUid) {
                                lastUid = uid
                                val label = uidResolver.resolve(uid).label
                                _status.update { it.copy(foregroundUid = uid, foregroundAppLabel = label) }
                                applyRulesToKernel()
                            }
                        }
                    }
                } catch (_: Exception) {
                } finally {
                    val pidToKill = fgWatcherPid
                    fgWatcherPid = -1
                    if (pidToKill > 0) {
                        runCatching { ProcessBuilder("su", "-c", "kill -TERM $pidToKill 2>/dev/null || true").start() }
                    }
                    try { proc?.destroyForcibly() } catch (_: Exception) {}
                    if (fgWatcherProc === proc) fgWatcherProc = null
                }
                if (isActive && _status.value.active && !stopping) {
                    delay(1000L)
                }
            }
        }
    }

    private fun detectActiveNetwork(): ActiveNetworkType {
        return try {
            val cm = appCtx.getSystemService(ConnectivityManager::class.java) ?: return ActiveNetworkType.UNKNOWN
            val active = cm.activeNetwork
            val caps = if (active != null) cm.getNetworkCapabilities(active) else null
            if (caps != null) {
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return ActiveNetworkType.WIFI
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) return ActiveNetworkType.CELLULAR
            }
            // If activeNetwork is a VPN tunnel without underlying transport tags, inspect validated networks
            var hasWifi = false
            var hasCell = false
            @Suppress("DEPRECATION")
            for (net in cm.allNetworks) {
                val c = cm.getNetworkCapabilities(net) ?: continue
                if (!c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue
                if (c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) hasWifi = true
                if (c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) hasCell = true
            }
            when {
                hasWifi -> ActiveNetworkType.WIFI
                hasCell -> ActiveNetworkType.CELLULAR
                else -> ActiveNetworkType.UNKNOWN
            }
        } catch (_: Exception) {
            ActiveNetworkType.UNKNOWN
        }
    }

    private fun registerNetworkWatcher() {
        unregisterNetworkWatcher()
        try {
            val cm = appCtx.getSystemService(ConnectivityManager::class.java) ?: return
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = scheduleNetworkReapply()
                override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) = scheduleNetworkReapply()
                override fun onLost(network: Network) = scheduleNetworkReapply(delayMs = 350L)
            }
            cm.registerDefaultNetworkCallback(cb)
            networkCallback = cb
            val internetCallback = object : ConnectivityManager.NetworkCallback() {
                override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) = scheduleNetworkReapply()
                override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) = scheduleNetworkReapply()
                override fun onLost(network: Network) = scheduleNetworkReapply()
            }
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
                .build()
            cm.registerNetworkCallback(request, internetCallback)
            internetNetworkCallback = internetCallback
        } catch (_: Exception) {
        }
    }

    private fun unregisterNetworkWatcher() {
        netReapplyJob?.cancel()
        netReapplyJob = null
        val callbacks = listOfNotNull(networkCallback, internetNetworkCallback)
        networkCallback = null
        internetNetworkCallback = null
        val cm = appCtx.getSystemService(ConnectivityManager::class.java)
        for (cb in callbacks) {
            runCatching { cm?.unregisterNetworkCallback(cb) }
        }
    }

    private fun scheduleNetworkReapply(delayMs: Long = 150L) {
        if (!_status.value.active) return
        netReapplyJob?.cancel()
        netReapplyJob = scope.launch {
            delay(delayMs)
            if (!_status.value.active) return@launch
            val net = detectActiveNetwork()
            _status.update { it.copy(activeNetwork = net) }
            // Android also reports every signal strength change here; the rules do not depend on that
            if (networkKey() != appliedNetworks) applyRulesToKernel()
        }
    }

    private fun networkKey(): NetworkKey {
        val (wifi, mobile) = internetInterfaces()
        val cm = appCtx.getSystemService(ConnectivityManager::class.java)
        @Suppress("DEPRECATION")
        val handles = cm?.allNetworks.orEmpty().mapTo(HashSet()) { it.networkHandle }
        return NetworkKey(detectActiveNetwork(), wifi, mobile, handles)
    }

    @Suppress("DEPRECATION")
    private fun internetInterfaces(): Pair<Set<String>, Set<String>> {
        val wifi = sortedSetOf<String>()
        val mobile = sortedSetOf<String>()
        val cm = appCtx.getSystemService(ConnectivityManager::class.java) ?: return wifi to mobile
        for (network in cm.allNetworks) {
            val caps = cm.getNetworkCapabilities(network) ?: continue
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
            val name = cm.getLinkProperties(network)?.interfaceName ?: continue
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) wifi.add(name)
            else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) mobile.add(name)
        }
        return wifi to mobile
    }

    private fun stopForegroundWatcher() {
        fgWatcherJob?.cancel()
        fgWatcherJob = null
        val pid = fgWatcherPid
        fgWatcherPid = -1
        if (pid > 0) {
            scope.launch(Dispatchers.IO) {
                RootShell.execRoot("kill -TERM $pid 2>/dev/null || true", timeoutSec = 2L)
            }
        }
        try { fgWatcherProc?.destroyForcibly() } catch (_: Exception) {}
        fgWatcherProc = null
    }

    private fun resolvePackageUid(pkg: String): Int {
        return try {
            appCtx.packageManager.getPackageUid(pkg, 0)
        } catch (_: Exception) {
            -1
        }
    }
}

package dev.husoelrey.kernelsight.service

import android.content.Context
import android.content.SharedPreferences
import dev.husoelrey.kernelsight.data.AppGuardLiveStat
import dev.husoelrey.kernelsight.data.AppGuardRule
import dev.husoelrey.kernelsight.data.AppUidResolver
import dev.husoelrey.kernelsight.data.GuardRuntimeStatus
import dev.husoelrey.kernelsight.data.RootShell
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
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter

/**
 * Per-app Background Internet Blocker & Exact-Byte eBPF Foreground Speed Limiter.
 *
 * Combines:
 *   1. Isolated iptables/ip6tables chains (KS_GUARD_OUT / KS_GUARD_IN) using `-m owner` +
 *      masked upper CONNMARK bits `0x7ff00000` (zero collision with Android netd `0x000fffff`).
 *   2. Pinned BPF_PROG_TYPE_SOCKET_FILTER (`/sys/fs/bpf/ks_limiter` via `librmx_xt_limiter.so`)
 *      referenced by `iptables/ip6tables -m bpf --object-pinned`:
 *      - Reads exact `skb->len` (accurate even on MediaTek 5KB-32KB GRO coalesced packets!)
 *      - Single shared token bucket across BOTH IPv4 and IPv6 (no 2x dual-stack leak)
 *      - Tight 64 KB burst so fast scrolling never spikes to 2x!
 *   3. Reliable Realme UI 6 / Android 15 foreground watcher (`dumpsys window | grep mFocusedApp`).
 */
object GuardSession {
    private const val PIN_PATH = "/sys/fs/bpf/ks_limiter"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val applyMutex = Mutex()

    @Volatile
    private var initialized = false
    private lateinit var appCtx: Context
    private lateinit var prefs: SharedPreferences
    private lateinit var uidResolver: AppUidResolver
    private lateinit var limiterBinPath: String

    private val _rules = MutableStateFlow<List<AppGuardRule>>(emptyList())
    val rules: StateFlow<List<AppGuardRule>> = _rules.asStateFlow()

    private val _status = MutableStateFlow(GuardRuntimeStatus())
    val status: StateFlow<GuardRuntimeStatus> = _status.asStateFlow()

    private val _liveStats = MutableStateFlow<Map<Int, AppGuardLiveStat>>(emptyMap())
    val liveStats: StateFlow<Map<Int, AppGuardLiveStat>> = _liveStats.asStateFlow()

    private val basePassed = HashMap<Int, Long>()
    private val baseDroppedBg = HashMap<Int, Long>()
    private val baseThrottled = HashMap<Int, Long>()
    private val lastSnapPassed = HashMap<Int, Long>()

    private var limiterProc: Process? = null
    private var limiterWriter: BufferedWriter? = null
    private var limiterJob: Job? = null
    @Volatile
    private var limiterReady = false

    private var fgWatcherProc: Process? = null
    private var fgWatcherJob: Job? = null
    private var statsJob: Job? = null

    private val pkgRegex = Regex("""u\d+\s+([a-zA-Z0-9_.]+)/""")
    private val markHexRegex = Regex("""0x([0-9a-fA-F]+)/0x7ff00000""")
    private val uidOwnerRegex = Regex("""owner UID match (\d+)""")

    fun ensureInit(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            appCtx = context.applicationContext
            prefs = appCtx.getSharedPreferences("kernelsight_guard_prefs", Context.MODE_PRIVATE)
            uidResolver = AppUidResolver(appCtx)
            limiterBinPath = File(appCtx.applicationInfo.nativeLibraryDir, "librmx_xt_limiter.so").absolutePath
            _rules.value = loadRulesFromPrefs()
            initialized = true
        }
    }

    fun upsertRule(context: Context, rule: AppGuardRule) {
        ensureInit(context)
        val updated = _rules.value.filterNot { it.uid == rule.uid } + rule
        _rules.value = updated.sortedBy { it.label.lowercase() }
        saveRulesToPrefs(_rules.value)
        if (_status.value.active) {
            scope.launch { applyRulesToKernel(_status.value.foregroundUid) }
        }
    }

    fun removeRule(context: Context, uid: Int) {
        ensureInit(context)
        _rules.value = _rules.value.filterNot { it.uid == uid }
        saveRulesToPrefs(_rules.value)
        _liveStats.update { it - uid }
        if (_status.value.active) {
            scope.launch { applyRulesToKernel(_status.value.foregroundUid) }
        }
    }

    fun startGuard(context: Context) {
        ensureInit(context)
        if (_status.value.active) return

        _status.value = GuardRuntimeStatus(active = true, ready = false)

        scope.launch {
            // 1. Start pinned eBPF exact-byte token bucket daemon
            val bpfOk = startXtLimiterDaemon()

            // 2. Initialize isolated iptables/ip6tables chains
            val initRes = RootShell.execRoot(buildInitChainsScript(), timeoutSec = 6L)
            if (initRes.exitCode != 0) {
                stopXtLimiterDaemon()
                _status.value = GuardRuntimeStatus(
                    active = false,
                    ready = false,
                    error = initRes.stderr.ifBlank { "iptables/ip6tables init failed (check Root)" }
                )
                return@launch
            }

            val initialFg = detectForegroundUidOnce()
            val fgLabel = if (initialFg > 0) uidResolver.resolve(initialFg).label else ""
            _status.update {
                it.copy(
                    active = true,
                    ready = true,
                    foregroundUid = initialFg,
                    foregroundAppLabel = fgLabel,
                    error = if (!bpfOk) "Using hashlimit fallback (xt_bpf unavailable)" else null
                )
            }

            applyRulesToKernel(initialFg)
            startForegroundWatcher(initialFg)
            startStatsLoop()
        }
    }

    fun stopGuard() {
        stopForegroundWatcher()
        statsJob?.cancel()
        statsJob = null

        scope.launch {
            applyMutex.withLock {
                RootShell.execRoot(buildTeardownScript(), timeoutSec = 6L)
            }
            stopXtLimiterDaemon()
            basePassed.clear()
            baseDroppedBg.clear()
            baseThrottled.clear()
            lastSnapPassed.clear()
            _liveStats.value = emptyMap()
            _status.value = GuardRuntimeStatus(active = false, ready = false)
        }
    }

    private suspend fun startXtLimiterDaemon(): Boolean {
        stopXtLimiterDaemon()
        val bin = File(limiterBinPath)
        if (!bin.exists()) return false

        limiterReady = false
        try {
            val proc = ProcessBuilder("su", "-c", "exec \"$limiterBinPath\" --pin $PIN_PATH").start()
            limiterProc = proc
            limiterWriter = BufferedWriter(OutputStreamWriter(proc.outputStream))

            limiterJob = scope.launch {
                try {
                    BufferedReader(InputStreamReader(proc.inputStream)).use { br ->
                        var line: String? = null
                        while (isActive && br.readLine().also { line = it } != null) {
                            if (line?.contains("\"ready\"") == true) {
                                limiterReady = true
                            }
                        }
                    }
                } catch (_: Exception) {
                } finally {
                    limiterReady = false
                }
            }

            // Wait up to 1.5s for BPF_OBJ_PIN readiness
            repeat(15) {
                if (limiterReady) return true
                delay(100L)
            }
            return limiterReady
        } catch (_: Exception) {
            return false
        }
    }

    private fun stopXtLimiterDaemon() {
        limiterReady = false
        sendLimiterCmd("QUIT")
        try { limiterWriter?.close() } catch (_: Exception) {}
        limiterWriter = null
        limiterJob?.cancel()
        limiterJob = null
        try { limiterProc?.destroy() } catch (_: Exception) {}
        limiterProc = null
    }

    @Synchronized
    private fun sendLimiterCmd(cmd: String) {
        val w = limiterWriter ?: return
        try {
            w.write(cmd)
            w.newLine()
            w.flush()
        } catch (_: Exception) {
        }
    }

    private fun slotMarkHex(slotIndex: Int): String {
        val shifted = ((slotIndex and 0xFF) shl 20)
        return "0x${shifted.toString(16)}/0x7ff00000"
    }

    private fun buildInitChainsScript(): String = """
        set -e
        for ipt in iptables ip6tables; do
          ${'$'}ipt -w -N KS_GUARD_OUT 2>/dev/null || true
          ${'$'}ipt -w -N KS_GUARD_IN 2>/dev/null || true
          ${'$'}ipt -w -C OUTPUT -j KS_GUARD_OUT 2>/dev/null || ${'$'}ipt -w -I OUTPUT 1 -j KS_GUARD_OUT
          ${'$'}ipt -w -C INPUT -j KS_GUARD_IN 2>/dev/null || ${'$'}ipt -w -I INPUT 1 -j KS_GUARD_IN
        done
    """.trimIndent()

    private fun buildTeardownScript(): String = """
        for ipt in iptables ip6tables; do
          while ${'$'}ipt -w -D OUTPUT -j KS_GUARD_OUT 2>/dev/null; do :; done
          while ${'$'}ipt -w -D INPUT -j KS_GUARD_IN 2>/dev/null; do :; done
          ${'$'}ipt -w -F KS_GUARD_OUT 2>/dev/null || true
          ${'$'}ipt -w -F KS_GUARD_IN 2>/dev/null || true
          ${'$'}ipt -w -X KS_GUARD_OUT 2>/dev/null || true
          ${'$'}ipt -w -X KS_GUARD_IN 2>/dev/null || true
        done
        rm -f $PIN_PATH 2>/dev/null || true
    """.trimIndent()

    private suspend fun applyRulesToKernel(fgUid: Int) = applyMutex.withLock {
        if (!_status.value.active) return@withLock
        val currentRules = _rules.value

        snapshotCountersIntoBase(currentRules)

        val sb = StringBuilder()
        sb.appendLine("for ipt in iptables ip6tables; do")
        sb.appendLine("  \$ipt -w -F KS_GUARD_OUT 2>/dev/null || true")
        sb.appendLine("  \$ipt -w -F KS_GUARD_IN 2>/dev/null || true")
        sb.appendLine("done")

        val useXtBpf = limiterReady

        currentRules.forEachIndexed { idx, r ->
            val slot = (idx + 1).coerceAtMost(254)
            val mark = slotMarkHex(slot)
            val inFg = (fgUid > 0 && r.uid == fgUid)
            val blocked = r.blockAlways || (!inFg && r.blockBackground)
            val rateKb = r.fgLimitKbps.coerceIn(128, 16384)

            if (useXtBpf) {
                if (!blocked && inFg && r.limitForeground && r.fgLimitKbps > 0) {
                    // Pace delivered bytes at 88% of target with a tight 64-96KB burst
                    // so total wire throughput (including QUIC/TCP retransmits) stays strictly <= target!
                    val effectiveRateBps = (rateKb.toLong() * 1024L * 88L) / 100L
                    val tightBurst = (effectiveRateBps / 6L).coerceIn(65536L, 131072L)
                    sendLimiterCmd("SET $slot $effectiveRateBps $tightBurst")
                } else {
                    sendLimiterCmd("CLEAR $slot")
                }
            }

            for (ipt in listOf("iptables", "ip6tables")) {
                val hlName = if (ipt == "iptables") "ks4_${r.uid}" else "ks6_${r.uid}"
                if (blocked) {
                    sb.appendLine("$ipt -w -A KS_GUARD_OUT -m owner --uid-owner ${r.uid} -j DROP")
                    sb.appendLine("$ipt -w -A KS_GUARD_IN -m connmark --mark $mark -j DROP")
                } else {
                    sb.appendLine("$ipt -w -A KS_GUARD_OUT -m owner --uid-owner ${r.uid} -j CONNMARK --set-xmark $mark")
                    if (inFg && r.limitForeground && r.fgLimitKbps > 0) {
                        if (useXtBpf) {
                            // Copy slot bits into skb->mark, run shared IPv4+IPv6 exact-byte eBPF token bucket
                            sb.appendLine("$ipt -w -A KS_GUARD_IN -m connmark --mark $mark -j MARK --set-xmark $mark")
                            sb.appendLine("$ipt -w -A KS_GUARD_IN -m connmark --mark $mark -m bpf --object-pinned $PIN_PATH -j DROP")
                            sb.appendLine("$ipt -w -A KS_GUARD_IN -m connmark --mark $mark -j RETURN")
                        } else {
                            sb.appendLine(
                                "$ipt -w -A KS_GUARD_IN -m connmark --mark $mark " +
                                    "-m hashlimit --hashlimit-name $hlName " +
                                    "--hashlimit-above ${rateKb}kb/s --hashlimit-burst ${rateKb}kb " +
                                    "--hashlimit-mode dstip -j DROP"
                            )
                            sb.appendLine("$ipt -w -A KS_GUARD_IN -m connmark --mark $mark -j RETURN")
                        }
                    } else {
                        sb.appendLine("$ipt -w -A KS_GUARD_IN -m connmark --mark $mark -j RETURN")
                    }
                }
            }
        }

        val res = RootShell.execRoot(sb.toString(), timeoutSec = 6L)
        if (res.exitCode != 0 && res.stderr.isNotBlank()) {
            _status.update { it.copy(error = res.stderr.lines().firstOrNull()) }
        } else {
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
            while (isActive && _status.value.active) {
                delay(1500L)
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
                    val deltaBps = ((totalPassed - prevP).coerceAtLeast(0L) * 1000L) / 1500L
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
            """.trimIndent(),
            timeoutSec = 4L
        )
        if (res.exitCode != 0) return emptyMap()

        val accPassed = HashMap<Int, Long>()
        val accBgDrop = HashMap<Int, Long>()
        val accThrottle = HashMap<Int, Long>()

        var isOut = false
        for (rawLine in res.stdout.lineSequence()) {
            val line = rawLine.trim()
            if (line.startsWith("@@OUT")) { isOut = true; continue }
            if (line.startsWith("@@IN")) { isOut = false; continue }
            if (line.isEmpty() || line.startsWith("Chain") || line.startsWith("pkts")) continue

            val parts = line.split(Regex("\\s+"), limit = 4)
            if (parts.size < 4) continue
            val bytes = parts[1].toLongOrNull() ?: continue
            val target = parts[2]
            val rest = parts[3]

            if (isOut) {
                if (target == "DROP") {
                    val uid = uidOwnerRegex.find(rest)?.groupValues?.get(1)?.toIntOrNull() ?: continue
                    accBgDrop[uid] = (accBgDrop[uid] ?: 0L) + bytes
                }
            } else {
                val markHex = markHexRegex.find(rest)?.groupValues?.get(1) ?: continue
                val markInt = markHex.toLongOrNull(16) ?: continue
                val slot = ((markInt ushr 20) and 0xFFL).toInt()
                val uid = slotToUid[slot] ?: continue
                val rule = currentRules.getOrNull(slot - 1)
                val inFg = (rule != null && _status.value.foregroundUid == uid && !rule.blockAlways)
                if (target == "DROP") {
                    if (rest.contains("bpf") || rest.contains("limit:") || inFg) {
                        accThrottle[uid] = (accThrottle[uid] ?: 0L) + bytes
                    } else {
                        accBgDrop[uid] = (accBgDrop[uid] ?: 0L) + bytes
                    }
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
            "dumpsys window 2>/dev/null | grep -m1 -E 'mFocusedApp|mCurrentFocus'",
            timeoutSec = 3L
        )
        val pkg = pkgRegex.find(res.stdout)?.groupValues?.get(1) ?: return 0
        return resolvePackageUid(pkg).coerceAtLeast(0)
    }

    private fun startForegroundWatcher(initialUid: Int) {
        stopForegroundWatcher()
        fgWatcherJob = scope.launch {
            val watchCmd = """
                while true; do
                  dumpsys window 2>/dev/null | grep -m1 mFocusedApp || dumpsys window 2>/dev/null | grep -m1 mCurrentFocus
                  sleep 0.7
                done
            """.trimIndent()
            try {
                val proc = ProcessBuilder("su", "-c", watchCmd).start()
                fgWatcherProc = proc
                var lastUid = initialUid
                BufferedReader(InputStreamReader(proc.inputStream)).use { br ->
                    var line: String? = null
                    while (isActive && br.readLine().also { line = it } != null) {
                        val pkg = pkgRegex.find(line.orEmpty())?.groupValues?.get(1) ?: continue
                        val uid = resolvePackageUid(pkg)
                        if (uid > 0 && uid != lastUid) {
                            lastUid = uid
                            val label = uidResolver.resolve(uid).label
                            _status.update { it.copy(foregroundUid = uid, foregroundAppLabel = label) }
                            applyRulesToKernel(uid)
                        }
                    }
                }
            } catch (_: Exception) {
            } finally {
                try { fgWatcherProc?.destroy() } catch (_: Exception) {}
                fgWatcherProc = null
            }
        }
    }

    private fun stopForegroundWatcher() {
        fgWatcherJob?.cancel()
        fgWatcherJob = null
        try { fgWatcherProc?.destroy() } catch (_: Exception) {}
        fgWatcherProc = null
    }

    private fun resolvePackageUid(pkg: String): Int {
        return try {
            appCtx.packageManager.getPackageUid(pkg, 0)
        } catch (_: Exception) {
            -1
        }
    }

    private fun loadRulesFromPrefs(): List<AppGuardRule> {
        val raw = prefs.getString("rules_json", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = ArrayList<AppGuardRule>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val pkg = o.optString("pkg")
                val uid = try {
                    appCtx.packageManager.getPackageUid(pkg, 0)
                } catch (_: Exception) {
                    o.optInt("uid", -1)
                }
                if (uid <= 0) continue
                list += AppGuardRule(
                    uid = uid,
                    packageName = pkg,
                    label = o.optString("label", pkg),
                    blockBackground = o.optBoolean("block_bg", true),
                    blockAlways = o.optBoolean("block_always", false),
                    limitForeground = o.optBoolean("limit_fg", true),
                    fgLimitKbps = o.optInt("fg_kbps", 1024)
                )
            }
            list.sortedBy { it.label.lowercase() }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveRulesToPrefs(list: List<AppGuardRule>) {
        val arr = JSONArray()
        for (r in list) {
            arr.put(JSONObject().apply {
                put("uid", r.uid)
                put("pkg", r.packageName)
                put("label", r.label)
                put("block_bg", r.blockBackground)
                put("block_always", r.blockAlways)
                put("limit_fg", r.limitForeground)
                put("fg_kbps", r.fgLimitKbps)
            })
        }
        prefs.edit().putString("rules_json", arr.toString()).apply()
    }
}

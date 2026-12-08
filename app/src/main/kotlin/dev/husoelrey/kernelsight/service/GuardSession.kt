package dev.husoelrey.kernelsight.service

import android.content.Context
import android.content.SharedPreferences
import android.os.Process as AndroidProcess
import dev.husoelrey.kernelsight.data.AppGuardLiveStat
import dev.husoelrey.kernelsight.data.AppGuardRule
import dev.husoelrey.kernelsight.data.AppUidResolver
import dev.husoelrey.kernelsight.data.GuardRuntimeStatus
import dev.husoelrey.kernelsight.data.RootShell
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter

/**
 * Manages the cgroup-eBPF Guard daemon (`librmx_ebpf_guard.so`), rule persistence,
 * and a lightweight persistent root foreground-app watcher.
 */
object GuardSession {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var initialized = false
    private lateinit var appCtx: Context
    private lateinit var prefs: SharedPreferences
    private lateinit var uidResolver: AppUidResolver
    private lateinit var guardBinPath: String

    private val _rules = MutableStateFlow<List<AppGuardRule>>(emptyList())
    val rules: StateFlow<List<AppGuardRule>> = _rules.asStateFlow()

    private val _status = MutableStateFlow(GuardRuntimeStatus())
    val status: StateFlow<GuardRuntimeStatus> = _status.asStateFlow()

    private val _liveStats = MutableStateFlow<Map<Int, AppGuardLiveStat>>(emptyMap())
    val liveStats: StateFlow<Map<Int, AppGuardLiveStat>> = _liveStats.asStateFlow()

    private var guardProc: Process? = null
    private var guardWriter: BufferedWriter? = null
    private var readerJob: Job? = null
    private var fgWatcherProc: Process? = null
    private var fgWatcherJob: Job? = null

    private val pkgRegex = Regex("""u\d+\s+([a-zA-Z0-9_.]+)/""")

    fun ensureInit(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            appCtx = context.applicationContext
            prefs = appCtx.getSharedPreferences("kernelsight_guard_prefs", Context.MODE_PRIVATE)
            uidResolver = AppUidResolver(appCtx)
            guardBinPath = File(appCtx.applicationInfo.nativeLibraryDir, "librmx_ebpf_guard.so").absolutePath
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
            sendCommand("RULE ${rule.uid} ${rule.toKernelFlags()} ${rule.toRateBytesPerSec()}")
        }
    }

    fun removeRule(context: Context, uid: Int) {
        ensureInit(context)
        _rules.value = _rules.value.filterNot { it.uid == uid }
        saveRulesToPrefs(_rules.value)
        if (_status.value.active) {
            sendCommand("DEL $uid")
        }
        _liveStats.update { it - uid }
    }

    fun startGuard(context: Context) {
        ensureInit(context)
        if (_status.value.active) return

        val bin = File(guardBinPath)
        if (!bin.exists()) {
            _status.value = GuardRuntimeStatus(error = "Guard eBPF binary missing: $guardBinPath")
            return
        }

        _status.value = GuardRuntimeStatus(active = true, ready = false)

        readerJob = scope.launch {
            try {
                val proc = ProcessBuilder("su", "-c", "exec \"$guardBinPath\" --cgroup /sys/fs/cgroup").start()
                guardProc = proc
                guardWriter = BufferedWriter(OutputStreamWriter(proc.outputStream))

                val errBuf = StringBuilder()
                val errThread = Thread {
                    try {
                        BufferedReader(InputStreamReader(proc.errorStream)).use { br ->
                            var line: String? = null
                            while (br.readLine().also { line = it } != null) {
                                if (errBuf.length < 2000) errBuf.append(line).append('\n')
                            }
                        }
                    } catch (_: Exception) {
                    }
                }
                errThread.start()

                BufferedReader(InputStreamReader(proc.inputStream)).use { br ->
                    var line: String? = null
                    while (isActive && br.readLine().also { line = it } != null) {
                        val trimmed = line?.trim().orEmpty()
                        if (!trimmed.startsWith("{")) continue
                        try {
                            val obj = JSONObject(trimmed)
                            if (obj.has("status")) {
                                val st = obj.optString("status")
                                if (st == "ready") {
                                    _status.update {
                                        it.copy(
                                            active = true,
                                            ready = true,
                                            daemonPid = obj.optInt("pid", -1),
                                            error = null
                                        )
                                    }
                                    pushAllRulesToKernel()
                                    startForegroundWatcher()
                                } else if (st == "stopped") {
                                    _status.update { it.copy(active = false, ready = false, daemonPid = -1) }
                                }
                            } else if (obj.optString("type") == "stats") {
                                val arr = obj.optJSONArray("apps") ?: continue
                                val nextMap = HashMap<Int, AppGuardLiveStat>(arr.length())
                                for (i in 0 until arr.length()) {
                                    val item = arr.optJSONObject(i) ?: continue
                                    val uid = item.optInt("uid", 0)
                                    nextMap[uid] = AppGuardLiveStat(
                                        uid = uid,
                                        liveBps = item.optLong("bps", 0L),
                                        passedBytes = item.optLong("passed", 0L),
                                        bgDroppedBytes = item.optLong("bg_dropped", 0L),
                                        throttledBytes = item.optLong("throttled", 0L),
                                        bgDroppedPkts = item.optLong("bg_pkts", 0L),
                                        throttledPkts = item.optLong("thr_pkts", 0L)
                                    )
                                }
                                _liveStats.value = nextMap
                            }
                        } catch (_: Exception) {
                        }
                    }
                }

                val code = proc.waitFor()
                errThread.join(400)
                val errMsg = errBuf.toString().trim()
                stopForegroundWatcher()
                _status.update {
                    it.copy(
                        active = false,
                        ready = false,
                        daemonPid = -1,
                        error = if (code != 0 && errMsg.isNotEmpty()) errMsg else it.error
                    )
                }
            } catch (e: Exception) {
                stopForegroundWatcher()
                _status.update {
                    it.copy(active = false, ready = false, daemonPid = -1, error = e.message ?: "Guard failed")
                }
            } finally {
                guardWriter = null
                guardProc = null
            }
        }
    }

    fun stopGuard() {
        val pid = _status.value.daemonPid
        stopForegroundWatcher()
        sendCommand("QUIT")
        try { guardWriter?.close() } catch (_: Exception) {}
        guardWriter = null
        readerJob?.cancel()
        readerJob = null

        scope.launch {
            if (pid > 0) {
                RootShell.execRoot("kill -TERM $pid 2>/dev/null || true", timeoutSec = 2L)
            }
            try { guardProc?.destroy() } catch (_: Exception) {}
            guardProc = null
            _status.update { it.copy(active = false, ready = false, daemonPid = -1, foregroundUid = 0, foregroundAppLabel = "") }
        }
    }

    private fun pushAllRulesToKernel() {
        sendCommand("SELF ${AndroidProcess.myUid()}")
        sendCommand("ENABLE 1")
        for (rule in _rules.value) {
            sendCommand("RULE ${rule.uid} ${rule.toKernelFlags()} ${rule.toRateBytesPerSec()}")
        }
    }

    /**
     * Single persistent root shell polling `topResumedActivity` every 800ms (no fork spam per tick).
     */
    private fun startForegroundWatcher() {
        stopForegroundWatcher()
        fgWatcherJob = scope.launch {
            val watchCmd = """
                while true; do
                  dumpsys activity activities 2>/dev/null | grep -m1 -E 'topResumedActivity|mResumedActivity'
                  sleep 0.8
                done
            """.trimIndent()
            try {
                val proc = ProcessBuilder("su", "-c", watchCmd).start()
                fgWatcherProc = proc
                var lastUid = -1
                BufferedReader(InputStreamReader(proc.inputStream)).use { br ->
                    var line: String? = null
                    while (isActive && br.readLine().also { line = it } != null) {
                        val match = pkgRegex.find(line.orEmpty()) ?: continue
                        val pkg = match.groupValues[1]
                        val uid = resolvePackageUid(pkg)
                        if (uid > 0 && uid != lastUid) {
                            lastUid = uid
                            sendCommand("FG $uid")
                            val label = uidResolver.resolve(uid).label
                            _status.update { it.copy(foregroundUid = uid, foregroundAppLabel = label) }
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

    @Synchronized
    private fun sendCommand(cmd: String) {
        val w = guardWriter ?: return
        try {
            w.write(cmd)
            w.newLine()
            w.flush()
        } catch (_: Exception) {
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

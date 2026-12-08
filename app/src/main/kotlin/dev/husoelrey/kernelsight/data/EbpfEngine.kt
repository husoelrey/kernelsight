package dev.husoelrey.kernelsight.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Manages the native ARM64 eBPF ringbuf daemon (`librmx_ebpf_monitor.so`) over `su`.
 * Tracks live events, per-app traffic/DNS stats, and 30-second rolling throughput samples.
 */
class EbpfEngine(
    private val binaryPath: String,
    private val uidResolver: AppUidResolver,
    private val scope: CoroutineScope
) {
    private val _status = MutableStateFlow(EbpfStatus())
    val status: StateFlow<EbpfStatus> = _status.asStateFlow()

    private val _events = MutableStateFlow<List<EbpfEvent>>(emptyList())
    val events: StateFlow<List<EbpfEvent>> = _events.asStateFlow()

    private val _appStats = MutableStateFlow<List<AppTrafficStat>>(emptyList())
    val appStats: StateFlow<List<AppTrafficStat>> = _appStats.asStateFlow()

    private val _rateHistory = MutableStateFlow<List<RateSample>>(List(HISTORY_LEN) { RateSample() })
    val rateHistory: StateFlow<List<RateSample>> = _rateHistory.asStateFlow()

    private val statsMap = ConcurrentHashMap<Int, AppTrafficStat>()
    private val secNetCounter = AtomicInteger(0)
    private val secSysCounter = AtomicInteger(0)

    private var activeProcess: Process? = null
    private var readerJob: Job? = null
    private var rateTickerJob: Job? = null
    private val seqCounter = AtomicLong(0L)
    private val timeFmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    companion object {
        private const val MAX_BUFFER_EVENTS = 500
        private const val HISTORY_LEN = 30
    }

    fun start(mask: Int = 12, hideNoisyPaths: Boolean = true, filterUid: Int? = null) {
        if (_status.value.running) return

        val binFile = File(binaryPath)
        if (!binFile.exists()) {
            _status.value = EbpfStatus(error = "eBPF binary not found: $binaryPath")
            return
        }

        val noisyArg = if (hideNoisyPaths) "--no-noisy" else "--all-paths"
        val uidArg = if (filterUid != null && filterUid >= 0) " --uid $filterUid" else ""
        val cmd = "exec \"$binaryPath\" --mask $mask $noisyArg$uidArg"

        _status.value = EbpfStatus(running = true, ready = false, totalCaptured = _status.value.totalCaptured)
        startRateTicker()

        readerJob = scope.launch(Dispatchers.IO) {
            try {
                val proc = ProcessBuilder("su", "-c", cmd).start()
                activeProcess = proc

                val errBuf = StringBuilder()
                val errThread = Thread {
                    try {
                        BufferedReader(InputStreamReader(proc.errorStream)).use { errBr ->
                            var line: String? = null
                            while (errBr.readLine().also { line = it } != null) {
                                if (errBuf.length < 4000) {
                                    errBuf.append(line).append('\n')
                                }
                            }
                        }
                    } catch (_: Exception) {
                    }
                }
                errThread.start()

                val pendingBatch = ArrayList<EbpfEvent>(32)
                var lastFlushMs = System.currentTimeMillis()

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
                                            running = true,
                                            ready = true,
                                            daemonPid = obj.optInt("pid", -1),
                                            loadedProgs = obj.optInt("progs", 0),
                                            btf = obj.optBoolean("btf", false),
                                            error = null
                                        )
                                    }
                                } else if (st == "stopped") {
                                    _status.update { it.copy(running = false, ready = false) }
                                }
                                continue
                            }

                            val evt = parseEvent(obj)
                            pendingBatch.add(evt)

                            val now = System.currentTimeMillis()
                            if (pendingBatch.size >= 16 || (now - lastFlushMs) >= 120L) {
                                flushBatch(pendingBatch)
                                pendingBatch.clear()
                                lastFlushMs = now
                            }
                        } catch (_: Exception) {
                        }
                    }
                }

                if (pendingBatch.isNotEmpty()) {
                    flushBatch(pendingBatch)
                    pendingBatch.clear()
                }

                val code = proc.waitFor()
                errThread.join(500)
                val errMsg = errBuf.toString().trim()
                _status.update {
                    it.copy(
                        running = false,
                        ready = false,
                        daemonPid = -1,
                        error = if (code != 0 && errMsg.isNotEmpty()) errMsg else it.error
                    )
                }
            } catch (e: Exception) {
                _status.update {
                    it.copy(
                        running = false,
                        ready = false,
                        daemonPid = -1,
                        error = e.message ?: "Failed to start eBPF daemon"
                    )
                }
            } finally {
                rateTickerJob?.cancel()
                rateTickerJob = null
                activeProcess = null
            }
        }
    }

    private fun startRateTicker() {
        rateTickerJob?.cancel()
        rateTickerJob = scope.launch(Dispatchers.Default) {
            while (isActive) {
                delay(1000L)
                val net = secNetCounter.getAndSet(0)
                val sys = secSysCounter.getAndSet(0)
                _rateHistory.update { list ->
                    (list.drop(1) + RateSample(netEvents = net, sysEvents = sys))
                }
            }
        }
    }

    fun stop() {
        val pid = _status.value.daemonPid
        val proc = activeProcess
        readerJob?.cancel()
        readerJob = null
        rateTickerJob?.cancel()
        rateTickerJob = null

        scope.launch(Dispatchers.IO) {
            if (pid > 0) {
                RootShell.execRoot("kill -TERM $pid 2>/dev/null || true", timeoutSec = 2L)
            }
            try {
                proc?.destroy()
            } catch (_: Exception) {
            }
            activeProcess = null
            _status.update { it.copy(running = false, ready = false, daemonPid = -1) }
        }
    }

    fun clearEvents() {
        _events.value = emptyList()
        statsMap.clear()
        _appStats.value = emptyList()
        _rateHistory.value = List(HISTORY_LEN) { RateSample() }
        secNetCounter.set(0)
        secSysCounter.set(0)
        _status.update { it.copy(totalCaptured = 0L) }
    }

    private fun flushBatch(batch: List<EbpfEvent>) {
        val count = batch.size.toLong()
        _status.update { it.copy(totalCaptured = it.totalCaptured + count) }

        for (ev in batch) {
            when (ev.type) {
                EbpfEventType.NET_TCP, EbpfEventType.NET_UDP, EbpfEventType.DNS -> secNetCounter.incrementAndGet()
                else -> secSysCounter.incrementAndGet()
            }
            updateAppStat(ev)
        }

        _appStats.value = statsMap.values
            .sortedWith(compareByDescending<AppTrafficStat> { it.netCount }.thenByDescending { it.totalCount })
            .take(30)

        _events.update { current ->
            val combined = ArrayList<EbpfEvent>((batch.size + current.size).coerceAtMost(MAX_BUFFER_EVENTS))
            for (i in batch.indices.reversed()) {
                if (combined.size < MAX_BUFFER_EVENTS) combined.add(batch[i])
            }
            for (ev in current) {
                if (combined.size >= MAX_BUFFER_EVENTS) break
                combined.add(ev)
            }
            combined
        }
    }

    private fun updateAppStat(ev: EbpfEvent) {
        val prev = statsMap[ev.uid] ?: AppTrafficStat(
            uid = ev.uid,
            appLabel = ev.appLabel,
            packageName = ev.packageName
        )

        val updatedDomains = if (ev.type == EbpfEventType.DNS && ev.domain.isNotBlank()) {
            (listOf(ev.domain) + prev.recentDomains).distinct().take(4)
        } else {
            prev.recentDomains
        }

        val updatedDest = when (ev.type) {
            EbpfEventType.NET_TCP, EbpfEventType.NET_UDP -> if (ev.daddr.isNotBlank()) "${ev.daddr}:${ev.dport}" else prev.recentDest
            EbpfEventType.DNS -> ev.domain.ifBlank { prev.recentDest }
            else -> prev.recentDest
        }

        statsMap[ev.uid] = prev.copy(
            tcpCount = prev.tcpCount + if (ev.type == EbpfEventType.NET_TCP) 1 else 0,
            dnsCount = prev.dnsCount + if (ev.type == EbpfEventType.DNS) 1 else 0,
            udpCount = prev.udpCount + if (ev.type == EbpfEventType.NET_UDP) 1 else 0,
            udpBytes = prev.udpBytes + if (ev.type == EbpfEventType.NET_UDP || ev.type == EbpfEventType.DNS) ev.bytes.toLong() else 0L,
            execCount = prev.execCount + if (ev.type == EbpfEventType.EXEC) 1 else 0,
            openCount = prev.openCount + if (ev.type == EbpfEventType.OPENAT) 1 else 0,
            recentDomains = updatedDomains,
            recentDest = updatedDest
        )
    }

    private fun parseEvent(obj: JSONObject): EbpfEvent {
        val typeCode = obj.optString("type", "unknown")
        val type = when (typeCode) {
            "dns" -> EbpfEventType.DNS
            "net_udp" -> EbpfEventType.NET_UDP
            "net_tcp" -> EbpfEventType.NET_TCP
            "exec" -> EbpfEventType.EXEC
            "openat" -> EbpfEventType.OPENAT
            else -> EbpfEventType.UNKNOWN
        }
        val uid = obj.optInt("uid", 0)
        val resolved = uidResolver.resolve(uid)
        val wall = synchronized(timeFmt) { timeFmt.format(Date()) }

        return EbpfEvent(
            seqId = seqCounter.incrementAndGet(),
            tsNs = obj.optLong("ts_ns", 0L),
            wallTime = wall,
            type = type,
            pid = obj.optInt("pid", 0),
            uid = uid,
            appLabel = resolved.label,
            packageName = resolved.packageName,
            comm = obj.optString("comm", "?"),
            path = obj.optString("path", ""),
            domain = obj.optString("domain", ""),
            bytes = obj.optInt("bytes", 0),
            family = obj.optString("family", ""),
            saddr = obj.optString("saddr", ""),
            sport = obj.optInt("sport", 0),
            daddr = obj.optString("daddr", ""),
            dport = obj.optInt("dport", 0),
            oldstate = obj.optString("oldstate", ""),
            newstate = obj.optString("newstate", "")
        )
    }
}

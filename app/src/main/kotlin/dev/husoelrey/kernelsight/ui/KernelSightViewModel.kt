package dev.husoelrey.kernelsight.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.husoelrey.kernelsight.data.AppTrafficStat
import dev.husoelrey.kernelsight.data.AppUidResolver
import dev.husoelrey.kernelsight.data.EbpfEngine
import dev.husoelrey.kernelsight.data.EbpfEvent
import dev.husoelrey.kernelsight.data.EbpfEventType
import dev.husoelrey.kernelsight.data.EbpfStatus
import dev.husoelrey.kernelsight.data.LogExporter
import dev.husoelrey.kernelsight.data.ProcessEntry
import dev.husoelrey.kernelsight.data.RateSample
import dev.husoelrey.kernelsight.data.RootInfo
import dev.husoelrey.kernelsight.data.TelemetryCollector
import dev.husoelrey.kernelsight.data.TelemetrySnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class EbpfFilter(val mask: Int) {
    ALL(15),
    DNS(8),
    UDP(8),
    TCP(4),
    EXEC(2),
    OPEN(1)
}

class KernelSightViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = app.getSharedPreferences("kernelsight_prefs", Context.MODE_PRIVATE)
    private val uidResolver = AppUidResolver(app)
    private val collector = TelemetryCollector(app, uidResolver)
    private val ebpfEngine = EbpfEngine(collector.getMonitorBinaryPath(), uidResolver, viewModelScope)

    private val _language = MutableStateFlow(
        AppLanguage.fromCode(prefs.getString("app_lang", AppLanguage.EN.code))
    )
    val language: StateFlow<AppLanguage> = _language.asStateFlow()

    private val _rootInfo = MutableStateFlow(RootInfo())
    val rootInfo: StateFlow<RootInfo> = _rootInfo.asStateFlow()

    private val _telemetry = MutableStateFlow(TelemetrySnapshot())
    val telemetry: StateFlow<TelemetrySnapshot> = _telemetry.asStateFlow()

    private val _autoRefresh = MutableStateFlow(true)
    val autoRefresh: StateFlow<Boolean> = _autoRefresh.asStateFlow()

    private val _processes = MutableStateFlow<List<ProcessEntry>>(emptyList())
    val processes: StateFlow<List<ProcessEntry>> = _processes.asStateFlow()

    private val _systemBpfPins = MutableStateFlow<List<String>>(emptyList())
    val systemBpfPins: StateFlow<List<String>> = _systemBpfPins.asStateFlow()

    private val _ebpfFilter = MutableStateFlow(EbpfFilter.ALL)
    val ebpfFilter: StateFlow<EbpfFilter> = _ebpfFilter.asStateFlow()

    private val _hideNoisyPaths = MutableStateFlow(true)
    val hideNoisyPaths: StateFlow<Boolean> = _hideNoisyPaths.asStateFlow()

    private val _ebpfQuery = MutableStateFlow("")
    val ebpfQuery: StateFlow<String> = _ebpfQuery.asStateFlow()

    private val _exportBanner = MutableStateFlow<String?>(null)
    val exportBanner: StateFlow<String?> = _exportBanner.asStateFlow()

    val ebpfStatus: StateFlow<EbpfStatus> = ebpfEngine.status
    val appStats: StateFlow<List<AppTrafficStat>> = ebpfEngine.appStats
    val rateHistory: StateFlow<List<RateSample>> = ebpfEngine.rateHistory

    val filteredEvents: StateFlow<List<EbpfEvent>> = combine(
        ebpfEngine.events,
        _ebpfFilter,
        _ebpfQuery
    ) { events, filter, query ->
        val q = query.trim().lowercase()
        events.filter { ev ->
            val typeOk = when (filter) {
                EbpfFilter.ALL -> true
                EbpfFilter.DNS -> ev.type == EbpfEventType.DNS
                EbpfFilter.UDP -> ev.type == EbpfEventType.NET_UDP || ev.type == EbpfEventType.DNS
                EbpfFilter.TCP -> ev.type == EbpfEventType.NET_TCP
                EbpfFilter.EXEC -> ev.type == EbpfEventType.EXEC
                EbpfFilter.OPEN -> ev.type == EbpfEventType.OPENAT
            }
            if (!typeOk) return@filter false
            if (q.isEmpty()) return@filter true
            ev.appLabel.lowercase().contains(q) ||
                ev.packageName.lowercase().contains(q) ||
                ev.comm.lowercase().contains(q) ||
                ev.path.lowercase().contains(q) ||
                ev.domain.lowercase().contains(q) ||
                ev.daddr.lowercase().contains(q) ||
                ev.saddr.lowercase().contains(q) ||
                ev.dport.toString() == q ||
                ev.pid.toString() == q ||
                ev.uid.toString() == q
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private var telemetryJob: Job? = null

    init {
        refreshRootAndStart()
    }

    fun setLanguage(lang: AppLanguage) {
        _language.value = lang
        prefs.edit().putString("app_lang", lang.code).apply()
    }

    fun refreshRootAndStart() {
        viewModelScope.launch {
            val info = collector.probeRoot()
            _rootInfo.value = info
            if (info.granted) {
                startTelemetryLoop()
                refreshProcessesAndBpf()
            }
        }
    }

    private fun startTelemetryLoop() {
        telemetryJob?.cancel()
        telemetryJob = viewModelScope.launch {
            while (isActive) {
                if (_autoRefresh.value && _rootInfo.value.granted) {
                    _telemetry.value = collector.collectSnapshot()
                }
                delay(1500L)
            }
        }
    }

    fun toggleAutoRefresh() {
        _autoRefresh.value = !_autoRefresh.value
        if (_autoRefresh.value && _rootInfo.value.granted) {
            viewModelScope.launch {
                _telemetry.value = collector.collectSnapshot()
            }
        }
    }

    fun refreshProcessesAndBpf() {
        if (!_rootInfo.value.granted) return
        viewModelScope.launch {
            _processes.value = collector.collectProcesses()
            _systemBpfPins.value = collector.collectSystemBpfPins()
        }
    }

    fun setEbpfFilter(filter: EbpfFilter) {
        _ebpfFilter.value = filter
    }

    fun setHideNoisyPaths(hide: Boolean) {
        _hideNoisyPaths.value = hide
    }

    fun setEbpfQuery(q: String) {
        _ebpfQuery.value = q
    }

    fun toggleEbpfMonitor() {
        if (ebpfEngine.status.value.running) {
            ebpfEngine.stop()
        } else {
            // Capture all enabled categories (mask=15 when ALL so live traffic charts stay rich!)
            val mask = _ebpfFilter.value.mask
            ebpfEngine.start(mask = mask, hideNoisyPaths = _hideNoisyPaths.value)
        }
    }

    fun clearEbpfEvents() {
        ebpfEngine.clearEvents()
        _exportBanner.value = null
    }

    fun exportLogsToUri(uri: Uri) {
        val strings = stringsFor(_language.value)
        val snapshotEvents = filteredEvents.value.ifEmpty { ebpfEngine.events.value }
        val snapshotStats = appStats.value

        if (snapshotEvents.isEmpty()) {
            _exportBanner.value = strings.exportNoEvents
            return
        }

        viewModelScope.launch(Dispatchers.IO) {
            val json = LogExporter.buildJsonString(_rootInfo.value, snapshotEvents, snapshotStats)
            val result = LogExporter.writeToUri(getApplication(), uri, json)
            _exportBanner.value = result.fold(
                onSuccess = { bytes ->
                    strings.exportSuccessFmt(snapshotEvents.size, (bytes / 1024).coerceAtLeast(1))
                },
                onFailure = { err ->
                    strings.exportFailFmt(err.message ?: "unknown")
                }
            )
        }
    }

    fun dismissExportBanner() {
        _exportBanner.value = null
    }

    override fun onCleared() {
        super.onCleared()
        telemetryJob?.cancel()
        ebpfEngine.stop()
    }
}

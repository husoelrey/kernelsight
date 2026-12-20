package dev.husoelrey.kernelsight.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.husoelrey.kernelsight.data.AppGuardLiveStat
import dev.husoelrey.kernelsight.data.AppGuardRule
import dev.husoelrey.kernelsight.data.DeviceDownloadLimits
import dev.husoelrey.kernelsight.data.AppUidResolver
import dev.husoelrey.kernelsight.data.EbpfEvent
import dev.husoelrey.kernelsight.data.EbpfStatus
import dev.husoelrey.kernelsight.data.GuardProfile
import dev.husoelrey.kernelsight.data.GuardRuntimeStatus
import dev.husoelrey.kernelsight.data.InstalledApp
import dev.husoelrey.kernelsight.data.InstalledAppsRepo
import dev.husoelrey.kernelsight.data.LogExporter
import dev.husoelrey.kernelsight.data.PrivateDnsEntry
import dev.husoelrey.kernelsight.data.PrivateDnsManager
import dev.husoelrey.kernelsight.data.PrivateDnsSystemStatus
import dev.husoelrey.kernelsight.data.RootInfo
import dev.husoelrey.kernelsight.data.TelemetryCollector
import dev.husoelrey.kernelsight.data.TelemetrySnapshot
import dev.husoelrey.kernelsight.service.CountrySummary
import dev.husoelrey.kernelsight.service.GuardService
import dev.husoelrey.kernelsight.service.GuardSession
import dev.husoelrey.kernelsight.service.MonitorService
import dev.husoelrey.kernelsight.service.MonitorSession
import dev.husoelrey.kernelsight.service.ServerSummary
import dev.husoelrey.kernelsight.service.TargetSession
import dev.husoelrey.kernelsight.ui.theme.ThemeMode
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

class KernelSightViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = app.getSharedPreferences("kernelsight_prefs", Context.MODE_PRIVATE)
    private val uidResolver = AppUidResolver(app)
    private val collector = TelemetryCollector(app, uidResolver)
    private val appsRepo = InstalledAppsRepo(app)

    init {
        MonitorSession.ensureInit(app)
        GuardSession.ensureInit(app)
        PrivateDnsManager.ensureInit(app)
    }

    private val _language = MutableStateFlow(
        AppLanguage.fromCode(prefs.getString("app_lang", AppLanguage.EN.code))
    )
    val language: StateFlow<AppLanguage> = _language.asStateFlow()

    private val _themeMode = MutableStateFlow(
        ThemeMode.fromCode(prefs.getString("theme_mode", ThemeMode.SYSTEM.code))
    )
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private val _dynamicColor = MutableStateFlow(
        prefs.getBoolean("dynamic_color", true)
    )
    val dynamicColor: StateFlow<Boolean> = _dynamicColor.asStateFlow()

    private val _rootInfo = MutableStateFlow(RootInfo())
    val rootInfo: StateFlow<RootInfo> = _rootInfo.asStateFlow()

    private val _allApps = MutableStateFlow<List<InstalledApp>>(emptyList())
    private val _appsLoading = MutableStateFlow(true)
    val appsLoading: StateFlow<Boolean> = _appsLoading.asStateFlow()

    private val _appSearch = MutableStateFlow("")
    val appSearch: StateFlow<String> = _appSearch.asStateFlow()

    private val _showSystemApps = MutableStateFlow(false)
    val showSystemApps: StateFlow<Boolean> = _showSystemApps.asStateFlow()

    val visibleApps: StateFlow<List<InstalledApp>> = combine(
        _allApps,
        _appSearch,
        _showSystemApps
    ) { apps, query, showSys ->
        val q = query.trim().lowercase()
        apps.filter { a ->
            val sysOk = showSys || (!a.isSystem && a.hasLauncher)
            if (!sysOk) return@filter false
            if (q.isEmpty()) return@filter true
            a.label.lowercase().contains(q) || a.packageName.lowercase().contains(q)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Shared session flows backed by Foreground Service
    val targetSession: StateFlow<TargetSession> = MonitorSession.target
    val ebpfStatus: StateFlow<EbpfStatus> = MonitorSession.status
    val events: StateFlow<List<EbpfEvent>> = MonitorSession.events
    val servers: StateFlow<List<ServerSummary>> = MonitorSession.servers
    val countries: StateFlow<List<CountrySummary>> = MonitorSession.countries

    // NetGuard (background blocker + foreground speed limiter + profiles)
    val guardProfiles: StateFlow<List<GuardProfile>> = GuardSession.profiles
    val activeGuardProfileId: StateFlow<String> = GuardSession.activeProfileId
    val guardRules: StateFlow<List<AppGuardRule>> = GuardSession.rules
    val deviceDownloadLimits: StateFlow<DeviceDownloadLimits> = GuardSession.deviceLimits
    val guardStatus: StateFlow<GuardRuntimeStatus> = GuardSession.status
    val guardStats: StateFlow<Map<Int, AppGuardLiveStat>> = GuardSession.liveStats

    // Private DNS (DoT)
    val privateDnsEntries: StateFlow<List<PrivateDnsEntry>> = PrivateDnsManager.entries
    val privateDnsStatus: StateFlow<PrivateDnsSystemStatus> = PrivateDnsManager.systemStatus
    val privateDnsBusy: StateFlow<Boolean> = PrivateDnsManager.busy
    private val _privateDnsError = MutableStateFlow<String?>(null)
    val privateDnsError: StateFlow<String?> = _privateDnsError.asStateFlow()

    // Calm telemetry (refreshes slowly only when Device tab is active or refreshed manually)
    private val _telemetry = MutableStateFlow(TelemetrySnapshot())
    val telemetry: StateFlow<TelemetrySnapshot> = _telemetry.asStateFlow()

    private val _systemBpfPins = MutableStateFlow<List<String>>(emptyList())
    val systemBpfPins: StateFlow<List<String>> = _systemBpfPins.asStateFlow()

    private val _exportBanner = MutableStateFlow<String?>(null)
    val exportBanner: StateFlow<String?> = _exportBanner.asStateFlow()

    private var telemetryJob: Job? = null

    init {
        refreshRoot()
        loadInstalledApps()
    }

    fun setLanguage(lang: AppLanguage) {
        _language.value = lang
        prefs.edit().putString("app_lang", lang.code).apply()
    }

    fun setThemeMode(mode: ThemeMode) {
        _themeMode.value = mode
        prefs.edit().putString("theme_mode", mode.code).apply()
    }

    fun setDynamicColor(enabled: Boolean) {
        _dynamicColor.value = enabled
        prefs.edit().putBoolean("dynamic_color", enabled).apply()
    }

    fun setAppSearch(q: String) {
        _appSearch.value = q
    }

    fun setShowSystemApps(show: Boolean) {
        _showSystemApps.value = show
    }

    fun getAppIcon(packageName: String): ImageBitmap? = appsRepo.getIcon(packageName)

    fun refreshRoot() {
        viewModelScope.launch {
            val info = collector.probeRoot()
            _rootInfo.value = info
            if (info.granted) {
                refreshDeviceOnce()
                viewModelScope.launch { PrivateDnsManager.refreshSystemStatus() }
            }
        }
    }

    private fun loadInstalledApps() {
        viewModelScope.launch {
            _appsLoading.value = true
            _allApps.value = appsRepo.loadApps()
            _appsLoading.value = false
        }
    }

    fun setDeviceTabVisible(visible: Boolean) {
        telemetryJob?.cancel()
        if (!visible) return
        telemetryJob = viewModelScope.launch {
            while (isActive) {
                if (_rootInfo.value.granted) {
                    _telemetry.value = collector.collectSnapshot()
                    if (_systemBpfPins.value.isEmpty()) {
                        _systemBpfPins.value = collector.collectSystemBpfPins()
                    }
                }
                delay(3000L)
            }
        }
    }

    fun refreshDeviceOnce() {
        if (!_rootInfo.value.granted) return
        viewModelScope.launch {
            _telemetry.value = collector.collectSnapshot()
            _systemBpfPins.value = collector.collectSystemBpfPins()
        }
    }

    fun startInspecting(app: InstalledApp?, includeFiles: Boolean, launchTarget: Boolean) {
        val ctx = getApplication<Application>()
        _exportBanner.value = null
        MonitorSession.startCapture(ctx, app, includeFiles)
        MonitorService.start(ctx)
        if (launchTarget && app != null) {
            appsRepo.launchApp(app.packageName)
        }
    }

    fun resumeLastSession() {
        val t = targetSession.value
        startInspecting(t.app, t.includeFiles, launchTarget = false)
    }

    fun openTargetApp() {
        targetSession.value.app?.let { appsRepo.launchApp(it.packageName) }
    }

    fun stopInspecting() {
        MonitorSession.stopCapture()
        MonitorService.stop(getApplication())
    }

    fun clearSession() {
        MonitorSession.clearSession()
        _exportBanner.value = null
    }

    fun suggestedExportFileName(): String = LogExporter.suggestedFileName(targetSession.value)

    fun exportLogsToUri(uri: Uri) {
        val s = stringsFor(_language.value)
        val evs = events.value
        val srvs = servers.value
        val cnts = countries.value
        if (evs.isEmpty() && srvs.isEmpty()) {
            _exportBanner.value = s.exportEmpty
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val json = LogExporter.buildJsonString(_rootInfo.value, targetSession.value, cnts, srvs, evs)
            val res = LogExporter.writeToUri(getApplication(), uri, json)
            _exportBanner.value = res.fold(
                onSuccess = { bytes -> s.exportSuccessFmt(evs.size, (bytes / 1024).coerceAtLeast(1)) },
                onFailure = { err -> s.exportFailFmt(err.message ?: "unknown") }
            )
        }
    }

    fun dismissExportBanner() {
        _exportBanner.value = null
    }

    fun toggleGuardProtection(enable: Boolean) {
        val ctx = getApplication<Application>()
        if (enable) {
            GuardService.start(ctx)
        } else {
            GuardService.stop(ctx)
        }
    }

    fun saveGuardRule(rule: AppGuardRule, autoEnableIfRoot: Boolean = true) {
        val ctx = getApplication<Application>()
        GuardSession.upsertRule(ctx, rule)
        if (autoEnableIfRoot && _rootInfo.value.granted && !GuardSession.status.value.active) {
            GuardService.start(ctx)
        }
    }

    fun removeGuardRule(uid: Int) {
        GuardSession.removeRule(getApplication(), uid)
    }

    fun saveDeviceDownloadLimits(limits: DeviceDownloadLimits) {
        GuardSession.saveDeviceLimits(getApplication(), limits)
    }

    fun selectGuardProfile(profileId: String) {
        GuardSession.selectProfile(getApplication(), profileId)
    }

    fun createGuardProfile(name: String, copyFromCurrent: Boolean, privateDnsId: String? = null) {
        GuardSession.createProfile(getApplication(), name, copyFromCurrent, privateDnsId)
    }

    fun renameGuardProfile(profileId: String, newName: String) {
        GuardSession.renameProfile(getApplication(), profileId, newName)
    }

    fun duplicateGuardProfile(profileId: String) {
        GuardSession.duplicateProfile(getApplication(), profileId)
    }

    fun updateGuardProfileDns(profileId: String, privateDnsId: String?) {
        GuardSession.updateProfilePrivateDns(getApplication(), profileId, privateDnsId)
    }

    fun deleteGuardProfile(profileId: String) {
        GuardSession.deleteProfile(getApplication(), profileId)
    }

    fun refreshPrivateDns() {
        viewModelScope.launch {
            _privateDnsError.value = null
            PrivateDnsManager.refreshSystemStatus()
        }
    }

    fun applyPrivateDns(entry: PrivateDnsEntry) {
        viewModelScope.launch {
            _privateDnsError.value = null
            val res = PrivateDnsManager.applyEntry(entry)
            res.onFailure { err ->
                _privateDnsError.value = err.message ?: "Private DNS error"
            }
        }
    }

    fun addCustomPrivateDns(label: String, hostname: String): Boolean {
        _privateDnsError.value = null
        val res = PrivateDnsManager.addCustomDns(getApplication(), label, hostname)
        return res.fold(
            onSuccess = { entry ->
                if (_rootInfo.value.granted) {
                    applyPrivateDns(entry)
                }
                true
            },
            onFailure = { err ->
                _privateDnsError.value = err.message
                false
            }
        )
    }

    fun removeCustomPrivateDns(id: String) {
        PrivateDnsManager.removeCustomDns(getApplication(), id)
    }

    fun dismissPrivateDnsError() {
        _privateDnsError.value = null
    }
}

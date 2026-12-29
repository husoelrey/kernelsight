package dev.husoelrey.kernelsight.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.husoelrey.kernelsight.data.AppGuardRule
import dev.husoelrey.kernelsight.data.InstalledApp
import dev.husoelrey.kernelsight.ui.components.FloatingNavBar
import dev.husoelrey.kernelsight.ui.components.FloatingNavItem
import dev.husoelrey.kernelsight.ui.screens.AppsScreen
import dev.husoelrey.kernelsight.ui.screens.GuardRuleSheet
import dev.husoelrey.kernelsight.ui.screens.GuardScreen
import dev.husoelrey.kernelsight.ui.screens.InspectorScreen
import dev.husoelrey.kernelsight.ui.screens.SettingsScreen
import dev.husoelrey.kernelsight.ui.screens.StartListenSheet

private enum class MainDestination {
    GUARD,
    APPS,
    INSPECTOR,
    SETTINGS
}

@Composable
fun KernelSightApp(vm: KernelSightViewModel = viewModel()) {
    val lang by vm.language.collectAsStateWithLifecycle()
    val s = remember(lang) { stringsFor(lang) }
    val themeMode by vm.themeMode.collectAsStateWithLifecycle()
    val dynamicColor by vm.dynamicColor.collectAsStateWithLifecycle()

    val rootInfo by vm.rootInfo.collectAsStateWithLifecycle()
    val visibleApps by vm.visibleApps.collectAsStateWithLifecycle()
    val appsLoading by vm.appsLoading.collectAsStateWithLifecycle()
    val appSearch by vm.appSearch.collectAsStateWithLifecycle()
    val showSystemApps by vm.showSystemApps.collectAsStateWithLifecycle()

    val targetSession by vm.targetSession.collectAsStateWithLifecycle()
    val ebpfStatus by vm.ebpfStatus.collectAsStateWithLifecycle()
    val countries by vm.countries.collectAsStateWithLifecycle()
    val servers by vm.servers.collectAsStateWithLifecycle()
    val events by vm.events.collectAsStateWithLifecycle()
    val exportBanner by vm.exportBanner.collectAsStateWithLifecycle()

    val telemetry by vm.telemetry.collectAsStateWithLifecycle()
    val systemBpfPins by vm.systemBpfPins.collectAsStateWithLifecycle()

    val guardProfiles by vm.guardProfiles.collectAsStateWithLifecycle()
    val activeGuardProfileId by vm.activeGuardProfileId.collectAsStateWithLifecycle()
    val guardRules by vm.guardRules.collectAsStateWithLifecycle()
    val deviceDownloadLimits by vm.deviceDownloadLimits.collectAsStateWithLifecycle()
    val guardStatus by vm.guardStatus.collectAsStateWithLifecycle()
    val guardStats by vm.guardStats.collectAsStateWithLifecycle()
    val privateDnsEntries by vm.privateDnsEntries.collectAsStateWithLifecycle()
    val privateDnsStatus by vm.privateDnsStatus.collectAsStateWithLifecycle()
    val privateDnsBusy by vm.privateDnsBusy.collectAsStateWithLifecycle()
    val privateDnsError by vm.privateDnsError.collectAsStateWithLifecycle()
    val guardRulesByUid = remember(guardRules) { guardRules.associateBy { it.uid } }

    var selectedDestination by rememberSaveable { mutableStateOf(MainDestination.GUARD) }
    var pendingAppDialog by remember { mutableStateOf<InstalledApp?>(null) }
    var pendingGuardDialog by remember { mutableStateOf<Pair<InstalledApp?, AppGuardRule?>?>(null) }
    var showWholeDeviceDialog by remember { mutableStateOf(false) }

    val stateHolder = rememberSaveableStateHolder()

    LaunchedEffect(selectedDestination) {
        if (selectedDestination == MainDestination.SETTINGS) {
            vm.refreshDeviceOnce()
        }
    }

    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { /* optional notification permission */ }

    val createJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) vm.exportLogsToUri(uri)
    }

    fun startWithPermission(app: InstalledApp?, includeFiles: Boolean, launchTarget: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        vm.startInspecting(app, includeFiles, launchTarget)
        selectedDestination = MainDestination.INSPECTOR
    }

    fun toggleGuardWithPermission(enable: Boolean) {
        if (enable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        vm.toggleGuardProtection(enable)
    }

    val navItems = remember(s, guardStatus.active, ebpfStatus.running) {
        listOf(
            FloatingNavItem(
                label = s.tabGuard,
                icon = Icons.Rounded.Shield,
                activeDot = guardStatus.active
            ),
            FloatingNavItem(
                label = s.tabApps,
                icon = Icons.Rounded.Apps
            ),
            FloatingNavItem(
                label = s.tabInspector,
                icon = Icons.Rounded.Radar,
                activeDot = ebpfStatus.running
            ),
            FloatingNavItem(
                label = s.tabSettings,
                icon = Icons.Rounded.Settings
            )
        )
    }

    val fadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val fadeOutSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val slideSpec = MaterialTheme.motionScheme.fastSpatialSpec<IntOffset>()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        AnimatedContent(
            targetState = selectedDestination,
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
            transitionSpec = {
                val forward = targetState.ordinal >= initialState.ordinal
                val slideOffset: (Int) -> Int = { fullWidth ->
                    val delta = (fullWidth * 0.04f).toInt()
                    if (forward) delta else -delta
                }
                (fadeIn(animationSpec = fadeInSpec) +
                    slideInHorizontally(
                        animationSpec = slideSpec,
                        initialOffsetX = slideOffset
                    )) togetherWith
                    (fadeOut(animationSpec = fadeOutSpec) +
                        slideOutHorizontally(
                            animationSpec = slideSpec,
                            targetOffsetX = { -slideOffset(it) }
                        ))
            },
            label = "mainDestination"
        ) { destination ->
            stateHolder.SaveableStateProvider(key = destination) {
                when (destination) {
                    MainDestination.GUARD -> GuardScreen(
                        s = s,
                        rootInfo = rootInfo,
                        status = guardStatus,
                        profiles = guardProfiles,
                        activeProfileId = activeGuardProfileId,
                        rules = guardRules,
                        deviceLimits = deviceDownloadLimits,
                        liveStats = guardStats,
                        privateDnsEntries = privateDnsEntries,
                        privateDnsStatus = privateDnsStatus,
                        privateDnsBusy = privateDnsBusy,
                        privateDnsError = privateDnsError,
                        iconProvider = vm::getAppIcon,
                        onToggleGuard = ::toggleGuardWithPermission,
                        onSelectProfile = vm::selectGuardProfile,
                        onCreateProfile = { name, copy -> vm.createGuardProfile(name, copy) },
                        onRenameProfile = vm::renameGuardProfile,
                        onDuplicateProfile = vm::duplicateGuardProfile,
                        onUpdateProfileDns = vm::updateGuardProfileDns,
                        onDeleteProfile = vm::deleteGuardProfile,
                        onSaveDeviceLimits = vm::saveDeviceDownloadLimits,
                        onApplyPrivateDns = vm::applyPrivateDns,
                        onRefreshPrivateDns = vm::refreshPrivateDns,
                        onAddCustomPrivateDns = vm::addCustomPrivateDns,
                        onRemoveCustomPrivateDns = vm::removeCustomPrivateDns,
                        onAddRuleClicked = { selectedDestination = MainDestination.APPS },
                        onEditRule = { rule -> pendingGuardDialog = Pair(null, rule) },
                        onCheckRoot = vm::refreshRoot
                    )
                    MainDestination.APPS -> AppsScreen(
                        s = s,
                        rootInfo = rootInfo,
                        ebpfStatus = ebpfStatus,
                        activeTarget = targetSession,
                        apps = visibleApps,
                        guardRulesByUid = guardRulesByUid,
                        loading = appsLoading,
                        search = appSearch,
                        showSystem = showSystemApps,
                        iconProvider = vm::getAppIcon,
                        onSearchChange = vm::setAppSearch,
                        onToggleSystem = vm::setShowSystemApps,
                        onCheckRoot = vm::refreshRoot,
                        onOpenInspector = { selectedDestination = MainDestination.INSPECTOR },
                        onAppSelected = { pendingAppDialog = it },
                        onWholeDeviceClicked = { showWholeDeviceDialog = true }
                    )
                    MainDestination.INSPECTOR -> InspectorScreen(
                        s = s,
                        target = targetSession,
                        status = ebpfStatus,
                        countries = countries,
                        servers = servers,
                        events = events,
                        exportBanner = exportBanner,
                        iconProvider = vm::getAppIcon,
                        onPickAnotherApp = { selectedDestination = MainDestination.APPS },
                        onOpenTargetApp = vm::openTargetApp,
                        onStop = vm::stopInspecting,
                        onResume = vm::resumeLastSession,
                        onExportJson = { createJsonLauncher.launch(vm.suggestedExportFileName()) },
                        onClear = vm::clearSession,
                        onDismissBanner = vm::dismissExportBanner
                    )
                    MainDestination.SETTINGS -> SettingsScreen(
                        s = s,
                        language = lang,
                        themeMode = themeMode,
                        dynamicColor = dynamicColor,
                        rootInfo = rootInfo,
                        snapshot = telemetry,
                        bpfPins = systemBpfPins,
                        onSetLanguage = vm::setLanguage,
                        onSetThemeMode = vm::setThemeMode,
                        onSetDynamicColor = vm::setDynamicColor,
                        onCheckRoot = vm::refreshRoot,
                        onRefresh = vm::refreshDeviceOnce
                    )
                }
            }
        }

        FloatingNavBar(
            items = navItems,
            selectedIndex = selectedDestination.ordinal,
            onSelect = { index -> selectedDestination = MainDestination.entries[index] },
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }

    pendingAppDialog?.let { app ->
        StartListenSheet(
            s = s,
            title = app.label,
            subtitle = app.packageName,
            icon = vm.getAppIcon(app.packageName),
            canLaunch = app.hasLauncher,
            rootGranted = rootInfo.granted,
            showGuardOption = true,
            onDismiss = { pendingAppDialog = null },
            onConfigureGuard = {
                pendingAppDialog = null
                pendingGuardDialog = Pair(app, guardRulesByUid[app.uid])
            },
            onListenAndOpen = { includeFiles ->
                pendingAppDialog = null
                startWithPermission(app, includeFiles, launchTarget = true)
            },
            onListenOnly = { includeFiles ->
                pendingAppDialog = null
                startWithPermission(app, includeFiles, launchTarget = false)
            }
        )
    }

    pendingGuardDialog?.let { (app, existingRule) ->
        val lbl = app?.label ?: existingRule?.label ?: ""
        val pkg = app?.packageName ?: existingRule?.packageName ?: ""
        val uid = app?.uid ?: existingRule?.uid ?: -1
        if (uid > 0) {
            GuardRuleSheet(
                s = s,
                appLabel = lbl,
                packageName = pkg,
                uid = uid,
                icon = vm.getAppIcon(pkg),
                existingRule = existingRule,
                onDismiss = { pendingGuardDialog = null },
                onSave = { rule ->
                    pendingGuardDialog = null
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    vm.saveGuardRule(rule, autoEnableIfRoot = true)
                    selectedDestination = MainDestination.GUARD
                },
                onRemove = { remUid ->
                    pendingGuardDialog = null
                    vm.removeGuardRule(remUid)
                }
            )
        }
    }

    if (showWholeDeviceDialog) {
        StartListenSheet(
            s = s,
            title = s.monitorWholeDevice,
            subtitle = s.wholeDeviceSub,
            icon = null,
            canLaunch = false,
            rootGranted = rootInfo.granted,
            showGuardOption = false,
            onDismiss = { showWholeDeviceDialog = false },
            onConfigureGuard = {},
            onListenAndOpen = {},
            onListenOnly = { includeFiles ->
                showWholeDeviceDialog = false
                startWithPermission(null, includeFiles, launchTarget = false)
            }
        )
    }
}

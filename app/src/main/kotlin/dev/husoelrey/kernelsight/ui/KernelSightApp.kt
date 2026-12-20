package dev.husoelrey.kernelsight.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.husoelrey.kernelsight.data.AppGuardRule
import dev.husoelrey.kernelsight.data.EbpfEvent
import dev.husoelrey.kernelsight.data.EbpfEventType
import dev.husoelrey.kernelsight.data.EbpfStatus
import dev.husoelrey.kernelsight.data.InstalledApp
import dev.husoelrey.kernelsight.data.RootInfo
import dev.husoelrey.kernelsight.data.TelemetrySnapshot
import dev.husoelrey.kernelsight.service.CountrySummary
import dev.husoelrey.kernelsight.service.ServerSummary
import dev.husoelrey.kernelsight.service.TargetSession
import dev.husoelrey.kernelsight.ui.theme.KernelIcons
import dev.husoelrey.kernelsight.ui.theme.LocalStatusColors
import dev.husoelrey.kernelsight.ui.theme.MonoFont
import dev.husoelrey.kernelsight.ui.theme.ThemeMode
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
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

    var selectedTab by remember { mutableIntStateOf(0) }
    var langMenuOpen by remember { mutableStateOf(false) }
    var themeMenuOpen by remember { mutableStateOf(false) }
    var showDiagnosticsDialog by remember { mutableStateOf(false) }
    var pendingAppDialog by remember { mutableStateOf<InstalledApp?>(null) }
    var pendingGuardDialog by remember { mutableStateOf<Pair<InstalledApp?, AppGuardRule?>?>(null) }
    var showWholeDeviceDialog by remember { mutableStateOf(false) }

    LaunchedEffect(showDiagnosticsDialog) {
        if (showDiagnosticsDialog) vm.refreshDeviceOnce()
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
        selectedTab = 2
    }

    fun toggleGuardWithPermission(enable: Boolean) {
        if (enable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        vm.toggleGuardProtection(enable)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                ),
                title = {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { showDiagnosticsDialog = true }
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(if (rootInfo.granted) LocalStatusColors.current.ok else LocalStatusColors.current.warn)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text("KernelSight", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
                            Text(
                                text = if (rootInfo.granted) s.rootReadyShort else s.rootNeededShort,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                actions = {
                    if (guardStatus.active) {
                        StatusPill(
                            text = s.guardBadge,
                            color = LocalStatusColors.current.info,
                            modifier = Modifier
                                .padding(end = 4.dp)
                                .clickable { selectedTab = 1 }
                        )
                    }
                    if (ebpfStatus.running) {
                        StatusPill(
                            text = s.liveBadge,
                            color = LocalStatusColors.current.ok,
                            modifier = Modifier
                                .padding(end = 4.dp)
                                .clickable { selectedTab = 2 }
                        )
                    }
                    Box {
                        IconButton(onClick = { themeMenuOpen = true }) {
                            Icon(
                                imageVector = KernelIcons.Palette,
                                contentDescription = s.themeMenuTitle,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        DropdownMenu(
                            expanded = themeMenuOpen,
                            onDismissRequest = { themeMenuOpen = false },
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            listOf(
                                ThemeMode.SYSTEM to s.themeSystem,
                                ThemeMode.LIGHT to s.themeLight,
                                ThemeMode.DARK to s.themeDark
                            ).forEach { (mode, title) ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = title,
                                            fontSize = 13.sp,
                                            fontWeight = if (mode == themeMode) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (mode == themeMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                        )
                                    },
                                    onClick = {
                                        vm.setThemeMode(mode)
                                        themeMenuOpen = false
                                    }
                                )
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            DropdownMenuItem(
                                text = {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = s.dynamicColorLabel,
                                            fontSize = 13.sp,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Spacer(Modifier.width(12.dp))
                                        Text(
                                            text = if (dynamicColor) "ON" else "OFF",
                                            fontFamily = MonoFont,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (dynamicColor) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                },
                                onClick = {
                                    vm.setDynamicColor(!dynamicColor)
                                }
                            )
                        }
                    }
                    Box(modifier = Modifier.padding(end = 10.dp)) {
                        Surface(
                            onClick = { langMenuOpen = true },
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(
                                text = "${lang.badge} ▾",
                                fontFamily = MonoFont,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                            )
                        }
                        DropdownMenu(
                            expanded = langMenuOpen,
                            onDismissRequest = { langMenuOpen = false },
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            AppLanguage.entries.forEach { option ->
                                DropdownMenuItem(
                                    text = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = option.badge,
                                                fontFamily = MonoFont,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 11.sp,
                                                color = if (option == lang) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
                                            )
                                            Spacer(Modifier.width(10.dp))
                                            Text(
                                                text = option.nativeName,
                                                fontSize = 13.sp,
                                                color = if (option == lang) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                    },
                                    onClick = {
                                        vm.setLanguage(option)
                                        langMenuOpen = false
                                    }
                                )
                            }
                        }
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                tonalElevation = 0.dp
            ) {
                val tabs = listOf(
                    Triple(0, s.tabApps, KernelIcons.Apps),
                    Triple(1, s.tabGuard, KernelIcons.Shield),
                    Triple(2, s.tabInspector, KernelIcons.Radar)
                )
                tabs.forEach { (idx, label, icon) ->
                    NavigationBarItem(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        icon = {
                            Icon(
                                imageVector = icon,
                                contentDescription = label,
                                modifier = Modifier.size(22.dp)
                            )
                        },
                        label = { Text(label, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            selectedTextColor = MaterialTheme.colorScheme.onSurface,
                            indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when (selectedTab) {
                0 -> AppsHomeTab(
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
                    onOpenInspector = { selectedTab = 2 },
                    onAppSelected = { pendingAppDialog = it },
                    onWholeDeviceClicked = { showWholeDeviceDialog = true }
                )
                1 -> GuardTab(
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
                    onCreateProfile = vm::createGuardProfile,
                    onRenameProfile = vm::renameGuardProfile,
                    onDuplicateProfile = vm::duplicateGuardProfile,
                    onUpdateProfileDns = vm::updateGuardProfileDns,
                    onDeleteProfile = vm::deleteGuardProfile,
                    onSaveDeviceLimits = vm::saveDeviceDownloadLimits,
                    onApplyPrivateDns = vm::applyPrivateDns,
                    onRefreshPrivateDns = vm::refreshPrivateDns,
                    onAddCustomPrivateDns = vm::addCustomPrivateDns,
                    onRemoveCustomPrivateDns = vm::removeCustomPrivateDns,
                    onAddRuleClicked = { selectedTab = 0 },
                    onEditRule = { rule -> pendingGuardDialog = Pair(null, rule) },
                    onCheckRoot = vm::refreshRoot
                )
                2 -> InspectorTab(
                    s = s,
                    target = targetSession,
                    status = ebpfStatus,
                    countries = countries,
                    servers = servers,
                    events = events,
                    exportBanner = exportBanner,
                    iconProvider = vm::getAppIcon,
                    onPickAnotherApp = { selectedTab = 0 },
                    onOpenTargetApp = vm::openTargetApp,
                    onStop = vm::stopInspecting,
                    onResume = vm::resumeLastSession,
                    onExportJson = { createJsonLauncher.launch(vm.suggestedExportFileName()) },
                    onClear = vm::clearSession,
                    onDismissBanner = vm::dismissExportBanner
                )
            }
        }
    }

    if (showDiagnosticsDialog) {
        EngineDiagnosticsDialog(
            s = s,
            rootInfo = rootInfo,
            snapshot = telemetry,
            bpfPins = systemBpfPins,
            onCheckRoot = vm::refreshRoot,
            onRefresh = vm::refreshDeviceOnce,
            onDismiss = { showDiagnosticsDialog = false }
        )
    }

    // Launch & Listen / Guard Dialog for a chosen App
    pendingAppDialog?.let { app ->
        StartListenDialog(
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

    // NetGuard Rule Config Dialog
    pendingGuardDialog?.let { (app, existingRule) ->
        val lbl = app?.label ?: existingRule?.label ?: ""
        val pkg = app?.packageName ?: existingRule?.packageName ?: ""
        val uid = app?.uid ?: existingRule?.uid ?: -1
        if (uid > 0) {
            GuardRuleDialog(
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
                    selectedTab = 1
                },
                onRemove = { remUid ->
                    pendingGuardDialog = null
                    vm.removeGuardRule(remUid)
                }
            )
        }
    }

    // Whole Device dialog
    if (showWholeDeviceDialog) {
        StartListenDialog(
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

/* ==================== TAB 1: CALM APP PICKER ==================== */

@Composable
private fun AppsHomeTab(
    s: AppStrings,
    rootInfo: RootInfo,
    ebpfStatus: EbpfStatus,
    activeTarget: TargetSession,
    apps: List<InstalledApp>,
    guardRulesByUid: Map<Int, AppGuardRule>,
    loading: Boolean,
    search: String,
    showSystem: Boolean,
    iconProvider: (String) -> ImageBitmap?,
    onSearchChange: (String) -> Unit,
    onToggleSystem: (Boolean) -> Unit,
    onCheckRoot: () -> Unit,
    onOpenInspector: () -> Unit,
    onAppSelected: (InstalledApp) -> Unit,
    onWholeDeviceClicked: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (!rootInfo.granted) {
            item {
                CalmCard(borderColor = LocalStatusColors.current.warn.copy(alpha = 0.55f)) {
                    Text(s.rootBannerTitle, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = LocalStatusColors.current.warn)
                    Spacer(Modifier.height(4.dp))
                    Text(s.rootBannerBody, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = onCheckRoot,
                        colors = ButtonDefaults.buttonColors(containerColor = LocalStatusColors.current.ok, contentColor = MaterialTheme.colorScheme.background)
                    ) {
                        Text(s.checkRootBtn, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        if (ebpfStatus.running) {
            item {
                val activeName = activeTarget.app?.label ?: s.allDeviceLabel
                Surface(
                    onClick = onOpenInspector,
                    color = LocalStatusColors.current.ok.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, LocalStatusColors.current.ok.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Box(Modifier.size(8.dp).clip(CircleShape).background(LocalStatusColors.current.ok))
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = s.listeningNowBanner(activeName),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = LocalStatusColors.current.ok,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = "${s.openInspectorBtn} →",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = LocalStatusColors.current.ok
                        )
                    }
                }
            }
        }

        item {
            Column {
                Text(s.pickAppTitle, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.height(2.dp))
                Text(s.pickAppSubtitle, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        item {
            OutlinedTextField(
                value = search,
                onValueChange = onSearchChange,
                placeholder = { Text(s.searchAppsHint, fontSize = 13.sp) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = LocalStatusColors.current.ok,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    focusedTextColor = MaterialTheme.colorScheme.onSurface,
                    unfocusedTextColor = MaterialTheme.colorScheme.onSurface
                )
            )
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    onClick = onWholeDeviceClicked,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Text(
                        text = "🌐  ${s.monitorWholeDevice}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = LocalStatusColors.current.info,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }

                FilterChip(
                    selected = showSystem,
                    onClick = { onToggleSystem(!showSystem) },
                    label = { Text(s.showSystemApps, fontSize = 11.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        selectedLabelColor = MaterialTheme.colorScheme.onSurface,
                        labelColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
            }
        }

        if (loading) {
            item {
                Text(s.loadingApps, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 16.dp))
            }
        } else {
            items(apps, key = { it.packageName }) { app ->
                val icon = remember(app.packageName) { iconProvider(app.packageName) }
                val rule = guardRulesByUid[app.uid]
                Surface(
                    onClick = { onAppSelected(app) },
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, if (rule != null) LocalStatusColors.current.info.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AppIconBox(icon = icon, fallbackLetter = app.label.take(1).uppercase())
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = app.label,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (rule != null) {
                                Spacer(Modifier.height(3.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    if (rule.blockAlways) {
                                        GuardBadge(s.guardBadgeAlwaysBlocked, LocalStatusColors.current.danger)
                                    } else {
                                        if (rule.blockBackground) GuardBadge(s.guardBadgeBgBlocked, LocalStatusColors.current.warn)
                                        if (rule.limitForeground) GuardBadge(formatSpeedBadge(s, rule), LocalStatusColors.current.info)
                                    }
                                }
                            } else {
                                Text(
                                    text = app.packageName,
                                    fontFamily = MonoFont,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Text("›", fontSize = 20.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun StartListenDialog(
    s: AppStrings,
    title: String,
    subtitle: String,
    icon: ImageBitmap?,
    canLaunch: Boolean,
    rootGranted: Boolean,
    showGuardOption: Boolean,
    onDismiss: () -> Unit,
    onConfigureGuard: () -> Unit,
    onListenAndOpen: (Boolean) -> Unit,
    onListenOnly: (Boolean) -> Unit
) {
    var includeFiles by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) {
                    AppIconBox(icon = icon, fallbackLetter = title.take(1))
                    Spacer(Modifier.width(12.dp))
                }
                Column {
                    Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                    Text(subtitle, fontFamily = MonoFont, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!rootGranted) {
                    Text(s.rootBannerBody, fontSize = 12.sp, color = LocalStatusColors.current.warn)
                }

                if (showGuardOption) {
                    Button(
                        onClick = onConfigureGuard,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = LocalStatusColors.current.info, contentColor = MaterialTheme.colorScheme.background)
                    ) {
                        Text("🛡️  ${s.guardConfigureAction}", fontWeight = FontWeight.Bold)
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(s.includeFilesToggle, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
                        Text(s.includeFilesHint, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = includeFiles, onCheckedChange = { includeFiles = it })
                }

                if (canLaunch) {
                    Button(
                        onClick = { onListenAndOpen(includeFiles) },
                        enabled = rootGranted,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = LocalStatusColors.current.ok, contentColor = MaterialTheme.colorScheme.background)
                    ) {
                        Text(s.listenAndOpenBtn, fontWeight = FontWeight.Bold)
                    }
                }
                OutlinedButton(
                    onClick = { onListenOnly(includeFiles) },
                    enabled = rootGranted,
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(1.dp, LocalStatusColors.current.ok.copy(alpha = 0.55f))
                ) {
                    Text(s.listenBackgroundBtn, color = LocalStatusColors.current.ok, fontWeight = FontWeight.SemiBold)
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(s.cancelBtn, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    )
}

/* ==================== TAB 2: CALM APP INSPECTOR ==================== */

@Composable
private fun InspectorTab(
    s: AppStrings,
    target: TargetSession,
    status: EbpfStatus,
    countries: List<CountrySummary>,
    servers: List<ServerSummary>,
    events: List<EbpfEvent>,
    exportBanner: String?,
    iconProvider: (String) -> ImageBitmap?,
    onPickAnotherApp: () -> Unit,
    onOpenTargetApp: () -> Unit,
    onStop: () -> Unit,
    onResume: () -> Unit,
    onExportJson: () -> Unit,
    onClear: () -> Unit,
    onDismissBanner: () -> Unit
) {
    val hasSession = status.running || servers.isNotEmpty() || events.isNotEmpty() || target.app != null
    var subView by remember { mutableIntStateOf(0) } // 0 = Countries, 1 = Servers, 2 = Details

    if (!hasSession) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(28.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("🔍", fontSize = 40.sp)
                Spacer(Modifier.height(12.dp))
                Text(s.noSessionTitle, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.height(6.dp))
                Text(s.noSessionBody, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(18.dp))
                Button(
                    onClick = onPickAnotherApp,
                    colors = ButtonDefaults.buttonColors(containerColor = LocalStatusColors.current.ok, contentColor = MaterialTheme.colorScheme.background)
                ) {
                    Text(s.chooseAppBtn, fontWeight = FontWeight.Bold)
                }
            }
        }
        return
    }

    val realCountryCount = countries.count { !it.isLocal && it.countryKey != "RESOLVING" && it.countryKey != "UNKNOWN" }
    val totalRequests = servers.sumOf { it.hitCount }
    val targetIcon = target.app?.let { remember(it.packageName) { iconProvider(it.packageName) } }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Calm Session Header Card
        item {
            CalmCard(borderColor = if (status.running) LocalStatusColors.current.ok.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (targetIcon != null) {
                        AppIconBox(icon = targetIcon, fallbackLetter = target.app?.label?.take(1) ?: "A")
                        Spacer(Modifier.width(12.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = target.app?.label ?: s.allDeviceLabel,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (status.running) s.statusListening else s.statusPaused,
                            fontSize = 12.sp,
                            color = if (status.running) LocalStatusColors.current.ok else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (status.running) {
                        Button(
                            onClick = onStop,
                            colors = ButtonDefaults.buttonColors(containerColor = LocalStatusColors.current.danger, contentColor = MaterialTheme.colorScheme.background),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Text(s.stopBtn, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    } else {
                        Button(
                            onClick = onResume,
                            colors = ButtonDefaults.buttonColors(containerColor = LocalStatusColors.current.ok, contentColor = MaterialTheme.colorScheme.background),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(s.resumeBtn, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                // 3 Calm Numbers — zero flicker overload
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CalmStatTile(realCountryCount.toString(), s.statCountries, LocalStatusColors.current.ok, Modifier.weight(1f))
                    CalmStatTile(servers.size.toString(), s.statServers, LocalStatusColors.current.info, Modifier.weight(1f))
                    CalmStatTile(totalRequests.toString(), s.statRequests, LocalStatusColors.current.purple, Modifier.weight(1f))
                }

                if (status.error != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(status.error, fontFamily = MonoFont, fontSize = 11.sp, color = LocalStatusColors.current.danger)
                }

                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (target.app?.hasLauncher == true) {
                        OutlinedButton(
                            onClick = onOpenTargetApp,
                            modifier = Modifier.weight(1f),
                            border = BorderStroke(1.dp, LocalStatusColors.current.ok.copy(alpha = 0.5f)),
                            contentPadding = PaddingValues(vertical = 6.dp)
                        ) {
                            Text(s.openTargetAppBtn, fontSize = 12.sp, color = LocalStatusColors.current.ok)
                        }
                    }
                    OutlinedButton(
                        onClick = onExportJson,
                        enabled = servers.isNotEmpty() || events.isNotEmpty(),
                        modifier = Modifier.weight(1f),
                        border = BorderStroke(1.dp, LocalStatusColors.current.info.copy(alpha = 0.5f)),
                        contentPadding = PaddingValues(vertical = 6.dp)
                    ) {
                        Text(s.exportJsonBtn, fontSize = 12.sp, color = LocalStatusColors.current.info)
                    }
                }
            }
        }

        if (exportBanner != null) {
            item {
                Surface(
                    onClick = onDismissBanner,
                    color = LocalStatusColors.current.info.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, LocalStatusColors.current.info.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "$exportBanner  (✕)",
                        fontSize = 12.sp,
                        color = LocalStatusColors.current.info,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }
        }

        // Clean 3-pill sub-navigation: Countries | Servers | Details
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    0 to s.viewCountries,
                    1 to s.viewServers,
                    2 to s.viewDetails
                ).forEach { (idx, label) ->
                    FilterChip(
                        selected = subView == idx,
                        onClick = { subView = idx },
                        label = { Text(label, fontSize = 12.sp) },
                        modifier = Modifier.weight(1f),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = LocalStatusColors.current.ok.copy(alpha = 0.2f),
                            selectedLabelColor = LocalStatusColors.current.ok,
                            labelColor = MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = subView == idx,
                            borderColor = MaterialTheme.colorScheme.outlineVariant,
                            selectedBorderColor = LocalStatusColors.current.ok
                        )
                    )
                }
            }
        }

        if (servers.isEmpty() && subView != 2) {
            item {
                CalmCard {
                    Text(s.waitingTrafficTitle, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                    Spacer(Modifier.height(6.dp))
                    Text(s.waitingTrafficBody, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else {
            when (subView) {
                0 -> {
                    item {
                        Text(s.tapToExpandHint, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    items(countries, key = { it.countryKey }) { c ->
                        ExpandableCountryCard(s, c)
                    }
                }
                1 -> {
                    item {
                        Text(s.tapToExpandHint, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    items(servers, key = { it.key }) { srv ->
                        ExpandableServerCard(s, srv)
                    }
                }
                2 -> {
                    item {
                        DetailsSubView(s = s, events = events, onClear = onClear)
                    }
                }
            }
        }
    }
}

@Composable
private fun ExpandableCountryCard(s: AppStrings, country: CountrySummary) {
    var expanded by remember(country.countryKey) { mutableStateOf(false) }

    val displayName = when (country.countryKey) {
        "LOCAL" -> s.localNetworkLabel
        "RESOLVING" -> s.resolvingLabel
        else -> country.countryName
    }

    CalmCard(
        modifier = Modifier.clickable { expanded = !expanded },
        borderColor = if (expanded) LocalStatusColors.current.ok.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(country.flag, fontSize = 26.sp)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(displayName, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                if (country.orgs.isNotEmpty()) {
                    Text(
                        text = country.orgs.joinToString(" · "),
                        fontSize = 12.sp,
                        color = LocalStatusColors.current.info,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                } else {
                    Text(
                        text = "${country.serverCount} ${s.serversUnit}",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "${country.hitCount}",
                    fontFamily = MonoFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    color = LocalStatusColors.current.ok
                )
                Text(
                    text = "${country.serverCount} ${s.serversUnit}",
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier.padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                country.servers.forEach { srv ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = srv.displayHost,
                                fontFamily = MonoFont,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = buildString {
                                    append("${srv.protocol} · ${srv.ip}:${srv.port}")
                                    if (srv.intel.city.isNotBlank()) append(" · ${srv.intel.city}")
                                },
                                fontFamily = MonoFont,
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "${srv.hitCount}×",
                            fontFamily = MonoFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            color = LocalStatusColors.current.info
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ExpandableServerCard(s: AppStrings, srv: ServerSummary) {
    var expanded by remember(srv.key) { mutableStateOf(false) }

    CalmCard(
        modifier = Modifier.clickable { expanded = !expanded },
        borderColor = if (expanded) LocalStatusColors.current.info.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(srv.intel.flag, fontSize = 22.sp)
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = srv.displayHost,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = buildString {
                        if (srv.intel.org.isNotBlank()) append("${srv.intel.org} · ")
                        append(srv.intel.country.ifBlank { s.resolvingLabel })
                    },
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            StatusPill(
                text = "${srv.protocol} :${srv.port}",
                color = if (srv.protocol == "DNS") LocalStatusColors.current.purple else if (srv.protocol == "UDP") LocalStatusColors.current.warn else LocalStatusColors.current.info
            )
            Spacer(Modifier.width(6.dp))
            Text("${srv.hitCount}×", fontFamily = MonoFont, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = LocalStatusColors.current.ok)
        }

        AnimatedVisibility(visible = expanded) {
            Column(modifier = Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(Modifier.height(4.dp))
                DetailRow("IP", "${srv.ip}:${srv.port}")
                if (srv.intel.hostname.isNotBlank()) DetailRow("rDNS", srv.intel.hostname)
                if (srv.intel.city.isNotBlank()) DetailRow("Location", "${srv.intel.city}, ${srv.intel.country}")
                if (srv.intel.org.isNotBlank()) DetailRow("Org / ISP", srv.intel.org)
                if (srv.lastState.isNotBlank()) DetailRow("TCP State", srv.lastState)
                if (srv.bytes > 0) DetailRow("UDP Bytes", "${srv.bytes} B")
                DetailRow("Last Seen", srv.lastSeen)
                if (srv.apps.isNotEmpty()) DetailRow("App", srv.apps.joinToString(", "))
            }
        }
    }
}

@Composable
private fun DetailsSubView(s: AppStrings, events: List<EbpfEvent>, onClear: () -> Unit) {
    var showRaw by remember { mutableStateOf(false) }
    var showFiles by remember { mutableStateOf(false) }
    val fileEvents = remember(events) {
        events.filter { it.type == EbpfEventType.OPENAT || it.type == EbpfEventType.EXEC }
            .distinctBy { "${it.type}:${it.path}" }
            .take(50)
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // File & Process access accordion
        CalmCard(modifier = Modifier.clickable { showFiles = !showFiles }) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("${s.filesAndExecsTitle} (${fileEvents.size})", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
                Text(if (showFiles) "▲" else "▼", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            AnimatedVisibility(visible = showFiles) {
                Column(modifier = Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    if (fileEvents.isEmpty()) {
                        Text(s.noFilesCaptured, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        fileEvents.forEach { ev ->
                            Text(
                                text = "[${ev.type.badge}] ${ev.path}",
                                fontFamily = MonoFont,
                                fontSize = 11.sp,
                                color = if (ev.type == EbpfEventType.EXEC) LocalStatusColors.current.warn else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // Raw event log accordion (collapsed by default!)
        CalmCard(modifier = Modifier.clickable { showRaw = !showRaw }) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("${s.showRawLogsLabel} (${events.size})", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
                Text(if (showRaw) "▲" else "▼", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            AnimatedVisibility(visible = showRaw) {
                Column(modifier = Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    events.take(40).forEach { ev ->
                        val targetStr = when (ev.type) {
                            EbpfEventType.DNS -> ev.domain.ifBlank { "${ev.daddr}:53" }
                            EbpfEventType.NET_TCP, EbpfEventType.NET_UDP -> "${ev.daddr}:${ev.dport} ${ev.newstate}"
                            else -> ev.path
                        }
                        Text(
                            text = "${ev.wallTime} [${ev.type.badge}] ${ev.comm}: $targetStr",
                            fontFamily = MonoFont,
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        OutlinedButton(
            onClick = onClear,
            modifier = Modifier.fillMaxWidth(),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Text(s.clearBtn, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/* ==================== TAB 3: CALM EXPANDABLE DEVICE HEALTH ==================== */

@Composable
private fun EngineDiagnosticsDialog(
    s: AppStrings,
    rootInfo: RootInfo,
    snapshot: TelemetrySnapshot,
    bpfPins: List<String>,
    onCheckRoot: () -> Unit,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(s.engineDiagnosticsTitle, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                StatusPill(
                    text = if (rootInfo.granted) s.rootReadyShort else s.rootNeededShort,
                    color = if (rootInfo.granted) LocalStatusColors.current.ok else LocalStatusColors.current.warn
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (rootInfo.granted) "Linux ${rootInfo.kernelVersion}" else s.rootBannerBody,
                    fontFamily = MonoFont,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (rootInfo.granted) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    DetailRow(s.uptimeLabel, formatUptime(snapshot.uptimeSec, s))
                    DetailRow("BTF", if (rootInfo.btfAvailable) "ON" else "OFF")
                    DetailRow("SELinux", rootInfo.selinuxMode)
                    DetailRow(s.bpfObjectsTitle, "${bpfPins.size} pins")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = if (rootInfo.granted) onRefresh else onCheckRoot) {
                Text(if (rootInfo.granted) s.refreshBtn else s.checkRootBtn)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(s.closeBtn)
            }
        }
    )
}

/* ==================== SHARED CALM COMPONENTS ==================== */

@Composable
private fun CalmCard(
    modifier: Modifier = Modifier,
    borderColor: Color? = null,
    content: @Composable () -> Unit
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = borderColor?.let { BorderStroke(1.dp, it) },
        shape = MaterialTheme.shapes.medium
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            content()
        }
    }
}

@Composable
private fun AppIconBox(icon: ImageBitmap?, fallbackLetter: String) {
    if (icon != null) {
        Image(
            bitmap = icon,
            contentDescription = null,
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(10.dp))
        )
    } else {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center
        ) {
            Text(fallbackLetter, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = LocalStatusColors.current.info)
        }
    }
}

@Composable
private fun CalmStatTile(value: String, label: String, color: Color, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(vertical = 10.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(value, fontFamily = MonoFont, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = color)
        Spacer(Modifier.height(2.dp))
        Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun StatusPill(text: String, color: Color, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        color = color.copy(alpha = 0.16f),
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, color.copy(alpha = 0.45f))
    ) {
        Text(
            text = text,
            fontFamily = MonoFont,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = color,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 1.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(8.dp))
        Text(
            text = value,
            fontFamily = MonoFont,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun formatUptime(sec: Long, s: AppStrings): String {
    if (sec <= 0) return "-"
    val days = sec / 86400
    val hrs = (sec % 86400) / 3600
    val mins = (sec % 3600) / 60
    return if (days > 0) "${days}${s.dayShort} ${hrs}${s.hourShort} ${mins}${s.minShort}"
    else "${hrs}${s.hourShort} ${mins}${s.minShort}"
}

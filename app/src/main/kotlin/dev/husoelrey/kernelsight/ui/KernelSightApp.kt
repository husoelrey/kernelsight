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
import dev.husoelrey.kernelsight.ui.theme.AccentAmber
import dev.husoelrey.kernelsight.ui.theme.AccentCyan
import dev.husoelrey.kernelsight.ui.theme.AccentEmerald
import dev.husoelrey.kernelsight.ui.theme.AccentRose
import dev.husoelrey.kernelsight.ui.theme.AccentViolet
import dev.husoelrey.kernelsight.ui.theme.BgDark
import dev.husoelrey.kernelsight.ui.theme.BorderSubtle
import dev.husoelrey.kernelsight.ui.theme.MonoFont
import dev.husoelrey.kernelsight.ui.theme.SurfaceDark
import dev.husoelrey.kernelsight.ui.theme.SurfaceElevated
import dev.husoelrey.kernelsight.ui.theme.TextPrimary
import dev.husoelrey.kernelsight.ui.theme.TextSecondary
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KernelSightApp(vm: KernelSightViewModel = viewModel()) {
    val lang by vm.language.collectAsStateWithLifecycle()
    val s = remember(lang) { stringsFor(lang) }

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

    val guardRules by vm.guardRules.collectAsStateWithLifecycle()
    val deviceDownloadLimits by vm.deviceDownloadLimits.collectAsStateWithLifecycle()
    val guardStatus by vm.guardStatus.collectAsStateWithLifecycle()
    val guardStats by vm.guardStats.collectAsStateWithLifecycle()
    val guardRulesByUid = remember(guardRules) { guardRules.associateBy { it.uid } }

    var selectedTab by remember { mutableIntStateOf(0) }
    var langMenuOpen by remember { mutableStateOf(false) }
    var pendingAppDialog by remember { mutableStateOf<InstalledApp?>(null) }
    var pendingGuardDialog by remember { mutableStateOf<Pair<InstalledApp?, AppGuardRule?>?>(null) }
    var showWholeDeviceDialog by remember { mutableStateOf(false) }

    LaunchedEffect(selectedTab) {
        vm.setDeviceTabVisible(selectedTab == 3)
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
        containerColor = BgDark,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = SurfaceDark,
                    titleContentColor = TextPrimary
                ),
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(if (rootInfo.granted) AccentEmerald else AccentAmber)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text("KernelSight", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                            Text(
                                text = if (rootInfo.granted) s.rootReadyShort else s.rootNeededShort,
                                fontSize = 11.sp,
                                color = TextSecondary
                            )
                        }
                    }
                },
                actions = {
                    if (guardStatus.active) {
                        StatusPill(
                            text = s.guardBadge,
                            color = AccentCyan,
                            modifier = Modifier
                                .padding(end = 6.dp)
                                .clickable { selectedTab = 1 }
                        )
                    }
                    if (ebpfStatus.running) {
                        StatusPill(
                            text = s.liveBadge,
                            color = AccentEmerald,
                            modifier = Modifier
                                .padding(end = 6.dp)
                                .clickable { selectedTab = 2 }
                        )
                    }
                    Box(modifier = Modifier.padding(end = 10.dp)) {
                        Surface(
                            onClick = { langMenuOpen = true },
                            color = SurfaceElevated,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, BorderSubtle)
                        ) {
                            Text(
                                text = "${lang.badge} ▾",
                                fontFamily = MonoFont,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = AccentCyan,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                            )
                        }
                        DropdownMenu(
                            expanded = langMenuOpen,
                            onDismissRequest = { langMenuOpen = false },
                            containerColor = SurfaceElevated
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
                                                color = if (option == lang) AccentEmerald else AccentCyan
                                            )
                                            Spacer(Modifier.width(10.dp))
                                            Text(
                                                text = option.nativeName,
                                                fontSize = 13.sp,
                                                color = if (option == lang) AccentEmerald else TextPrimary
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
            NavigationBar(containerColor = SurfaceDark, tonalElevation = 0.dp) {
                val tabs = listOf(
                    Triple(0, s.tabApps, "APP"),
                    Triple(1, s.tabGuard, "GRD"),
                    Triple(2, s.tabInspector, "NET"),
                    Triple(3, s.tabDevice, "SYS")
                )
                tabs.forEach { (idx, label, code) ->
                    NavigationBarItem(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        icon = {
                            Text(code, fontFamily = MonoFont, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        },
                        label = { Text(label, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = BgDark,
                            selectedTextColor = AccentEmerald,
                            indicatorColor = AccentEmerald,
                            unselectedIconColor = TextSecondary,
                            unselectedTextColor = TextSecondary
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
                    rules = guardRules,
                    deviceLimits = deviceDownloadLimits,
                    liveStats = guardStats,
                    iconProvider = vm::getAppIcon,
                    onToggleGuard = ::toggleGuardWithPermission,
                    onSaveDeviceLimits = vm::saveDeviceDownloadLimits,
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
                3 -> DeviceHealthTab(
                    s = s,
                    rootInfo = rootInfo,
                    snapshot = telemetry,
                    bpfPins = systemBpfPins,
                    onCheckRoot = vm::refreshRoot,
                    onRefresh = vm::refreshDeviceOnce
                )
            }
        }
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
                CalmCard(borderColor = AccentAmber.copy(alpha = 0.55f)) {
                    Text(s.rootBannerTitle, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = AccentAmber)
                    Spacer(Modifier.height(4.dp))
                    Text(s.rootBannerBody, fontSize = 12.sp, color = TextSecondary)
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = onCheckRoot,
                        colors = ButtonDefaults.buttonColors(containerColor = AccentEmerald, contentColor = BgDark)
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
                    color = AccentEmerald.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, AccentEmerald.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Box(Modifier.size(8.dp).clip(CircleShape).background(AccentEmerald))
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = s.listeningNowBanner(activeName),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = AccentEmerald,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = "${s.openInspectorBtn} →",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = AccentEmerald
                        )
                    }
                }
            }
        }

        item {
            Column {
                Text(s.pickAppTitle, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                Spacer(Modifier.height(2.dp))
                Text(s.pickAppSubtitle, fontSize = 13.sp, color = TextSecondary)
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
                    focusedBorderColor = AccentEmerald,
                    unfocusedBorderColor = BorderSubtle,
                    focusedContainerColor = SurfaceDark,
                    unfocusedContainerColor = SurfaceDark,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary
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
                    color = SurfaceDark,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, BorderSubtle)
                ) {
                    Text(
                        text = "🌐  ${s.monitorWholeDevice}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = AccentCyan,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }

                FilterChip(
                    selected = showSystem,
                    onClick = { onToggleSystem(!showSystem) },
                    label = { Text(s.showSystemApps, fontSize = 11.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = SurfaceElevated,
                        selectedLabelColor = TextPrimary,
                        labelColor = TextSecondary
                    )
                )
            }
        }

        if (loading) {
            item {
                Text(s.loadingApps, fontSize = 13.sp, color = TextSecondary, modifier = Modifier.padding(top = 16.dp))
            }
        } else {
            items(apps, key = { it.packageName }) { app ->
                val icon = remember(app.packageName) { iconProvider(app.packageName) }
                val rule = guardRulesByUid[app.uid]
                Surface(
                    onClick = { onAppSelected(app) },
                    color = SurfaceDark,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, if (rule != null) AccentCyan.copy(alpha = 0.45f) else BorderSubtle),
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
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (rule != null) {
                                Spacer(Modifier.height(3.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    if (rule.blockAlways) {
                                        GuardBadge(s.guardBadgeAlwaysBlocked, AccentRose)
                                    } else {
                                        if (rule.blockBackground) GuardBadge(s.guardBadgeBgBlocked, AccentAmber)
                                        if (rule.limitForeground) GuardBadge(formatSpeedBadge(s, rule), AccentCyan)
                                    }
                                }
                            } else {
                                Text(
                                    text = app.packageName,
                                    fontFamily = MonoFont,
                                    fontSize = 11.sp,
                                    color = TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Text("›", fontSize = 20.sp, color = TextSecondary)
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
        containerColor = SurfaceDark,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) {
                    AppIconBox(icon = icon, fallbackLetter = title.take(1))
                    Spacer(Modifier.width(12.dp))
                }
                Column {
                    Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                    Text(subtitle, fontFamily = MonoFont, fontSize = 11.sp, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!rootGranted) {
                    Text(s.rootBannerBody, fontSize = 12.sp, color = AccentAmber)
                }

                if (showGuardOption) {
                    Button(
                        onClick = onConfigureGuard,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentCyan, contentColor = BgDark)
                    ) {
                        Text("🛡️  ${s.guardConfigureAction}", fontWeight = FontWeight.Bold)
                    }
                    HorizontalDivider(color = BorderSubtle)
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(SurfaceElevated)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(s.includeFilesToggle, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = TextPrimary)
                        Text(s.includeFilesHint, fontSize = 11.sp, color = TextSecondary)
                    }
                    Switch(checked = includeFiles, onCheckedChange = { includeFiles = it })
                }

                if (canLaunch) {
                    Button(
                        onClick = { onListenAndOpen(includeFiles) },
                        enabled = rootGranted,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentEmerald, contentColor = BgDark)
                    ) {
                        Text(s.listenAndOpenBtn, fontWeight = FontWeight.Bold)
                    }
                }
                OutlinedButton(
                    onClick = { onListenOnly(includeFiles) },
                    enabled = rootGranted,
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(1.dp, AccentEmerald.copy(alpha = 0.55f))
                ) {
                    Text(s.listenBackgroundBtn, color = AccentEmerald, fontWeight = FontWeight.SemiBold)
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(s.cancelBtn, color = TextSecondary)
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
                Text(s.noSessionTitle, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                Spacer(Modifier.height(6.dp))
                Text(s.noSessionBody, fontSize = 13.sp, color = TextSecondary)
                Spacer(Modifier.height(18.dp))
                Button(
                    onClick = onPickAnotherApp,
                    colors = ButtonDefaults.buttonColors(containerColor = AccentEmerald, contentColor = BgDark)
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
            CalmCard(borderColor = if (status.running) AccentEmerald.copy(alpha = 0.5f) else BorderSubtle) {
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
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (status.running) s.statusListening else s.statusPaused,
                            fontSize = 12.sp,
                            color = if (status.running) AccentEmerald else TextSecondary
                        )
                    }
                    if (status.running) {
                        Button(
                            onClick = onStop,
                            colors = ButtonDefaults.buttonColors(containerColor = AccentRose, contentColor = BgDark),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Text(s.stopBtn, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    } else {
                        Button(
                            onClick = onResume,
                            colors = ButtonDefaults.buttonColors(containerColor = AccentEmerald, contentColor = BgDark),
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
                    CalmStatTile(realCountryCount.toString(), s.statCountries, AccentEmerald, Modifier.weight(1f))
                    CalmStatTile(servers.size.toString(), s.statServers, AccentCyan, Modifier.weight(1f))
                    CalmStatTile(totalRequests.toString(), s.statRequests, AccentViolet, Modifier.weight(1f))
                }

                if (status.error != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(status.error, fontFamily = MonoFont, fontSize = 11.sp, color = AccentRose)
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
                            border = BorderStroke(1.dp, AccentEmerald.copy(alpha = 0.5f)),
                            contentPadding = PaddingValues(vertical = 6.dp)
                        ) {
                            Text(s.openTargetAppBtn, fontSize = 12.sp, color = AccentEmerald)
                        }
                    }
                    OutlinedButton(
                        onClick = onExportJson,
                        enabled = servers.isNotEmpty() || events.isNotEmpty(),
                        modifier = Modifier.weight(1f),
                        border = BorderStroke(1.dp, AccentCyan.copy(alpha = 0.5f)),
                        contentPadding = PaddingValues(vertical = 6.dp)
                    ) {
                        Text(s.exportJsonBtn, fontSize = 12.sp, color = AccentCyan)
                    }
                }
            }
        }

        if (exportBanner != null) {
            item {
                Surface(
                    onClick = onDismissBanner,
                    color = AccentCyan.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, AccentCyan.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "$exportBanner  (✕)",
                        fontSize = 12.sp,
                        color = AccentCyan,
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
                            selectedContainerColor = AccentEmerald.copy(alpha = 0.2f),
                            selectedLabelColor = AccentEmerald,
                            labelColor = TextSecondary
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = subView == idx,
                            borderColor = BorderSubtle,
                            selectedBorderColor = AccentEmerald
                        )
                    )
                }
            }
        }

        if (servers.isEmpty() && subView != 2) {
            item {
                CalmCard {
                    Text(s.waitingTrafficTitle, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    Spacer(Modifier.height(6.dp))
                    Text(s.waitingTrafficBody, fontSize = 13.sp, color = TextSecondary)
                }
            }
        } else {
            when (subView) {
                0 -> {
                    item {
                        Text(s.tapToExpandHint, fontSize = 11.sp, color = TextSecondary)
                    }
                    items(countries, key = { it.countryKey }) { c ->
                        ExpandableCountryCard(s, c)
                    }
                }
                1 -> {
                    item {
                        Text(s.tapToExpandHint, fontSize = 11.sp, color = TextSecondary)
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
        borderColor = if (expanded) AccentEmerald.copy(alpha = 0.45f) else BorderSubtle
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(country.flag, fontSize = 26.sp)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(displayName, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                if (country.orgs.isNotEmpty()) {
                    Text(
                        text = country.orgs.joinToString(" · "),
                        fontSize = 12.sp,
                        color = AccentCyan,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                } else {
                    Text(
                        text = "${country.serverCount} ${s.serversUnit}",
                        fontSize = 12.sp,
                        color = TextSecondary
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
                    color = AccentEmerald
                )
                Text(
                    text = "${country.serverCount} ${s.serversUnit}",
                    fontSize = 10.sp,
                    color = TextSecondary
                )
            }
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier.padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                HorizontalDivider(color = BorderSubtle)
                country.servers.forEach { srv ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(SurfaceElevated)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = srv.displayHost,
                                fontFamily = MonoFont,
                                fontSize = 12.sp,
                                color = TextPrimary,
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
                                color = TextSecondary,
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
                            color = AccentCyan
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
        borderColor = if (expanded) AccentCyan.copy(alpha = 0.45f) else BorderSubtle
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
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = buildString {
                        if (srv.intel.org.isNotBlank()) append("${srv.intel.org} · ")
                        append(srv.intel.country.ifBlank { s.resolvingLabel })
                    },
                    fontSize = 11.sp,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            StatusPill(
                text = "${srv.protocol} :${srv.port}",
                color = if (srv.protocol == "DNS") AccentViolet else if (srv.protocol == "UDP") AccentAmber else AccentCyan
            )
            Spacer(Modifier.width(6.dp))
            Text("${srv.hitCount}×", fontFamily = MonoFont, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = AccentEmerald)
        }

        AnimatedVisibility(visible = expanded) {
            Column(modifier = Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                HorizontalDivider(color = BorderSubtle)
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
                Text("${s.filesAndExecsTitle} (${fileEvents.size})", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = TextPrimary)
                Text(if (showFiles) "▲" else "▼", fontSize = 12.sp, color = TextSecondary)
            }
            AnimatedVisibility(visible = showFiles) {
                Column(modifier = Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    HorizontalDivider(color = BorderSubtle)
                    if (fileEvents.isEmpty()) {
                        Text(s.noFilesCaptured, fontSize = 12.sp, color = TextSecondary)
                    } else {
                        fileEvents.forEach { ev ->
                            Text(
                                text = "[${ev.type.badge}] ${ev.path}",
                                fontFamily = MonoFont,
                                fontSize = 11.sp,
                                color = if (ev.type == EbpfEventType.EXEC) AccentAmber else TextPrimary,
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
                Text("${s.showRawLogsLabel} (${events.size})", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = TextPrimary)
                Text(if (showRaw) "▲" else "▼", fontSize = 12.sp, color = TextSecondary)
            }
            AnimatedVisibility(visible = showRaw) {
                Column(modifier = Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    HorizontalDivider(color = BorderSubtle)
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
                            color = TextSecondary,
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
            border = BorderStroke(1.dp, BorderSubtle)
        ) {
            Text(s.clearBtn, color = TextSecondary)
        }
    }
}

/* ==================== TAB 3: CALM EXPANDABLE DEVICE HEALTH ==================== */

@Composable
private fun DeviceHealthTab(
    s: AppStrings,
    rootInfo: RootInfo,
    snapshot: TelemetrySnapshot,
    bpfPins: List<String>,
    onCheckRoot: () -> Unit,
    onRefresh: () -> Unit
) {
    var expandCpu by remember { mutableStateOf(false) }
    var expandThermal by remember { mutableStateOf(false) }
    var expandBpf by remember { mutableStateOf(false) }

    val avgMhz = if (snapshot.cpus.isNotEmpty()) snapshot.cpus.map { it.curMhz }.average().toInt() else 0
    val peakTemp = snapshot.thermals.maxOfOrNull { it.tempC } ?: 0f

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(s.deviceOverviewTitle, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                OutlinedButton(
                    onClick = if (rootInfo.granted) onRefresh else onCheckRoot,
                    border = BorderStroke(1.dp, BorderSubtle),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Text(if (rootInfo.granted) s.refreshBtn else s.checkRootBtn, fontSize = 12.sp, color = TextPrimary)
                }
            }
        }

        // Kernel & Root Card
        item {
            CalmCard(borderColor = if (rootInfo.granted) AccentEmerald.copy(alpha = 0.4f) else AccentAmber.copy(alpha = 0.5f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(s.kernelCardTitle, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = TextPrimary)
                    StatusPill(
                        text = if (rootInfo.granted) s.rootReadyShort else s.rootNeededShort,
                        color = if (rootInfo.granted) AccentEmerald else AccentAmber
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (rootInfo.granted) "Linux ${rootInfo.kernelVersion}" else s.rootBannerBody,
                    fontFamily = MonoFont,
                    fontSize = 11.sp,
                    color = TextSecondary
                )
                if (rootInfo.granted) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "${s.uptimeLabel}: ${formatUptime(snapshot.uptimeSec, s)} · BTF: ${if (rootInfo.btfAvailable) "ON" else "OFF"} · SELinux: ${rootInfo.selinuxMode}",
                        fontFamily = MonoFont,
                        fontSize = 11.sp,
                        color = AccentCyan
                    )
                }
            }
        }

        if (rootInfo.granted) {
            // Battery & RAM side by side
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CalmCard(modifier = Modifier.weight(1f)) {
                        Text(s.batteryCardTitle, fontSize = 12.sp, color = TextSecondary)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (snapshot.battery.capacityPct >= 0) "${snapshot.battery.capacityPct}%" else "-",
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = AccentEmerald
                        )
                        Text(
                            text = "${snapshot.battery.status} · ${String.format(Locale.US, "%.1f°C", snapshot.battery.tempC)}",
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                        Spacer(Modifier.height(6.dp))
                        DetailRow(s.voltageLabel, "${snapshot.battery.voltageMv} mV")
                        DetailRow(s.currentLabel, "${snapshot.battery.currentMa} mA")
                    }

                    CalmCard(modifier = Modifier.weight(1f)) {
                        Text(s.memoryCardTitle, fontSize = 12.sp, color = TextSecondary)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = String.format(Locale.US, "%.1f GB", snapshot.memory.usedMb / 1024f),
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = AccentCyan
                        )
                        Text(
                            text = "/ ${String.format(Locale.US, "%.1f GB", snapshot.memory.totalMb / 1024f)}",
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { snapshot.memory.usedRatio },
                            modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                            color = AccentCyan,
                            trackColor = BgDark
                        )
                        Spacer(Modifier.height(6.dp))
                        DetailRow(s.availableLabel, "${snapshot.memory.availableMb} MB")
                    }
                }
            }

            // Expandable CPU Card (collapsed by default!)
            item {
                CalmCard(modifier = Modifier.clickable { expandCpu = !expandCpu }) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(s.cpuCardTitle, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = TextPrimary)
                            Text("Avg $avgMhz MHz · ${snapshot.cpus.size} cores", fontFamily = MonoFont, fontSize = 11.sp, color = AccentEmerald)
                        }
                        Text(if (expandCpu) s.hideDetails else s.tapForDetails, fontSize = 11.sp, color = TextSecondary)
                    }
                    AnimatedVisibility(visible = expandCpu) {
                        Column(modifier = Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            HorizontalDivider(color = BorderSubtle)
                            snapshot.cpus.forEach { core ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text("CPU${core.coreId}", fontFamily = MonoFont, fontSize = 11.sp, color = TextSecondary, modifier = Modifier.width(38.dp))
                                    LinearProgressIndicator(
                                        progress = { core.ratio },
                                        modifier = Modifier.weight(1f).height(5.dp).clip(RoundedCornerShape(3.dp)),
                                        color = if (core.maxMhz >= 2300) AccentAmber else AccentEmerald,
                                        trackColor = BgDark
                                    )
                                    Text("${core.curMhz} MHz", fontFamily = MonoFont, fontSize = 11.sp, color = TextPrimary, modifier = Modifier.width(64.dp))
                                }
                            }
                        }
                    }
                }
            }

            // Expandable Thermal Card (collapsed by default!)
            item {
                CalmCard(modifier = Modifier.clickable { expandThermal = !expandThermal }) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(s.thermalCardTitle, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = TextPrimary)
                            Text(
                                text = "Peak ${String.format(Locale.US, "%.1f°C", peakTemp)} · ${snapshot.thermals.size} sensors",
                                fontFamily = MonoFont,
                                fontSize = 11.sp,
                                color = if (peakTemp >= 50f) AccentRose else AccentAmber
                            )
                        }
                        Text(if (expandThermal) s.hideDetails else s.tapForDetails, fontSize = 11.sp, color = TextSecondary)
                    }
                    AnimatedVisibility(visible = expandThermal) {
                        Column(modifier = Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            HorizontalDivider(color = BorderSubtle)
                            snapshot.thermals.forEach { t ->
                                DetailRow(t.name, String.format(Locale.US, "%.1f °C", t.tempC))
                            }
                        }
                    }
                }
            }

            // Expandable System eBPF Objects (collapsed by default!)
            item {
                CalmCard(modifier = Modifier.clickable { expandBpf = !expandBpf }) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(s.bpfObjectsTitle, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = TextPrimary)
                            Text("${bpfPins.size} objects loaded", fontFamily = MonoFont, fontSize = 11.sp, color = AccentViolet)
                        }
                        Text(if (expandBpf) s.hideDetails else s.tapForDetails, fontSize = 11.sp, color = TextSecondary)
                    }
                    AnimatedVisibility(visible = expandBpf) {
                        Column(modifier = Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            HorizontalDivider(color = BorderSubtle)
                            bpfPins.take(40).forEach { pin ->
                                Text(pin, fontFamily = MonoFont, fontSize = 10.sp, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}

/* ==================== SHARED CALM COMPONENTS ==================== */

@Composable
private fun CalmCard(
    modifier: Modifier = Modifier,
    borderColor: Color = BorderSubtle,
    content: @Composable () -> Unit
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, borderColor),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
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
                .background(SurfaceElevated),
            contentAlignment = Alignment.Center
        ) {
            Text(fallbackLetter, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = AccentCyan)
        }
    }
}

@Composable
private fun CalmStatTile(value: String, label: String, color: Color, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(SurfaceElevated)
            .padding(vertical = 10.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(value, fontFamily = MonoFont, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = color)
        Spacer(Modifier.height(2.dp))
        Text(label, fontSize = 11.sp, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
        Text(label, fontSize = 11.sp, color = TextSecondary)
        Spacer(Modifier.width(8.dp))
        Text(
            text = value,
            fontFamily = MonoFont,
            fontSize = 11.sp,
            color = TextPrimary,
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

package dev.husoelrey.kernelsight.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.husoelrey.kernelsight.data.AppTrafficStat
import dev.husoelrey.kernelsight.data.BatteryInfo
import dev.husoelrey.kernelsight.data.CpuCoreInfo
import dev.husoelrey.kernelsight.data.EbpfEvent
import dev.husoelrey.kernelsight.data.EbpfEventType
import dev.husoelrey.kernelsight.data.EbpfStatus
import dev.husoelrey.kernelsight.data.LogExporter
import dev.husoelrey.kernelsight.data.MemoryInfo
import dev.husoelrey.kernelsight.data.ProcessEntry
import dev.husoelrey.kernelsight.data.RateSample
import dev.husoelrey.kernelsight.data.RootInfo
import dev.husoelrey.kernelsight.data.TelemetrySnapshot
import dev.husoelrey.kernelsight.data.ThermalInfo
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
    val telemetry by vm.telemetry.collectAsStateWithLifecycle()
    val autoRefresh by vm.autoRefresh.collectAsStateWithLifecycle()
    val ebpfStatus by vm.ebpfStatus.collectAsStateWithLifecycle()
    val ebpfEvents by vm.filteredEvents.collectAsStateWithLifecycle()
    val ebpfFilter by vm.ebpfFilter.collectAsStateWithLifecycle()
    val hideNoisy by vm.hideNoisyPaths.collectAsStateWithLifecycle()
    val ebpfQuery by vm.ebpfQuery.collectAsStateWithLifecycle()
    val appStats by vm.appStats.collectAsStateWithLifecycle()
    val rateHistory by vm.rateHistory.collectAsStateWithLifecycle()
    val exportBanner by vm.exportBanner.collectAsStateWithLifecycle()
    val processes by vm.processes.collectAsStateWithLifecycle()
    val systemBpfPins by vm.systemBpfPins.collectAsStateWithLifecycle()

    var selectedTab by remember { mutableIntStateOf(0) }
    var langMenuOpen by remember { mutableStateOf(false) }

    val createJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            vm.exportLogsToUri(uri)
        }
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
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(if (rootInfo.granted) AccentEmerald else AccentRose)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "KernelSight",
                                style = MaterialTheme.typography.titleLarge,
                                color = TextPrimary
                            )
                            Text(
                                text = if (rootInfo.granted) {
                                    "GKI ${rootInfo.kernelVersion.substringBefore('-')} · ${if (rootInfo.btfAvailable) "BTF" else "no-BTF"} · ${s.subtitleRootActive}"
                                } else {
                                    s.subtitleIdle
                                },
                                fontFamily = MonoFont,
                                fontSize = 11.sp,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                actions = {
                    if (ebpfStatus.running) {
                        StatusPill(
                            text = s.badgeEbpfLive,
                            color = AccentEmerald,
                            modifier = Modifier.padding(end = 6.dp)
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
            NavigationBar(
                containerColor = SurfaceDark,
                tonalElevation = 0.dp
            ) {
                val tabs = listOf(
                    Triple(0, s.tabTelemetry, "SYS"),
                    Triple(1, s.tabEbpf, "BPF"),
                    Triple(2, s.tabTraffic, "NET"),
                    Triple(3, s.tabProcesses, "PS")
                )
                tabs.forEach { (idx, label, tag) ->
                    NavigationBarItem(
                        selected = selectedTab == idx,
                        onClick = {
                            selectedTab = idx
                            if (idx == 3) vm.refreshProcessesAndBpf()
                        },
                        icon = {
                            Text(
                                text = tag,
                                fontFamily = MonoFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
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
                0 -> TelemetryTab(
                    s = s,
                    rootInfo = rootInfo,
                    snapshot = telemetry,
                    autoRefresh = autoRefresh,
                    onRefreshRoot = vm::refreshRootAndStart,
                    onToggleAutoRefresh = vm::toggleAutoRefresh
                )
                1 -> EbpfTab(
                    s = s,
                    rootInfo = rootInfo,
                    status = ebpfStatus,
                    events = ebpfEvents,
                    selectedFilter = ebpfFilter,
                    hideNoisy = hideNoisy,
                    query = ebpfQuery,
                    exportBanner = exportBanner,
                    onSelectFilter = vm::setEbpfFilter,
                    onToggleNoisy = vm::setHideNoisyPaths,
                    onQueryChange = vm::setEbpfQuery,
                    onToggleStartStop = vm::toggleEbpfMonitor,
                    onExportJson = { createJsonLauncher.launch(LogExporter.suggestedFileName()) },
                    onDismissBanner = vm::dismissExportBanner,
                    onClear = vm::clearEbpfEvents,
                    onRefreshRoot = vm::refreshRootAndStart
                )
                2 -> TrafficTab(
                    s = s,
                    rootInfo = rootInfo,
                    ebpfStatus = ebpfStatus,
                    appStats = appStats,
                    rateHistory = rateHistory,
                    onToggleStartStop = vm::toggleEbpfMonitor,
                    onExportJson = { createJsonLauncher.launch(LogExporter.suggestedFileName()) },
                    onAppClicked = { stat ->
                        vm.setEbpfFilter(EbpfFilter.ALL)
                        vm.setEbpfQuery(stat.uid.toString())
                        selectedTab = 1
                    }
                )
                3 -> ProcessesTab(
                    s = s,
                    rootInfo = rootInfo,
                    processes = processes,
                    systemBpfPins = systemBpfPins,
                    onRefresh = vm::refreshProcessesAndBpf
                )
            }
        }
    }
}

/* ==================== TAB 1: HARDWARE & KERNEL TELEMETRY ==================== */

@Composable
private fun TelemetryTab(
    s: AppStrings,
    rootInfo: RootInfo,
    snapshot: TelemetrySnapshot,
    autoRefresh: Boolean,
    onRefreshRoot: () -> Unit,
    onToggleAutoRefresh: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            RootStatusCard(s, rootInfo, autoRefresh, onRefreshRoot, onToggleAutoRefresh)
        }
        if (rootInfo.granted) {
            item {
                CpuCoresCard(s, snapshot.cpus, snapshot.loadAvg, snapshot.uptimeSec)
            }
            item {
                BatteryAndMemoryRow(s, snapshot.battery, snapshot.memory)
            }
            item {
                ThermalCard(s, snapshot.thermals)
            }
        }
    }
}

@Composable
private fun RootStatusCard(
    s: AppStrings,
    rootInfo: RootInfo,
    autoRefresh: Boolean,
    onRefreshRoot: () -> Unit,
    onToggleAutoRefresh: () -> Unit
) {
    PanelCard(borderColor = if (rootInfo.granted) AccentEmerald.copy(alpha = 0.45f) else AccentRose.copy(alpha = 0.55f)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(s.rootCardTitle, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
            StatusPill(
                text = if (rootInfo.granted) s.rootActive else s.rootMissing,
                color = if (rootInfo.granted) AccentEmerald else AccentRose
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = rootInfo.idOutput.ifBlank { s.rootNotChecked },
            fontFamily = MonoFont,
            fontSize = 11.sp,
            color = TextSecondary
        )
        if (rootInfo.granted) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Kernel: ${rootInfo.kernelVersion}",
                fontFamily = MonoFont,
                fontSize = 11.sp,
                color = AccentCyan
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusPill(
                    text = if (rootInfo.btfAvailable) s.btfYes else s.btfNo,
                    color = if (rootInfo.btfAvailable) AccentEmerald else AccentAmber
                )
                StatusPill(text = "SELinux: ${rootInfo.selinuxMode}", color = AccentViolet)
                StatusPill(
                    text = if (rootInfo.binaryExists) s.binOk else s.binMissing,
                    color = if (rootInfo.binaryExists) AccentCyan else AccentRose
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = autoRefresh, onCheckedChange = { onToggleAutoRefresh() })
                    Spacer(Modifier.width(8.dp))
                    Text(s.autoRefreshLabel, fontSize = 12.sp, color = TextPrimary)
                }
                OutlinedButton(
                    onClick = onRefreshRoot,
                    border = BorderStroke(1.dp, BorderSubtle),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Text(s.refreshBtn, fontSize = 12.sp, color = TextPrimary)
                }
            }
        } else {
            Spacer(Modifier.height(8.dp))
            Text(text = rootInfo.error ?: s.rootPromptDefault, fontSize = 12.sp, color = AccentAmber)
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = onRefreshRoot,
                colors = ButtonDefaults.buttonColors(containerColor = AccentEmerald, contentColor = BgDark)
            ) {
                Text(s.rootRequestBtn, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun CpuCoresCard(s: AppStrings, cpus: List<CpuCoreInfo>, loadAvg: String, uptimeSec: Long) {
    PanelCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(s.cpuTitle, style = MaterialTheme.typography.titleMedium)
            Text("Load: $loadAvg", fontFamily = MonoFont, fontSize = 11.sp, color = AccentCyan)
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = "${s.uptimeLabel}: ${formatUptime(uptimeSec, s)}",
            fontFamily = MonoFont,
            fontSize = 11.sp,
            color = TextSecondary
        )
        Spacer(Modifier.height(10.dp))
        if (cpus.isEmpty()) {
            Text(s.readingLabel, fontSize = 12.sp, color = TextSecondary)
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                cpus.chunked(2).forEach { pair ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        pair.forEach { core ->
                            val isBig = core.maxMhz >= 2300
                            val barColor = when {
                                core.ratio > 0.85f -> AccentRose
                                isBig -> AccentAmber
                                else -> AccentEmerald
                            }
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(SurfaceElevated)
                                    .padding(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "CPU${core.coreId} ${if (isBig) "BIG" else "LIT"}",
                                        fontFamily = MonoFont,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isBig) AccentAmber else TextPrimary
                                    )
                                    Text("${core.curMhz} MHz", fontFamily = MonoFont, fontSize = 11.sp, color = barColor)
                                }
                                Spacer(Modifier.height(5.dp))
                                LinearProgressIndicator(
                                    progress = { core.ratio },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(5.dp)
                                        .clip(RoundedCornerShape(3.dp)),
                                    color = barColor,
                                    trackColor = BgDark
                                )
                                Spacer(Modifier.height(2.dp))
                                Text("max ${core.maxMhz} MHz", fontFamily = MonoFont, fontSize = 9.sp, color = TextSecondary)
                            }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun BatteryAndMemoryRow(s: AppStrings, battery: BatteryInfo, memory: MemoryInfo) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PanelCard(modifier = Modifier.weight(1f)) {
            Text(s.batteryTitle, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (battery.capacityPct >= 0) "${battery.capacityPct}% · ${battery.status}" else "-",
                fontFamily = MonoFont,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = AccentEmerald
            )
            Spacer(Modifier.height(6.dp))
            MetricLine(s.voltageLabel, "${battery.voltageMv} mV")
            MetricLine(s.currentLabel, "${battery.currentMa} mA")
            MetricLine(s.tempLabel, String.format(Locale.US, "%.1f °C", battery.tempC))
            MetricLine(s.healthLabel, battery.health)
        }

        PanelCard(modifier = Modifier.weight(1f)) {
            Text(s.ramTitle, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            Text(
                text = "${memory.usedMb} / ${memory.totalMb} MB",
                fontFamily = MonoFont,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = AccentCyan
            )
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { memory.usedRatio },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = if (memory.usedRatio > 0.85f) AccentRose else AccentCyan,
                trackColor = BgDark
            )
            Spacer(Modifier.height(8.dp))
            MetricLine(s.availableLabel, "${memory.availableMb} MB")
            MetricLine(s.swapLabel, "${memory.swapTotalMb - memory.swapFreeMb}/${memory.swapTotalMb} MB")
        }
    }
}

@Composable
private fun ThermalCard(s: AppStrings, thermals: List<ThermalInfo>) {
    PanelCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(s.thermalTitle, style = MaterialTheme.typography.titleMedium)
            Text("${thermals.size} ${s.sensorsUnit}", fontFamily = MonoFont, fontSize = 11.sp, color = TextSecondary)
        }
        Spacer(Modifier.height(10.dp))
        if (thermals.isEmpty()) {
            Text(s.thermalWaiting, fontSize = 12.sp, color = TextSecondary)
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                thermals.chunked(2).forEach { pair ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pair.forEach { z ->
                            val col = when {
                                z.tempC >= 52f -> AccentRose
                                z.tempC >= 42f -> AccentAmber
                                else -> AccentEmerald
                            }
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(SurfaceElevated)
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = z.name,
                                    fontFamily = MonoFont,
                                    fontSize = 11.sp,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = String.format(Locale.US, "%.1f°C", z.tempC),
                                    fontFamily = MonoFont,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = col
                                )
                            }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/* ==================== TAB 2: LIVE EBPF MONITOR ==================== */

@Composable
private fun EbpfTab(
    s: AppStrings,
    rootInfo: RootInfo,
    status: EbpfStatus,
    events: List<EbpfEvent>,
    selectedFilter: EbpfFilter,
    hideNoisy: Boolean,
    query: String,
    exportBanner: String?,
    onSelectFilter: (EbpfFilter) -> Unit,
    onToggleNoisy: (Boolean) -> Unit,
    onQueryChange: (String) -> Unit,
    onToggleStartStop: () -> Unit,
    onExportJson: () -> Unit,
    onDismissBanner: () -> Unit,
    onClear: () -> Unit,
    onRefreshRoot: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        PanelCard(borderColor = if (status.ready) AccentEmerald.copy(alpha = 0.5f) else BorderSubtle) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(s.ebpfTitle, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = when {
                            status.ready -> s.ebpfReadyFmt(status.loadedProgs, status.daemonPid, status.totalCaptured)
                            status.running -> s.ebpfLoading
                            else -> s.ebpfIdleDesc
                        },
                        fontFamily = MonoFont,
                        fontSize = 11.sp,
                        color = if (status.ready) AccentEmerald else TextSecondary
                    )
                }
                Spacer(Modifier.width(8.dp))
                if (rootInfo.granted) {
                    Button(
                        onClick = onToggleStartStop,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (status.running) AccentRose else AccentEmerald,
                            contentColor = BgDark
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = if (status.running) s.stopBtn else s.startBtn,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }
                } else {
                    Button(
                        onClick = onRefreshRoot,
                        colors = ButtonDefaults.buttonColors(containerColor = AccentAmber, contentColor = BgDark),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(s.grantRootBtn, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
            }

            if (status.error != null) {
                Spacer(Modifier.height(6.dp))
                Text(status.error, fontFamily = MonoFont, fontSize = 11.sp, color = AccentRose)
            }

            if (exportBanner != null) {
                Spacer(Modifier.height(6.dp))
                Surface(
                    onClick = onDismissBanner,
                    color = AccentCyan.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, AccentCyan.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "$exportBanner  (✕)",
                        fontFamily = MonoFont,
                        fontSize = 11.sp,
                        color = AccentCyan,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                EbpfFilter.entries.forEach { f ->
                    val label = when (f) {
                        EbpfFilter.ALL -> s.filterAll
                        EbpfFilter.DNS -> s.filterDns
                        EbpfFilter.UDP -> s.filterUdp
                        EbpfFilter.TCP -> s.filterTcp
                        EbpfFilter.EXEC -> s.filterExec
                        EbpfFilter.OPEN -> s.filterOpen
                    }
                    FilterChip(
                        selected = selectedFilter == f,
                        onClick = { onSelectFilter(f) },
                        label = { Text(label, fontSize = 11.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AccentEmerald.copy(alpha = 0.22f),
                            selectedLabelColor = AccentEmerald,
                            labelColor = TextSecondary
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = selectedFilter == f,
                            borderColor = BorderSubtle,
                            selectedBorderColor = AccentEmerald
                        )
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(
                        checked = hideNoisy,
                        onCheckedChange = onToggleNoisy,
                        enabled = !status.running
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = s.hideNoisyLabel,
                        fontSize = 11.sp,
                        color = if (status.running) TextSecondary else TextPrimary
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = onExportJson,
                        enabled = events.isNotEmpty(),
                        border = BorderStroke(1.dp, AccentCyan.copy(alpha = 0.55f)),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                    ) {
                        Text(s.exportJsonBtn, fontSize = 11.sp, color = AccentCyan)
                    }
                    OutlinedButton(
                        onClick = onClear,
                        border = BorderStroke(1.dp, BorderSubtle),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                    ) {
                        Text("${s.clearBtn} (${events.size})", fontSize = 11.sp, color = TextSecondary)
                    }
                }
            }

            Spacer(Modifier.height(6.dp))

            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                placeholder = { Text(s.searchPlaceholder, fontSize = 12.sp) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = AccentCyan,
                    unfocusedBorderColor = BorderSubtle,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary
                )
            )
        }

        Spacer(Modifier.height(10.dp))

        if (events.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = if (status.running) s.emptyEbpfRunning else s.emptyEbpfStopped,
                    color = TextSecondary,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(24.dp)
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(events, key = { it.seqId }) { ev ->
                    EbpfEventRow(ev)
                }
            }
        }
    }
}

@Composable
private fun EbpfEventRow(ev: EbpfEvent) {
    val badgeColor = when (ev.type) {
        EbpfEventType.DNS -> AccentViolet
        EbpfEventType.NET_UDP -> AccentAmber
        EbpfEventType.NET_TCP -> AccentCyan
        EbpfEventType.EXEC -> AccentRose
        EbpfEventType.OPENAT -> AccentEmerald
        EbpfEventType.UNKNOWN -> TextSecondary
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, BorderSubtle),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    StatusPill(text = ev.type.badge, color = badgeColor)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = ev.appLabel,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(6.dp))
                Text(ev.wallTime, fontFamily = MonoFont, fontSize = 10.sp, color = TextSecondary)
            }

            Spacer(Modifier.height(4.dp))

            Text(
                text = "${ev.packageName}  ·  comm=${ev.comm}  ·  pid=${ev.pid}  ·  uid=${ev.uid}",
                fontFamily = MonoFont,
                fontSize = 10.sp,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(Modifier.height(5.dp))

            when (ev.type) {
                EbpfEventType.DNS -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = ev.domain.ifBlank { "${ev.daddr}:${ev.dport}" },
                            fontFamily = MonoFont,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = AccentViolet,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "-> ${ev.daddr}:53 (${ev.bytes}B)",
                            fontFamily = MonoFont,
                            fontSize = 10.sp,
                            color = TextSecondary
                        )
                    }
                }
                EbpfEventType.NET_UDP -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${ev.family.uppercase()} -> ${ev.daddr}:${ev.dport}",
                            fontFamily = MonoFont,
                            fontSize = 11.sp,
                            color = AccentAmber,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.width(6.dp))
                        StatusPill(text = "${ev.bytes} B", color = AccentAmber)
                    }
                }
                EbpfEventType.NET_TCP -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${ev.saddr}:${ev.sport}  ->  ${ev.daddr}:${ev.dport}",
                            fontFamily = MonoFont,
                            fontSize = 11.sp,
                            color = AccentCyan,
                            modifier = Modifier.weight(1f),
                            maxLines = 2
                        )
                        Spacer(Modifier.width(6.dp))
                        val stColor = when (ev.newstate) {
                            "SYN_SENT" -> AccentAmber
                            "ESTABLISHED" -> AccentEmerald
                            else -> TextSecondary
                        }
                        StatusPill(text = ev.newstate, color = stColor)
                    }
                }
                else -> {
                    Text(
                        text = ev.path,
                        fontFamily = MonoFont,
                        fontSize = 11.sp,
                        color = if (ev.type == EbpfEventType.EXEC) AccentRose else TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/* ==================== TAB 3: LIVE TRAFFIC & PER-APP CHART ==================== */

@Composable
private fun TrafficTab(
    s: AppStrings,
    rootInfo: RootInfo,
    ebpfStatus: EbpfStatus,
    appStats: List<AppTrafficStat>,
    rateHistory: List<RateSample>,
    onToggleStartStop: () -> Unit,
    onExportJson: () -> Unit,
    onAppClicked: (AppTrafficStat) -> Unit
) {
    val totalTcp = appStats.sumOf { it.tcpCount }
    val totalDns = appStats.sumOf { it.dnsCount }
    val totalUdp = appStats.sumOf { it.udpCount }
    val totalUdpBytes = appStats.sumOf { it.udpBytes }
    val latestRate = rateHistory.lastOrNull()?.total ?: 0
    val peakRate = (rateHistory.maxOfOrNull { it.total } ?: 1).coerceAtLeast(1)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            PanelCard(borderColor = if (ebpfStatus.ready) AccentCyan.copy(alpha = 0.5f) else BorderSubtle) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(s.trafficOverviewTitle, style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "$latestRate ${s.eventsPerSecUnit} · peak $peakRate ${s.eventsPerSecUnit}",
                            fontFamily = MonoFont,
                            fontSize = 11.sp,
                            color = AccentCyan
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(
                            onClick = onExportJson,
                            enabled = appStats.isNotEmpty(),
                            border = BorderStroke(1.dp, AccentCyan.copy(alpha = 0.55f)),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text("JSON", fontSize = 11.sp, color = AccentCyan, fontWeight = FontWeight.Bold)
                        }
                        if (rootInfo.granted) {
                            Button(
                                onClick = onToggleStartStop,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (ebpfStatus.running) AccentRose else AccentEmerald,
                                    contentColor = BgDark
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = if (ebpfStatus.running) s.stopBtn else s.startBtn,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                // KPI Summary Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    KpiChip(s.kpiTcp, totalTcp.toString(), AccentCyan, Modifier.weight(1f))
                    KpiChip(s.kpiDns, totalDns.toString(), AccentViolet, Modifier.weight(1f))
                    KpiChip(s.kpiUdp, totalUdp.toString(), AccentAmber, Modifier.weight(1f))
                    KpiChip(s.kpiUdpBytes, formatBytes(totalUdpBytes), AccentEmerald, Modifier.weight(1f))
                }
            }
        }

        // Live 30s Sparkline Chart
        item {
            PanelCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(s.liveRateTitle, style = MaterialTheme.typography.titleMedium)
                    Text("$latestRate ${s.eventsPerSecUnit}", fontFamily = MonoFont, fontSize = 11.sp, color = AccentEmerald)
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    LegendDot(s.legendNetwork, AccentCyan)
                    LegendDot(s.legendSystem, AccentEmerald)
                }
                Spacer(Modifier.height(10.dp))
                LiveThroughputChart(
                    samples = rateHistory,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(110.dp)
                )
            }
        }

        // Per-App Stacked Traffic Bar Chart
        item {
            PanelCard {
                Text(s.topAppsTitle, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(2.dp))
                Text(s.tapAppToFilterHint, fontSize = 11.sp, color = TextSecondary)
                Spacer(Modifier.height(10.dp))

                if (appStats.isEmpty()) {
                    Text(s.noTrafficYet, fontSize = 12.sp, color = TextSecondary)
                } else {
                    val maxTotal = (appStats.maxOfOrNull { it.totalCount } ?: 1).coerceAtLeast(1)
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        appStats.forEach { stat ->
                            PerAppTrafficRow(
                                s = s,
                                stat = stat,
                                maxTotal = maxTotal,
                                onClick = { onAppClicked(stat) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveThroughputChart(samples: List<RateSample>, modifier: Modifier = Modifier) {
    val maxVal = (samples.maxOfOrNull { it.total } ?: 4).coerceAtLeast(4).toFloat()
    Canvas(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(BgDark)
            .padding(8.dp)
    ) {
        val w = size.width
        val h = size.height
        if (samples.size < 2 || w <= 0f || h <= 0f) return@Canvas

        // Horizontal subtle grid lines
        for (g in 1..3) {
            val y = h * (g / 4f)
            drawLine(
                color = BorderSubtle.copy(alpha = 0.45f),
                start = Offset(0f, y),
                end = Offset(w, y),
                strokeWidth = 1f
            )
        }

        val stepX = w / (samples.size - 1).toFloat()
        val sysPath = Path()
        val netPath = Path()

        samples.forEachIndexed { idx, sample ->
            val x = idx * stepX
            val totalY = h - (sample.total / maxVal) * (h - 6f)
            val netY = h - (sample.netEvents / maxVal) * (h - 6f)

            if (idx == 0) {
                sysPath.moveTo(x, totalY)
                netPath.moveTo(x, netY)
            } else {
                sysPath.lineTo(x, totalY)
                netPath.lineTo(x, netY)
            }

            // Stacked mini-bar for each second
            val barW = (stepX * 0.45f).coerceIn(2f, 8f)
            if (sample.total > 0) {
                val barH = (sample.total / maxVal) * (h - 6f)
                drawRoundRect(
                    color = AccentEmerald.copy(alpha = 0.25f),
                    topLeft = Offset(x - barW / 2f, h - barH),
                    size = Size(barW, barH),
                    cornerRadius = CornerRadius(2f, 2f)
                )
            }
            if (sample.netEvents > 0) {
                val netH = (sample.netEvents / maxVal) * (h - 6f)
                drawRoundRect(
                    color = AccentCyan.copy(alpha = 0.5f),
                    topLeft = Offset(x - barW / 2f, h - netH),
                    size = Size(barW, netH),
                    cornerRadius = CornerRadius(2f, 2f)
                )
            }
        }

        drawPath(sysPath, color = AccentEmerald, style = Stroke(width = 2.5f, cap = StrokeCap.Round))
        drawPath(netPath, color = AccentCyan, style = Stroke(width = 2.5f, cap = StrokeCap.Round))
    }
}

@Composable
private fun PerAppTrafficRow(
    s: AppStrings,
    stat: AppTrafficStat,
    maxTotal: Int,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(SurfaceElevated)
            .clickable(onClick = onClick)
            .padding(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stat.appLabel,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${stat.packageName} · UID ${stat.uid}",
                    fontFamily = MonoFont,
                    fontSize = 10.sp,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = "${stat.totalCount}",
                fontFamily = MonoFont,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                color = AccentCyan
            )
        }

        Spacer(Modifier.height(6.dp))

        // Stacked proportional bar (TCP cyan | DNS violet | UDP amber | File+Exec emerald)
        val totalRatio = (stat.totalCount.toFloat() / maxTotal).coerceIn(0.04f, 1f)
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(BgDark)
        ) {
            val fullW = size.width * totalRatio
            val t = stat.totalCount.coerceAtLeast(1).toFloat()
            var cursor = 0f

            fun drawSeg(count: Int, color: Color) {
                if (count <= 0) return
                val segW = fullW * (count / t)
                drawRect(color = color, topLeft = Offset(cursor, 0f), size = Size(segW, size.height))
                cursor += segW
            }

            drawSeg(stat.tcpCount, AccentCyan)
            drawSeg(stat.dnsCount, AccentViolet)
            drawSeg(stat.udpCount, AccentAmber)
            drawSeg(stat.execCount + stat.openCount, AccentEmerald)
        }

        Spacer(Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (stat.tcpCount > 0) MiniCount("TCP", stat.tcpCount, AccentCyan)
            if (stat.dnsCount > 0) MiniCount("DNS", stat.dnsCount, AccentViolet)
            if (stat.udpCount > 0) MiniCount("UDP", stat.udpCount, AccentAmber)
            if (stat.execCount > 0) MiniCount("EXEC", stat.execCount, AccentRose)
            if (stat.openCount > 0) MiniCount("OPEN", stat.openCount, AccentEmerald)
            if (stat.udpBytes > 0) {
                Text(
                    text = formatBytes(stat.udpBytes),
                    fontFamily = MonoFont,
                    fontSize = 10.sp,
                    color = TextSecondary
                )
            }
        }

        if (stat.recentDomains.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = "${s.recentDnsPrefix} ${stat.recentDomains.joinToString(", ")}",
                fontFamily = MonoFont,
                fontSize = 10.sp,
                color = AccentViolet,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/* ==================== TAB 4: PROCESSES & SYSTEM BPF ==================== */

@Composable
private fun ProcessesTab(
    s: AppStrings,
    rootInfo: RootInfo,
    processes: List<ProcessEntry>,
    systemBpfPins: List<String>,
    onRefresh: () -> Unit
) {
    var showBpfPins by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !showBpfPins,
                    onClick = { showBpfPins = false },
                    label = { Text("${s.processesChip} (${processes.size})", fontSize = 12.sp) }
                )
                FilterChip(
                    selected = showBpfPins,
                    onClick = { showBpfPins = true },
                    label = { Text("/sys/fs/bpf (${systemBpfPins.size})", fontSize = 12.sp) }
                )
            }
            OutlinedButton(
                onClick = onRefresh,
                enabled = rootInfo.granted,
                border = BorderStroke(1.dp, BorderSubtle),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
            ) {
                Text(s.refreshBtn, fontSize = 12.sp, color = TextPrimary)
            }
        }

        Spacer(Modifier.height(10.dp))

        if (!rootInfo.granted) {
            Text(s.rootNeededForProc, color = TextSecondary)
        } else if (!showBpfPins) {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(processes, key = { it.pid }) { p ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                        border = BorderStroke(1.dp, BorderSubtle),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = p.appLabel,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${p.name} · PID ${p.pid} · UID ${p.uid}",
                                    fontFamily = MonoFont,
                                    fontSize = 10.sp,
                                    color = TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "${p.rssKb / 1024} MB",
                                fontFamily = MonoFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                color = AccentCyan
                            )
                        }
                    }
                }
            }
        } else {
            PanelCard {
                Text(s.bpfPinsTitle, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(s.bpfPinsDesc, fontSize = 11.sp, color = TextSecondary)
                Spacer(Modifier.height(8.dp))
                HorizontalDivider(color = BorderSubtle)
                Spacer(Modifier.height(8.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(systemBpfPins) { pin ->
                        val col = when {
                            pin.startsWith("prog_") -> AccentEmerald
                            pin.startsWith("map_") -> AccentCyan
                            else -> AccentAmber
                        }
                        Text(pin, fontFamily = MonoFont, fontSize = 11.sp, color = col)
                    }
                }
            }
        }
    }
}

/* ==================== SHARED COMPONENTS ==================== */

@Composable
private fun PanelCard(
    modifier: Modifier = Modifier,
    borderColor: Color = BorderSubtle,
    content: @Composable () -> Unit
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, borderColor),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            content()
        }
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
private fun KpiChip(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(SurfaceElevated)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(value, fontFamily = MonoFont, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = color)
        Spacer(Modifier.height(2.dp))
        Text(label, fontSize = 10.sp, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun LegendDot(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(5.dp))
        Text(label, fontSize = 11.sp, color = TextSecondary)
    }
}

@Composable
private fun MiniCount(label: String, count: Int, color: Color) {
    Text("$label:$count", fontFamily = MonoFont, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = color)
}

@Composable
private fun MetricLine(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 1.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, fontSize = 11.sp, color = TextSecondary)
        Text(value, fontFamily = MonoFont, fontSize = 11.sp, color = TextPrimary)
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

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1_048_576L -> String.format(Locale.US, "%.1f MB", bytes / 1_048_576f)
    bytes >= 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024f)
    else -> "${bytes} B"
}

package dev.husoelrey.kernelsight.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.husoelrey.kernelsight.data.EbpfEvent
import dev.husoelrey.kernelsight.data.EbpfEventType
import dev.husoelrey.kernelsight.data.EbpfStatus
import dev.husoelrey.kernelsight.service.CountrySummary
import dev.husoelrey.kernelsight.service.ServerSummary
import dev.husoelrey.kernelsight.service.TargetSession
import dev.husoelrey.kernelsight.ui.AppStrings
import dev.husoelrey.kernelsight.ui.components.AnimatedNumber
import dev.husoelrey.kernelsight.ui.components.AppIcon
import dev.husoelrey.kernelsight.ui.components.DetailRow
import dev.husoelrey.kernelsight.ui.components.ExpandableCard
import dev.husoelrey.kernelsight.ui.components.ExpressiveCard
import dev.husoelrey.kernelsight.ui.components.FloatingNavClearance
import dev.husoelrey.kernelsight.ui.components.NoticeCard
import dev.husoelrey.kernelsight.ui.components.NoticeTone
import dev.husoelrey.kernelsight.ui.components.PrimaryActionButton
import dev.husoelrey.kernelsight.ui.components.ScreenHeader
import dev.husoelrey.kernelsight.ui.components.ScreenPadding
import dev.husoelrey.kernelsight.ui.components.SealBadge
import dev.husoelrey.kernelsight.ui.components.SecondaryActionButton
import dev.husoelrey.kernelsight.ui.components.SegmentedToggleRow
import dev.husoelrey.kernelsight.ui.components.ShareBar
import dev.husoelrey.kernelsight.ui.components.StatChip
import dev.husoelrey.kernelsight.ui.components.StatusBadge
import dev.husoelrey.kernelsight.ui.components.WavyRing
import dev.husoelrey.kernelsight.ui.components.entrance
import dev.husoelrey.kernelsight.ui.theme.LocalStatusColors
import dev.husoelrey.kernelsight.ui.theme.MonoFont
import kotlin.math.roundToInt

@Composable
fun InspectorScreen(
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

    if (!hasSession) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = ScreenPadding,
                    end = ScreenPadding,
                    top = ScreenPadding,
                    bottom = FloatingNavClearance
                ),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .entrance(0),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SealBadge(
                    icon = Icons.Rounded.Radar,
                    size = 88.dp,
                    container = MaterialTheme.colorScheme.primaryContainer,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = s.noSessionTitle,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = s.noSessionBody,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(8.dp))
                PrimaryActionButton(
                    text = s.chooseAppBtn,
                    onClick = onPickAnotherApp,
                    icon = Icons.Rounded.Apps
                )
            }
        }
        return
    }

    val statusColors = LocalStatusColors.current
    var subView by rememberSaveable { mutableIntStateOf(0) }
    var showFiles by rememberSaveable { mutableStateOf(false) }
    var showRaw by rememberSaveable { mutableStateOf(false) }

    val realCountryCount = remember(countries) {
        countries.count { !it.isLocal && it.countryKey != "RESOLVING" && it.countryKey != "UNKNOWN" }
    }
    val totalRequests = remember(servers) { servers.sumOf { it.hitCount } }
    val countryHitSum = remember(countries) { countries.sumOf { it.hitCount } }
    val topCountry = remember(countries) { countries.maxByOrNull { it.hitCount } }
    val topShare = if (topCountry != null && countryHitSum > 0) {
        (topCountry.hitCount.toFloat() / countryHitSum.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val topPercent = (topShare * 100f).roundToInt()

    val targetApp = target.app
    val targetIcon = remember(targetApp?.packageName) {
        targetApp?.let { iconProvider(it.packageName) }
    }

    val fileEvents = remember(events) {
        events.filter { it.type == EbpfEventType.OPENAT || it.type == EbpfEventType.EXEC }
            .distinctBy { "${it.type}:${it.path}" }
    }
    val recentEvents = remember(events) { events.take(40) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = ScreenPadding,
            end = ScreenPadding,
            top = 8.dp,
            bottom = FloatingNavClearance
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item(key = "header") {
            ScreenHeader(
                title = targetApp?.label ?: s.allDeviceLabel,
                overline = if (status.running) s.statusListening else s.statusPaused,
                trailing = if (targetApp != null) {
                    {
                        AppIcon(
                            icon = targetIcon,
                            fallbackLetter = targetApp.label.take(1).uppercase()
                        )
                    }
                } else {
                    null
                },
                modifier = Modifier.entrance(0)
            )
        }

        item(key = "hero") {
            ExpressiveCard(modifier = Modifier.entrance(1)) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    WavyRing(
                        progress = topShare,
                        active = status.running
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            AnimatedNumber(
                                text = totalRequests.toString(),
                                style = MaterialTheme.typography.displayMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = s.statRequests,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (topCountry != null && countryHitSum > 0) {
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = "${topCountry.flag} ${localizedCountryName(s, topCountry)} · ${s.percentFmt(topPercent)}",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    }

                    Spacer(Modifier.height(18.dp))

                    if (status.running) {
                        SecondaryActionButton(
                            text = s.stopBtn,
                            onClick = onStop,
                            icon = Icons.Rounded.Stop,
                            danger = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        PrimaryActionButton(
                            text = s.resumeBtn,
                            onClick = onResume,
                            icon = Icons.Rounded.PlayArrow,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    status.error?.let { errorText ->
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = errorText,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFont),
                            color = statusColors.danger,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        item(key = "stats") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .entrance(2),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                StatChip(
                    icon = Icons.Rounded.Public,
                    value = realCountryCount.toString(),
                    label = s.statCountries,
                    container = MaterialTheme.colorScheme.primaryContainer,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.weight(1f)
                )
                StatChip(
                    icon = Icons.Rounded.Dns,
                    value = servers.size.toString(),
                    label = s.statServers,
                    container = MaterialTheme.colorScheme.tertiaryContainer,
                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item(key = "actions") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .entrance(3),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (targetApp?.hasLauncher == true) {
                    SecondaryActionButton(
                        text = s.openTargetAppBtn,
                        onClick = onOpenTargetApp,
                        icon = Icons.AutoMirrored.Rounded.OpenInNew,
                        modifier = Modifier.weight(1f)
                    )
                }
                SecondaryActionButton(
                    text = s.exportJsonBtn,
                    onClick = onExportJson,
                    enabled = servers.isNotEmpty() || events.isNotEmpty(),
                    icon = Icons.Rounded.Download,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        if (exportBanner != null) {
            item(key = "export_banner") {
                NoticeCard(
                    tone = NoticeTone.INFO,
                    icon = Icons.Rounded.Info,
                    title = exportBanner,
                    onClick = onDismissBanner,
                    trailing = {
                        IconButton(onClick = onDismissBanner) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = s.closeBtn,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                )
            }
        }

        item(key = "subview_toggle") {
            SegmentedToggleRow(
                options = listOf(s.viewCountries, s.viewServers, s.viewDetails),
                selectedIndex = subView,
                onSelect = { subView = it }
            )
        }

        if (servers.isEmpty() && subView != 2) {
            item(key = "waiting") {
                ExpressiveCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        SealBadge(
                            icon = Icons.Rounded.Sensors,
                            container = MaterialTheme.colorScheme.secondaryContainer,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = s.waitingTrafficTitle,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = s.waitingTrafficBody,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        } else {
            when (subView) {
                0 -> {
                    item(key = "hint_countries") {
                        Text(
                            text = s.tapToExpandHint,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    items(countries, key = { "country_${it.countryKey}" }) { country ->
                        val share = if (countryHitSum > 0) {
                            (country.hitCount.toFloat() / countryHitSum.toFloat()).coerceIn(0f, 1f)
                        } else {
                            0f
                        }
                        CountryCard(
                            s = s,
                            country = country,
                            share = share
                        )
                    }
                }
                1 -> {
                    item(key = "hint_servers") {
                        Text(
                            text = s.tapToExpandHint,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    items(servers, key = { "server_${it.key}" }) { srv ->
                        ServerCard(s = s, srv = srv)
                    }
                }
                2 -> {
                    item(key = "details_files") {
                        ExpandableCard(
                            icon = Icons.Rounded.Description,
                            title = s.filesAndExecsTitle,
                            summary = fileEvents.size.toString(),
                            expanded = showFiles,
                            onToggle = { showFiles = !showFiles }
                        ) {
                            if (fileEvents.isEmpty()) {
                                Text(
                                    text = s.noFilesCaptured,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    shape = RoundedCornerShape(18.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    // Bounded and lazy: this list can hold 200 rows and changes while listening
                                    LazyColumn(
                                        modifier = Modifier.heightIn(max = 420.dp),
                                        contentPadding = PaddingValues(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        items(fileEvents, key = { "${it.type}:${it.path}" }) { ev ->
                                            Text(
                                                text = if (ev.type == EbpfEventType.EXEC) "[${ev.type.badge}] ${ev.path}" else ev.path,
                                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFont),
                                                color = if (ev.type == EbpfEventType.EXEC) {
                                                    statusColors.warn
                                                } else {
                                                    MaterialTheme.colorScheme.onSurface
                                                },
                                                maxLines = 1,
                                                overflow = TextOverflow.StartEllipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item(key = "details_raw") {
                        ExpandableCard(
                            icon = Icons.Rounded.Terminal,
                            title = s.showRawLogsLabel,
                            summary = events.size.toString(),
                            expanded = showRaw,
                            onToggle = { showRaw = !showRaw }
                        ) {
                            if (recentEvents.isEmpty()) {
                                Text(
                                    text = s.waitingTrafficTitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    shape = RoundedCornerShape(18.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        recentEvents.forEach { ev ->
                                            val targetStr = when (ev.type) {
                                                EbpfEventType.DNS -> ev.domain.ifBlank { "${ev.daddr}:53" }
                                                EbpfEventType.NET_TCP, EbpfEventType.NET_UDP -> "${ev.daddr}:${ev.dport} ${ev.newstate}"
                                                else -> ev.path
                                            }
                                            Text(
                                                text = "${ev.wallTime} [${ev.type.badge}] ${ev.comm}: $targetStr",
                                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFont),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.MiddleEllipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item(key = "details_clear") {
                        SecondaryActionButton(
                            text = s.clearBtn,
                            onClick = onClear,
                            icon = Icons.Rounded.DeleteOutline,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CountryCard(
    s: AppStrings,
    country: CountrySummary,
    share: Float
) {
    var expanded by rememberSaveable(country.countryKey) { mutableStateOf(false) }
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "countryChevron"
    )
    val displayName = localizedCountryName(s, country)

    ExpressiveCard(onClick = { expanded = !expanded }) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = country.flag,
                style = MaterialTheme.typography.headlineSmall
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = displayName,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                if (country.orgs.isNotEmpty()) {
                    Text(
                        text = country.orgs.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                } else {
                    Text(
                        text = "${country.serverCount} ${s.serversUnit}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = country.hitCount.toString(),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "${country.serverCount} ${s.serversUnit}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                imageVector = Icons.Rounded.ExpandMore,
                contentDescription = if (expanded) s.collapseLabel else s.expandLabel,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.rotate(chevronRotation)
            )
        }

        Spacer(Modifier.height(12.dp))
        ShareBar(
            fraction = share,
            modifier = Modifier.fillMaxWidth()
        )

        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier.padding(top = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                country.servers.forEach { srv ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = srv.displayHost,
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFont),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = buildString {
                                        append("${srv.protocol} · ${srv.ip}:${srv.port}")
                                        if (srv.intel.city.isNotBlank()) append(" · ${srv.intel.city}")
                                    },
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFont),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = "${srv.hitCount}×",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ServerCard(
    s: AppStrings,
    srv: ServerSummary
) {
    val statusColors = LocalStatusColors.current
    var expanded by rememberSaveable(srv.key) { mutableStateOf(false) }
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "serverChevron"
    )
    val protoColor = when (srv.protocol) {
        "DNS" -> statusColors.purple
        "UDP" -> statusColors.warn
        else -> statusColors.info
    }

    ExpressiveCard(onClick = { expanded = !expanded }) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = srv.intel.flag,
                style = MaterialTheme.typography.titleLarge
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = srv.displayHost,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFont),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = buildString {
                        if (srv.intel.org.isNotBlank()) append("${srv.intel.org} · ")
                        append(srv.intel.country.ifBlank { s.resolvingLabel })
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.Rounded.ExpandMore,
                contentDescription = if (expanded) s.collapseLabel else s.expandLabel,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.rotate(chevronRotation)
            )
        }

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            StatusBadge(
                text = "${srv.protocol} :${srv.port}",
                color = protoColor
            )
            Text(
                text = "${srv.hitCount}×",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
        }

        AnimatedVisibility(visible = expanded) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 14.dp)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DetailRow("IP", "${srv.ip}:${srv.port}")
                    if (srv.intel.hostname.isNotBlank()) {
                        DetailRow("rDNS", srv.intel.hostname)
                    }
                    if (srv.intel.city.isNotBlank()) {
                        DetailRow(s.detailLocation, "${srv.intel.city}, ${srv.intel.country}")
                    }
                    if (srv.intel.org.isNotBlank()) {
                        DetailRow(s.detailOrg, srv.intel.org)
                    }
                    if (srv.lastState.isNotBlank()) {
                        DetailRow(s.detailTcpState, srv.lastState)
                    }
                    if (srv.bytes > 0) {
                        DetailRow(s.detailUdpBytes, "${srv.bytes} B")
                    }
                    DetailRow(s.detailLastSeen, srv.lastSeen)
                    if (srv.apps.isNotEmpty()) {
                        DetailRow(s.detailApp, srv.apps.joinToString(", "))
                    }
                }
            }
        }
    }
}

private fun localizedCountryName(s: AppStrings, country: CountrySummary): String = when (country.countryKey) {
    "LOCAL" -> s.localNetworkLabel
    "RESOLVING" -> s.resolvingLabel
    else -> country.countryName
}

package dev.husoelrey.kernelsight.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DataSaverOn
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.husoelrey.kernelsight.data.ActiveNetworkType
import dev.husoelrey.kernelsight.data.AppGuardLiveStat
import dev.husoelrey.kernelsight.data.AppGuardRule
import dev.husoelrey.kernelsight.data.DeviceDownloadLimits
import dev.husoelrey.kernelsight.data.GuardProfile
import dev.husoelrey.kernelsight.data.GuardRuntimeStatus
import dev.husoelrey.kernelsight.data.PrivateDnsEntry
import dev.husoelrey.kernelsight.data.PrivateDnsManager
import dev.husoelrey.kernelsight.data.PrivateDnsMode
import dev.husoelrey.kernelsight.data.PrivateDnsSystemStatus
import dev.husoelrey.kernelsight.data.RootInfo
import dev.husoelrey.kernelsight.ui.AppStrings
import dev.husoelrey.kernelsight.ui.components.AnimatedNumber
import dev.husoelrey.kernelsight.ui.components.AppIcon
import dev.husoelrey.kernelsight.ui.components.ChoicePill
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
import dev.husoelrey.kernelsight.ui.components.SectionHeader
import dev.husoelrey.kernelsight.ui.components.ShareBar
import dev.husoelrey.kernelsight.ui.components.StatChip
import dev.husoelrey.kernelsight.ui.components.StatusBadge
import dev.husoelrey.kernelsight.ui.components.WavyRing
import dev.husoelrey.kernelsight.ui.components.entrance
import dev.husoelrey.kernelsight.ui.theme.LocalStatusColors
import dev.husoelrey.kernelsight.ui.theme.MonoFont
import kotlin.math.roundToInt

private const val BRAND_NAME = "KernelSight"

@Composable
fun GuardScreen(
    s: AppStrings,
    rootInfo: RootInfo,
    status: GuardRuntimeStatus,
    profiles: List<GuardProfile>,
    activeProfileId: String,
    rules: List<AppGuardRule>,
    deviceLimits: DeviceDownloadLimits,
    liveStats: Map<Int, AppGuardLiveStat>,
    privateDnsEntries: List<PrivateDnsEntry>,
    privateDnsStatus: PrivateDnsSystemStatus,
    privateDnsBusy: Boolean,
    privateDnsError: String?,
    iconProvider: (String) -> ImageBitmap?,
    onToggleGuard: (Boolean) -> Unit,
    onSelectProfile: (String) -> Unit,
    onCreateProfile: (name: String, copyFromCurrent: Boolean) -> Unit,
    onRenameProfile: (id: String, name: String) -> Unit,
    onDuplicateProfile: (id: String) -> Unit,
    onUpdateProfileDns: (id: String, dnsId: String?) -> Unit,
    onDeleteProfile: (id: String) -> Unit,
    onSaveDeviceLimits: (DeviceDownloadLimits) -> Unit,
    onApplyPrivateDns: (PrivateDnsEntry) -> Unit,
    onRefreshPrivateDns: () -> Unit,
    onAddCustomPrivateDns: (label: String, hostname: String) -> Boolean,
    onRemoveCustomPrivateDns: (id: String) -> Unit,
    onAddRuleClicked: () -> Unit,
    onEditRule: (AppGuardRule) -> Unit,
    onCheckRoot: () -> Unit
) {
    val totalSavedBytes = liveStats.values.sumOf { it.bgDroppedBytes + it.throttledBytes }
    val totalPassedBytes = liveStats.values.sumOf { it.passedBytes }
    val totalTrafficBytes = totalSavedBytes + totalPassedBytes
    val savedProgress = if (totalTrafficBytes > 0L) {
        (totalSavedBytes.toDouble() / totalTrafficBytes.toDouble()).toFloat().coerceIn(0f, 1f)
    } else {
        0f
    }
    val savedPercent = (savedProgress * 100f).roundToInt()

    val activeProfile = profiles.firstOrNull { it.id == activeProfileId } ?: profiles.firstOrNull()
    val matchedDns = PrivateDnsManager.findMatchingEntry(privateDnsEntries, privateDnsStatus)
    val dnsShortState = when (privateDnsStatus.mode) {
        PrivateDnsMode.OFF -> s.privateDnsStatusOff
        PrivateDnsMode.AUTO -> s.privateDnsStatusAuto.substringBefore(" (")
        PrivateDnsMode.HOSTNAME -> matchedDns?.label
            ?: privateDnsStatus.specifier.ifBlank { "DoT" }
    }

    var showCreateProfileSheet by remember { mutableStateOf(false) }
    var manageProfileTarget by remember { mutableStateOf<GuardProfile?>(null) }
    var showAddDnsSheet by remember { mutableStateOf(false) }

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
                title = BRAND_NAME,
                overline = activeProfile?.name,
                modifier = Modifier.entrance(0)
            )
        }

        if (!rootInfo.granted) {
            item(key = "root_notice") {
                NoticeCard(
                    tone = NoticeTone.WARNING,
                    icon = Icons.Rounded.AdminPanelSettings,
                    title = s.rootBannerTitle,
                    body = s.rootBannerBody,
                    actionLabel = s.checkRootBtn,
                    onAction = onCheckRoot
                )
            }
        }

        status.error?.takeIf { it.isNotBlank() }?.let { err ->
            item(key = "status_error") {
                NoticeCard(
                    tone = NoticeTone.ERROR,
                    icon = Icons.Rounded.ErrorOutline,
                    title = err
                )
            }
        }

        item(key = "hero") {
            GuardHeroCard(
                s = s,
                status = status,
                rootGranted = rootInfo.granted,
                savedBytes = totalSavedBytes,
                savedProgress = savedProgress,
                savedPercent = savedPercent,
                onToggleGuard = onToggleGuard,
                modifier = Modifier.entrance(1)
            )
        }

        item(key = "stats") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Max)
                    .entrance(2),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                StatChip(
                    icon = Icons.Rounded.Shield,
                    value = rules.size.toString(),
                    label = s.guardProtectedApps,
                    container = MaterialTheme.colorScheme.primaryContainer,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
                StatChip(
                    icon = Icons.Rounded.DataSaverOn,
                    value = s.percentFmt(savedPercent),
                    label = s.guardSavedData,
                    container = MaterialTheme.colorScheme.tertiaryContainer,
                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
                StatChip(
                    icon = Icons.Rounded.Dns,
                    value = dnsShortState,
                    label = s.privateDnsTitle.substringBefore(" ("),
                    container = MaterialTheme.colorScheme.secondaryContainer,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
            }
        }

        item(key = "profiles") {
            GuardProfilesSection(
                s = s,
                profiles = profiles,
                activeProfileId = activeProfileId,
                onSelectProfile = onSelectProfile,
                onManageProfile = { manageProfileTarget = it },
                onNewProfile = { showCreateProfileSheet = true },
                modifier = Modifier.entrance(3)
            )
        }

        item(key = "device_limits") {
            DeviceDownloadLimitsSection(
                s = s,
                activeProfileId = activeProfileId,
                limits = deviceLimits,
                onSave = onSaveDeviceLimits,
                modifier = Modifier.entrance(4)
            )
        }

        item(key = "private_dns") {
            PrivateDnsSection(
                s = s,
                rootGranted = rootInfo.granted,
                entries = privateDnsEntries,
                status = privateDnsStatus,
                matchedEntry = matchedDns,
                busy = privateDnsBusy,
                error = privateDnsError,
                onApply = onApplyPrivateDns,
                onRefresh = onRefreshPrivateDns,
                onAddCustom = { showAddDnsSheet = true },
                onRemoveCustom = onRemoveCustomPrivateDns,
                modifier = Modifier.entrance(5)
            )
        }

        item(key = "rules_header") {
            SectionHeader(
                title = s.guardRulesSection,
                trailing = {
                    FilledTonalIconButton(
                        onClick = onAddRuleClicked,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = s.guardAddRuleBtn
                        )
                    }
                }
            )
        }

        if (rules.isEmpty()) {
            item(key = "rules_empty") {
                GuardEmptyRulesCard(
                    s = s,
                    onAddRuleClicked = onAddRuleClicked
                )
            }
        } else {
            items(rules, key = { it.uid }) { rule ->
                val icon = remember(rule.packageName) { iconProvider(rule.packageName) }
                val stat = liveStats[rule.uid]
                val isFg = status.active && status.foregroundUid == rule.uid
                GuardRuleCard(
                    s = s,
                    rule = rule,
                    icon = icon,
                    stat = stat,
                    isInForeground = isFg,
                    guardActive = status.active,
                    activeNetwork = status.activeNetwork,
                    onClick = { onEditRule(rule) }
                )
            }

            item(key = "add_rule_footer") {
                SecondaryActionButton(
                    text = s.guardAddRuleBtn,
                    onClick = onAddRuleClicked,
                    icon = Icons.Rounded.Add,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }

    if (showCreateProfileSheet) {
        CreateProfileSheet(
            s = s,
            onDismiss = { showCreateProfileSheet = false },
            onCreate = { name, copyFromCurrent ->
                onCreateProfile(name, copyFromCurrent)
                showCreateProfileSheet = false
            }
        )
    }

    manageProfileTarget?.let { target ->
        val latest = profiles.firstOrNull { it.id == target.id } ?: target
        ManageProfileSheet(
            s = s,
            profile = latest,
            canDelete = profiles.size > 1,
            dnsEntries = privateDnsEntries,
            onDismiss = { manageProfileTarget = null },
            onRename = { newName ->
                onRenameProfile(latest.id, newName)
                manageProfileTarget = null
            },
            onDuplicate = {
                onDuplicateProfile(latest.id)
                manageProfileTarget = null
            },
            onUpdateDns = { dnsId ->
                onUpdateProfileDns(latest.id, dnsId)
            },
            onDelete = {
                onDeleteProfile(latest.id)
                manageProfileTarget = null
            }
        )
    }

    if (showAddDnsSheet) {
        AddCustomDnsSheet(
            s = s,
            onDismiss = { showAddDnsSheet = false },
            onAdd = { label, host ->
                if (onAddCustomPrivateDns(label, host)) {
                    showAddDnsSheet = false
                }
            }
        )
    }
}

@Composable
private fun GuardHeroCard(
    s: AppStrings,
    status: GuardRuntimeStatus,
    rootGranted: Boolean,
    savedBytes: Long,
    savedProgress: Float,
    savedPercent: Int,
    onToggleGuard: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val captionText = when {
        status.active && status.foregroundAppLabel.isNotBlank() -> {
            val netTag = when (status.activeNetwork) {
                ActiveNetworkType.WIFI -> " · ${s.guardBadgeWifiShort}"
                ActiveNetworkType.CELLULAR -> " · ${s.guardBadgeMobileShort}"
                ActiveNetworkType.UNKNOWN -> ""
            }
            "${s.guardScreenAppFmt(status.foregroundAppLabel)}$netTag"
        }
        savedBytes > 0L -> s.guardRingCaption(s.percentFmt(savedPercent))
        else -> s.guardRingIdle
    }

    val formattedSaved = formatDataSize(savedBytes)
    val spaceIdx = formattedSaved.lastIndexOf(' ')
    val savedValue = if (spaceIdx > 0) formattedSaved.substring(0, spaceIdx) else formattedSaved
    val savedUnit = if (spaceIdx > 0) formattedSaved.substring(spaceIdx + 1) else ""

    ExpressiveCard(modifier = modifier) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            WavyRing(
                progress = savedProgress,
                active = status.active
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        AnimatedNumber(
                            text = savedValue,
                            style = MaterialTheme.typography.displaySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (savedUnit.isNotEmpty()) {
                            Text(
                                text = savedUnit,
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(bottom = 4.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = s.guardSavedData,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            Text(
                text = if (status.active) s.guardActiveLabel else s.guardOffLabel,
                style = MaterialTheme.typography.titleLarge,
                color = if (status.active) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                textAlign = TextAlign.Center
            )

            Spacer(Modifier.height(4.dp))

            Text(
                text = captionText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(Modifier.height(20.dp))

            if (status.active) {
                SecondaryActionButton(
                    text = s.guardTurnOff,
                    onClick = { onToggleGuard(false) },
                    enabled = rootGranted,
                    icon = Icons.Rounded.PowerSettingsNew,
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                PrimaryActionButton(
                    text = s.guardTurnOn,
                    onClick = { onToggleGuard(true) },
                    enabled = rootGranted,
                    icon = Icons.Rounded.PowerSettingsNew,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun GuardProfilesSection(
    s: AppStrings,
    profiles: List<GuardProfile>,
    activeProfileId: String,
    onSelectProfile: (String) -> Unit,
    onManageProfile: (GuardProfile) -> Unit,
    onNewProfile: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        SectionHeader(title = s.guardProfilesLabel)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            profiles.forEach { profile ->
                val selected = profile.id == activeProfileId
                ChoicePill(
                    label = profile.name,
                    selected = selected,
                    onClick = {
                        if (selected) {
                            onManageProfile(profile)
                        } else {
                            onSelectProfile(profile.id)
                        }
                    },
                    trailing = if (selected) {
                        {
                            Icon(
                                imageVector = Icons.Rounded.Settings,
                                contentDescription = s.guardProfileManage,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    } else null
                )
            }
            ChoicePill(
                label = s.guardNewProfileChip.removePrefix("+").trim(),
                selected = false,
                onClick = onNewProfile,
                leadingIcon = Icons.Rounded.Add
            )
        }
    }
}

@Composable
private fun DeviceDownloadLimitsSection(
    s: AppStrings,
    activeProfileId: String,
    limits: DeviceDownloadLimits,
    onSave: (DeviceDownloadLimits) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var wifi by rememberSaveable(activeProfileId, limits.wifiMbps) { mutableStateOf(limits.wifiMbps.toString()) }
    var mobile by rememberSaveable(activeProfileId, limits.mobileMbps) { mutableStateOf(limits.mobileMbps.toString()) }

    val validRange = 0..DeviceDownloadLimits.MAX_MBPS
    val wifiRate = wifi.toIntOrNull()?.takeIf { it in validRange }
    val mobileRate = mobile.toIntOrNull()?.takeIf { it in validRange }
    val edited = if (wifiRate != null && mobileRate != null) DeviceDownloadLimits(wifiRate, mobileRate) else null

    val wifiLabel = if (limits.wifiMbps > 0) "${limits.wifiMbps} Mbps" else s.guardUnlimited
    val mobileLabel = if (limits.mobileMbps > 0) "${limits.mobileMbps} Mbps" else s.guardUnlimited

    ExpandableCard(
        icon = Icons.Rounded.Speed,
        title = s.guardDeviceLimitsTitle,
        summary = s.guardDeviceLimitsSummary(wifiLabel, mobileLabel),
        expanded = expanded,
        onToggle = { expanded = !expanded },
        modifier = modifier
    ) {
        Text(
            text = s.guardDeviceLimitsHint,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedTextField(
                value = wifi,
                onValueChange = { if (it.length <= 3 && it.all(Char::isDigit)) wifi = it },
                modifier = Modifier.weight(1f),
                label = {
                    Text(
                        text = s.guardDeviceWifiLimit,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                singleLine = true,
                shape = RoundedCornerShape(18.dp),
                isError = wifiRate == null && wifi.isNotEmpty(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
            )
            OutlinedTextField(
                value = mobile,
                onValueChange = { if (it.length <= 3 && it.all(Char::isDigit)) mobile = it },
                modifier = Modifier.weight(1f),
                label = {
                    Text(
                        text = s.guardDeviceMobileLimit,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                singleLine = true,
                shape = RoundedCornerShape(18.dp),
                isError = mobileRate == null && mobile.isNotEmpty(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
            )
        }
        Spacer(Modifier.height(12.dp))
        PrimaryActionButton(
            text = s.guardDeviceLimitsSave,
            onClick = { edited?.let(onSave) },
            enabled = edited != null && edited != limits,
            icon = Icons.Rounded.Check,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun PrivateDnsSection(
    s: AppStrings,
    rootGranted: Boolean,
    entries: List<PrivateDnsEntry>,
    status: PrivateDnsSystemStatus,
    matchedEntry: PrivateDnsEntry?,
    busy: Boolean,
    error: String?,
    onApply: (PrivateDnsEntry) -> Unit,
    onRefresh: () -> Unit,
    onAddCustom: () -> Unit,
    onRemoveCustom: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by rememberSaveable { mutableStateOf(false) }

    val summary = when (status.mode) {
        PrivateDnsMode.OFF -> s.privateDnsStatusOff
        PrivateDnsMode.AUTO -> s.privateDnsStatusAuto
        PrivateDnsMode.HOSTNAME -> matchedEntry?.label ?: status.specifier.ifBlank { "DoT" }
    }

    ExpandableCard(
        icon = Icons.Rounded.Dns,
        title = s.privateDnsTitle,
        summary = summary,
        expanded = expanded,
        onToggle = { expanded = !expanded },
        modifier = modifier
    ) {
        Text(
            text = s.privateDnsSubtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (status.mode == PrivateDnsMode.HOSTNAME && status.specifier.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = status.specifier,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFont),
                color = MaterialTheme.colorScheme.primary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (!error.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = error,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFont),
                color = LocalStatusColors.current.danger
            )
        }

        Spacer(Modifier.height(12.dp))

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            entries.forEach { entry ->
                val selected = matchedEntry?.id == entry.id
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ChoicePill(
                        label = entry.label,
                        selected = selected,
                        enabled = rootGranted && !busy,
                        onClick = { onApply(entry) }
                    )
                    if (!entry.isBuiltIn) {
                        IconButton(
                            onClick = { onRemoveCustom(entry.id) },
                            enabled = !busy,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "${s.guardProfileDeleteBtn} ${entry.label}",
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            ChoicePill(
                label = s.privateDnsAddCustomBtn.removePrefix("+").trim(),
                selected = false,
                onClick = onAddCustom,
                leadingIcon = Icons.Rounded.Add
            )
        }

        Spacer(Modifier.height(12.dp))

        SecondaryActionButton(
            text = s.privateDnsRefreshBtn,
            onClick = onRefresh,
            enabled = rootGranted && !busy,
            icon = Icons.Rounded.Refresh,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun GuardEmptyRulesCard(
    s: AppStrings,
    onAddRuleClicked: () -> Unit
) {
    ExpressiveCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            SealBadge(
                icon = Icons.Rounded.Shield,
                size = 64.dp,
                container = MaterialTheme.colorScheme.primaryContainer,
                tint = MaterialTheme.colorScheme.onPrimaryContainer
            )
            Spacer(Modifier.height(16.dp))
            Text(
                text = s.guardEmptyTitle,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = s.guardEmptyBody,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(20.dp))
            PrimaryActionButton(
                text = s.guardAddRuleBtn,
                onClick = onAddRuleClicked,
                icon = Icons.Rounded.Add,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun GuardRuleCard(
    s: AppStrings,
    rule: AppGuardRule,
    icon: ImageBitmap?,
    stat: AppGuardLiveStat?,
    isInForeground: Boolean,
    guardActive: Boolean,
    activeNetwork: ActiveNetworkType,
    onClick: () -> Unit
) {
    val statusColors = LocalStatusColors.current

    ExpressiveCard(
        containerColor = if (isInForeground) {
            MaterialTheme.colorScheme.surfaceContainerHigh
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        onClick = onClick
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AppIcon(
                icon = icon,
                fallbackLetter = rule.label.take(1).uppercase(),
                size = 44.dp
            )
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = rule.label,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (rule.blockAlways) {
                        StatusBadge(s.guardBadgeAlwaysBlocked, statusColors.danger)
                    } else {
                        if (rule.blockBackground) {
                            StatusBadge(s.guardBadgeBgBlocked, statusColors.warn)
                        }
                        if (rule.limitForeground && rule.fgLimitKbps > 0) {
                            StatusBadge(formatSpeedBadge(s, rule), statusColors.info)
                        }
                    }
                }
            }

            if (guardActive && stat != null) {
                val liveKb = stat.liveBps / 1024L
                val saved = stat.bgDroppedBytes + stat.throttledBytes
                val showBlocked = liveKb <= 0L && !isInForeground && (rule.blockBackground || rule.blockAlways)
                if (liveKb > 0L || showBlocked || saved > 0L) {
                    Spacer(Modifier.width(12.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        if (liveKb > 0L) {
                            Text(
                                text = formatSpeedKbps(liveKb.toInt()),
                                style = MaterialTheme.typography.labelLarge,
                                color = statusColors.ok,
                                maxLines = 1
                            )
                        } else if (showBlocked) {
                            Text(
                                text = s.guardLiveBlocked,
                                style = MaterialTheme.typography.labelMedium,
                                color = statusColors.warn,
                                maxLines = 1
                            )
                        }
                        if (saved > 0L) {
                            Text(
                                text = "−${formatDataSize(saved)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        if (guardActive && isInForeground && !rule.blockAlways && rule.limitForeground && rule.fgLimitKbps > 0) {
            if (!rule.appliesTo(activeNetwork)) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = if (activeNetwork == ActiveNetworkType.WIFI) {
                        s.guardBypassedOnWifi
                    } else {
                        s.guardBypassedOnMobile
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = statusColors.ok
                )
            } else if (stat != null) {
                val capBps = (rule.fgLimitKbps * 1024L).coerceAtLeast(1L)
                val ratio = (stat.liveBps.toFloat() / capBps).coerceIn(0f, 1f)
                Spacer(Modifier.height(12.dp))
                ShareBar(
                    fraction = ratio,
                    color = if (ratio > 0.85f) statusColors.warn else MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

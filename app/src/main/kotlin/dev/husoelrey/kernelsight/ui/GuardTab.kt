package dev.husoelrey.kernelsight.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import dev.husoelrey.kernelsight.data.SpeedLimitScope
import dev.husoelrey.kernelsight.ui.theme.LocalStatusColors
import dev.husoelrey.kernelsight.ui.theme.MonoFont
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun GuardTab(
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
    val activeProfile = profiles.firstOrNull { it.id == activeProfileId } ?: profiles.firstOrNull()
    var showCreateProfileDialog by remember { mutableStateOf(false) }
    var manageProfileTarget by remember { mutableStateOf<GuardProfile?>(null) }
    var showAddDnsDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column {
                Text(s.guardTitle, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.height(2.dp))
                Text(s.guardSubtitle, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        // Guard Profiles Bar
        item {
            GuardProfilesBar(
                s = s,
                profiles = profiles,
                activeProfileId = activeProfileId,
                onSelectAndManageProfile = { profile ->
                    onSelectProfile(profile.id)
                    manageProfileTarget = profile
                },
                onNewProfile = { showCreateProfileDialog = true }
            )
        }

        // Master Protection Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = if (status.active) BorderStroke(1.dp, LocalStatusColors.current.ok.copy(alpha = 0.45f)) else null,
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (status.active) s.guardActiveLabel else s.guardOffLabel,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (status.active) LocalStatusColors.current.ok else MaterialTheme.colorScheme.onSurface
                            )
                            if (status.active && status.foregroundAppLabel.isNotBlank()) {
                                val netTag = when (status.activeNetwork) {
                                    ActiveNetworkType.WIFI -> " · ${s.guardBadgeWifiShort}"
                                    ActiveNetworkType.CELLULAR -> " · ${s.guardBadgeMobileShort}"
                                    ActiveNetworkType.UNKNOWN -> ""
                                }
                                Text(
                                    text = "${s.guardScreenAppFmt(status.foregroundAppLabel)}$netTag",
                                    fontSize = 12.sp,
                                    color = LocalStatusColors.current.info
                                )
                            } else if (!rootInfo.granted) {
                                Text(s.rootBannerBody, fontSize = 11.sp, color = LocalStatusColors.current.warn)
                            }
                        }
                        if (rootInfo.granted) {
                            Switch(
                                checked = status.active,
                                onCheckedChange = { onToggleGuard(it) }
                            )
                        } else {
                            Button(
                                onClick = onCheckRoot,
                                colors = ButtonDefaults.buttonColors(containerColor = LocalStatusColors.current.ok, contentColor = MaterialTheme.colorScheme.background),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                            ) {
                                Text(s.checkRootBtn, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    if (status.error != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(status.error, fontFamily = MonoFont, fontSize = 11.sp, color = LocalStatusColors.current.danger)
                    }

                    Spacer(Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        GuardSummaryTile(
                            value = rules.size.toString(),
                            label = s.guardProtectedApps,
                            color = LocalStatusColors.current.info,
                            modifier = Modifier.weight(1f)
                        )
                        GuardSummaryTile(
                            value = formatDataSize(totalSavedBytes),
                            label = s.guardSavedData,
                            color = LocalStatusColors.current.ok,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        item {
            DeviceDownloadLimitsCard(s, activeProfileId, deviceLimits, onSaveDeviceLimits)
        }

        item {
            PrivateDnsCard(
                s = s,
                rootGranted = rootInfo.granted,
                entries = privateDnsEntries,
                status = privateDnsStatus,
                busy = privateDnsBusy,
                error = privateDnsError,
                onApply = onApplyPrivateDns,
                onRefresh = onRefreshPrivateDns,
                onAddCustom = { showAddDnsDialog = true },
                onRemoveCustom = onRemoveCustomPrivateDns
            )
        }

        if (rules.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                                shape = RoundedCornerShape(14.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("🛡️", fontSize = 34.sp)
                        Spacer(Modifier.height(8.dp))
                        Text(s.guardEmptyTitle, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                        Spacer(Modifier.height(6.dp))
                        Text(s.guardEmptyBody, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(14.dp))
                        Button(
                            onClick = onAddRuleClicked,
                            colors = ButtonDefaults.buttonColors(containerColor = LocalStatusColors.current.ok, contentColor = MaterialTheme.colorScheme.background)
                        ) {
                            Text("+ ${s.guardAddRuleBtn}", fontWeight = FontWeight.Bold)
                        }
                    }
                }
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

            item {
                OutlinedButton(
                    onClick = onAddRuleClicked,
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(1.dp, LocalStatusColors.current.ok.copy(alpha = 0.55f))
                ) {
                    Text("+ ${s.guardAddRuleBtn}", color = LocalStatusColors.current.ok, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    if (showCreateProfileDialog) {
        CreateProfileDialog(
            s = s,
            onDismiss = { showCreateProfileDialog = false },
            onCreate = { name, copyFromCurrent ->
                onCreateProfile(name, copyFromCurrent)
                showCreateProfileDialog = false
            }
        )
    }

    manageProfileTarget?.let { target ->
        val latest = profiles.firstOrNull { it.id == target.id } ?: target
        ManageProfileDialog(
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

    if (showAddDnsDialog) {
        AddCustomDnsDialog(
            s = s,
            onDismiss = { showAddDnsDialog = false },
            onAdd = { label, host ->
                if (onAddCustomPrivateDns(label, host)) {
                    showAddDnsDialog = false
                }
            }
        )
    }
}

@Composable
private fun GuardProfilesBar(
    s: AppStrings,
    profiles: List<GuardProfile>,
    activeProfileId: String,
    onSelectAndManageProfile: (GuardProfile) -> Unit,
    onNewProfile: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        profiles.forEach { profile ->
            val selected = profile.id == activeProfileId
            FilterChip(
                selected = selected,
                onClick = { onSelectAndManageProfile(profile) },
                label = {
                    Text(
                        text = profile.name,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                    )
                },
                trailingIcon = if (selected) {
                    {
                        Text(
                            text = "⚙",
                            fontSize = 13.sp,
                            modifier = Modifier.padding(horizontal = 2.dp)
                        )
                    }
                } else null,
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = LocalStatusColors.current.ok.copy(alpha = 0.22f),
                    selectedLabelColor = LocalStatusColors.current.ok,
                    labelColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
        }
        FilterChip(
            selected = false,
            onClick = onNewProfile,
            label = {
                Text(
                    text = s.guardNewProfileChip,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = LocalStatusColors.current.info
                )
            }
        )
    }
}

@Composable
private fun PrivateDnsCard(
    s: AppStrings,
    rootGranted: Boolean,
    entries: List<PrivateDnsEntry>,
    status: PrivateDnsSystemStatus,
    busy: Boolean,
    error: String?,
    onApply: (PrivateDnsEntry) -> Unit,
    onRefresh: () -> Unit,
    onAddCustom: () -> Unit,
    onRemoveCustom: (String) -> Unit
) {
    val matched = PrivateDnsManager.findMatchingEntry(entries, status)
    val statusText = when (status.mode) {
        PrivateDnsMode.OFF -> s.privateDnsStatusOff
        PrivateDnsMode.AUTO -> s.privateDnsStatusAuto
        PrivateDnsMode.HOSTNAME -> status.specifier.ifBlank { "Hostname" }
    }
    val statusColor = when (status.mode) {
        PrivateDnsMode.OFF -> MaterialTheme.colorScheme.onSurfaceVariant
        PrivateDnsMode.AUTO -> LocalStatusColors.current.info
        PrivateDnsMode.HOSTNAME -> LocalStatusColors.current.ok
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(s.privateDnsTitle, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                    Text(s.privateDnsSubtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GuardBadge(statusText, statusColor)
                    TextButton(
                        onClick = onRefresh,
                        enabled = rootGranted && !busy,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(s.privateDnsRefreshBtn, fontSize = 11.sp)
                    }
                }
            }

            if (error != null) {
                Text(error, fontFamily = MonoFont, fontSize = 11.sp, color = LocalStatusColors.current.danger)
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                entries.forEach { entry ->
                    val selected = matched?.id == entry.id
                    FilterChip(
                        selected = selected,
                        enabled = rootGranted && !busy,
                        onClick = { onApply(entry) },
                        label = {
                            Text(
                                text = entry.label,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                            )
                        },
                        trailingIcon = if (!entry.isBuiltIn) {
                            {
                                Text(
                                    text = "✕",
                                    fontSize = 11.sp,
                                    modifier = Modifier
                                        .clickable { onRemoveCustom(entry.id) }
                                        .padding(horizontal = 2.dp)
                                )
                            }
                        } else null,
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = LocalStatusColors.current.ok.copy(alpha = 0.22f),
                            selectedLabelColor = LocalStatusColors.current.ok,
                            labelColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )
                }
                FilterChip(
                    selected = false,
                    onClick = onAddCustom,
                    label = {
                        Text(
                            text = s.privateDnsAddCustomBtn,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = LocalStatusColors.current.info
                        )
                    }
                )
            }
        }
    }
}

@Composable
private fun CreateProfileDialog(
    s: AppStrings,
    onDismiss: () -> Unit,
    onCreate: (name: String, copyFromCurrent: Boolean) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var copyFromCurrent by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(s.guardCreateProfileTitle, fontSize = 16.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { if (it.length <= 32) name = it },
                    label = { Text(s.guardProfileNameLabel) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { copyFromCurrent = false }
                ) {
                    RadioButton(selected = !copyFromCurrent, onClick = { copyFromCurrent = false })
                    Text(s.guardProfileStartEmpty, fontSize = 13.sp)
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { copyFromCurrent = true }
                ) {
                    RadioButton(selected = copyFromCurrent, onClick = { copyFromCurrent = true })
                    Text(s.guardProfileCopyCurrent, fontSize = 13.sp)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(name.trim(), copyFromCurrent) },
                enabled = name.trim().isNotEmpty()
            ) {
                Text(s.guardProfileCreateBtn)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(s.cancelBtn) }
        }
    )
}

@Composable
private fun ManageProfileDialog(
    s: AppStrings,
    profile: GuardProfile,
    canDelete: Boolean,
    dnsEntries: List<PrivateDnsEntry>,
    onDismiss: () -> Unit,
    onRename: (String) -> Unit,
    onDuplicate: () -> Unit,
    onUpdateDns: (String?) -> Unit,
    onDelete: () -> Unit
) {
    var name by remember(profile.id) { mutableStateOf(profile.name) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(s.guardManageProfileTitle, fontSize = 16.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { if (it.length <= 32) name = it },
                    label = { Text(s.guardProfileNameLabel) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(s.guardProfileAutoDnsLabel, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = profile.privateDnsId == null,
                        onClick = { onUpdateDns(null) },
                        label = { Text(s.guardProfileDnsUnchanged, fontSize = 11.sp) }
                    )
                    dnsEntries.forEach { dns ->
                        FilterChip(
                            selected = profile.privateDnsId == dns.id,
                            onClick = { onUpdateDns(dns.id) },
                            label = { Text(dns.label, fontSize = 11.sp) }
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onDuplicate,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(s.guardProfileDuplicateBtn, fontSize = 12.sp)
                    }
                    if (canDelete) {
                        OutlinedButton(
                            onClick = onDelete,
                            modifier = Modifier.weight(1f),
                            border = BorderStroke(1.dp, LocalStatusColors.current.danger.copy(alpha = 0.55f))
                        ) {
                            Text(s.guardProfileDeleteBtn, fontSize = 12.sp, color = LocalStatusColors.current.danger)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onRename(name.trim()) },
                enabled = name.trim().isNotEmpty()
            ) {
                Text(s.guardProfileSaveBtn)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(s.cancelBtn) }
        }
    )
}

@Composable
private fun AddCustomDnsDialog(
    s: AppStrings,
    onDismiss: () -> Unit,
    onAdd: (label: String, hostname: String) -> Unit
) {
    var label by remember { mutableStateOf("") }
    var host by remember { mutableStateOf("") }
    val trimmedHost = host.trim()
    val validHost = PrivateDnsManager.isValidHostname(trimmedHost)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(s.privateDnsAddDialogTitle, fontSize = 16.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { if (it.length <= 32) label = it },
                    label = { Text(s.privateDnsLabelField) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = host,
                    onValueChange = { if (it.length <= 253) host = it },
                    label = { Text(s.privateDnsHostField) },
                    singleLine = true,
                    isError = trimmedHost.isNotEmpty() && !validHost,
                    supportingText = if (trimmedHost.isNotEmpty() && !validHost) {
                        { Text(s.privateDnsInvalidHost, fontSize = 11.sp) }
                    } else null,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onAdd(label.trim(), trimmedHost) },
                enabled = validHost
            ) {
                Text(s.privateDnsAddBtn)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(s.cancelBtn) }
        }
    )
}

@Composable
private fun DeviceDownloadLimitsCard(
    s: AppStrings,
    activeProfileId: String,
    limits: DeviceDownloadLimits,
    onSave: (DeviceDownloadLimits) -> Unit
) {
    var wifi by rememberSaveable(activeProfileId, limits.wifiMbps) { mutableStateOf(limits.wifiMbps.toString()) }
    var mobile by rememberSaveable(activeProfileId, limits.mobileMbps) { mutableStateOf(limits.mobileMbps.toString()) }
    val validRange = 0..DeviceDownloadLimits.MAX_MBPS
    val wifiRate = wifi.toIntOrNull()?.takeIf { it in validRange }
    val mobileRate = mobile.toIntOrNull()?.takeIf { it in validRange }
    val edited = if (wifiRate != null && mobileRate != null) DeviceDownloadLimits(wifiRate, mobileRate) else null

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(s.guardDeviceLimitsTitle, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            Text(s.guardDeviceLimitsHint, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(
                value = wifi,
                onValueChange = { if (it.length <= 3 && it.all(Char::isDigit)) wifi = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(s.guardDeviceWifiLimit) },
                singleLine = true,
                isError = wifiRate == null && wifi.isNotEmpty(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
            )
            OutlinedTextField(
                value = mobile,
                onValueChange = { if (it.length <= 3 && it.all(Char::isDigit)) mobile = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(s.guardDeviceMobileLimit) },
                singleLine = true,
                isError = mobileRate == null && mobile.isNotEmpty(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
            )
            OutlinedButton(
                onClick = { edited?.let(onSave) },
                enabled = edited != null && edited != limits,
                modifier = Modifier.align(Alignment.End)
            ) {
                Text(s.guardDeviceLimitsSave)
            }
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
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = if (isInForeground) BorderStroke(1.dp, LocalStatusColors.current.info.copy(alpha = 0.5f)) else null,
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                GuardIcon(icon = icon, fallback = rule.label.take(1).uppercase())
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = rule.label,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (rule.blockAlways) {
                            GuardBadge(s.guardBadgeAlwaysBlocked, LocalStatusColors.current.danger)
                        } else {
                            if (rule.blockBackground) {
                                GuardBadge(s.guardBadgeBgBlocked, LocalStatusColors.current.warn)
                            }
                            if (rule.limitForeground && rule.fgLimitKbps > 0) {
                                GuardBadge(formatSpeedBadge(s, rule), LocalStatusColors.current.info)
                            }
                        }
                    }
                }
                if (guardActive && stat != null) {
                    Column(horizontalAlignment = Alignment.End) {
                        val liveKb = stat.liveBps / 1024L
                        if (liveKb > 0) {
                            Text(
                                text = formatSpeedKbps(liveKb.toInt()),
                                fontFamily = MonoFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                color = LocalStatusColors.current.ok
                            )
                        } else if (!isInForeground && (rule.blockBackground || rule.blockAlways)) {
                            Text(
                                text = "BLOCKED",
                                fontFamily = MonoFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                                color = LocalStatusColors.current.warn
                            )
                        }
                        val saved = stat.bgDroppedBytes + stat.throttledBytes
                        if (saved > 0) {
                            Text(
                                text = "−${formatDataSize(saved)}",
                                fontFamily = MonoFont,
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            if (guardActive && isInForeground && rule.limitForeground && rule.fgLimitKbps > 0) {
                if (!rule.appliesTo(activeNetwork)) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (activeNetwork == ActiveNetworkType.WIFI) s.guardBypassedOnWifi else s.guardBypassedOnMobile,
                        fontFamily = MonoFont,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = LocalStatusColors.current.ok
                    )
                } else if (stat != null) {
                    val capBps = (rule.fgLimitKbps * 1024L).coerceAtLeast(1L)
                    val ratio = (stat.liveBps.toFloat() / capBps).coerceIn(0f, 1f)
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { ratio },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = if (ratio > 0.85f) LocalStatusColors.current.warn else LocalStatusColors.current.ok,
                        trackColor = MaterialTheme.colorScheme.background
                    )
                }
            }
        }
    }
}

@Composable
fun GuardRuleDialog(
    s: AppStrings,
    appLabel: String,
    packageName: String,
    uid: Int,
    icon: ImageBitmap?,
    existingRule: AppGuardRule?,
    onDismiss: () -> Unit,
    onSave: (AppGuardRule) -> Unit,
    onRemove: ((Int) -> Unit)? = null
) {
    var blockBg by remember(existingRule) { mutableStateOf(existingRule?.blockBackground ?: true) }
    var blockAlways by remember(existingRule) { mutableStateOf(existingRule?.blockAlways ?: false) }
    var limitFg by remember(existingRule) { mutableStateOf(existingRule?.limitForeground ?: true) }
    var speedKbps by remember(existingRule) { mutableFloatStateOf((existingRule?.fgLimitKbps ?: 1024).toFloat()) }
    var limitScope by remember(existingRule) { mutableStateOf(existingRule?.limitScope ?: SpeedLimitScope.MOBILE_ONLY) }

    val presets = listOf(256, 512, 1024, 2048, 5120)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GuardIcon(icon = icon, fallback = appLabel.take(1).uppercase())
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(appLabel, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                    Text(packageName, fontFamily = MonoFont, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // 1. Block Background Internet
                ToggleRowCard(
                    title = s.guardBlockBgTitle,
                    hint = s.guardBlockBgHint,
                    checked = blockBg || blockAlways,
                    enabled = !blockAlways,
                    onCheckedChange = { blockBg = it }
                )

                // 2. Cap Foreground Speed
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .padding(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(s.guardLimitFgTitle, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                            Text(s.guardLimitFgHint, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = limitFg && !blockAlways,
                            enabled = !blockAlways,
                            onCheckedChange = { limitFg = it }
                        )
                    }

                    if (limitFg && !blockAlways) {
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(s.guardMaxSpeedLabel, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                text = formatSpeedKbps(speedKbps.roundToInt()),
                                fontFamily = MonoFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                color = LocalStatusColors.current.info
                            )
                        }

                        Slider(
                            value = speedKbps,
                            onValueChange = { speedKbps = ((it / 128f).roundToInt() * 128).coerceIn(128, 8192).toFloat() },
                            valueRange = 128f..8192f,
                            colors = SliderDefaults.colors(
                                thumbColor = LocalStatusColors.current.info,
                                activeTrackColor = LocalStatusColors.current.info,
                                inactiveTrackColor = MaterialTheme.colorScheme.background
                            )
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            presets.forEach { preset ->
                                val selected = speedKbps.roundToInt() == preset
                                FilterChip(
                                    selected = selected,
                                    onClick = { speedKbps = preset.toFloat() },
                                    label = { Text(formatSpeedKbps(preset), fontSize = 11.sp) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = LocalStatusColors.current.info.copy(alpha = 0.22f),
                                        selectedLabelColor = LocalStatusColors.current.info,
                                        labelColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                )
                            }
                        }

                        Spacer(Modifier.height(8.dp))
                        Text(s.guardLimitNetLabel, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(4.dp))
                        val scopeOptions = listOf(
                            SpeedLimitScope.MOBILE_ONLY to s.guardNetMobile,
                            SpeedLimitScope.BOTH to s.guardNetBoth,
                            SpeedLimitScope.WIFI_ONLY to s.guardNetWifi
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            scopeOptions.forEach { (scopeOpt, scopeLabel) ->
                                val selected = limitScope == scopeOpt
                                FilterChip(
                                    selected = selected,
                                    onClick = { limitScope = scopeOpt },
                                    label = { Text(scopeLabel, fontSize = 11.sp) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = LocalStatusColors.current.ok.copy(alpha = 0.22f),
                                        selectedLabelColor = LocalStatusColors.current.ok,
                                        labelColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                )
                            }
                        }
                    }
                }

                // 3. Optional Full Offline
                ToggleRowCard(
                    title = s.guardBlockAlwaysTitle,
                    hint = s.guardBlockAlwaysHint,
                    checked = blockAlways,
                    enabled = true,
                    onCheckedChange = { blockAlways = it }
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Button(
                    onClick = {
                        onSave(
                            AppGuardRule(
                                uid = uid,
                                packageName = packageName,
                                label = appLabel,
                                blockBackground = blockBg,
                                blockAlways = blockAlways,
                                limitForeground = limitFg,
                                fgLimitKbps = speedKbps.roundToInt(),
                                limitScope = limitScope
                            )
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = LocalStatusColors.current.ok, contentColor = MaterialTheme.colorScheme.background)
                ) {
                    Text(s.guardSaveRuleBtn, fontWeight = FontWeight.Bold)
                }

                if (existingRule != null && onRemove != null) {
                    OutlinedButton(
                        onClick = { onRemove(uid) },
                        modifier = Modifier.fillMaxWidth(),
                        border = BorderStroke(1.dp, LocalStatusColors.current.danger.copy(alpha = 0.55f))
                    ) {
                        Text(s.guardRemoveRuleBtn, color = LocalStatusColors.current.danger, fontWeight = FontWeight.SemiBold)
                    }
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

@Composable
private fun ToggleRowCard(
    title: String,
    hint: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
            Text(hint, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, enabled = enabled, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun GuardSummaryTile(value: String, label: String, color: Color, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(vertical = 10.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(value, fontFamily = MonoFont, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = color)
        Spacer(Modifier.height(2.dp))
        Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun GuardIcon(icon: ImageBitmap?, fallback: String) {
    if (icon != null) {
        Image(bitmap = icon, contentDescription = null, modifier = Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)))
    } else {
        Box(
            modifier = Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center
        ) {
            Text(fallback, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = LocalStatusColors.current.info)
        }
    }
}

@Composable
fun GuardBadge(text: String, color: Color) {
    Surface(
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
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

fun formatSpeedBadge(s: AppStrings, rule: AppGuardRule): String {
    val base = "≤ ${formatSpeedKbps(rule.fgLimitKbps)}"
    return when (rule.limitScope) {
        SpeedLimitScope.MOBILE_ONLY -> "$base · ${s.guardBadgeMobileShort}"
        SpeedLimitScope.WIFI_ONLY -> "$base · ${s.guardBadgeWifiShort}"
        SpeedLimitScope.BOTH -> base
    }
}

fun formatSpeedKbps(kbps: Int): String = if (kbps >= 1024) {
    val mb = kbps / 1024f
    if (kbps % 1024 == 0) "${kbps / 1024} MB/s" else String.format(Locale.US, "%.1f MB/s", mb)
} else {
    "$kbps KB/s"
}

private fun formatDataSize(bytes: Long): String = when {
    bytes >= 1_073_741_824L -> String.format(Locale.US, "%.2f GB", bytes / 1_073_741_824f)
    bytes >= 1_048_576L -> String.format(Locale.US, "%.1f MB", bytes / 1_048_576f)
    bytes >= 1024L -> "${bytes / 1024L} KB"
    else -> "$bytes B"
}

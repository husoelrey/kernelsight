package dev.husoelrey.kernelsight.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.husoelrey.kernelsight.data.AppGuardRule
import dev.husoelrey.kernelsight.data.GuardProfile
import dev.husoelrey.kernelsight.data.PrivateDnsEntry
import dev.husoelrey.kernelsight.data.PrivateDnsManager
import dev.husoelrey.kernelsight.data.SpeedLimitScope
import dev.husoelrey.kernelsight.ui.AppStrings
import dev.husoelrey.kernelsight.ui.components.AppIcon
import dev.husoelrey.kernelsight.ui.components.ChoicePill
import dev.husoelrey.kernelsight.ui.components.ExpressiveSheet
import dev.husoelrey.kernelsight.ui.components.IconSwitch
import dev.husoelrey.kernelsight.ui.components.PrimaryActionButton
import dev.husoelrey.kernelsight.ui.components.SealBadge
import dev.husoelrey.kernelsight.ui.components.SecondaryActionButton
import dev.husoelrey.kernelsight.ui.components.SheetHeader
import dev.husoelrey.kernelsight.ui.components.bouncyClickable
import kotlin.math.roundToInt

private val SPEED_PRESETS = listOf(256, 512, 1024, 2048, 5120)
private val SHEET_BLOCK_SHAPE = RoundedCornerShape(18.dp)

@Composable
fun GuardRuleSheet(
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

    val scopeOptions = listOf(
        SpeedLimitScope.MOBILE_ONLY to s.guardNetMobile,
        SpeedLimitScope.BOTH to s.guardNetBoth,
        SpeedLimitScope.WIFI_ONLY to s.guardNetWifi
    )

    ExpressiveSheet(onDismiss = onDismiss) {
        SheetHeader(
            title = appLabel,
            subtitle = packageName,
            monoSubtitle = true,
            leading = {
                AppIcon(
                    icon = icon,
                    fallbackLetter = appLabel.take(1).uppercase(),
                    size = 44.dp
                )
            }
        )

        SheetToggleBlock(
            title = s.guardBlockBgTitle,
            hint = s.guardBlockBgHint,
            icon = Icons.Rounded.WifiOff,
            checked = blockBg || blockAlways,
            enabled = !blockAlways,
            onCheckedChange = { blockBg = it }
        )

        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = SHEET_BLOCK_SHAPE,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = s.guardLimitFgTitle,
                            style = MaterialTheme.typography.titleMedium,
                            color = if (!blockAlways) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = s.guardLimitFgHint,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconSwitch(
                        checked = limitFg && !blockAlways,
                        onCheckedChange = { limitFg = it },
                        icon = Icons.Rounded.Speed,
                        enabled = !blockAlways
                    )
                }

                AnimatedVisibility(visible = limitFg && !blockAlways) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Spacer(Modifier.height(16.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Bottom
                        ) {
                            Text(
                                text = s.guardMaxSpeedLabel,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = formatSpeedKbps(speedKbps.roundToInt()),
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        Spacer(Modifier.height(8.dp))
                        Slider(
                            value = speedKbps,
                            onValueChange = {
                                speedKbps = ((it / 128f).roundToInt() * 128).coerceIn(128, 8192).toFloat()
                            },
                            valueRange = 128f..8192f,
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.primary,
                                activeTrackColor = MaterialTheme.colorScheme.primary,
                                inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                            )
                        )

                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SPEED_PRESETS.forEach { preset ->
                                ChoicePill(
                                    label = formatSpeedKbps(preset),
                                    selected = speedKbps.roundToInt() == preset,
                                    onClick = { speedKbps = preset.toFloat() }
                                )
                            }
                        }

                        Spacer(Modifier.height(16.dp))
                        Text(
                            text = s.guardLimitNetLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            scopeOptions.forEach { (scope, label) ->
                                ChoicePill(
                                    label = label,
                                    selected = limitScope == scope,
                                    onClick = { limitScope = scope }
                                )
                            }
                        }
                    }
                }
            }
        }

        SheetToggleBlock(
            title = s.guardBlockAlwaysTitle,
            hint = s.guardBlockAlwaysHint,
            icon = Icons.Rounded.Block,
            checked = blockAlways,
            enabled = true,
            onCheckedChange = { blockAlways = it }
        )

        PrimaryActionButton(
            text = s.guardSaveRuleBtn,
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
            icon = Icons.Rounded.Check,
            modifier = Modifier.fillMaxWidth()
        )

        if (existingRule != null && onRemove != null) {
            SecondaryActionButton(
                text = s.guardRemoveRuleBtn,
                onClick = { onRemove(uid) },
                icon = Icons.Rounded.DeleteOutline,
                danger = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
internal fun ManageProfileSheet(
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

    ExpressiveSheet(onDismiss = onDismiss) {
        SheetHeader(
            title = s.guardManageProfileTitle,
            leading = { SealBadge(icon = Icons.Rounded.Tune) }
        )

        OutlinedTextField(
            value = name,
            onValueChange = { if (it.length <= 32) name = it },
            label = { Text(s.guardProfileNameLabel) },
            singleLine = true,
            shape = SHEET_BLOCK_SHAPE,
            modifier = Modifier.fillMaxWidth()
        )

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = s.guardProfileAutoDnsLabel,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ChoicePill(
                    label = s.guardProfileDnsUnchanged,
                    selected = profile.privateDnsId == null,
                    onClick = { onUpdateDns(null) }
                )
                dnsEntries.forEach { dns ->
                    ChoicePill(
                        label = dns.label,
                        selected = profile.privateDnsId == dns.id,
                        onClick = { onUpdateDns(dns.id) }
                    )
                }
            }
        }

        PrimaryActionButton(
            text = s.guardProfileSaveBtn,
            onClick = { onRename(name.trim()) },
            enabled = name.trim().isNotEmpty(),
            icon = Icons.Rounded.Check,
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SecondaryActionButton(
                text = s.guardProfileDuplicateBtn,
                onClick = onDuplicate,
                icon = Icons.Rounded.ContentCopy,
                modifier = Modifier.weight(1f)
            )
            if (canDelete) {
                SecondaryActionButton(
                    text = s.guardProfileDeleteBtn,
                    onClick = onDelete,
                    icon = Icons.Rounded.DeleteOutline,
                    danger = true,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
internal fun CreateProfileSheet(
    s: AppStrings,
    onDismiss: () -> Unit,
    onCreate: (name: String, copyFromCurrent: Boolean) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var copyFromCurrent by remember { mutableStateOf(true) }

    ExpressiveSheet(onDismiss = onDismiss) {
        SheetHeader(
            title = s.guardCreateProfileTitle,
            leading = { SealBadge(icon = Icons.Rounded.Add) }
        )

        OutlinedTextField(
            value = name,
            onValueChange = { if (it.length <= 32) name = it },
            label = { Text(s.guardProfileNameLabel) },
            singleLine = true,
            shape = SHEET_BLOCK_SHAPE,
            modifier = Modifier.fillMaxWidth()
        )

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SheetRadioRow(
                label = s.guardProfileStartEmpty,
                selected = !copyFromCurrent,
                onSelect = { copyFromCurrent = false }
            )
            SheetRadioRow(
                label = s.guardProfileCopyCurrent,
                selected = copyFromCurrent,
                onSelect = { copyFromCurrent = true }
            )
        }

        PrimaryActionButton(
            text = s.guardProfileCreateBtn,
            onClick = { onCreate(name.trim(), copyFromCurrent) },
            enabled = name.trim().isNotEmpty(),
            icon = Icons.Rounded.Check,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
internal fun AddCustomDnsSheet(
    s: AppStrings,
    onDismiss: () -> Unit,
    onAdd: (label: String, hostname: String) -> Unit
) {
    var label by remember { mutableStateOf("") }
    var host by remember { mutableStateOf("") }
    val trimmedHost = host.trim()
    val validHost = PrivateDnsManager.isValidHostname(trimmedHost)

    ExpressiveSheet(onDismiss = onDismiss) {
        SheetHeader(
            title = s.privateDnsAddDialogTitle,
            leading = { SealBadge(icon = Icons.Rounded.Dns) }
        )

        OutlinedTextField(
            value = label,
            onValueChange = { if (it.length <= 32) label = it },
            label = { Text(s.privateDnsLabelField) },
            singleLine = true,
            shape = SHEET_BLOCK_SHAPE,
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = host,
            onValueChange = { if (it.length <= 253) host = it },
            label = { Text(s.privateDnsHostField) },
            singleLine = true,
            shape = SHEET_BLOCK_SHAPE,
            isError = trimmedHost.isNotEmpty() && !validHost,
            supportingText = if (trimmedHost.isNotEmpty() && !validHost) {
                { Text(s.privateDnsInvalidHost, style = MaterialTheme.typography.bodySmall) }
            } else null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth()
        )

        PrimaryActionButton(
            text = s.privateDnsAddBtn,
            onClick = { onAdd(label.trim(), trimmedHost) },
            enabled = validHost,
            icon = Icons.Rounded.Add,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun SheetToggleBlock(
    title: String,
    hint: String,
    icon: ImageVector,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = SHEET_BLOCK_SHAPE,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (enabled) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconSwitch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                icon = icon,
                enabled = enabled
            )
        }
    }
}

@Composable
private fun SheetRadioRow(
    label: String,
    selected: Boolean,
    onSelect: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = SHEET_BLOCK_SHAPE,
        modifier = Modifier
            .fillMaxWidth()
            .bouncyClickable(role = Role.RadioButton, onClick = onSelect)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 52.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(
                selected = selected,
                onClick = null
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

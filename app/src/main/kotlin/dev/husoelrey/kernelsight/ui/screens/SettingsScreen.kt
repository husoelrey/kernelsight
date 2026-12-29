package dev.husoelrey.kernelsight.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.husoelrey.kernelsight.data.RootInfo
import dev.husoelrey.kernelsight.data.TelemetrySnapshot
import dev.husoelrey.kernelsight.ui.AppLanguage
import dev.husoelrey.kernelsight.ui.AppStrings
import dev.husoelrey.kernelsight.ui.components.ChoicePill
import dev.husoelrey.kernelsight.ui.components.DetailRow
import dev.husoelrey.kernelsight.ui.components.ExpressiveCard
import dev.husoelrey.kernelsight.ui.components.FloatingNavClearance
import dev.husoelrey.kernelsight.ui.components.IconSwitch
import dev.husoelrey.kernelsight.ui.components.PrimaryActionButton
import dev.husoelrey.kernelsight.ui.components.ScreenHeader
import dev.husoelrey.kernelsight.ui.components.ScreenPadding
import dev.husoelrey.kernelsight.ui.components.SecondaryActionButton
import dev.husoelrey.kernelsight.ui.components.SectionHeader
import dev.husoelrey.kernelsight.ui.components.SegmentedToggleRow
import dev.husoelrey.kernelsight.ui.components.SettingRow
import dev.husoelrey.kernelsight.ui.components.StatusBadge
import dev.husoelrey.kernelsight.ui.components.entrance
import dev.husoelrey.kernelsight.ui.theme.LocalStatusColors
import dev.husoelrey.kernelsight.ui.theme.ThemeMode

@Composable
fun SettingsScreen(
    s: AppStrings,
    language: AppLanguage,
    themeMode: ThemeMode,
    dynamicColor: Boolean,
    rootInfo: RootInfo,
    snapshot: TelemetrySnapshot,
    bpfPins: List<String>,
    onSetLanguage: (AppLanguage) -> Unit,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetDynamicColor: (Boolean) -> Unit,
    onCheckRoot: () -> Unit,
    onRefresh: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = ScreenPadding)
            .padding(bottom = FloatingNavClearance),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        ScreenHeader(
            title = s.tabSettings,
            modifier = Modifier.entrance(0)
        )

        // Appearance
        Column(
            modifier = Modifier.entrance(1),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SectionHeader(title = s.settingsAppearance)
            ExpressiveCard {
                SegmentedToggleRow(
                    options = listOf(s.themeSystem, s.themeLight, s.themeDark),
                    selectedIndex = themeMode.ordinal,
                    onSelect = { index -> onSetThemeMode(ThemeMode.entries[index]) }
                )
                Spacer(Modifier.height(12.dp))
                SettingRow(
                    icon = Icons.Rounded.Palette,
                    title = s.dynamicColorLabel,
                    subtitle = s.dynamicColorHint,
                    onClick = { onSetDynamicColor(!dynamicColor) },
                    trailing = {
                        IconSwitch(
                            checked = dynamicColor,
                            onCheckedChange = onSetDynamicColor,
                            icon = Icons.Rounded.Palette
                        )
                    }
                )
            }
        }

        // Language
        Column(
            modifier = Modifier.entrance(2),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SectionHeader(title = s.settingsLanguage)
            ExpressiveCard {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AppLanguage.entries.forEach { option ->
                        ChoicePill(
                            label = option.nativeName,
                            selected = option == language,
                            onClick = { onSetLanguage(option) }
                        )
                    }
                }
            }
        }

        // Engine diagnostics
        Column(
            modifier = Modifier.entrance(3),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SectionHeader(title = s.settingsEngine)
            ExpressiveCard {
                val statusColors = LocalStatusColors.current
                SettingRow(
                    icon = if (rootInfo.granted) Icons.Rounded.VerifiedUser else Icons.Rounded.WarningAmber,
                    title = s.engineDiagnosticsTitle,
                    subtitle = if (rootInfo.granted) null else s.rootBannerBody,
                    trailing = {
                        StatusBadge(
                            text = if (rootInfo.granted) s.rootReadyShort else s.rootNeededShort,
                            color = if (rootInfo.granted) statusColors.ok else statusColors.warn
                        )
                    }
                )

                if (rootInfo.granted) {
                    Spacer(Modifier.height(12.dp))
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            DetailRow(label = "Kernel", value = "Linux ${rootInfo.kernelVersion}")
                            DetailRow(label = s.uptimeLabel, value = formatUptime(snapshot.uptimeSec, s))
                            DetailRow(label = "BTF", value = if (rootInfo.btfAvailable) "ON" else "OFF")
                            DetailRow(label = "SELinux", value = rootInfo.selinuxMode)
                            DetailRow(label = s.bpfObjectsTitle, value = "${bpfPins.size} pins")
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))
                if (rootInfo.granted) {
                    SecondaryActionButton(
                        text = s.refreshBtn,
                        onClick = onRefresh,
                        icon = Icons.Rounded.Refresh,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    PrimaryActionButton(
                        text = s.checkRootBtn,
                        onClick = onCheckRoot,
                        icon = Icons.Rounded.AdminPanelSettings,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

private fun formatUptime(sec: Long, s: AppStrings): String {
    if (sec <= 0) return "-"
    val days = sec / 86400
    val hrs = (sec % 86400) / 3600
    val mins = (sec % 3600) / 60
    return if (days > 0) {
        "${days}${s.dayShort} ${hrs}${s.hourShort} ${mins}${s.minShort}"
    } else {
        "${hrs}${s.hourShort} ${mins}${s.minShort}"
    }
}

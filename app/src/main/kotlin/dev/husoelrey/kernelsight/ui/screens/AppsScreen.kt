package dev.husoelrey.kernelsight.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.husoelrey.kernelsight.data.AppGuardRule
import dev.husoelrey.kernelsight.data.EbpfStatus
import dev.husoelrey.kernelsight.data.InstalledApp
import dev.husoelrey.kernelsight.data.RootInfo
import dev.husoelrey.kernelsight.service.TargetSession
import dev.husoelrey.kernelsight.ui.AppStrings
import dev.husoelrey.kernelsight.ui.components.AppIcon
import dev.husoelrey.kernelsight.ui.components.ChoicePill
import dev.husoelrey.kernelsight.ui.components.ExpressiveCard
import dev.husoelrey.kernelsight.ui.components.ExpressiveSheet
import dev.husoelrey.kernelsight.ui.components.FloatingNavClearance
import dev.husoelrey.kernelsight.ui.components.IconSwitch
import dev.husoelrey.kernelsight.ui.components.NoticeCard
import dev.husoelrey.kernelsight.ui.components.NoticeTone
import dev.husoelrey.kernelsight.ui.components.PrimaryActionButton
import dev.husoelrey.kernelsight.ui.components.ScreenHeader
import dev.husoelrey.kernelsight.ui.components.ScreenPadding
import dev.husoelrey.kernelsight.ui.components.SealBadge
import dev.husoelrey.kernelsight.ui.components.SecondaryActionButton
import dev.husoelrey.kernelsight.ui.components.SectionHeader
import dev.husoelrey.kernelsight.ui.components.SettingRow
import dev.husoelrey.kernelsight.ui.components.SheetHeader
import dev.husoelrey.kernelsight.ui.components.StatusBadge
import dev.husoelrey.kernelsight.ui.components.bouncyClickable
import dev.husoelrey.kernelsight.ui.components.entrance
import dev.husoelrey.kernelsight.ui.theme.LocalStatusColors
import dev.husoelrey.kernelsight.ui.theme.MonoFont

@Composable
fun AppsScreen(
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
    val statusColors = LocalStatusColors.current

    // Manual vertical spacing lets top-level cards sit 16dp apart while keeping the app rows grouped with 4dp gaps.
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = ScreenPadding,
            end = ScreenPadding,
            top = 8.dp,
            bottom = FloatingNavClearance
        )
    ) {
        item(key = "header") {
            ScreenHeader(
                title = s.pickAppTitle,
                overline = s.tabApps,
                modifier = Modifier
                    .entrance(0)
                    .padding(bottom = 16.dp)
            )
        }

        if (!rootInfo.granted) {
            item(key = "root_notice") {
                NoticeCard(
                    tone = NoticeTone.WARNING,
                    icon = Icons.Rounded.Warning,
                    title = s.rootBannerTitle,
                    body = s.rootBannerBody,
                    actionLabel = s.checkRootBtn,
                    onAction = onCheckRoot,
                    modifier = Modifier
                        .entrance(1)
                        .padding(bottom = 16.dp)
                )
            }
        }

        if (ebpfStatus.running) {
            item(key = "listening_banner") {
                val activeName = activeTarget.app?.label ?: s.allDeviceLabel
                ExpressiveCard(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    onClick = onOpenInspector,
                    modifier = Modifier
                        .entrance(2)
                        .padding(bottom = 16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        SealBadge(
                            icon = Icons.Rounded.Sensors,
                            container = MaterialTheme.colorScheme.primary,
                            tint = MaterialTheme.colorScheme.onPrimary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = s.listeningNowBanner(activeName),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = s.openInspectorBtn,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }
        }

        item(key = "search_field") {
            TextField(
                value = search,
                onValueChange = onSearchChange,
                placeholder = {
                    Text(
                        text = s.searchAppsHint,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                trailingIcon = if (search.isNotEmpty()) {
                    {
                        IconButton(onClick = { onSearchChange("") }) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = s.clearSearch,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    null
                },
                singleLine = true,
                shape = CircleShape,
                textStyle = MaterialTheme.typography.bodyLarge,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    disabledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent,
                    errorIndicatorColor = Color.Transparent,
                    focusedTextColor = MaterialTheme.colorScheme.onSurface,
                    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                    focusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .entrance(3)
                    .padding(bottom = 16.dp)
            )
        }

        item(key = "whole_device") {
            ExpressiveCard(
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                onClick = onWholeDeviceClicked,
                modifier = Modifier
                    .entrance(4)
                    .padding(bottom = 16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Public,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.size(26.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = s.monitorWholeDevice,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = s.wholeDeviceSub,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                }
            }
        }

        item(key = "apps_section_header") {
            SectionHeader(
                title = s.appsSection,
                modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
                trailing = {
                    ChoicePill(
                        label = s.showSystemApps,
                        selected = showSystem,
                        onClick = { onToggleSystem(!showSystem) }
                    )
                }
            )
        }

        if (loading) {
            item(key = "loading") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 40.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    LoadingIndicator()
                    Text(
                        text = s.loadingApps,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else if (apps.isEmpty()) {
            item(key = "empty_apps") {
                ExpressiveCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        SealBadge(
                            icon = Icons.Rounded.Search,
                            container = MaterialTheme.colorScheme.surfaceContainerHigh,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = s.noAppsFound,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        } else {
            itemsIndexed(apps, key = { _, app -> app.packageName }) { index, app ->
                val icon = remember(app.packageName) { iconProvider(app.packageName) }
                val activeRule = guardRulesByUid[app.uid]?.takeIf {
                    it.blockAlways || it.blockBackground || it.limitForeground
                }
                val topRadius = if (index == 0) 28.dp else 8.dp
                val bottomRadius = if (index == apps.lastIndex) 28.dp else 8.dp
                val shape = RoundedCornerShape(
                    topStart = topRadius,
                    topEnd = topRadius,
                    bottomStart = bottomRadius,
                    bottomEnd = bottomRadius
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = if (index < apps.lastIndex) 4.dp else 0.dp)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = shape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shape)
                            .bouncyClickable { onAppSelected(app) }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 64.dp)
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            AppIcon(
                                icon = icon,
                                fallbackLetter = app.label.take(1).uppercase()
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = app.label,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (activeRule != null) {
                                    Spacer(Modifier.height(4.dp))
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        if (activeRule.blockAlways) {
                                            StatusBadge(
                                                text = s.guardBadgeAlwaysBlocked,
                                                color = statusColors.danger
                                            )
                                        } else {
                                            if (activeRule.blockBackground) {
                                                StatusBadge(
                                                    text = s.guardBadgeBgBlocked,
                                                    color = statusColors.warn
                                                )
                                            }
                                            if (activeRule.limitForeground) {
                                                StatusBadge(
                                                    text = formatSpeedBadge(s, activeRule),
                                                    color = statusColors.info
                                                )
                                            }
                                        }
                                    }
                                } else {
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = app.packageName,
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFont),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun StartListenSheet(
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
    var includeFiles by rememberSaveable { mutableStateOf(false) }

    ExpressiveSheet(onDismiss = onDismiss) {
        SheetHeader(
            title = title,
            subtitle = subtitle,
            monoSubtitle = showGuardOption,
            leading = {
                if (icon != null) {
                    AppIcon(
                        icon = icon,
                        fallbackLetter = title.take(1).uppercase()
                    )
                } else {
                    SealBadge(
                        icon = Icons.Rounded.Public,
                        container = MaterialTheme.colorScheme.tertiaryContainer,
                        tint = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                }
            }
        )

        if (!rootGranted) {
            NoticeCard(
                tone = NoticeTone.WARNING,
                icon = Icons.Rounded.Warning,
                title = s.rootBannerTitle,
                body = s.rootBannerBody
            )
        }

        if (showGuardOption) {
            val rowShape = RoundedCornerShape(18.dp)
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = rowShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(rowShape)
                    .bouncyClickable(onClick = onConfigureGuard)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 56.dp)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    SealBadge(
                        icon = Icons.Rounded.Shield,
                        size = 40.dp,
                        container = MaterialTheme.colorScheme.secondary,
                        tint = MaterialTheme.colorScheme.onSecondary
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = s.guardConfigureAction,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = s.guardSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            SettingRow(
                icon = Icons.Rounded.Description,
                title = s.includeFilesToggle,
                subtitle = s.includeFilesHint,
                onClick = { includeFiles = !includeFiles },
                trailing = {
                    IconSwitch(
                        checked = includeFiles,
                        onCheckedChange = { includeFiles = it },
                        icon = Icons.Rounded.Description
                    )
                },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
            )
        }

        if (canLaunch) {
            PrimaryActionButton(
                text = s.listenAndOpenBtn,
                onClick = { onListenAndOpen(includeFiles) },
                enabled = rootGranted,
                icon = Icons.Rounded.PlayArrow,
                modifier = Modifier.fillMaxWidth()
            )
            SecondaryActionButton(
                text = s.listenBackgroundBtn,
                onClick = { onListenOnly(includeFiles) },
                enabled = rootGranted,
                icon = Icons.Rounded.Sensors,
                modifier = Modifier.fillMaxWidth()
            )
        } else {
            PrimaryActionButton(
                text = s.listenBackgroundBtn,
                onClick = { onListenOnly(includeFiles) },
                enabled = rootGranted,
                icon = Icons.Rounded.Sensors,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

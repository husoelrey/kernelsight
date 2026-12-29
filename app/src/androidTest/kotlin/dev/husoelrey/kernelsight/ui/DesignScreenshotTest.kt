package dev.husoelrey.kernelsight.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.husoelrey.kernelsight.data.ActiveNetworkType
import dev.husoelrey.kernelsight.data.AppGuardLiveStat
import dev.husoelrey.kernelsight.data.AppGuardRule
import dev.husoelrey.kernelsight.data.BatteryInfo
import dev.husoelrey.kernelsight.data.CpuCoreInfo
import dev.husoelrey.kernelsight.data.DeviceDownloadLimits
import dev.husoelrey.kernelsight.data.EbpfEvent
import dev.husoelrey.kernelsight.data.EbpfEventType
import dev.husoelrey.kernelsight.data.EbpfStatus
import dev.husoelrey.kernelsight.data.GuardProfile
import dev.husoelrey.kernelsight.data.GuardRuntimeStatus
import dev.husoelrey.kernelsight.data.InstalledApp
import dev.husoelrey.kernelsight.data.IpIntel
import dev.husoelrey.kernelsight.data.MemoryInfo
import dev.husoelrey.kernelsight.data.PrivateDnsEntry
import dev.husoelrey.kernelsight.data.PrivateDnsManager
import dev.husoelrey.kernelsight.data.PrivateDnsMode
import dev.husoelrey.kernelsight.data.PrivateDnsSystemStatus
import dev.husoelrey.kernelsight.data.RootInfo
import dev.husoelrey.kernelsight.data.SpeedLimitScope
import dev.husoelrey.kernelsight.data.TelemetrySnapshot
import dev.husoelrey.kernelsight.data.ThermalInfo
import dev.husoelrey.kernelsight.service.CountrySummary
import dev.husoelrey.kernelsight.service.ServerSummary
import dev.husoelrey.kernelsight.service.TargetSession
import dev.husoelrey.kernelsight.ui.screens.AppsScreen
import dev.husoelrey.kernelsight.ui.screens.GuardRuleSheet
import dev.husoelrey.kernelsight.ui.screens.GuardScreen
import dev.husoelrey.kernelsight.ui.screens.InspectorScreen
import dev.husoelrey.kernelsight.ui.screens.SettingsScreen
import dev.husoelrey.kernelsight.ui.screens.StartListenSheet
import dev.husoelrey.kernelsight.ui.theme.KernelSightTheme
import dev.husoelrey.kernelsight.ui.theme.ThemeMode
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

@RunWith(AndroidJUnit4::class)
class DesignScreenshotTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun setUp() {
        composeRule.runOnUiThread {
            composeRule.activity.enableEdgeToEdge()
        }
        composeRule.mainClock.autoAdvance = false
    }

    @Test
    fun guard_active_dark() {
        renderShot("guard_active_dark", ThemeMode.DARK) {
            ActiveGuardContent(stringsFor(AppLanguage.EN))
        }
    }

    @Test
    fun guard_active_light() {
        renderShot("guard_active_light", ThemeMode.LIGHT) {
            ActiveGuardContent(stringsFor(AppLanguage.EN))
        }
    }

    @Test
    fun guard_active_scrolled_dark() {
        renderShot(
            name = "guard_active_scrolled_dark",
            themeMode = ThemeMode.DARK,
            afterSettle = {
                composeRule.onRoot().performTouchInput {
                    swipeUp(
                        startY = bottom * 0.82f,
                        endY = top + (bottom - top) * 0.18f,
                        durationMillis = 600L
                    )
                }
                settle(1200L)
            }
        ) {
            ActiveGuardContent(stringsFor(AppLanguage.EN))
        }
    }

    @Test
    fun guard_off_noroot_dark() {
        renderShot("guard_off_noroot_dark", ThemeMode.DARK) {
            GuardScreen(
                s = stringsFor(AppLanguage.EN),
                rootInfo = rootDenied,
                status = guardOffStatus,
                profiles = fakeProfiles,
                activeProfileId = "daily",
                rules = fakeGuardRules,
                deviceLimits = fakeDeviceLimits,
                liveStats = emptyMap(),
                privateDnsEntries = fakePrivateDnsEntries,
                privateDnsStatus = PrivateDnsSystemStatus(mode = PrivateDnsMode.AUTO),
                privateDnsBusy = false,
                privateDnsError = null,
                iconProvider = ::fakeIcon,
                onToggleGuard = {},
                onSelectProfile = {},
                onCreateProfile = { _, _ -> },
                onRenameProfile = { _, _ -> },
                onDuplicateProfile = {},
                onUpdateProfileDns = { _, _ -> },
                onDeleteProfile = {},
                onSaveDeviceLimits = {},
                onApplyPrivateDns = {},
                onRefreshPrivateDns = {},
                onAddCustomPrivateDns = { _, _ -> true },
                onRemoveCustomPrivateDns = {},
                onAddRuleClicked = {},
                onEditRule = {},
                onCheckRoot = {}
            )
        }
    }

    @Test
    fun guard_empty_dark() {
        renderShot("guard_empty_dark", ThemeMode.DARK) {
            GuardScreen(
                s = stringsFor(AppLanguage.EN),
                rootInfo = rootGranted,
                status = guardOffStatus,
                profiles = listOf(GuardProfile(id = "default", name = "Default")),
                activeProfileId = "default",
                rules = emptyList(),
                deviceLimits = DeviceDownloadLimits(),
                liveStats = emptyMap(),
                privateDnsEntries = fakePrivateDnsEntries,
                privateDnsStatus = PrivateDnsSystemStatus(mode = PrivateDnsMode.AUTO),
                privateDnsBusy = false,
                privateDnsError = null,
                iconProvider = ::fakeIcon,
                onToggleGuard = {},
                onSelectProfile = {},
                onCreateProfile = { _, _ -> },
                onRenameProfile = { _, _ -> },
                onDuplicateProfile = {},
                onUpdateProfileDns = { _, _ -> },
                onDeleteProfile = {},
                onSaveDeviceLimits = {},
                onApplyPrivateDns = {},
                onRefreshPrivateDns = {},
                onAddCustomPrivateDns = { _, _ -> true },
                onRemoveCustomPrivateDns = {},
                onAddRuleClicked = {},
                onEditRule = {},
                onCheckRoot = {}
            )
        }
    }

    @Test
    fun guard_rule_sheet_dark() {
        val s = stringsFor(AppLanguage.EN)
        renderShot("guard_rule_sheet_dark", ThemeMode.DARK) {
            ActiveGuardContent(s)
            GuardRuleSheet(
                s = s,
                appLabel = appInstagram.label,
                packageName = appInstagram.packageName,
                uid = appInstagram.uid,
                icon = fakeIcon(appInstagram.packageName),
                existingRule = ruleInstagram,
                onDismiss = {},
                onSave = {},
                onRemove = {}
            )
        }
    }

    @Test
    fun guard_profile_sheet_dark() {
        val s = stringsFor(AppLanguage.EN)
        renderShot(
            name = "guard_profile_sheet_dark",
            themeMode = ThemeMode.DARK,
            afterSettle = {
                val manageNodes = composeRule.onAllNodesWithContentDescription(s.guardProfileManage)
                    .fetchSemanticsNodes()
                if (manageNodes.isNotEmpty()) {
                    composeRule.onAllNodesWithContentDescription(s.guardProfileManage)
                        .onFirst()
                        .performClick()
                    settle(1200L)
                }
                val sheetOpen = composeRule.onAllNodesWithText(s.guardManageProfileTitle)
                    .fetchSemanticsNodes().isNotEmpty()
                if (!sheetOpen) {
                    composeRule.onAllNodes(hasText("Daily") and hasClickAction())
                        .onFirst()
                        .performClick()
                    settle(1200L)
                }
            }
        ) {
            ActiveGuardContent(s)
        }
    }

    @Test
    fun apps_dark() {
        renderShot("apps_dark", ThemeMode.DARK) {
            AppsContent(stringsFor(AppLanguage.EN))
        }
    }

    @Test
    fun apps_light() {
        renderShot("apps_light", ThemeMode.LIGHT) {
            AppsContent(stringsFor(AppLanguage.EN))
        }
    }

    @Test
    fun apps_listen_sheet_dark() {
        val s = stringsFor(AppLanguage.EN)
        renderShot("apps_listen_sheet_dark", ThemeMode.DARK) {
            AppsContent(s)
            StartListenSheet(
                s = s,
                title = appInstagram.label,
                subtitle = appInstagram.packageName,
                icon = fakeIcon(appInstagram.packageName),
                canLaunch = appInstagram.hasLauncher,
                rootGranted = true,
                showGuardOption = true,
                onDismiss = {},
                onConfigureGuard = {},
                onListenAndOpen = {},
                onListenOnly = {}
            )
        }
    }

    @Test
    fun inspector_running_dark() {
        renderShot("inspector_running_dark", ThemeMode.DARK) {
            RunningInspectorContent(stringsFor(AppLanguage.EN))
        }
    }

    @Test
    fun inspector_running_light() {
        renderShot("inspector_running_light", ThemeMode.LIGHT) {
            RunningInspectorContent(stringsFor(AppLanguage.EN))
        }
    }

    @Test
    fun inspector_servers_dark() {
        val s = stringsFor(AppLanguage.EN)
        renderShot(
            name = "inspector_servers_dark",
            themeMode = ThemeMode.DARK,
            afterSettle = {
                // "Servers" also appears in the non-clickable stat tile; match only clickable controls.
                composeRule.onAllNodes(hasText(s.viewServers) and hasClickAction())
                    .onLast()
                    .performClick()
                settle(1000L)
            }
        ) {
            RunningInspectorContent(s)
        }
    }

    @Test
    fun inspector_empty_dark() {
        renderShot("inspector_empty_dark", ThemeMode.DARK) {
            InspectorScreen(
                s = stringsFor(AppLanguage.EN),
                target = TargetSession(app = null, includeFiles = false),
                status = EbpfStatus(),
                countries = emptyList(),
                servers = emptyList(),
                events = emptyList(),
                exportBanner = null,
                iconProvider = ::fakeIcon,
                onPickAnotherApp = {},
                onOpenTargetApp = {},
                onStop = {},
                onResume = {},
                onExportJson = {},
                onClear = {},
                onDismissBanner = {}
            )
        }
    }

    @Test
    fun settings_dark() {
        renderShot("settings_dark", ThemeMode.DARK) {
            SettingsScreen(
                s = stringsFor(AppLanguage.EN),
                language = AppLanguage.EN,
                themeMode = ThemeMode.DARK,
                dynamicColor = false,
                rootInfo = rootGranted,
                snapshot = fakeTelemetry,
                bpfPins = fakeBpfPins,
                onSetLanguage = {},
                onSetThemeMode = {},
                onSetDynamicColor = {},
                onCheckRoot = {},
                onRefresh = {}
            )
        }
    }

    @Test
    fun settings_light() {
        renderShot("settings_light", ThemeMode.LIGHT) {
            SettingsScreen(
                s = stringsFor(AppLanguage.EN),
                language = AppLanguage.EN,
                themeMode = ThemeMode.LIGHT,
                dynamicColor = false,
                rootInfo = rootGranted,
                snapshot = fakeTelemetry,
                bpfPins = fakeBpfPins,
                onSetLanguage = {},
                onSetThemeMode = {},
                onSetDynamicColor = {},
                onCheckRoot = {},
                onRefresh = {}
            )
        }
    }

    @Test
    fun guard_active_tr_large() {
        renderShot("guard_active_tr_large", ThemeMode.DARK, fontScale = 1.3f) {
            ActiveGuardContent(stringsFor(AppLanguage.TR))
        }
    }

    @Test
    fun inspector_running_tr_large() {
        renderShot("inspector_running_tr_large", ThemeMode.DARK, fontScale = 1.3f) {
            RunningInspectorContent(stringsFor(AppLanguage.TR))
        }
    }

    private fun renderShot(
        name: String,
        themeMode: ThemeMode,
        fontScale: Float = 1f,
        afterSettle: (() -> Unit)? = null,
        content: @Composable () -> Unit
    ) {
        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(
                    density = baseDensity.density,
                    fontScale = fontScale
                )
            ) {
                KernelSightTheme(
                    themeMode = themeMode,
                    dynamicColor = false
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                            .statusBarsPadding()
                    ) {
                        content()
                    }
                }
            }
        }
        settle(2500L)
        afterSettle?.invoke()
        saveScreenshot(name)
    }

    private fun settle(millis: Long) {
        // Small steps matter: one big jump can skip the recomposition that starts an entrance animation.
        repeat(10) {
            composeRule.mainClock.advanceTimeBy(50L)
            composeRule.waitForIdle()
        }
        composeRule.mainClock.advanceTimeBy(millis)
        composeRule.waitForIdle()
    }

    private fun saveScreenshot(name: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.waitForIdleSync()
        SystemClock.sleep(150L)

        val bitmap: Bitmap = instrumentation.uiAutomation.takeScreenshot()
            ?: composeRule.onRoot().captureToImage().asAndroidBitmap()

        val baseDir = instrumentation.targetContext.getExternalFilesDir(null)
            ?: instrumentation.targetContext.filesDir
        val shotsDir = File(baseDir, "shots").apply { mkdirs() }
        val outFile = File(shotsDir, "$name.png")
        FileOutputStream(outFile).use { stream ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
                "Failed to save screenshot $name"
            }
        }
    }

    @Composable
    private fun ActiveGuardContent(s: AppStrings) {
        GuardScreen(
            s = s,
            rootInfo = rootGranted,
            status = guardActiveStatus,
            profiles = fakeProfiles,
            activeProfileId = "daily",
            rules = fakeGuardRules,
            deviceLimits = fakeDeviceLimits,
            liveStats = fakeLiveStats,
            privateDnsEntries = fakePrivateDnsEntries,
            privateDnsStatus = fakePrivateDnsStatus,
            privateDnsBusy = false,
            privateDnsError = null,
            iconProvider = ::fakeIcon,
            onToggleGuard = {},
            onSelectProfile = {},
            onCreateProfile = { _, _ -> },
            onRenameProfile = { _, _ -> },
            onDuplicateProfile = {},
            onUpdateProfileDns = { _, _ -> },
            onDeleteProfile = {},
            onSaveDeviceLimits = {},
            onApplyPrivateDns = {},
            onRefreshPrivateDns = {},
            onAddCustomPrivateDns = { _, _ -> true },
            onRemoveCustomPrivateDns = {},
            onAddRuleClicked = {},
            onEditRule = {},
            onCheckRoot = {}
        )
    }

    @Composable
    private fun AppsContent(s: AppStrings) {
        AppsScreen(
            s = s,
            rootInfo = rootGranted,
            ebpfStatus = ebpfRunningStatus,
            activeTarget = TargetSession(app = appInstagram, includeFiles = false),
            apps = fakeApps,
            guardRulesByUid = fakeGuardRulesByUid,
            loading = false,
            search = "",
            showSystem = false,
            iconProvider = ::fakeIcon,
            onSearchChange = {},
            onToggleSystem = {},
            onCheckRoot = {},
            onOpenInspector = {},
            onAppSelected = {},
            onWholeDeviceClicked = {}
        )
    }

    @Composable
    private fun RunningInspectorContent(s: AppStrings) {
        InspectorScreen(
            s = s,
            target = TargetSession(app = appInstagram, includeFiles = false),
            status = ebpfRunningStatus,
            countries = fakeCountries,
            servers = fakeServers,
            events = fakeEvents,
            exportBanner = null,
            iconProvider = ::fakeIcon,
            onPickAnotherApp = {},
            onOpenTargetApp = {},
            onStop = {},
            onResume = {},
            onExportJson = {},
            onClear = {},
            onDismissBanner = {}
        )
    }

    private val iconCache = HashMap<String, ImageBitmap>()

    private fun fakeIcon(packageName: String): ImageBitmap? {
        iconCache[packageName]?.let { return it }
        val spec = iconSpecs[packageName] ?: return null
        val bmp = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = spec.first }
        canvas.drawRoundRect(RectF(0f, 0f, 128f, 128f), 28f, 28f, bgPaint)
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            textSize = 58f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val baseline = 64f - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(spec.second, 64f, baseline, textPaint)
        val image = bmp.asImageBitmap()
        iconCache[packageName] = image
        return image
    }

    companion object {
        private val appInstagram = InstalledApp(
            uid = 10241,
            packageName = "com.instagram.android",
            label = "Instagram",
            isSystem = false,
            hasLauncher = true
        )
        private val appYouTube = InstalledApp(
            uid = 10242,
            packageName = "com.google.android.youtube",
            label = "YouTube",
            isSystem = false,
            hasLauncher = true
        )
        private val appChrome = InstalledApp(
            uid = 10243,
            packageName = "com.android.chrome",
            label = "Chrome",
            isSystem = false,
            hasLauncher = true
        )
        private val appSpotify = InstalledApp(
            uid = 10244,
            packageName = "com.spotify.music",
            label = "Spotify",
            isSystem = false,
            hasLauncher = true
        )
        private val appWhatsApp = InstalledApp(
            uid = 10245,
            packageName = "com.whatsapp",
            label = "WhatsApp",
            isSystem = false,
            hasLauncher = true
        )
        private val appTikTok = InstalledApp(
            uid = 10246,
            packageName = "com.zhiliaoapp.musically",
            label = "TikTok",
            isSystem = false,
            hasLauncher = true
        )

        private val fakeApps = listOf(
            appInstagram,
            appYouTube,
            appChrome,
            appSpotify,
            appWhatsApp,
            appTikTok
        )

        private val iconSpecs = mapOf(
            appInstagram.packageName to (0xFFE1306C.toInt() to "IG"),
            appYouTube.packageName to (0xFFFF0033.toInt() to "YT"),
            appChrome.packageName to (0xFF1A73E8.toInt() to "C"),
            appSpotify.packageName to (0xFF1DB954.toInt() to "S"),
            appWhatsApp.packageName to (0xFF25D366.toInt() to "W")
        )

        private val ruleInstagram = AppGuardRule(
            uid = appInstagram.uid,
            packageName = appInstagram.packageName,
            label = appInstagram.label,
            blockBackground = true,
            blockAlways = false,
            limitForeground = true,
            fgLimitKbps = 1024,
            limitScope = SpeedLimitScope.MOBILE_ONLY
        )
        private val ruleYouTube = AppGuardRule(
            uid = appYouTube.uid,
            packageName = appYouTube.packageName,
            label = appYouTube.label,
            blockBackground = true,
            blockAlways = false,
            limitForeground = true,
            fgLimitKbps = 2048,
            limitScope = SpeedLimitScope.BOTH
        )
        private val ruleTikTok = AppGuardRule(
            uid = appTikTok.uid,
            packageName = appTikTok.packageName,
            label = appTikTok.label,
            blockBackground = true,
            blockAlways = true,
            limitForeground = false,
            fgLimitKbps = 512,
            limitScope = SpeedLimitScope.MOBILE_ONLY
        )
        private val ruleSpotify = AppGuardRule(
            uid = appSpotify.uid,
            packageName = appSpotify.packageName,
            label = appSpotify.label,
            blockBackground = false,
            blockAlways = false,
            limitForeground = true,
            fgLimitKbps = 512,
            limitScope = SpeedLimitScope.WIFI_ONLY
        )
        private val ruleChrome = AppGuardRule(
            uid = appChrome.uid,
            packageName = appChrome.packageName,
            label = appChrome.label,
            blockBackground = true,
            blockAlways = false,
            limitForeground = false,
            fgLimitKbps = 1024,
            limitScope = SpeedLimitScope.MOBILE_ONLY
        )

        private val fakeGuardRules = listOf(
            ruleInstagram,
            ruleYouTube,
            ruleTikTok,
            ruleSpotify,
            ruleChrome
        )

        private val fakeGuardRulesByUid = fakeGuardRules.associateBy { it.uid }

        private val fakeDeviceLimits = DeviceDownloadLimits(wifiMbps = 60, mobileMbps = 15)

        private val fakeProfiles = listOf(
            GuardProfile(
                id = "daily",
                name = "Daily",
                deviceLimits = fakeDeviceLimits,
                rules = fakeGuardRules,
                privateDnsId = "adguard"
            ),
            GuardProfile(
                id = "travel",
                name = "Travel Saver",
                deviceLimits = DeviceDownloadLimits(wifiMbps = 25, mobileMbps = 5),
                rules = listOf(ruleInstagram, ruleYouTube, ruleTikTok),
                privateDnsId = "cloudflare"
            ),
            GuardProfile(
                id = "work",
                name = "Work Focus",
                deviceLimits = DeviceDownloadLimits(wifiMbps = 0, mobileMbps = 10),
                rules = listOf(ruleInstagram, ruleTikTok),
                privateDnsId = null
            )
        )

        private val fakeLiveStats = mapOf(
            appInstagram.uid to AppGuardLiveStat(
                uid = appInstagram.uid,
                liveBps = 778_240L,
                passedBytes = 148_500_000L,
                bgDroppedBytes = 42_600_000L,
                throttledBytes = 19_400_000L,
                bgDroppedPkts = 31_420L,
                throttledPkts = 14_810L
            ),
            appYouTube.uid to AppGuardLiveStat(
                uid = appYouTube.uid,
                liveBps = 0L,
                passedBytes = 212_000_000L,
                bgDroppedBytes = 68_200_000L,
                throttledBytes = 34_100_000L,
                bgDroppedPkts = 49_200L,
                throttledPkts = 24_300L
            ),
            appTikTok.uid to AppGuardLiveStat(
                uid = appTikTok.uid,
                liveBps = 0L,
                passedBytes = 0L,
                bgDroppedBytes = 54_800_000L,
                throttledBytes = 0L,
                bgDroppedPkts = 41_900L,
                throttledPkts = 0L
            ),
            appSpotify.uid to AppGuardLiveStat(
                uid = appSpotify.uid,
                liveBps = 163_840L,
                passedBytes = 84_500_000L,
                bgDroppedBytes = 0L,
                throttledBytes = 4_200_000L,
                bgDroppedPkts = 0L,
                throttledPkts = 3_150L
            ),
            appChrome.uid to AppGuardLiveStat(
                uid = appChrome.uid,
                liveBps = 0L,
                passedBytes = 46_200_000L,
                bgDroppedBytes = 12_900_000L,
                throttledBytes = 0L,
                bgDroppedPkts = 9_840L,
                throttledPkts = 0L
            )
        )

        private val guardActiveStatus = GuardRuntimeStatus(
            active = true,
            ready = true,
            daemonPid = 18492,
            foregroundUid = appInstagram.uid,
            foregroundAppLabel = appInstagram.label,
            activeNetwork = ActiveNetworkType.CELLULAR,
            error = null
        )

        private val guardOffStatus = GuardRuntimeStatus(
            active = false,
            ready = false,
            daemonPid = -1,
            foregroundUid = 0,
            foregroundAppLabel = "",
            activeNetwork = ActiveNetworkType.WIFI,
            error = null
        )

        private val fakePrivateDnsEntries = PrivateDnsManager.builtInEntries + PrivateDnsEntry(
            id = "custom_nextdns",
            label = "NextDNS",
            mode = PrivateDnsMode.HOSTNAME,
            hostname = "a4f9c2.dns.nextdns.io",
            isBuiltIn = false
        )

        private val fakePrivateDnsStatus = PrivateDnsSystemStatus(
            mode = PrivateDnsMode.HOSTNAME,
            specifier = "dns.adguard-dns.com"
        )

        private val rootGranted = RootInfo(
            granted = true,
            idOutput = "uid=0(root) gid=0(root) groups=0(root)",
            kernelVersion = "6.6.30-android15-8-g4a2c91e0",
            btfAvailable = true,
            selinuxMode = "Enforcing",
            binaryPath = "/data/app/dev.husoelrey.kernelsight/lib/arm64/librmx_ebpf_monitor.so",
            binaryExists = true,
            error = null
        )

        private val rootDenied = RootInfo(
            granted = false,
            idOutput = "",
            kernelVersion = "-",
            btfAvailable = false,
            selinuxMode = "-",
            binaryPath = "/data/app/dev.husoelrey.kernelsight/lib/arm64/librmx_ebpf_monitor.so",
            binaryExists = true,
            error = "KernelSU / su permission denied"
        )

        private val ebpfRunningStatus = EbpfStatus(
            running = true,
            ready = true,
            daemonPid = 21044,
            loadedProgs = 6,
            btf = true,
            totalCaptured = 326L,
            error = null
        )

        private val usServers = listOf(
            ServerSummary(
                key = "TCP:157.240.22.174:443",
                ip = "157.240.22.174",
                port = 443,
                protocol = "TCP",
                displayHost = "graph.instagram.com",
                intel = IpIntel(
                    ip = "157.240.22.174",
                    country = "United States",
                    countryCode = "US",
                    flag = "🇺🇸",
                    city = "Menlo Park",
                    org = "Meta Platforms, Inc.",
                    hostname = "instagram-p42-shv-01-sjc3.fbcdn.net"
                ),
                hitCount = 64,
                bytes = 0L,
                lastSeen = "21:14:08.412",
                lastState = "ESTABLISHED",
                apps = listOf("Instagram")
            ),
            ServerSummary(
                key = "UDP:157.240.241.63:443",
                ip = "157.240.241.63",
                port = 443,
                protocol = "UDP",
                displayHost = "scontent-iad3-2.cdninstagram.com",
                intel = IpIntel(
                    ip = "157.240.241.63",
                    country = "United States",
                    countryCode = "US",
                    flag = "🇺🇸",
                    city = "Ashburn",
                    org = "Meta Platforms, Inc.",
                    hostname = "edge-star-mini-shv-02-iad3.facebook.com"
                ),
                hitCount = 48,
                bytes = 2_845_120L,
                lastSeen = "21:14:09.105",
                lastState = "",
                apps = listOf("Instagram")
            ),
            ServerSummary(
                key = "TCP:31.13.71.52:443",
                ip = "31.13.71.52",
                port = 443,
                protocol = "TCP",
                displayHost = "edge-chat.instagram.com",
                intel = IpIntel(
                    ip = "31.13.71.52",
                    country = "United States",
                    countryCode = "US",
                    flag = "🇺🇸",
                    city = "San Jose",
                    org = "Meta Platforms, Inc.",
                    hostname = "edge-mqtt-shv-01-sjc3.facebook.com"
                ),
                hitCount = 29,
                bytes = 0L,
                lastSeen = "21:14:07.884",
                lastState = "ESTABLISHED",
                apps = listOf("Instagram")
            ),
            ServerSummary(
                key = "DNS:i.instagram.com",
                ip = "157.240.22.174",
                port = 53,
                protocol = "DNS",
                displayHost = "i.instagram.com",
                intel = IpIntel(
                    ip = "157.240.22.174",
                    country = "United States",
                    countryCode = "US",
                    flag = "🇺🇸",
                    city = "Menlo Park",
                    org = "Meta Platforms, Inc.",
                    hostname = "i.instagram.com"
                ),
                hitCount = 18,
                bytes = 1_440L,
                lastSeen = "21:14:06.219",
                lastState = "",
                apps = listOf("Instagram")
            )
        )

        private val deServers = listOf(
            ServerSummary(
                key = "UDP:185.60.216.63:443",
                ip = "185.60.216.63",
                port = 443,
                protocol = "UDP",
                displayHost = "scontent-fra3-1.cdninstagram.com",
                intel = IpIntel(
                    ip = "185.60.216.63",
                    country = "Germany",
                    countryCode = "DE",
                    flag = "🇩🇪",
                    city = "Frankfurt",
                    org = "Meta Platforms Ireland",
                    hostname = "edge-star-mini6-shv-01-fra3.facebook.com"
                ),
                hitCount = 41,
                bytes = 4_120_640L,
                lastSeen = "21:14:09.302",
                lastState = "",
                apps = listOf("Instagram")
            ),
            ServerSummary(
                key = "TCP:157.240.252.27:443",
                ip = "157.240.252.27",
                port = 443,
                protocol = "TCP",
                displayHost = "video-fra5-2.xx.fbcdn.net",
                intel = IpIntel(
                    ip = "157.240.252.27",
                    country = "Germany",
                    countryCode = "DE",
                    flag = "🇩🇪",
                    city = "Frankfurt",
                    org = "Meta Platforms, Inc.",
                    hostname = "video-fra5-2.xx.fbcdn.net"
                ),
                hitCount = 27,
                bytes = 0L,
                lastSeen = "21:14:08.771",
                lastState = "ESTABLISHED",
                apps = listOf("Instagram")
            ),
            ServerSummary(
                key = "TCP:157.240.252.174:443",
                ip = "157.240.252.174",
                port = 443,
                protocol = "TCP",
                displayHost = "static.cdninstagram.com",
                intel = IpIntel(
                    ip = "157.240.252.174",
                    country = "Germany",
                    countryCode = "DE",
                    flag = "🇩🇪",
                    city = "Frankfurt",
                    org = "Akamai Edge",
                    hostname = "static.cdninstagram.com"
                ),
                hitCount = 15,
                bytes = 0L,
                lastSeen = "21:14:05.910",
                lastState = "TIME_WAIT",
                apps = listOf("Instagram")
            )
        )

        private val ieServers = listOf(
            ServerSummary(
                key = "TCP:179.60.193.20:443",
                ip = "179.60.193.20",
                port = 443,
                protocol = "TCP",
                displayHost = "rupload.facebook.com",
                intel = IpIntel(
                    ip = "179.60.193.20",
                    country = "Ireland",
                    countryCode = "IE",
                    flag = "🇮🇪",
                    city = "Dublin",
                    org = "Meta Platforms Ireland",
                    hostname = "rupload-shv-01-dub4.facebook.com"
                ),
                hitCount = 24,
                bytes = 0L,
                lastSeen = "21:14:08.004",
                lastState = "ESTABLISHED",
                apps = listOf("Instagram")
            ),
            ServerSummary(
                key = "TCP:31.13.90.36:443",
                ip = "31.13.90.36",
                port = 443,
                protocol = "TCP",
                displayHost = "analytics.edge.instagram.com",
                intel = IpIntel(
                    ip = "31.13.90.36",
                    country = "Ireland",
                    countryCode = "IE",
                    flag = "🇮🇪",
                    city = "Dublin",
                    org = "Meta Platforms Ireland",
                    hostname = "edge-star-shv-02-dub4.facebook.com"
                ),
                hitCount = 19,
                bytes = 0L,
                lastSeen = "21:14:07.115",
                lastState = "CLOSE_WAIT",
                apps = listOf("Instagram")
            ),
            ServerSummary(
                key = "UDP:31.13.90.51:443",
                ip = "31.13.90.51",
                port = 443,
                protocol = "UDP",
                displayHost = "mqtt-mini.facebook.com",
                intel = IpIntel(
                    ip = "31.13.90.51",
                    country = "Ireland",
                    countryCode = "IE",
                    flag = "🇮🇪",
                    city = "Dublin",
                    org = "Meta Platforms Ireland",
                    hostname = "mqtt-mini-shv-01-dub4.facebook.com"
                ),
                hitCount = 11,
                bytes = 18_432L,
                lastSeen = "21:14:04.512",
                lastState = "",
                apps = listOf("Instagram")
            )
        )

        private val trServers = listOf(
            ServerSummary(
                key = "UDP:185.60.219.52:443",
                ip = "185.60.219.52",
                port = 443,
                protocol = "UDP",
                displayHost = "scontent-ist1-1.cdninstagram.com",
                intel = IpIntel(
                    ip = "185.60.219.52",
                    country = "Turkey",
                    countryCode = "TR",
                    flag = "🇹🇷",
                    city = "Istanbul",
                    org = "Turkcell Edge Cache",
                    hostname = "scontent-ist1-1.cdninstagram.com"
                ),
                hitCount = 22,
                bytes = 1_960_320L,
                lastSeen = "21:14:09.018",
                lastState = "",
                apps = listOf("Instagram")
            ),
            ServerSummary(
                key = "TCP:185.60.219.14:443",
                ip = "185.60.219.14",
                port = 443,
                protocol = "TCP",
                displayHost = "edge-ig-ist.fbcdn.net",
                intel = IpIntel(
                    ip = "185.60.219.14",
                    country = "Turkey",
                    countryCode = "TR",
                    flag = "🇹🇷",
                    city = "Istanbul",
                    org = "Turk Telekom Edge",
                    hostname = "edge-ig-ist.fbcdn.net"
                ),
                hitCount = 13,
                bytes = 0L,
                lastSeen = "21:14:06.640",
                lastState = "ESTABLISHED",
                apps = listOf("Instagram")
            )
        )

        private val localServers = listOf(
            ServerSummary(
                key = "DNS:192.168.1.1:53",
                ip = "192.168.1.1",
                port = 53,
                protocol = "DNS",
                displayHost = "gateway.lan",
                intel = IpIntel(
                    ip = "192.168.1.1",
                    country = "Local Network",
                    countryCode = "LOC",
                    flag = "🏠",
                    org = "Private / LAN",
                    isLocal = true
                ),
                hitCount = 8,
                bytes = 640L,
                lastSeen = "21:14:03.901",
                lastState = "",
                apps = listOf("Instagram")
            ),
            ServerSummary(
                key = "UDP:192.168.1.24:5353",
                ip = "192.168.1.24",
                port = 5353,
                protocol = "UDP",
                displayHost = "192.168.1.24",
                intel = IpIntel(
                    ip = "192.168.1.24",
                    country = "Local Network",
                    countryCode = "LOC",
                    flag = "🏠",
                    org = "Private / LAN",
                    isLocal = true
                ),
                hitCount = 3,
                bytes = 512L,
                lastSeen = "21:13:58.112",
                lastState = "",
                apps = listOf("Instagram")
            )
        )

        private val fakeCountries = listOf(
            CountrySummary(
                countryKey = "US",
                countryName = "United States",
                flag = "🇺🇸",
                isLocal = false,
                hitCount = usServers.sumOf { it.hitCount },
                serverCount = usServers.size,
                orgs = listOf("Meta Platforms, Inc."),
                servers = usServers
            ),
            CountrySummary(
                countryKey = "DE",
                countryName = "Germany",
                flag = "🇩🇪",
                isLocal = false,
                hitCount = deServers.sumOf { it.hitCount },
                serverCount = deServers.size,
                orgs = listOf("Meta Platforms Ireland", "Akamai Edge"),
                servers = deServers
            ),
            CountrySummary(
                countryKey = "IE",
                countryName = "Ireland",
                flag = "🇮🇪",
                isLocal = false,
                hitCount = ieServers.sumOf { it.hitCount },
                serverCount = ieServers.size,
                orgs = listOf("Meta Platforms Ireland"),
                servers = ieServers
            ),
            CountrySummary(
                countryKey = "TR",
                countryName = "Turkey",
                flag = "🇹🇷",
                isLocal = false,
                hitCount = trServers.sumOf { it.hitCount },
                serverCount = trServers.size,
                orgs = listOf("Turkcell Edge Cache", "Turk Telekom Edge"),
                servers = trServers
            ),
            CountrySummary(
                countryKey = "LOCAL",
                countryName = "Local Network",
                flag = "🏠",
                isLocal = true,
                hitCount = localServers.sumOf { it.hitCount },
                serverCount = localServers.size,
                orgs = listOf("Private / LAN"),
                servers = localServers
            )
        )

        private val fakeServers = (usServers + deServers + ieServers + trServers + localServers)
            .sortedByDescending { it.hitCount }

        private val fakeEvents = listOf(
            EbpfEvent(
                seqId = 108L,
                tsNs = 842_190_000_000L,
                wallTime = "21:14:09.302",
                type = EbpfEventType.NET_UDP,
                pid = 24812,
                uid = appInstagram.uid,
                appLabel = appInstagram.label,
                packageName = appInstagram.packageName,
                comm = "RenderThread",
                bytes = 1350,
                family = "AF_INET",
                saddr = "10.42.0.14",
                sport = 51482,
                daddr = "185.60.216.63",
                dport = 443
            ),
            EbpfEvent(
                seqId = 107L,
                tsNs = 842_120_000_000L,
                wallTime = "21:14:09.105",
                type = EbpfEventType.NET_UDP,
                pid = 24812,
                uid = appInstagram.uid,
                appLabel = appInstagram.label,
                packageName = appInstagram.packageName,
                comm = "liger-net",
                bytes = 1420,
                family = "AF_INET",
                saddr = "10.42.0.14",
                sport = 49112,
                daddr = "157.240.241.63",
                dport = 443
            ),
            EbpfEvent(
                seqId = 106L,
                tsNs = 841_900_000_000L,
                wallTime = "21:14:08.412",
                type = EbpfEventType.NET_TCP,
                pid = 24812,
                uid = appInstagram.uid,
                appLabel = appInstagram.label,
                packageName = appInstagram.packageName,
                comm = "liger-net",
                family = "AF_INET",
                saddr = "10.42.0.14",
                sport = 46028,
                daddr = "157.240.22.174",
                dport = 443,
                oldstate = "SYN_SENT",
                newstate = "ESTABLISHED"
            ),
            EbpfEvent(
                seqId = 105L,
                tsNs = 841_740_000_000L,
                wallTime = "21:14:08.004",
                type = EbpfEventType.NET_TCP,
                pid = 24812,
                uid = appInstagram.uid,
                appLabel = appInstagram.label,
                packageName = appInstagram.packageName,
                comm = "ig-upload",
                family = "AF_INET",
                saddr = "10.42.0.14",
                sport = 45990,
                daddr = "179.60.193.20",
                dport = 443,
                oldstate = "SYN_SENT",
                newstate = "ESTABLISHED"
            ),
            EbpfEvent(
                seqId = 104L,
                tsNs = 841_220_000_000L,
                wallTime = "21:14:06.219",
                type = EbpfEventType.DNS,
                pid = 24812,
                uid = appInstagram.uid,
                appLabel = appInstagram.label,
                packageName = appInstagram.packageName,
                comm = "netd-dns",
                domain = "i.instagram.com",
                bytes = 84,
                daddr = "157.240.22.174",
                dport = 53
            ),
            EbpfEvent(
                seqId = 103L,
                tsNs = 840_890_000_000L,
                wallTime = "21:14:05.910",
                type = EbpfEventType.NET_TCP,
                pid = 24812,
                uid = appInstagram.uid,
                appLabel = appInstagram.label,
                packageName = appInstagram.packageName,
                comm = "liger-net",
                family = "AF_INET",
                saddr = "10.42.0.14",
                sport = 45210,
                daddr = "157.240.252.174",
                dport = 443,
                oldstate = "FIN_WAIT1",
                newstate = "TIME_WAIT"
            ),
            EbpfEvent(
                seqId = 102L,
                tsNs = 840_100_000_000L,
                wallTime = "21:14:04.512",
                type = EbpfEventType.OPENAT,
                pid = 24812,
                uid = appInstagram.uid,
                appLabel = appInstagram.label,
                packageName = appInstagram.packageName,
                comm = "ig-disk",
                path = "/data/user/0/com.instagram.android/cache/feed_media_v3.db"
            ),
            EbpfEvent(
                seqId = 101L,
                tsNs = 839_600_000_000L,
                wallTime = "21:14:03.901",
                type = EbpfEventType.DNS,
                pid = 24812,
                uid = appInstagram.uid,
                appLabel = appInstagram.label,
                packageName = appInstagram.packageName,
                comm = "netd-dns",
                domain = "graph.instagram.com",
                bytes = 92,
                daddr = "192.168.1.1",
                dport = 53
            )
        )

        private val fakeTelemetry = TelemetrySnapshot(
            timestampMs = 1_766_940_000_000L,
            cpus = listOf(
                CpuCoreInfo(0, 1_400_000L, 2_000_000L),
                CpuCoreInfo(1, 1_400_000L, 2_000_000L),
                CpuCoreInfo(2, 1_250_000L, 2_000_000L),
                CpuCoreInfo(3, 1_250_000L, 2_000_000L),
                CpuCoreInfo(4, 1_800_000L, 2_600_000L),
                CpuCoreInfo(5, 1_800_000L, 2_600_000L),
                CpuCoreInfo(6, 2_200_000L, 2_600_000L),
                CpuCoreInfo(7, 2_200_000L, 2_600_000L)
            ),
            battery = BatteryInfo(
                capacityPct = 82,
                status = "Discharging",
                voltageMv = 3940,
                currentMa = -420,
                tempC = 33.4f,
                health = "Good"
            ),
            memory = MemoryInfo(
                totalMb = 8192L,
                availableMb = 3240L,
                swapTotalMb = 4096L,
                swapFreeMb = 2890L
            ),
            thermals = listOf(
                ThermalInfo("cpu-big", 41.2f),
                ThermalInfo("gpu", 38.5f),
                ThermalInfo("skin", 34.8f),
                ThermalInfo("battery", 33.4f)
            ),
            loadAvg = "1.42  1.18  0.96",
            uptimeSec = 278_460L
        )

        private val fakeBpfPins = listOf(
            "map_netd_uid_counterset_map",
            "map_netd_app_uid_stats_map",
            "prog_netd_cgroupskb_ingress_stats",
            "prog_netd_cgroupskb_egress_stats",
            "prog_timeInState_tracepoint_sched_sched_switch",
            "map_kernelsight_guard_rules",
            "map_kernelsight_guard_stats"
        )
    }
}

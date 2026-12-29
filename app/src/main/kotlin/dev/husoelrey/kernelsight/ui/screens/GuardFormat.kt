package dev.husoelrey.kernelsight.ui.screens

import dev.husoelrey.kernelsight.data.AppGuardRule
import dev.husoelrey.kernelsight.data.SpeedLimitScope
import dev.husoelrey.kernelsight.ui.AppStrings
import java.util.Locale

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

fun formatDataSize(bytes: Long): String = when {
    bytes >= 1_073_741_824L -> String.format(Locale.US, "%.2f GB", bytes / 1_073_741_824f)
    bytes >= 1_048_576L -> String.format(Locale.US, "%.1f MB", bytes / 1_048_576f)
    bytes >= 1024L -> "${bytes / 1024L} KB"
    else -> "$bytes B"
}

package dev.husoelrey.kernelsight.data

enum class SpeedLimitScope(val id: String) {
    MOBILE_ONLY("MOBILE"),
    BOTH("BOTH"),
    WIFI_ONLY("WIFI");

    companion object {
        fun fromId(raw: String?): SpeedLimitScope = when (raw?.uppercase()) {
            "MOBILE", "MOBILE_ONLY", "CELLULAR" -> MOBILE_ONLY
            "WIFI", "WIFI_ONLY" -> WIFI_ONLY
            else -> BOTH
        }
    }
}

enum class ActiveNetworkType {
    WIFI,
    CELLULAR,
    UNKNOWN
}

data class DeviceDownloadLimits(val wifiMbps: Int = 0, val mobileMbps: Int = 0) {
    val enabled: Boolean get() = wifiMbps > 0 || mobileMbps > 0

    companion object {
        const val MAX_MBPS = 130
    }
}

data class AppGuardRule(
    val uid: Int,
    val packageName: String,
    val label: String,
    val blockBackground: Boolean = true,
    val blockAlways: Boolean = false,
    val limitForeground: Boolean = true,
    val fgLimitKbps: Int = 1024, // 1024 KB/s = 1 MB/s default
    val limitScope: SpeedLimitScope = SpeedLimitScope.MOBILE_ONLY
) {
    fun toKernelFlags(): Int {
        var f = 0
        if (blockBackground) f = f or 1
        if (blockAlways) f = f or 2
        if (limitForeground && fgLimitKbps > 0) f = f or 4
        return f
    }

    fun toRateBytesPerSec(): Long = if (limitForeground && fgLimitKbps > 0) fgLimitKbps.toLong() * 1024L else 0L

    fun appliesTo(net: ActiveNetworkType): Boolean = when (limitScope) {
        SpeedLimitScope.BOTH -> true
        SpeedLimitScope.MOBILE_ONLY -> net != ActiveNetworkType.WIFI
        SpeedLimitScope.WIFI_ONLY -> net != ActiveNetworkType.CELLULAR
    }
}

data class AppGuardLiveStat(
    val uid: Int,
    val liveBps: Long = 0L,
    val passedBytes: Long = 0L,
    val bgDroppedBytes: Long = 0L,
    val throttledBytes: Long = 0L,
    val bgDroppedPkts: Long = 0L,
    val throttledPkts: Long = 0L
)

data class GuardRuntimeStatus(
    val active: Boolean = false,
    val ready: Boolean = false,
    val daemonPid: Int = -1,
    val foregroundUid: Int = 0,
    val foregroundAppLabel: String = "",
    val activeNetwork: ActiveNetworkType = ActiveNetworkType.UNKNOWN,
    val error: String? = null
)

data class GuardProfile(
    val id: String,
    val name: String,
    val deviceLimits: DeviceDownloadLimits = DeviceDownloadLimits(),
    val rules: List<AppGuardRule> = emptyList(),
    val privateDnsId: String? = null
)

enum class PrivateDnsMode(val androidValue: String) {
    OFF("off"),
    AUTO("opportunistic"),
    HOSTNAME("hostname");

    companion object {
        fun fromAndroidSetting(raw: String?): PrivateDnsMode = when (raw?.trim()?.lowercase()) {
            "off" -> OFF
            "hostname" -> HOSTNAME
            else -> AUTO
        }
    }
}

data class PrivateDnsEntry(
    val id: String,
    val label: String,
    val mode: PrivateDnsMode,
    val hostname: String? = null,
    val isBuiltIn: Boolean = false
)

data class PrivateDnsSystemStatus(
    val mode: PrivateDnsMode = PrivateDnsMode.AUTO,
    val specifier: String = ""
)

package dev.husoelrey.kernelsight.data

data class AppGuardRule(
    val uid: Int,
    val packageName: String,
    val label: String,
    val blockBackground: Boolean = true,
    val blockAlways: Boolean = false,
    val limitForeground: Boolean = true,
    val fgLimitKbps: Int = 1024 // 1024 KB/s = 1 MB/s default
) {
    fun toKernelFlags(): Int {
        var f = 0
        if (blockBackground) f = f or 1
        if (blockAlways) f = f or 2
        if (limitForeground && fgLimitKbps > 0) f = f or 4
        return f
    }

    fun toRateBytesPerSec(): Long = if (limitForeground && fgLimitKbps > 0) fgLimitKbps.toLong() * 1024L else 0L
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
    val error: String? = null
)

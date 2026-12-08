package dev.husoelrey.kernelsight.data

data class RootInfo(
    val granted: Boolean = false,
    val idOutput: String = "",
    val kernelVersion: String = "-",
    val btfAvailable: Boolean = false,
    val selinuxMode: String = "-",
    val binaryPath: String = "",
    val binaryExists: Boolean = false,
    val error: String? = null
)

data class CpuCoreInfo(
    val coreId: Int,
    val curFreqKhz: Long,
    val maxFreqKhz: Long
) {
    val curMhz: Int get() = (curFreqKhz / 1000L).toInt()
    val maxMhz: Int get() = (maxFreqKhz / 1000L).toInt()
    val ratio: Float get() = if (maxFreqKhz > 0) (curFreqKhz.toFloat() / maxFreqKhz).coerceIn(0f, 1f) else 0f
}

data class BatteryInfo(
    val capacityPct: Int = -1,
    val status: String = "-",
    val voltageMv: Int = 0,
    val currentMa: Int = 0,
    val tempC: Float = 0f,
    val health: String = "-"
)

data class MemoryInfo(
    val totalMb: Long = 0,
    val availableMb: Long = 0,
    val swapTotalMb: Long = 0,
    val swapFreeMb: Long = 0
) {
    val usedMb: Long get() = (totalMb - availableMb).coerceAtLeast(0)
    val usedRatio: Float get() = if (totalMb > 0) (usedMb.toFloat() / totalMb).coerceIn(0f, 1f) else 0f
}

data class ThermalInfo(
    val name: String,
    val tempC: Float
)

data class ProcessEntry(
    val pid: Int,
    val uid: Int,
    val rssKb: Long,
    val name: String,
    val appLabel: String,
    val packageName: String
)

data class TelemetrySnapshot(
    val timestampMs: Long = 0L,
    val cpus: List<CpuCoreInfo> = emptyList(),
    val battery: BatteryInfo = BatteryInfo(),
    val memory: MemoryInfo = MemoryInfo(),
    val thermals: List<ThermalInfo> = emptyList(),
    val loadAvg: String = "-",
    val uptimeSec: Long = 0L
)

enum class EbpfEventType(val code: String, val badge: String) {
    DNS("dns", "DNS"),
    NET_UDP("net_udp", "UDP"),
    NET_TCP("net_tcp", "TCP"),
    EXEC("exec", "EXEC"),
    OPENAT("openat", "OPEN"),
    UNKNOWN("unknown", "SYS")
}

data class EbpfEvent(
    val seqId: Long,
    val tsNs: Long,
    val wallTime: String,
    val type: EbpfEventType,
    val pid: Int,
    val uid: Int,
    val appLabel: String,
    val packageName: String,
    val comm: String,
    val path: String = "",
    val domain: String = "",
    val bytes: Int = 0,
    val family: String = "",
    val saddr: String = "",
    val sport: Int = 0,
    val daddr: String = "",
    val dport: Int = 0,
    val oldstate: String = "",
    val newstate: String = ""
)

data class EbpfStatus(
    val running: Boolean = false,
    val ready: Boolean = false,
    val daemonPid: Int = -1,
    val loadedProgs: Int = 0,
    val btf: Boolean = false,
    val totalCaptured: Long = 0L,
    val error: String? = null
)

data class AppTrafficStat(
    val uid: Int,
    val appLabel: String,
    val packageName: String,
    val tcpCount: Int = 0,
    val dnsCount: Int = 0,
    val udpCount: Int = 0,
    val udpBytes: Long = 0L,
    val execCount: Int = 0,
    val openCount: Int = 0,
    val recentDomains: List<String> = emptyList(),
    val recentDest: String = ""
) {
    val netCount: Int get() = tcpCount + dnsCount + udpCount
    val totalCount: Int get() = tcpCount + dnsCount + udpCount + execCount + openCount
}

data class RateSample(
    val netEvents: Int = 0,
    val sysEvents: Int = 0
) {
    val total: Int get() = netEvents + sysEvents
}

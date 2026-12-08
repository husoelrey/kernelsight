package dev.husoelrey.kernelsight.data

import android.content.Context
import java.io.File

/**
 * Strictly read-only sysfs/procfs hardware telemetry & process collector.
 */
class TelemetryCollector(
    private val context: Context,
    private val uidResolver: AppUidResolver
) {
    fun getMonitorBinaryPath(): String {
        return File(context.applicationInfo.nativeLibraryDir, "librmx_ebpf_monitor.so").absolutePath
    }

    suspend fun probeRoot(): RootInfo {
        val binPath = getMonitorBinaryPath()
        val binExists = File(binPath).exists()

        val res = RootShell.execRoot(
            """
            echo "ID=$(id 2>&1)"
            echo "UNAME=$(uname -r 2>&1)"
            echo "BTF=$( [ -r /sys/kernel/btf/vmlinux ] && echo 1 || echo 0 )"
            echo "SELINUX=$(getenforce 2>/dev/null || echo unknown)"
            """.trimIndent()
        )

        if (res.exitCode != 0 || !res.stdout.contains("uid=0")) {
            return RootInfo(
                granted = false,
                idOutput = res.stdout.ifBlank { "Root izni alinamadi" },
                binaryPath = binPath,
                binaryExists = binExists,
                error = res.stderr.ifBlank { "KernelSU / su izni verilmedi" }
            )
        }

        val map = parseKeyValues(res.stdout)
        return RootInfo(
            granted = true,
            idOutput = map["ID"] ?: "uid=0(root)",
            kernelVersion = map["UNAME"] ?: "-",
            btfAvailable = map["BTF"] == "1",
            selinuxMode = map["SELINUX"] ?: "-",
            binaryPath = binPath,
            binaryExists = binExists
        )
    }

    suspend fun collectSnapshot(): TelemetrySnapshot {
        val script = """
            echo "@@CPU"
            for i in 0 1 2 3 4 5 6 7; do
              c=$(cat /sys/devices/system/cpu/cpu${'$'}i/cpufreq/scaling_cur_freq 2>/dev/null || echo 0)
              m=$(cat /sys/devices/system/cpu/cpu${'$'}i/cpufreq/cpuinfo_max_freq 2>/dev/null || echo 0)
              [ "${'$'}m" -gt 0 ] 2>/dev/null && echo "${'$'}i:${'$'}c:${'$'}m"
            done
            echo "@@BAT"
            for f in capacity status voltage_now current_now temp health; do
              echo "${'$'}f=$(cat /sys/class/power_supply/battery/${'$'}f 2>/dev/null)"
            done
            echo "@@MEM"
            grep -E '^(MemTotal|MemAvailable|SwapTotal|SwapFree):' /proc/meminfo 2>/dev/null
            echo "@@LOAD"
            cat /proc/loadavg 2>/dev/null
            echo "@@UPTIME"
            cat /proc/uptime 2>/dev/null
            echo "@@THERMAL"
            for z in /sys/class/thermal/thermal_zone*; do
              t=$(cat "${'$'}z/type" 2>/dev/null)
              v=$(cat "${'$'}z/temp" 2>/dev/null)
              [ -n "${'$'}t" ] && [ -n "${'$'}v" ] && echo "${'$'}t=${'$'}v"
            done
        """.trimIndent()

        val res = RootShell.execRoot(script, timeoutSec = 5L)
        if (res.exitCode != 0) return TelemetrySnapshot(timestampMs = System.currentTimeMillis())

        var section = ""
        val cpus = mutableListOf<CpuCoreInfo>()
        val batMap = mutableMapOf<String, String>()
        val memMap = mutableMapOf<String, Long>()
        var loadAvg = "-"
        var uptimeSec = 0L
        val thermals = mutableListOf<ThermalInfo>()

        for (rawLine in res.stdout.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("@@")) {
                section = line.removePrefix("@@")
                continue
            }
            when (section) {
                "CPU" -> {
                    val parts = line.split(':')
                    if (parts.size == 3) {
                        val id = parts[0].toIntOrNull() ?: continue
                        val cur = parts[1].toLongOrNull() ?: 0L
                        val max = parts[2].toLongOrNull() ?: 0L
                        cpus += CpuCoreInfo(id, cur, max)
                    }
                }
                "BAT" -> {
                    val idx = line.indexOf('=')
                    if (idx > 0) batMap[line.substring(0, idx)] = line.substring(idx + 1)
                }
                "MEM" -> {
                    val parts = line.split(Regex("\\s+"))
                    if (parts.size >= 2) {
                        val key = parts[0].removeSuffix(":")
                        val kb = parts[1].toLongOrNull() ?: 0L
                        memMap[key] = kb / 1024L
                    }
                }
                "LOAD" -> {
                    val parts = line.split(Regex("\\s+"))
                    if (parts.size >= 3) loadAvg = "${parts[0]}  ${parts[1]}  ${parts[2]}"
                }
                "UPTIME" -> {
                    val secStr = line.substringBefore(' ').substringBefore('.')
                    uptimeSec = secStr.toLongOrNull() ?: 0L
                }
                "THERMAL" -> {
                    val idx = line.indexOf('=')
                    if (idx > 0) {
                        val name = line.substring(0, idx)
                        val rawVal = line.substring(idx + 1).toLongOrNull() ?: continue
                        // Filter invalid MediaTek dummy sensors (-127000, 0, etc.)
                        val tempC = if (rawVal > 1000 || rawVal < -1000) rawVal / 1000f else rawVal.toFloat()
                        if (tempC in 5f..115f) {
                            thermals += ThermalInfo(name, tempC)
                        }
                    }
                }
            }
        }

        // Normalize voltage (some MTK kernels report mV like 3928, others uV like 3928000)
        val rawV = batMap["voltage_now"]?.toIntOrNull() ?: 0
        val voltageMv = if (rawV > 100_000) rawV / 1000 else rawV
        val rawI = batMap["current_now"]?.toIntOrNull() ?: 0
        val currentMa = if (kotlin.math.abs(rawI) > 100_000) rawI / 1000 else rawI
        val rawBatTemp = batMap["temp"]?.toFloatOrNull() ?: 0f
        val batTempC = if (rawBatTemp > 150f) rawBatTemp / 10f else rawBatTemp

        val battery = BatteryInfo(
            capacityPct = batMap["capacity"]?.toIntOrNull() ?: -1,
            status = batMap["status"].orEmpty().ifBlank { "-" },
            voltageMv = voltageMv,
            currentMa = currentMa,
            tempC = batTempC,
            health = batMap["health"].orEmpty().ifBlank { "-" }
        )

        val memory = MemoryInfo(
            totalMb = memMap["MemTotal"] ?: 0L,
            availableMb = memMap["MemAvailable"] ?: 0L,
            swapTotalMb = memMap["SwapTotal"] ?: 0L,
            swapFreeMb = memMap["SwapFree"] ?: 0L
        )

        // Prioritize most meaningful thermal zones first, deduplicating near-identical names
        val sortedThermals = thermals
            .distinctBy { it.name }
            .sortedByDescending { it.tempC }
            .take(18)

        return TelemetrySnapshot(
            timestampMs = System.currentTimeMillis(),
            cpus = cpus.sortedBy { it.coreId },
            battery = battery,
            memory = memory,
            thermals = sortedThermals,
            loadAvg = loadAvg,
            uptimeSec = uptimeSec
        )
    }

    suspend fun collectProcesses(): List<ProcessEntry> {
        val res = RootShell.execRoot("ps -A -o PID,UID,RSS,NAME 2>/dev/null", timeoutSec = 6L)
        if (res.exitCode != 0) return emptyList()

        val list = mutableListOf<ProcessEntry>()
        for (rawLine in res.stdout.lineSequence().drop(1)) {
            val parts = rawLine.trim().split(Regex("\\s+"), limit = 4)
            if (parts.size < 4) continue
            val pid = parts[0].toIntOrNull() ?: continue
            val uid = parts[1].toIntOrNull() ?: continue
            val rss = parts[2].toLongOrNull() ?: 0L
            val name = parts[3]
            if (rss <= 0L) continue
            val resolved = uidResolver.resolve(uid)
            list += ProcessEntry(
                pid = pid,
                uid = uid,
                rssKb = rss,
                name = name,
                appLabel = resolved.label,
                packageName = resolved.packageName
            )
        }
        return list.sortedByDescending { it.rssKb }.take(80)
    }

    suspend fun collectSystemBpfPins(): List<String> {
        val res = RootShell.execRoot("ls -1 /sys/fs/bpf 2>/dev/null | head -n 60", timeoutSec = 4L)
        if (res.exitCode != 0) return emptyList()
        return res.stdout.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
    }

    private fun parseKeyValues(text: String): Map<String, String> {
        val out = mutableMapOf<String, String>()
        for (line in text.lineSequence()) {
            val idx = line.indexOf('=')
            if (idx > 0) {
                out[line.substring(0, idx).trim()] = line.substring(idx + 1).trim()
            }
        }
        return out
    }
}

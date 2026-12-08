package dev.husoelrey.kernelsight.data

import android.content.Context
import android.net.Uri
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Serializes captured eBPF events + per-app stats to clean JSON and writes to a user-picked SAF Uri.
 */
object LogExporter {

    fun suggestedFileName(): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        return "kernelsight_ebpf_$stamp.json"
    }

    fun buildJsonString(
        rootInfo: RootInfo,
        events: List<EbpfEvent>,
        appStats: List<AppTrafficStat>
    ): String {
        val root = JSONObject()

        val meta = JSONObject().apply {
            put("app", "KernelSight V3")
            put("exported_at", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).format(Date()))
            put("device", "${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
            put("android_release", Build.VERSION.RELEASE)
            put("kernel_version", rootInfo.kernelVersion)
            put("btf_available", rootInfo.btfAvailable)
            put("selinux_mode", rootInfo.selinuxMode)
            put("event_count", events.size)
            put("app_count", appStats.size)
        }
        root.put("metadata", meta)

        val statsArr = JSONArray()
        for (s in appStats) {
            statsArr.put(JSONObject().apply {
                put("uid", s.uid)
                put("app_label", s.appLabel)
                put("package", s.packageName)
                put("total_events", s.totalCount)
                put("tcp_count", s.tcpCount)
                put("dns_count", s.dnsCount)
                put("udp_count", s.udpCount)
                put("udp_bytes", s.udpBytes)
                put("exec_count", s.execCount)
                put("open_count", s.openCount)
                if (s.recentDomains.isNotEmpty()) {
                    put("recent_domains", JSONArray(s.recentDomains))
                }
            })
        }
        root.put("app_summary", statsArr)

        val eventsArr = JSONArray()
        for (ev in events) {
            eventsArr.put(JSONObject().apply {
                put("seq", ev.seqId)
                put("ts_ns", ev.tsNs)
                put("wall_time", ev.wallTime)
                put("type", ev.type.code)
                put("pid", ev.pid)
                put("uid", ev.uid)
                put("app_label", ev.appLabel)
                put("package", ev.packageName)
                put("comm", ev.comm)
                if (ev.path.isNotEmpty()) put("path", ev.path)
                if (ev.domain.isNotEmpty()) put("domain", ev.domain)
                if (ev.bytes > 0) put("bytes", ev.bytes)
                if (ev.family.isNotEmpty()) put("family", ev.family)
                if (ev.saddr.isNotEmpty()) {
                    put("saddr", ev.saddr)
                    put("sport", ev.sport)
                }
                if (ev.daddr.isNotEmpty()) {
                    put("daddr", ev.daddr)
                    put("dport", ev.dport)
                }
                if (ev.newstate.isNotEmpty()) {
                    put("oldstate", ev.oldstate)
                    put("newstate", ev.newstate)
                }
            })
        }
        root.put("events", eventsArr)

        return root.toString(2)
    }

    fun writeToUri(context: Context, uri: Uri, jsonContent: String): Result<Int> {
        return try {
            val bytes = jsonContent.toByteArray(Charsets.UTF_8)
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(bytes)
                out.flush()
            } ?: return Result.failure(IllegalStateException("Could not open output stream"))
            Result.success(bytes.size)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}

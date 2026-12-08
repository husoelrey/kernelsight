package dev.husoelrey.kernelsight.data

import android.content.Context
import android.net.Uri
import android.os.Build
import dev.husoelrey.kernelsight.service.CountrySummary
import dev.husoelrey.kernelsight.service.ServerSummary
import dev.husoelrey.kernelsight.service.TargetSession
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Serializes the inspected session (target app, countries, deduplicated servers, and raw events)
 * to clean formatted JSON and writes to a SAF Uri.
 */
object LogExporter {

    fun suggestedFileName(target: TargetSession): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val slug = target.app?.packageName?.substringAfterLast('.')
            ?.replace(Regex("[^a-zA-Z0-9_-]"), "")
            ?.take(20)
            ?: "device"
        return "kernelsight_${slug}_$stamp.json"
    }

    fun buildJsonString(
        rootInfo: RootInfo,
        target: TargetSession,
        countries: List<CountrySummary>,
        servers: List<ServerSummary>,
        events: List<EbpfEvent>
    ): String {
        val root = JSONObject()

        root.put("metadata", JSONObject().apply {
            put("app", "KernelSight V4")
            put("exported_at", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).format(Date()))
            put("device", "${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
            put("android_release", Build.VERSION.RELEASE)
            put("kernel_version", rootInfo.kernelVersion)
            put("btf_available", rootInfo.btfAvailable)
            put("target_app", target.app?.label ?: "Entire Device")
            put("target_package", target.app?.packageName ?: "*")
            put("target_uid", target.app?.uid ?: -1)
            put("country_count", countries.count { !it.isLocal })
            put("server_count", servers.size)
            put("event_count", events.size)
        })

        val countriesArr = JSONArray()
        for (c in countries) {
            countriesArr.put(JSONObject().apply {
                put("country", c.countryName)
                put("code", c.countryKey)
                put("hits", c.hitCount)
                put("servers", c.serverCount)
                put("organizations", JSONArray(c.orgs))
            })
        }
        root.put("countries", countriesArr)

        val serversArr = JSONArray()
        for (srv in servers) {
            serversArr.put(JSONObject().apply {
                put("host", srv.displayHost)
                put("ip", srv.ip)
                put("port", srv.port)
                put("protocol", srv.protocol)
                put("country", srv.intel.country)
                put("city", srv.intel.city)
                put("org", srv.intel.org)
                put("rdns", srv.intel.hostname)
                put("hits", srv.hitCount)
                if (srv.bytes > 0) put("bytes", srv.bytes)
                put("last_seen", srv.lastSeen)
            })
        }
        root.put("servers", serversArr)

        val eventsArr = JSONArray()
        for (ev in events) {
            eventsArr.put(JSONObject().apply {
                put("seq", ev.seqId)
                put("wall_time", ev.wallTime)
                put("type", ev.type.code)
                put("pid", ev.pid)
                put("uid", ev.uid)
                put("app", ev.appLabel)
                put("comm", ev.comm)
                if (ev.domain.isNotEmpty()) put("domain", ev.domain)
                if (ev.path.isNotEmpty()) put("path", ev.path)
                if (ev.daddr.isNotEmpty()) {
                    put("daddr", ev.daddr)
                    put("dport", ev.dport)
                }
                if (ev.newstate.isNotEmpty()) put("state", ev.newstate)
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

package dev.husoelrey.kernelsight.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

data class IpIntel(
    val ip: String,
    val country: String = "",
    val countryCode: String = "",
    val flag: String = "🌐",
    val city: String = "",
    val org: String = "",
    val hostname: String = "",
    val isLocal: Boolean = false,
    val pending: Boolean = false
)

/**
 * Resolves public IPs to Country Flag, City, Organization/ISP (via HTTPS ipwho.is)
 * and Reverse DNS hostname, with in-memory caching and gentle concurrency limits.
 */
class GeoIpResolver(
    private val scope: CoroutineScope,
    private val onResolved: () -> Unit
) {
    private val cache = ConcurrentHashMap<String, IpIntel>()
    private val inFlight = ConcurrentHashMap.newKeySet<String>()
    private val limiter = Semaphore(4)

    fun normalizeIp(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.startsWith("::ffff:", ignoreCase = true)) {
            trimmed.substring(7)
        } else {
            trimmed
        }
    }

    fun getOrQueue(rawIp: String): IpIntel {
        val ip = normalizeIp(rawIp)
        if (ip.isBlank() || ip == "::" || ip == "0.0.0.0") {
            return IpIntel(ip = ip, country = "Local", flag = "🏠", isLocal = true)
        }
        cache[ip]?.let { return it }

        if (isPrivateOrLocal(ip)) {
            val local = IpIntel(
                ip = ip,
                country = "Local Network",
                countryCode = "LOC",
                flag = "🏠",
                org = "Private / LAN",
                isLocal = true
            )
            cache[ip] = local
            return local
        }

        if (inFlight.add(ip)) {
            scope.launch(Dispatchers.IO) {
                limiter.withPermit {
                    val resolved = fetchIntel(ip)
                    cache[ip] = resolved
                    inFlight.remove(ip)
                    onResolved()
                }
            }
        }

        return IpIntel(ip = ip, pending = true)
    }

    fun getCached(rawIp: String): IpIntel? = cache[normalizeIp(rawIp)]

    private fun fetchIntel(ip: String): IpIntel {
        var hostname = ""
        try {
            val addr = InetAddress.getByName(ip)
            val canon = addr.canonicalHostName
            if (!canon.isNullOrBlank() && canon != ip) {
                hostname = canon
            }
        } catch (_: Exception) {
        }

        try {
            val conn = (URL("https://ipwho.is/$ip").openConnection() as HttpURLConnection).apply {
                connectTimeout = 3500
                readTimeout = 3500
                requestMethod = "GET"
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "KernelSight/5.8")
            }
            val code = conn.responseCode
            if (code == 200) {
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                val obj = JSONObject(body)
                if (obj.optBoolean("success", false)) {
                    val cc = obj.optString("country_code", "")
                    val country = obj.optString("country", "")
                    val city = obj.optString("city", "")
                    val connObj = obj.optJSONObject("connection")
                    val org = connObj?.optString("org", "").orEmpty()
                        .ifBlank { connObj?.optString("isp", "").orEmpty() }
                    return IpIntel(
                        ip = ip,
                        country = country.ifBlank { "Unknown" },
                        countryCode = cc,
                        flag = countryCodeToFlag(cc),
                        city = city,
                        org = org,
                        hostname = hostname,
                        isLocal = false,
                        pending = false
                    )
                }
            } else {
                conn.disconnect()
            }
        } catch (_: Exception) {
        }

        return IpIntel(
            ip = ip,
            country = "Unknown",
            countryCode = "??",
            flag = "🌐",
            hostname = hostname,
            pending = false
        )
    }

    private fun isPrivateOrLocal(ip: String): Boolean {
        if (ip == "127.0.0.1" || ip == "::1") return true
        if (ip.startsWith("10.") || ip.startsWith("192.168.") || ip.startsWith("169.254.")) return true
        if (ip.startsWith("172.")) {
            val second = ip.substringAfter("172.").substringBefore('.').toIntOrNull() ?: return false
            if (second in 16..31) return true
        }
        val low = ip.lowercase()
        if (low.startsWith("fe80:") || low.startsWith("fc") || low.startsWith("fd")) return true
        return false
    }

    private fun countryCodeToFlag(cc: String): String {
        if (cc.length != 2) return "🌐"
        val up = cc.uppercase()
        val first = Character.codePointAt(up, 0) - 0x41 + 0x1F1E6
        val second = Character.codePointAt(up, 1) - 0x41 + 0x1F1E6
        return String(Character.toChars(first)) + String(Character.toChars(second))
    }
}

package dev.husoelrey.kernelsight.service

import android.content.Context
import dev.husoelrey.kernelsight.data.AppTrafficStat
import dev.husoelrey.kernelsight.data.AppUidResolver
import dev.husoelrey.kernelsight.data.EbpfEngine
import dev.husoelrey.kernelsight.data.EbpfEvent
import dev.husoelrey.kernelsight.data.EbpfEventType
import dev.husoelrey.kernelsight.data.EbpfStatus
import dev.husoelrey.kernelsight.data.GeoIpResolver
import dev.husoelrey.kernelsight.data.InstalledApp
import dev.husoelrey.kernelsight.data.IpIntel
import dev.husoelrey.kernelsight.data.RateSample
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.io.File

data class ServerSummary(
    val key: String,
    val ip: String,
    val port: Int,
    val protocol: String,
    val displayHost: String,
    val intel: IpIntel,
    val hitCount: Int,
    val bytes: Long,
    val lastSeen: String,
    val lastState: String,
    val apps: List<String>
)

data class CountrySummary(
    val countryKey: String,
    val countryName: String,
    val flag: String,
    val isLocal: Boolean,
    val hitCount: Int,
    val serverCount: Int,
    val orgs: List<String>,
    val servers: List<ServerSummary>
)

data class TargetSession(
    val app: InstalledApp? = null, // null = All Device
    val includeFiles: Boolean = false
)

/**
 * App-wide singleton session so Foreground Service & UI share the exact same live eBPF state
 * even while the user switches to Instagram, Chrome, WhatsApp, etc.
 */
object MonitorSession {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    private var initialized = false
    private lateinit var engine: EbpfEngine
    private lateinit var geoIp: GeoIpResolver

    private val _target = MutableStateFlow(TargetSession())
    val target: StateFlow<TargetSession> = _target.asStateFlow()

    private val _geoTick = MutableStateFlow(0L)

    lateinit var status: StateFlow<EbpfStatus>
        private set
    lateinit var events: StateFlow<List<EbpfEvent>>
        private set
    lateinit var appStats: StateFlow<List<AppTrafficStat>>
        private set
    lateinit var rateHistory: StateFlow<List<RateSample>>
        private set
    lateinit var servers: StateFlow<List<ServerSummary>>
        private set
    lateinit var countries: StateFlow<List<CountrySummary>>
        private set

    fun ensureInit(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val appCtx = context.applicationContext
            val uidResolver = AppUidResolver(appCtx)
            val binPath = File(appCtx.applicationInfo.nativeLibraryDir, "librmx_ebpf_monitor.so").absolutePath
            engine = EbpfEngine(binPath, uidResolver, scope)
            geoIp = GeoIpResolver(scope) {
                _geoTick.value = _geoTick.value + 1L
            }

            status = engine.status
            events = engine.events
            appStats = engine.appStats
            rateHistory = engine.rateHistory

            servers = combine(engine.events, _geoTick) { evList, _ ->
                aggregateServers(evList)
            }.stateIn(scope, SharingStarted.Eagerly, emptyList())

            countries = servers.combine(_geoTick) { srvList, _ ->
                aggregateCountries(srvList)
            }.stateIn(scope, SharingStarted.Eagerly, emptyList())

            initialized = true
        }
    }

    fun startCapture(context: Context, app: InstalledApp?, includeFiles: Boolean) {
        ensureInit(context)
        engine.stop()
        engine.clearEvents()
        _target.value = TargetSession(app = app, includeFiles = includeFiles)

        // Default mask=12 (TCP + UDP/DNS only — calm, zero file spam!). Add openat+exec (3) only if user opts in.
        val mask = if (includeFiles) 15 else 12
        val filterUid = app?.uid
        engine.start(mask = mask, hideNoisyPaths = true, filterUid = filterUid)
    }

    fun stopCapture() {
        if (!initialized) return
        engine.stop()
    }

    fun clearSession() {
        if (!initialized) return
        engine.clearEvents()
    }

    private fun aggregateServers(evList: List<EbpfEvent>): List<ServerSummary> {
        val map = LinkedHashMap<String, MutableServerAcc>()
        for (ev in evList) {
            if (ev.type != EbpfEventType.NET_TCP &&
                ev.type != EbpfEventType.NET_UDP &&
                ev.type != EbpfEventType.DNS
            ) continue

            val ip = geoIp.normalizeIp(ev.daddr)
            if (ip.isBlank() || ip == "::" || ip == "0.0.0.0") continue

            val proto = when (ev.type) {
                EbpfEventType.DNS -> "DNS"
                EbpfEventType.NET_UDP -> "UDP"
                else -> "TCP"
            }
            val key = if (ev.type == EbpfEventType.DNS && ev.domain.isNotBlank()) {
                "DNS:${ev.domain}"
            } else {
                "$proto:$ip:${ev.dport}"
            }

            val intel = geoIp.getOrQueue(ip)
            val acc = map.getOrPut(key) {
                MutableServerAcc(
                    key = key,
                    ip = ip,
                    port = ev.dport,
                    protocol = proto,
                    domain = ev.domain,
                    intel = intel,
                    lastSeen = ev.wallTime,
                    lastState = ev.newstate
                )
            }
            acc.hitCount++
            acc.bytes += ev.bytes.toLong()
            if (ev.domain.isNotBlank() && acc.domain.isBlank()) acc.domain = ev.domain
            acc.apps.add(ev.appLabel)
        }

        return map.values.map { acc ->
            val host = when {
                acc.domain.isNotBlank() -> acc.domain
                acc.intel.hostname.isNotBlank() -> acc.intel.hostname
                acc.intel.org.isNotBlank() -> "${acc.intel.org} (${acc.ip})"
                else -> acc.ip
            }
            ServerSummary(
                key = acc.key,
                ip = acc.ip,
                port = acc.port,
                protocol = acc.protocol,
                displayHost = host,
                intel = acc.intel,
                hitCount = acc.hitCount,
                bytes = acc.bytes,
                lastSeen = acc.lastSeen,
                lastState = acc.lastState,
                apps = acc.apps.toList().take(3)
            )
        }.sortedByDescending { it.hitCount }
    }

    private fun aggregateCountries(srvList: List<ServerSummary>): List<CountrySummary> {
        val grouped = LinkedHashMap<String, MutableList<ServerSummary>>()
        for (srv in srvList) {
            val cKey = when {
                srv.intel.isLocal -> "LOCAL"
                srv.intel.pending -> "RESOLVING"
                srv.intel.countryCode.isNotBlank() -> srv.intel.countryCode
                else -> "UNKNOWN"
            }
            grouped.getOrPut(cKey) { mutableListOf() }.add(srv)
        }

        return grouped.entries.map { (key, list) ->
            val first = list.first().intel
            val name = when (key) {
                "LOCAL" -> "Local Network"
                "RESOLVING" -> "Resolving..."
                "UNKNOWN" -> "Unknown"
                else -> first.country.ifBlank { key }
            }
            val flag = when (key) {
                "LOCAL" -> "🏠"
                "RESOLVING" -> "⏳"
                else -> first.flag
            }
            val orgs = list.mapNotNull { it.intel.org.takeIf { o -> o.isNotBlank() } }.distinct().take(4)
            CountrySummary(
                countryKey = key,
                countryName = name,
                flag = flag,
                isLocal = first.isLocal,
                hitCount = list.sumOf { it.hitCount },
                serverCount = list.size,
                orgs = orgs,
                servers = list
            )
        }.sortedWith(
            compareBy<CountrySummary> { it.isLocal }
                .thenByDescending { it.hitCount }
        )
    }

    private class MutableServerAcc(
        val key: String,
        val ip: String,
        val port: Int,
        val protocol: String,
        var domain: String,
        val intel: IpIntel,
        val lastSeen: String,
        val lastState: String,
        var hitCount: Int = 0,
        var bytes: Long = 0L,
        val apps: LinkedHashSet<String> = LinkedHashSet()
    )
}

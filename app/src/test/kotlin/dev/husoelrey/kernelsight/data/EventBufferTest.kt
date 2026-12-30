package dev.husoelrey.kernelsight.data

import org.junit.Assert.assertEquals
import org.junit.Test

class EventBufferTest {
    private var seq = 0L

    private fun event(type: EbpfEventType, uid: Int = 1, path: String = "") = EbpfEvent(
        seqId = ++seq, tsNs = seq, wallTime = "", type = type, pid = 1, uid = uid,
        appLabel = "", packageName = "", comm = "", path = path
    )

    @Test
    fun fileEventsDoNotPushOutNetworkEvents() {
        val net = List(3) { event(EbpfEventType.NET_UDP) }
        var events = mergeEvents(net, emptyList(), maxNet = 5, maxPaths = 4)
        events = mergeEvents(List(50) { event(EbpfEventType.OPENAT, path = "/f$it") }, events, maxNet = 5, maxPaths = 4)
        assertEquals(net.reversed(), events.filter { it.type == EbpfEventType.NET_UDP })
        assertEquals(listOf("/f49", "/f48", "/f47", "/f46"), events.filter { it.type == EbpfEventType.OPENAT }.map { it.path })
    }

    @Test
    fun repeatedPathKeepsOnlyTheLatestPerApp() {
        val old = event(EbpfEventType.OPENAT, uid = 1, path = "/a")
        val otherApp = event(EbpfEventType.OPENAT, uid = 2, path = "/a")
        val again = event(EbpfEventType.OPENAT, uid = 1, path = "/a")
        assertEquals(listOf(again, otherApp), mergeEvents(listOf(again), mergeEvents(listOf(old, otherApp), emptyList())))
    }

    @Test
    fun networkLimitDropsTheOldest() {
        val net = List(6) { event(EbpfEventType.NET_TCP) }
        assertEquals(net.takeLast(4).reversed(), mergeEvents(net, emptyList(), maxNet = 4))
    }
}

package dev.husoelrey.kernelsight.data

internal const val MAX_NET_EVENTS = 500
internal const val MAX_PATH_EVENTS = 200

/**
 * Newest first. Network and file/process events have separate limits, so a busy app cannot push its
 * servers out of the list by opening files. Each path is kept once per app, at its latest use.
 */
internal fun mergeEvents(
    batch: List<EbpfEvent>,
    current: List<EbpfEvent>,
    maxNet: Int = MAX_NET_EVENTS,
    maxPaths: Int = MAX_PATH_EVENTS
): List<EbpfEvent> {
    val merged = ArrayList<EbpfEvent>(batch.size + current.size)
    val seenPaths = HashSet<Triple<EbpfEventType, Int, String>>()
    var net = 0

    fun add(ev: EbpfEvent) {
        if (ev.type == EbpfEventType.OPENAT || ev.type == EbpfEventType.EXEC) {
            if (seenPaths.size < maxPaths && seenPaths.add(Triple(ev.type, ev.uid, ev.path))) merged.add(ev)
        } else if (net < maxNet) {
            net++
            merged.add(ev)
        }
    }

    for (i in batch.indices.reversed()) add(batch[i])
    current.forEach(::add)
    return merged
}

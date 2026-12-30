package dev.husoelrey.kernelsight.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Groups events so the UI is not updated for every single one. A timer delivers whatever is waiting,
 * so a short burst followed by silence (the list of already open connections) still reaches the screen.
 */
internal class EventBatcher<T>(
    scope: CoroutineScope,
    private val maxSize: Int = 64,
    intervalMs: Long = 500L,
    private val onFlush: (List<T>) -> Unit
) {
    private val pending = ArrayList<T>(maxSize)

    private val timer = scope.launch {
        while (isActive) {
            delay(intervalMs)
            flush()
        }
    }

    fun add(item: T) = synchronized(pending) {
        pending.add(item)
        if (pending.size >= maxSize) flush()
    }

    /** Delivers the rest and stops the timer. Safe to call more than once. */
    fun close() {
        timer.cancel()
        flush()
    }

    private fun flush() = synchronized(pending) {
        if (pending.isNotEmpty()) {
            onFlush(pending.toList())
            pending.clear()
        }
    }
}

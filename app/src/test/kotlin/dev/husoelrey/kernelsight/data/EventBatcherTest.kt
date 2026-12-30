package dev.husoelrey.kernelsight.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class EventBatcherTest {
    private val scope = CoroutineScope(Dispatchers.Default)
    private val batches = CopyOnWriteArrayList<List<Int>>()

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun shortBurstIsDeliveredWithoutAnotherEvent() {
        val batcher = EventBatcher<Int>(scope, maxSize = 16, intervalMs = 20L) { batches.add(it) }
        repeat(7) { batcher.add(it) }
        val deadline = System.currentTimeMillis() + 3_000L
        while (batches.sumOf { it.size } < 7 && System.currentTimeMillis() < deadline) Thread.sleep(5)
        assertEquals((0..6).toList(), batches.flatten())
    }

    @Test
    fun fullBatchIsDeliveredAtOnceAndCloseDeliversTheRestOnce() {
        val batcher = EventBatcher<Int>(scope, maxSize = 4, intervalMs = 60_000L) { batches.add(it) }
        repeat(6) { batcher.add(it) }
        assertEquals(listOf(listOf(0, 1, 2, 3)), batches.toList())
        batcher.close()
        batcher.close()
        assertEquals(listOf(listOf(0, 1, 2, 3), listOf(4, 5)), batches.toList())
    }
}

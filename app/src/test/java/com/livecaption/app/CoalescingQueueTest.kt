package com.livecaption.app

import com.livecaption.app.service.CoalescingQueue
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class CoalescingQueueTest {
    @Test
    fun waitingConsumerCanReadAnItemWhenResumedInline() = runTest {
        val queue = CoalescingQueue<String>(1) { it }
        val received = async(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) {
            queue.items.toList()
        }

        assertTrue(queue.offer("speech"))
        queue.close()

        assertEquals(listOf("speech"), received.await())
    }

    @Test
    fun finalReplacesAnyNumberOfQueuedPartials() = runTest {
        val queue = CoalescingQueue<Pair<String, Int>>(1) { it.first }
        repeat(1_000) { assertTrue(queue.offer("a" to it)) }
        queue.close()
        assertEquals(listOf("a" to 999), queue.items.toList())
    }

    @Test
    fun differentSegmentsRespectCapacityAndDrainInOrder() = runTest {
        val queue = CoalescingQueue<String>(2) { it }
        assertTrue(queue.offer("a"))
        assertTrue(queue.offer("b"))
        assertFalse(queue.offer("c"))
        queue.close()
        assertEquals(listOf("a", "b"), queue.items.toList())
    }
}

package com.livecaption.app

import com.livecaption.app.service.CoalescingQueue
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class CoalescingQueueTest {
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

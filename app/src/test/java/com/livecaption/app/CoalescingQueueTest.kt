package com.livecaption.app

import com.livecaption.app.service.CoalescingQueue
import kotlinx.coroutines.CancellationException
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

    private data class Work(val id: String, val partial: Boolean, val bytes: Int)

    private fun recognitionQueue(capacity: Int, bytes: Int) = CoalescingQueue<Work>(
        capacity, isPartial = Work::partial, prioritizeFinals = true,
        maxBytes = bytes, bytesOf = Work::bytes, keyOf = Work::id
    )

    @Test
    fun finalsUseArrivalOrderAndRunBeforePartials() = runTest {
        val queue = recognitionQueue(4, 100)
        val a = Work("a", partial = false, bytes = 20)
        val b = a.copy(id = "b")
        val c = a.copy(id = "c", partial = true)
        assertTrue(queue.offer(a.copy(partial = true)))
        assertTrue(queue.offer(c))
        assertTrue(queue.offer(b))
        assertTrue(queue.offer(a))
        assertFalse(queue.offer(a.copy(partial = true)))
        queue.close()

        assertEquals(listOf(b, a, c), queue.items.toList())
    }

    @Test
    fun bytePressureEvictsOnlyPartialsAndCloseDrainsFinals() = runTest {
        val queue = recognitionQueue(4, 100)
        val firstFinal = Work("first", partial = false, bytes = 30)
        val secondFinal = Work("second", partial = false, bytes = 60)
        assertTrue(queue.offer(firstFinal))
        assertTrue(queue.offer(Work("partial", partial = true, bytes = 60)))
        assertTrue(queue.offer(secondFinal))
        assertFalse(queue.offer(Work("too large", partial = false, bytes = 20)))
        assertTrue(queue.offer(Work("fits", partial = true, bytes = 10)))
        assertFalse(queue.offer(Work("fits", partial = true, bytes = 11)))
        queue.close()

        assertEquals(listOf(firstFinal, secondFinal), queue.items.toList())
    }

    @Test
    fun cancelDiscardsPendingAudio() = runTest {
        val queue = recognitionQueue(4, 100)
        assertTrue(queue.offer(Work("speech", partial = false, bytes = 30)))
        queue.cancel()
        assertFalse(queue.offer(Work("later", partial = false, bytes = 30)))
        val seen = mutableListOf<Work>()
        val result = runCatching { queue.items.toList(seen) }
        assertTrue(result.exceptionOrNull() is CancellationException)
        assertTrue(seen.isEmpty())
    }
}

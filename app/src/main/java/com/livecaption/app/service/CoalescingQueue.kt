package com.livecaption.app.service

import com.livecaption.app.metrics.SessionMetrics
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.flow

/** A bounded mailbox for one consumer. Revision replacement keeps at most one item per key. */
internal class CoalescingQueue<T>(
    private val capacity: Int,
    private val metrics: SessionMetrics? = null,
    private val name: String = "",
    private val isPartial: (T) -> Boolean = { false },
    private val prioritizeFinals: Boolean = false,
    private val maxBytes: Int = Int.MAX_VALUE,
    private val bytesOf: (T) -> Int = { 0 },
    private val onDequeued: ((Long) -> Unit)? = null,
    private val keyOf: (T) -> String
) {
    private data class Entry<T>(val value: T, val bytes: Int, val partial: Boolean, val enqueued: Long)

    private val lock = Any()
    private val pending = linkedMapOf<String, Entry<T>>()
    private val ready = Channel<Unit>(Channel.CONFLATED)
    private var bytes = 0
    private var closed = false

    fun offer(value: T): Boolean = synchronized(lock) {
        if (closed) return@synchronized false
        val key = keyOf(value)
        val partial = isPartial(value)
        val size = bytesOf(value)
        val previous = pending[key]
        if (prioritizeFinals && partial && previous?.partial == false) return@synchronized reject(true)
        if (!fits(size, previous)) {
            if (!prioritizeFinals || partial || !makeRoomForFinal(key, size)) {
                if (prioritizeFinals && previous?.partial == true) {
                    remove(key)
                    metrics?.count("${name}_partial_coalesced")
                }
                return@synchronized reject(partial)
            }
        }
        if (previous?.partial == true) {
            metrics?.count("${name}_partial_coalesced")
            // A final's order follows its arrival, rather than its first partial revision.
            if (prioritizeFinals && !partial) remove(key)
        }
        val enqueued = if (onDequeued != null) System.nanoTime() else metrics?.now() ?: 0L
        val replaced = pending.put(key, Entry(value, size, partial, enqueued))
        bytes += size - (replaced?.bytes ?: 0)
        metrics?.sample("${name}_queue_depth", pending.size.toLong())
        if (prioritizeFinals) metrics?.sample("${name}_queue_bytes", bytes.toLong())
        // Publish before waking a receiver that can resume inline.
        ready.trySend(Unit)
        true
    }

    private fun fits(size: Int, previous: Entry<T>?): Boolean =
        pending.size - (if (previous == null) 0 else 1) < capacity &&
            size <= maxBytes - (bytes - (previous?.bytes ?: 0))

    private fun makeRoomForFinal(key: String, size: Int): Boolean {
        val finals = pending.filter { it.key != key && !it.value.partial }
        if (finals.size >= capacity || size > maxBytes - finals.values.sumOf { it.bytes }) return false
        val victims = pending.filter { it.key != key && it.value.partial }.keys
        for (victim in victims) {
            if (fits(size, pending[key])) break
            remove(victim)
            metrics?.count("${name}_partial_evicted")
        }
        return true
    }

    private fun reject(partial: Boolean): Boolean {
        metrics?.count(if (partial) "${name}_partial_rejected" else "${name}_final_rejected")
        return false
    }

    private fun remove(key: String): Entry<T>? =
        pending.remove(key)?.also { bytes -= it.bytes }

    private fun poll(): Entry<T>? = synchronized(lock) {
        val final = if (prioritizeFinals) pending.entries.firstOrNull { !it.value.partial } else null
        val next = final ?: pending.entries.firstOrNull() ?: return@synchronized null
        remove(next.key)
    }

    fun finalBacklogAtLimit(reserveItems: Int, reserveBytes: Int): Boolean = synchronized(lock) {
        val finals = pending.values.filterNot { it.partial }
        finals.size >= capacity - reserveItems || finals.sumOf { it.bytes } >= maxBytes - reserveBytes
    }

    fun discardPartials() = synchronized(lock) {
        val partials = pending.filterValues { it.partial }.keys
        for (key in partials) remove(key)
        if (partials.isNotEmpty()) metrics?.count("${name}_partial_superseded", partials.size.toLong())
    }

    fun hasPending(key: String): Boolean = synchronized(lock) { key in pending }

    fun hasPendingItems(): Boolean = synchronized(lock) { pending.isNotEmpty() }

    fun hasPendingFinals(): Boolean = synchronized(lock) { pending.values.any { !it.partial } }

    fun hasPendingPartial(key: String): Boolean = synchronized(lock) { pending[key]?.partial == true }

    val items = flow {
        for (signal in ready) {
            while (true) {
                val entry = poll() ?: break
                if (onDequeued != null) {
                    val age = System.nanoTime() - entry.enqueued
                    onDequeued(age)
                    metrics?.sample("${name}_queue_age_ms", age / 1_000_000L)
                } else {
                    metrics?.elapsed("${name}_queue_age_ms", entry.enqueued)
                }
                emit(entry.value)
            }
        }
    }

    fun close(): Unit = synchronized(lock) {
        closed = true
        ready.close()
    }

    fun cancel(): Unit = synchronized(lock) {
        closed = true
        pending.clear()
        bytes = 0
        ready.cancel()
    }
}

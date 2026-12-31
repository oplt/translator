package com.livecaption.app.service

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.flow

/** At most one pending revision per segment. Updating it does not consume another slot. */
internal class CoalescingQueue<T>(private val capacity: Int, private val keyOf: (T) -> String) {
    private val lock = Any()
    private val pending = linkedMapOf<String, T>()
    private val keys = Channel<String>(capacity)

    fun offer(value: T): Boolean = synchronized(lock) {
        val key = keyOf(value)
        if (key in pending) {
            pending[key] = value
            return@synchronized true
        }
        if (pending.size >= capacity) return@synchronized false
        // Sending can resume a waiting collector inline, so publish the value first.
        pending[key] = value
        if (keys.trySend(key).isSuccess) return@synchronized true
        pending.remove(key)
        false
    }

    val items = flow {
        for (key in keys) {
            val value = synchronized(lock) { pending.remove(key) }
            if (value != null) emit(value)
        }
    }
    fun close() { keys.close() }
    fun cancel() {
        keys.cancel()
        synchronized(lock) { pending.clear() }
    }
}

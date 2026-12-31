package com.livecaption.app.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Admission control for operations sharing a native recognizer. An admitted native call runs to completion. */
internal class InferencePriority {
    private val sourceFinals = MutableStateFlow(0)
    private val inference = Mutex()

    fun finalQueued() = sourceFinals.update { it + 1 }
    fun finalFinished() = sourceFinals.update { it - 1 }

    suspend fun <T> recognize(final: Boolean, decode: suspend () -> T): T? = inference.withLock {
        if (final || sourceFinals.value == 0) decode() else null
    }

    suspend fun translate(decode: suspend () -> Unit) {
        while (true) {
            sourceFinals.first { it == 0 }
            val admitted = inference.withLock {
                if (sourceFinals.value != 0) false else {
                    decode()
                    true
                }
            }
            if (admitted) return
        }
    }
}

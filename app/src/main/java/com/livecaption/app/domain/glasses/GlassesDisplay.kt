package com.livecaption.app.domain.glasses

/** Implementations must suspend without blocking the caller and respond to cancellation. */
interface GlassesDisplay {
    suspend fun show(text: String): Result<Unit>
    suspend fun clear(): Result<Unit>
}

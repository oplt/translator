package com.livecaption.app.domain.model

import com.livecaption.app.core.AppError

/**
 * Sealed session state covering the full lifecycle.
 * Recoverable and fatal errors carry typed [AppError] payloads.
 */
sealed interface SessionState {

    data object Idle : SessionState

    data object Preparing : SessionState

    data object Listening : SessionState

    data object Paused : SessionState

    data object Stopping : SessionState

    data class RecoverableError(val error: AppError) : SessionState

    data class FatalError(val error: AppError) : SessionState
}
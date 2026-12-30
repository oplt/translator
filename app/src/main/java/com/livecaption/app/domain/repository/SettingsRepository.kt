package com.livecaption.app.domain.repository

import com.livecaption.app.domain.model.UserSettings
import kotlinx.coroutines.flow.Flow

/**
 * Repository contract for user preferences.
 * Updates are atomic and suspend-based.
 */
interface SettingsRepository {

    /** Observable stream of current settings. */
    val settings: Flow<UserSettings>

    /** Atomically replace all settings. */
    suspend fun updateSettings(settings: UserSettings)

    /** Atomically update a single field via transform. */
    suspend fun update(transform: (UserSettings) -> UserSettings)
}

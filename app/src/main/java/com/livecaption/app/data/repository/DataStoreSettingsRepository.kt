package com.livecaption.app.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.livecaption.app.domain.model.Language
import com.livecaption.app.domain.model.UserSettings
import com.livecaption.app.domain.repository.SettingsRepository
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "livecaption_settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

/**
 * SettingsRepository backed by a singleton Preferences DataStore.
 * - Corrupt preferences are replaced with empty preferences (defaults apply)
 * - Language tags are validated against Language.ALL
 * - Updates are atomic via DataStore.edit
 */
class DataStoreSettingsRepository(private val context: Context) : SettingsRepository {

    private object Keys {
        val SOURCE_LANG = stringPreferencesKey("source_lang")
        val TARGET_LANG = stringPreferencesKey("target_lang")
        val FONT_SIZE = intPreferencesKey("font_size_sp")
        val SHOW_ORIGINAL = booleanPreferencesKey("show_original")
        val TRANSLATE_PARTIALS = booleanPreferencesKey("translate_partials")
        val KEEP_SCREEN_ON = booleanPreferencesKey("keep_screen_on")
        val HISTORY_LIMIT = intPreferencesKey("history_limit")
        val DARK_CAPTION_SURFACE = booleanPreferencesKey("dark_caption_surface")
        val RECENT_SOURCE_LANGS = stringPreferencesKey("recent_source_langs")
        val NOISY_ENVIRONMENT = booleanPreferencesKey("noisy_environment")
        val PREFER_QUALITY_MODEL = booleanPreferencesKey("prefer_quality_model")
        val ASR_THREADS_OVERRIDE = intPreferencesKey("asr_threads_override")
        val GLASSES_DISPLAY_MODE = stringPreferencesKey("glasses_display_mode")
        val GLASSES_MAX_CHARACTERS = intPreferencesKey("glasses_max_characters")
        val GLASSES_MAX_LINES = intPreferencesKey("glasses_max_lines")
        val GLASSES_UPDATE_INTERVAL_MS = intPreferencesKey("glasses_update_interval_ms")
        val GLASSES_FINAL_HOLD_MS = intPreferencesKey("glasses_final_hold_ms")
    }

    override val settings: Flow<UserSettings> = context.settingsDataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs -> prefs.toUserSettings() }

    override suspend fun updateSettings(settings: UserSettings) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.SOURCE_LANG] = settings.sourceLanguage.bcp47Tag
            prefs[Keys.TARGET_LANG] = settings.targetLanguage.bcp47Tag
            prefs[Keys.FONT_SIZE] = settings.fontSizeSp
            prefs[Keys.SHOW_ORIGINAL] = settings.showOriginalText
            prefs[Keys.TRANSLATE_PARTIALS] = settings.translatePartials
            prefs[Keys.KEEP_SCREEN_ON] = settings.keepScreenOn
            prefs[Keys.HISTORY_LIMIT] = settings.captionHistoryLimit
            prefs[Keys.DARK_CAPTION_SURFACE] = settings.darkCaptionSurface
            prefs[Keys.RECENT_SOURCE_LANGS] = settings.recentSourceLanguages.joinToString(",")
            prefs[Keys.NOISY_ENVIRONMENT] = settings.noisyEnvironment
            prefs[Keys.PREFER_QUALITY_MODEL] = settings.preferQualityModel
            prefs[Keys.ASR_THREADS_OVERRIDE] = settings.asrThreadsOverride
            prefs[Keys.GLASSES_DISPLAY_MODE] = settings.glassesDisplayMode
            prefs[Keys.GLASSES_MAX_CHARACTERS] = settings.glassesMaxCharacters
            prefs[Keys.GLASSES_MAX_LINES] = settings.glassesMaxLines
            prefs[Keys.GLASSES_UPDATE_INTERVAL_MS] = settings.glassesUpdateIntervalMs
            prefs[Keys.GLASSES_FINAL_HOLD_MS] = settings.glassesFinalHoldMs
        }
    }

    override suspend fun update(transform: (UserSettings) -> UserSettings) {
        context.settingsDataStore.edit { prefs ->
            val current = prefs.toUserSettings()
            val updated = transform(current)
            prefs[Keys.SOURCE_LANG] = updated.sourceLanguage.bcp47Tag
            prefs[Keys.TARGET_LANG] = updated.targetLanguage.bcp47Tag
            prefs[Keys.FONT_SIZE] = updated.fontSizeSp
            prefs[Keys.SHOW_ORIGINAL] = updated.showOriginalText
            prefs[Keys.TRANSLATE_PARTIALS] = updated.translatePartials
            prefs[Keys.KEEP_SCREEN_ON] = updated.keepScreenOn
            prefs[Keys.HISTORY_LIMIT] = updated.captionHistoryLimit
            prefs[Keys.DARK_CAPTION_SURFACE] = updated.darkCaptionSurface
            prefs[Keys.RECENT_SOURCE_LANGS] = updated.recentSourceLanguages.joinToString(",")
            prefs[Keys.NOISY_ENVIRONMENT] = updated.noisyEnvironment
            prefs[Keys.PREFER_QUALITY_MODEL] = updated.preferQualityModel
            prefs[Keys.ASR_THREADS_OVERRIDE] = updated.asrThreadsOverride
            prefs[Keys.GLASSES_DISPLAY_MODE] = updated.glassesDisplayMode
            prefs[Keys.GLASSES_MAX_CHARACTERS] = updated.glassesMaxCharacters
            prefs[Keys.GLASSES_MAX_LINES] = updated.glassesMaxLines
            prefs[Keys.GLASSES_UPDATE_INTERVAL_MS] = updated.glassesUpdateIntervalMs
            prefs[Keys.GLASSES_FINAL_HOLD_MS] = updated.glassesFinalHoldMs
        }
    }

    private fun Preferences.toUserSettings(): UserSettings {
        val default = UserSettings.DEFAULT
        val sourceTag = this[Keys.SOURCE_LANG] ?: default.sourceLanguage.bcp47Tag
        val targetTag = this[Keys.TARGET_LANG] ?: default.targetLanguage.bcp47Tag
        val source = Language.fromTag(sourceTag) ?: default.sourceLanguage
        val target = Language.fromTag(targetTag)?.takeIf { it.supportsTranslation } ?: default.targetLanguage
        val fontSize = (this[Keys.FONT_SIZE] ?: default.fontSizeSp).coerceIn(10, 32)
        val historyLimit = (this[Keys.HISTORY_LIMIT] ?: default.captionHistoryLimit).coerceIn(10, 500)
        val threadsOverride = (this[Keys.ASR_THREADS_OVERRIDE] ?: default.asrThreadsOverride).coerceIn(0, 4)
        val glassesMaxCharacters =
            (this[Keys.GLASSES_MAX_CHARACTERS] ?: default.glassesMaxCharacters).coerceIn(20, 320)
        val glassesMaxLines =
            (this[Keys.GLASSES_MAX_LINES] ?: default.glassesMaxLines).coerceIn(1, 8)
        val glassesUpdateIntervalMs =
            (this[Keys.GLASSES_UPDATE_INTERVAL_MS] ?: default.glassesUpdateIntervalMs).coerceIn(40, 1_000)
        val glassesFinalHoldMs =
            (this[Keys.GLASSES_FINAL_HOLD_MS] ?: default.glassesFinalHoldMs).coerceIn(0, 5_000)
        val glassesDisplayMode = this[Keys.GLASSES_DISPLAY_MODE]?.takeIf {
            it in setOf("TRANSLATION_ONLY", "ORIGINAL_ONLY", "ORIGINAL_AND_TRANSLATION")
        } ?: default.glassesDisplayMode
        val recent = this[Keys.RECENT_SOURCE_LANGS]
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { tag -> tag.isNotEmpty() && Language.fromTag(tag) != null }
            ?.distinct()
            ?.take(4)
            ?: emptyList()
        return UserSettings(
            sourceLanguage = source,
            targetLanguage = target,
            fontSizeSp = fontSize,
            showOriginalText = this[Keys.SHOW_ORIGINAL] ?: default.showOriginalText,
            translatePartials = this[Keys.TRANSLATE_PARTIALS] ?: default.translatePartials,
            keepScreenOn = this[Keys.KEEP_SCREEN_ON] ?: default.keepScreenOn,
            captionHistoryLimit = historyLimit,
            darkCaptionSurface = this[Keys.DARK_CAPTION_SURFACE] ?: default.darkCaptionSurface,
            recentSourceLanguages = recent,
            noisyEnvironment = this[Keys.NOISY_ENVIRONMENT] ?: default.noisyEnvironment,
            preferQualityModel = this[Keys.PREFER_QUALITY_MODEL] ?: default.preferQualityModel,
            asrThreadsOverride = threadsOverride,
            glassesDisplayMode = glassesDisplayMode,
            glassesMaxCharacters = glassesMaxCharacters,
            glassesMaxLines = glassesMaxLines,
            glassesUpdateIntervalMs = glassesUpdateIntervalMs,
            glassesFinalHoldMs = glassesFinalHoldMs
        )
    }
}

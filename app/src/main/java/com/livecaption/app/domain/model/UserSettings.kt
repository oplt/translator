package com.livecaption.app.domain.model

/**
 * Immutable user preferences.
 * Bounded caption history limit; partial translation toggle.
 */
data class UserSettings(
    val sourceLanguage: Language = Language.DUTCH,
    val targetLanguage: Language = Language.ENGLISH,
    val fontSizeSp: Int = 20,
    val showOriginalText: Boolean = true,
    val translatePartials: Boolean = false,
    val keepScreenOn: Boolean = true,
    val captionHistoryLimit: Int = 100,
    val darkCaptionSurface: Boolean = false,
    val recentSourceLanguages: List<String> = emptyList(),
    val noisyEnvironment: Boolean = false,
    val preferQualityModel: Boolean = true,
    val asrThreadsOverride: Int = 0,
    val glassesDisplayMode: String = "TRANSLATION_ONLY",
    val glassesMaxCharacters: Int = 160,
    val glassesMaxLines: Int = 4,
    val glassesUpdateIntervalMs: Int = 120,
    val glassesFinalHoldMs: Int = 1_200
) {
    init {
        require(fontSizeSp in 10..32) { "fontSizeSp must be in 10..32" }
        require(captionHistoryLimit in 10..500) { "captionHistoryLimit must be in 10..500" }
        require(asrThreadsOverride in 0..4) { "asrThreadsOverride must be in 0..4" }
        require(glassesMaxCharacters in 20..320) { "glassesMaxCharacters must be in 20..320" }
        require(glassesMaxLines in 1..8) { "glassesMaxLines must be in 1..8" }
        require(glassesUpdateIntervalMs in 40..1_000) { "glassesUpdateIntervalMs must be in 40..1000" }
        require(glassesFinalHoldMs in 0..5_000) { "glassesFinalHoldMs must be in 0..5000" }
    }

    companion object {
        val DEFAULT = UserSettings()
    }
}

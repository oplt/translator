package com.livecaption.app.domain.model

/** Supported caption source languages and English translation target. */
data class Language(
    val bcp47Tag: String,
    val displayName: String,
    val supportsAsr: Boolean,
    val supportsTranslation: Boolean
) {
    companion object {
        val DUTCH = Language("nl", "Dutch", true, false)
        val ENGLISH = Language("en", "English", true, true)
        val TURKISH = Language("tr", "Turkish", true, false)
        val ALL = listOf(DUTCH, ENGLISH, TURKISH,
            Language("de", "German", true, false), Language("fr", "French", true, false),
            Language("es", "Spanish", true, false), Language("it", "Italian", true, false),
            Language("pt", "Portuguese", true, false))
        fun fromTag(tag: String) = ALL.firstOrNull { it.bcp47Tag.equals(tag, ignoreCase = true) }
    }
}

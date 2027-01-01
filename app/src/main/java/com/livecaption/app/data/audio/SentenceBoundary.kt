package com.livecaption.app.data.audio

/** Shares the latest decoded sentence ending with the VAD collector. */
class SentenceBoundary {
    @Volatile private var latest = "" to false

    fun update(id: String, text: String) {
        val last = text.trimEnd().trimEnd('"', '\'', '”', '’').lastOrNull()
        latest = id to (last == '.' || last == '?' || last == '!')
    }

    fun endsSentence(id: String): Boolean = latest.let { it.first == id && it.second }

    fun reset() { latest = "" to false }
}

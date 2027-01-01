package com.livecaption.app

import com.livecaption.app.data.audio.SentenceBoundary
import org.junit.Assert.*
import org.junit.Test

class SentenceBoundaryTest {
    @Test fun punctuationAllowsShortPauseForCurrentUtteranceOnly() {
        val boundary = SentenceBoundary()
        boundary.update("first", "Dat is goed.")
        assertTrue(boundary.endsSentence("first"))
        assertFalse(boundary.endsSentence("second"))
        boundary.update("first", "Dat is goed, maar")
        assertFalse(boundary.endsSentence("first"))
        boundary.update("first", "Is dat goed?")
        assertTrue(boundary.endsSentence("first"))
        boundary.reset()
        assertFalse(boundary.endsSentence("first"))
    }
}

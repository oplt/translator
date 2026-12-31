package com.livecaption.app

import com.livecaption.app.data.speech.CaptionStabilizer
import com.livecaption.app.domain.model.Language
import com.livecaption.app.domain.model.RecognitionResult
import com.livecaption.app.domain.model.TranslationStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CaptionStabilizerTest {

    private lateinit var stabilizer: CaptionStabilizer

    @Before
    fun setUp() {
        stabilizer = CaptionStabilizer()
    }

    private fun result(
        sessionId: String = "s1",
        segmentId: String = "seg1",
        revision: Int = 0,
        text: String,
        isFinal: Boolean = false,
        language: Language = Language.DUTCH
    ) = RecognitionResult(
        sessionId = sessionId,
        segmentId = segmentId,
        revision = revision,
        text = text,
        startTimestampMs = 0L,
        endTimestampMs = 1000L,
        language = language,
        isFinal = isFinal
    )

    @Test
    fun partialRevisionsUpdateSameCaption() {
        val first = stabilizer.stabilize(result(revision = 0, text = "hallo"), Language.ENGLISH)
        assertNotNull(first)
        assertEquals(0, first!!.revision)
        assertEquals("hallo", first.originalText)

        val second = stabilizer.stabilize(result(revision = 1, text = "hallo wereld"), Language.ENGLISH)
        assertNotNull(second)
        assertEquals(1, second!!.revision)
        assertEquals("hallo wereld", second.originalText)
    }

    @Test
    fun staleRevisionIsRejected() {
        stabilizer.stabilize(result(revision = 5, text = "hallo wereld"), Language.ENGLISH)
        val stale = stabilizer.stabilize(result(revision = 3, text = "hallo"), Language.ENGLISH)
        assertNull(stale)
    }

    @Test
    fun fullSnapshotReplacesEarlierHypothesis() {
        stabilizer.stabilize(result(revision = 0, text = "ik ga naar"), Language.ENGLISH)
        val merged = stabilizer.stabilize(result(revision = 1, text = "naar de winkel"), Language.ENGLISH)
        assertNotNull(merged)
        assertEquals("naar de winkel", merged!!.originalText)
    }

    @Test
    fun finalizationMarksCaptionFinalAndPreservesText() {
        stabilizer.stabilize(result(revision = 0, text = "goedemorgen"), Language.ENGLISH)
        val finalized = stabilizer.stabilize(result(revision = 1, text = "goedemorgen", isFinal = true), Language.ENGLISH)
        assertNotNull(finalized)
        assertTrue(finalized!!.isFinal)
        assertEquals("goedemorgen", finalized.originalText)
        assertEquals(TranslationStatus.PENDING, finalized.translationStatus)
    }

    @Test
    fun finalizedSourceTextIsImmutable() {
        stabilizer.stabilize(result(revision = 0, text = "goedemorgen", isFinal = true), Language.ENGLISH)
        val late = stabilizer.stabilize(result(revision = 1, text = "goedemorgen allemaal", isFinal = true), Language.ENGLISH)
        assertNull(late)
    }

    @Test
    fun legitimateRepeatedPhraseIsPreserved() {
        stabilizer.stabilize(result(revision = 0, text = "nee"), Language.ENGLISH)
        val repeated = stabilizer.stabilize(result(revision = 1, text = "nee nee"), Language.ENGLISH)
        assertNotNull(repeated)
        assertEquals("nee nee", repeated!!.originalText)
    }

    @Test
    fun correctedPartialClearsStaleTranslation() {
        stabilizer.stabilize(result(revision = 0, text = "ik eet"), Language.ENGLISH)
        val corrected = stabilizer.stabilize(result(revision = 1, text = "ik weet"), Language.ENGLISH)!!
        assertEquals("ik weet", corrected.originalText)
        assertNull(corrected.translatedText)
        assertEquals(TranslationStatus.NOT_REQUESTED, corrected.translationStatus)
    }

    @Test
    fun emptyFinalClosesExistingPartial() {
        stabilizer.stabilize(result(revision = 0, text = "hallo"), Language.ENGLISH)
        val final = stabilizer.stabilize(result(revision = 1, text = "", isFinal = true), Language.ENGLISH)!!
        assertTrue(final.isFinal)
        assertEquals("hallo", final.originalText)
    }

    @Test
    fun emptyResultIsIgnored() {
        val empty = stabilizer.stabilize(result(revision = 0, text = "   "), Language.ENGLISH)
        assertNull(empty)
    }

    @Test
    fun whitespaceIsNormalized() {
        val normalized = stabilizer.stabilize(result(revision = 0, text = "  hallo   wereld  "), Language.ENGLISH)
        assertNotNull(normalized)
        assertEquals("hallo wereld", normalized!!.originalText)
    }

    @Test
    fun outOfOrderRecognitionDoesNotRegress() {
        stabilizer.stabilize(result(revision = 2, text = "hallo wereld"), Language.ENGLISH)
        val older = stabilizer.stabilize(result(revision = 1, text = "hallo"), Language.ENGLISH)
        assertNull(older)
    }

    @Test
    fun clearSessionRemovesOnlyThatSession() {
        stabilizer.stabilize(result(sessionId = "s1", segmentId = "a", text = "een"), Language.ENGLISH)
        stabilizer.stabilize(result(sessionId = "s2", segmentId = "b", text = "twee"), Language.ENGLISH)
        stabilizer.clearSession("s1")
        val afterClearS1 = stabilizer.stabilize(result(sessionId = "s1", segmentId = "a", revision = 1, text = "een"), Language.ENGLISH)
        assertNotNull(afterClearS1)
        val s2StillThere = stabilizer.stabilize(result(sessionId = "s2", segmentId = "b", revision = 1, text = "twee"), Language.ENGLISH)
        assertNotNull(s2StillThere)
    }

    @Test
    fun deduplicatesOverlappingBoundaryWordsOnForcedCut() {
        val seg1 = stabilizer.stabilize(
            RecognitionResult("s1", "seg1", 0, "Please bring the blue folder to the meeting", 0L, 9984L, Language.ENGLISH, true),
            Language.ENGLISH
        )!!
        assertEquals(0L, seg1.startTimestampMs)
        assertEquals(9984L, seg1.endTimestampMs)

        val seg2 = stabilizer.stabilize(
            RecognitionResult("s1", "seg2", 0, "To the meeting, and tell Maria.", 9664L, 14000L, Language.ENGLISH, true),
            Language.ENGLISH
        )!!
        assertEquals("and tell Maria.", seg2.originalText)
        assertEquals(9664L, seg2.startTimestampMs)
        assertEquals(14000L, seg2.endTimestampMs)
    }

    @Test
    fun doesNotDeduplicateNonOverlappingRepeatedWords() {
        stabilizer.stabilize(
            RecognitionResult("s1", "seg1", 0, "to the meeting", 0L, 3000L, Language.ENGLISH, true),
            Language.ENGLISH
        )
        val seg2 = stabilizer.stabilize(
            RecognitionResult("s1", "seg2", 0, "to the meeting again", 3000L, 5000L, Language.ENGLISH, true),
            Language.ENGLISH
        )!!
        assertEquals("to the meeting again", seg2.originalText)
    }

    @Test
    fun dropsPureDuplicateOverlapSegment() {
        stabilizer.stabilize(
            RecognitionResult("s1", "seg1", 0, "the train leaves at nine", 0L, 9984L, Language.ENGLISH, true),
            Language.ENGLISH
        )
        val duplicateOnly = stabilizer.stabilize(
            RecognitionResult("s1", "seg2", 0, "at nine.", 9664L, 10100L, Language.ENGLISH, true),
            Language.ENGLISH
        )
        assertNull(duplicateOnly)
    }

    @Test
    fun partialOverlapIsRemovedBeforeDisplayingOrTranslating() {
        stabilizer.stabilize(
            RecognitionResult("s1", "a", 0, "the train leaves at nine", 0, 5000, Language.ENGLISH, true),
            Language.ENGLISH
        )
        val partial = stabilizer.stabilize(
            RecognitionResult("s1", "b", 0, "at nine and arrives at ten", 4680, 6000, Language.ENGLISH, false),
            Language.ENGLISH
        )!!
        assertEquals("and arrives at ten", partial.originalText)
    }

    @Test
    fun duplicateOnlyFinalDoesNotRestoreEarlierPartial() {
        stabilizer.stabilize(
            RecognitionResult("s1", "a", 0, "the train leaves at nine", 0, 5000, Language.ENGLISH, true),
            Language.ENGLISH
        )
        stabilizer.stabilize(
            RecognitionResult("s1", "b", 0, "at nine tomorrow", 4680, 6000, Language.ENGLISH, false),
            Language.ENGLISH
        )
        assertNull(stabilizer.stabilize(
            RecognitionResult("s1", "b", 1, "at nine.", 4680, 6100, Language.ENGLISH, true),
            Language.ENGLISH
        ))
        assertNull(stabilizer.stabilize(
            RecognitionResult("s1", "b", 2, "late correction", 4680, 6100, Language.ENGLISH, false),
            Language.ENGLISH
        ))
    }

    @Test
    fun emptyFinalPreservesAlreadyDeduplicatedPartialWithoutTrimmingTwice() {
        stabilizer.stabilize(
            RecognitionResult("s1", "a", 0, "say no", 0, 5000, Language.ENGLISH, true),
            Language.ENGLISH
        )
        stabilizer.stabilize(
            RecognitionResult("s1", "b", 0, "no no", 4680, 6000, Language.ENGLISH, false),
            Language.ENGLISH
        )
        val final = stabilizer.stabilize(
            RecognitionResult("s1", "b", 1, "", 4680, 6100, Language.ENGLISH, true),
            Language.ENGLISH
        )!!
        assertEquals("no", final.originalText)
        assertTrue(final.isFinal)
    }
}

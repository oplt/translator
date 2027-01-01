package com.livecaption.app

import com.livecaption.app.service.GlassesDisplayMode
import com.livecaption.app.service.GlassesDisplayPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassesDisplayPolicyTest {

    @Test
    fun policyCanSelectOriginalOnly() {
        val policy = GlassesDisplayPolicy(mode = GlassesDisplayMode.ORIGINAL_ONLY)

        assertEquals(
            "Waar is het station?",
            policy.format("Waar is het station?", "Where is the station?")
        )
    }

    @Test
    fun policyCanSelectBilingualAndBoundLines() {
        val policy = GlassesDisplayPolicy(
            mode = GlassesDisplayMode.ORIGINAL_AND_TRANSLATION,
            maxCharacters = 100,
            maxLines = 2
        )

        assertEquals(
            "NL: Waar is het station?\nEN: Where is the station?",
            policy.format("Waar is het station?", "Where is the station?")
        )
    }

    @Test
    fun truncationDoesNotSplitSupplementaryCharacters() {
        val policy = GlassesDisplayPolicy(maxCharacters = 3, maxLines = 1)

        val result = policy.format("🚀", null)

        assertTrue(result.contains("🚀"))
        assertTrue(result.length <= 3)
    }

    @Test
    fun pendingBilingualTextUsesActualSourceLanguage() {
        val policy = GlassesDisplayPolicy(mode = GlassesDisplayMode.ORIGINAL_AND_TRANSLATION)

        assertEquals("FR: Bonjour", policy.format("Bonjour", null, sourceLanguage = "FR"))
    }
}

package com.livecaption.app

import androidx.test.platform.app.InstrumentationRegistry
import com.livecaption.app.data.translation.BergamotTranslator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class BergamotSmokeTest {
    @Test
    fun translatesDutchCaption() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(ctx.cacheDir, "bergamot-smoke")
        val files = directory.listFiles().orEmpty()
        assumeTrue("Stage the verified Dutch pack in cache/bergamot-smoke", files.size == 3)
        val translator = BergamotTranslator(ctx, files.associateBy {
            it.name.substringBefore('.')
        })
        try {
            translator.prepare()
            assertEquals("very good", translator.translate("Heel goed.").trim().trimEnd('.').lowercase())
            val station = translator.translate("Waar is het station?").trim().lowercase()
            assertTrue(station in setOf("where is the station?", "where's the station?"))
        } finally {
            translator.release()
        }
    }
}

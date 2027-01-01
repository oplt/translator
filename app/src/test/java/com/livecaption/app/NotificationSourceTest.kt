package com.livecaption.app

import com.livecaption.app.domain.glasses.GlassesInputSource
import com.livecaption.app.service.NotificationHelper
import org.junit.Assert.assertEquals
import org.junit.Test

class NotificationSourceTest {
    @Test
    fun notificationSourceLabelsAreExplicit() {
        assertEquals("Phone", NotificationHelper.inputSourceLabel(GlassesInputSource.PHONE))
        assertEquals("Smart glasses", NotificationHelper.inputSourceLabel(GlassesInputSource.GLASSES))
    }
}

package com.livecaption.app

import android.app.Application
import com.livecaption.app.di.AppContainer

/**
 * Application class.
 * Initializes AppContainer lazily; does NOT load AI models at startup.
 */
class LiveCaptionApp : Application() {

    override fun onCreate() {
        super.onCreate()
        AppContainer.init(this)
    }
}

package com.example.myassistant

import android.app.Application

/**
 * Application entry point. Owns the [AppContainer] (manual dependency injection, no Hilt).
 * The Activity/ViewModel reads the container from here.
 */
class MyAssistantApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }

    /** Memory pressure → let the ModelManager drop any loaded model to free RAM (T-051). */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::container.isInitialized) {
            container.modelManager.onTrimMemory(level)
        }
    }
}

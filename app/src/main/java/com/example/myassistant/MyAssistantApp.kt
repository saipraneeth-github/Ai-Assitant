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
}

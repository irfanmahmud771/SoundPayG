package com.example.soundpay

import android.app.Application

/** Loads the chosen relay server once, before any screen or service starts. */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Relay.loadConfig(this)
    }
}

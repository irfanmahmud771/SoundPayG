package com.example.soundpay

import android.app.Application

/** Loads the chosen relay server once, before any screen or service starts. */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Relay.appContext = applicationContext
        Auth.load(this)
        Relay.allowed = Lock.unlocked(this)
        Relay.loadConfig(this)
        // If Notification Access is on but the phone dropped the listener, reconnect it now.
        try {
            if (notificationAccessOn(this)) {
                android.service.notification.NotificationListenerService.requestRebind(
                    android.content.ComponentName(this, PayListener::class.java)
                )
            }
        } catch (_: Exception) {
        }
    }
}

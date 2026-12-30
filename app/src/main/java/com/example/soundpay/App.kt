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
        // Delete shared messages older than 15 days from Firebase (once a day, in the background).
        if (Lock.unlocked(this)) {
            Thread {
                try {
                    val p = getSharedPreferences("p", MODE_PRIVATE)
                    listOf("share_code", "listen_code").mapNotNull { k -> p.getString(k, null)?.let { Relay.parse(it) } }
                        .map { it.first }.distinct().forEach { Relay.cleanup(this, it) }
                } catch (_: Exception) {
                }
            }.start()
        }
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

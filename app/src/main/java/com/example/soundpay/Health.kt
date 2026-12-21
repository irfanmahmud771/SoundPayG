package com.example.soundpay

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.speech.tts.TextToSpeech
import java.util.Locale

/** One line of the "Soundbox Health" list. */
data class Check(val id: String, val title: String, val desc: String, val ok: Boolean)

object Health {

    fun checks(ctx: Context): List<Check> {
        val prefs = ctx.getSharedPreferences("p", Context.MODE_PRIVATE)
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
        return listOf(
            Check(
                "notif", "Notification Access",
                "Required to read incoming SMS amounts.",
                notificationAccessOn(ctx)
            ),
            Check(
                "battery", "Unrestricted Battery",
                "Battery must be Unrestricted so the phone does not stop the app in sleep mode.",
                pm.isIgnoringBatteryOptimizations(ctx.packageName) && !backgroundRestricted(ctx)
            ),
            // Android has no way to read this setting, so it is marked when you confirm it.
            Check(
                "autostart", "Auto-Start Permission",
                "Allows app to wake up if phone restarts.",
                prefs.getBoolean("autostart_ok", false)
            ),
            Check(
                "voice", "Urdu & English Voice Data",
                prefs.getString("voice_note", "TTS Engine and voice packs are installed.") ?: "",
                prefs.getBoolean("voice_ok", true)
            )
        )
    }

    /** True when the phone's app battery setting is "Restricted" (Android 9 and newer). */
    fun backgroundRestricted(ctx: Context): Boolean = try {
        android.os.Build.VERSION.SDK_INT >= 28 &&
            (ctx.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager).isBackgroundRestricted
    } catch (_: Exception) {
        false
    }

    /** 0 to 100: share of checks that pass. */
    fun score(ctx: Context): Int {
        val c = checks(ctx)
        return c.count { it.ok } * 100 / c.size
    }

    /** Looks at the phone's voice engine and remembers whether English and Urdu voices are installed. */
    fun checkVoice(ctx: Context, tts: TextToSpeech) {
        val en = tts.isLanguageAvailable(Locale.US) >= TextToSpeech.LANG_AVAILABLE ||
            tts.isLanguageAvailable(Locale.ENGLISH) >= TextToSpeech.LANG_AVAILABLE
        val ur = tts.isLanguageAvailable(Locale("ur", "PK")) >= TextToSpeech.LANG_AVAILABLE ||
            tts.isLanguageAvailable(Locale("ur")) >= TextToSpeech.LANG_AVAILABLE
        val note = when {
            en && ur -> "TTS Engine and voice packs are installed."
            !en && !ur -> "English and Urdu voice data are missing."
            !ur -> "Urdu voice data is missing (English will be spoken)."
            else -> "English voice data is missing."
        }
        ctx.getSharedPreferences("p", Context.MODE_PRIVATE).edit()
            .putBoolean("voice_ok", en && ur)
            .putString("voice_note", note)
            .apply()
    }

    /** Opens the phone maker's auto-start screen if we know it, else this app's info page. */
    fun openAutoStart(ctx: Context) {
        val targets = listOf(
            "com.huawei.systemmanager" to "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
            "com.huawei.systemmanager" to "com.huawei.systemmanager.optimize.process.ProtectActivity",
            "com.miui.securitycenter" to "com.miui.permcenter.autostart.AutoStartManagementActivity",
            "com.coloros.safecenter" to "com.coloros.safecenter.permission.startup.StartupAppListActivity",
            "com.oppo.safe" to "com.oppo.safe.permission.startup.StartupAppListActivity",
            "com.vivo.permissionmanager" to "com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
            "com.iqoo.secure" to "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity",
            "com.samsung.android.lool" to "com.samsung.android.sm.ui.battery.BatteryActivity"
        )
        for ((pkg, cls) in targets) {
            try {
                ctx.startActivity(
                    Intent().setComponent(ComponentName(pkg, cls)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                return
            } catch (_: Exception) {
            }
        }
        try {
            ctx.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Exception) {
        }
    }
}

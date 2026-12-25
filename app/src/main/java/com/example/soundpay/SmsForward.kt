package com.example.soundpay

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SmsManager
import android.telephony.SubscriptionManager

/**
 * Forwards the original notification text, exactly as received, to the phone numbers set on the SMS tab.
 * Prefs (file "p"): sms_on (Boolean), sms_name, sms_sim (0 = same source / default, 1 = SIM1, 2 = SIM2), sms_numbers.
 */
object SmsForward {

    fun enabled(ctx: Context): Boolean {
        val p = ctx.getSharedPreferences("p", Context.MODE_PRIVATE)
        return p.getBoolean("sms_on", false) && numbers(ctx).isNotEmpty()
    }

    fun numbers(ctx: Context): List<String> =
        (ctx.getSharedPreferences("p", Context.MODE_PRIVATE).getString("sms_numbers", "") ?: "")
            .split(';', ',', '\n')
            .map { it.filter { c -> c.isDigit() || c == '+' } }
            .filter { it.length >= 3 }
            .distinct()

    fun hasSendPermission(ctx: Context): Boolean =
        ctx.checkSelfPermission(Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED

    private fun manager(ctx: Context, sim: Int, notes: MutableList<String>): SmsManager {
        if (sim in 1..2 && ctx.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED) {
            try {
                val info = SubscriptionManager.from(ctx).getActiveSubscriptionInfoForSimSlotIndex(sim - 1)
                if (info != null) return SmsManager.getSmsManagerForSubscriptionId(info.subscriptionId)
                notes.add("SIM$sim not found, used the default SIM")
            } catch (e: Exception) {
                notes.add("SIM$sim could not be read, used the default SIM")
            }
        } else if (sim in 1..2) {
            notes.add("phone permission missing, used the default SIM")
        }
        return if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(SmsManager::class.java)
        else @Suppress("DEPRECATION") SmsManager.getDefault()
    }

    /** Sends [text] unchanged to every saved number. Returns a short result line for the event log. */
    fun send(ctx: Context, text: String): String {
        val list = numbers(ctx)
        if (list.isEmpty()) return "no number set"
        if (!hasSendPermission(ctx)) return "SMS permission not granted"
        val sim = ctx.getSharedPreferences("p", Context.MODE_PRIVATE).getInt("sms_sim", 0)
        val notes = mutableListOf<String>()
        var ok = 0
        var failed = ""
        try {
            val sms = manager(ctx, sim, notes)
            for (n in list) {
                try {
                    val parts = sms.divideMessage(text)
                    if (parts.size > 1) sms.sendMultipartTextMessage(n, null, parts, null, null)
                    else sms.sendTextMessage(n, null, text, null, null)
                    ok++
                } catch (e: Exception) {
                    failed = e.javaClass.simpleName + ": " + (e.message ?: "")
                }
            }
        } catch (e: Exception) {
            failed = e.javaClass.simpleName + ": " + (e.message ?: "")
        }
        val result = buildString {
            append("sent to $ok of ${list.size}")
            if (failed.isNotEmpty()) append(", error $failed")
            if (notes.isNotEmpty()) append(" (${notes.distinct().joinToString("; ")})")
        }
        val time = java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.US).format(java.util.Date())
        ctx.getSharedPreferences("p", Context.MODE_PRIVATE).edit().putString("sms_last", "$time  $result").apply()
        return result
    }
}

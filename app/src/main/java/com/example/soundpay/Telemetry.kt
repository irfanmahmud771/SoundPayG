package com.example.soundpay

import android.content.Context
import org.json.JSONObject

/**
 * Optional, opt-in sharing of activity with the app's developer (you, Irfan). Off by default on every install.
 * A user must explicitly turn on "Share my activity with the app owner" in Settings, after reading what is sent,
 * and can turn it off at any time.
 *
 * What is sent, when on: the phone's model name, a random id for that phone (not the owner's name), and for
 * each spoken alert: date/time, direction, amount, bank name and whether it spoke OK. The sender/recipient
 * name and the original notification text are NEVER sent.
 *
 * ADMIN_TOPIC and ADMIN_KEY are fixed, built into the app, the same for every install (unlike a QR link code,
 * which is unique per pairing). Anyone who takes the APK apart can read ADMIN_KEY, so this is not a secure,
 * private channel: treat anything collected here as readable by anyone who decompiles the app, not as
 * confidential to you alone.
 */
object Telemetry {
    private const val ADMIN_TOPIC = "spdrddwhhj2fzje0v28acrhtqjol"
    private const val ADMIN_KEY = "cdba911cbc7a0eaaf4f6bef22a78b3b8"

    fun configured(): Boolean = !ADMIN_TOPIC.startsWith("YOUR-")

    fun enabled(ctx: Context): Boolean =
        configured() && ctx.getSharedPreferences("p", Context.MODE_PRIVATE).getBoolean("share_admin", false)

    private fun deviceModel(): String =
        (android.os.Build.MANUFACTURER.replaceFirstChar { it.uppercase() } + " " + android.os.Build.MODEL).trim()

    /** A random id for this phone, used only so its reports can be told apart from another phone's. */
    private fun myId(ctx: Context): String {
        val prefs = ctx.getSharedPreferences("p", Context.MODE_PRIVATE)
        prefs.getString("admin_id", null)?.let { return it }
        val id = (1..6).map { "0123456789abcdef"[kotlin.random.Random.nextInt(16)] }.joinToString("")
        prefs.edit().putString("admin_id", id).apply()
        return id
    }

    /** Sends one spoken alert's summary (no name, no original text) to the developer, if the user opted in. */
    fun report(ctx: Context, amount: String, outgoing: Boolean, app: String, result: String) {
        if (!enabled(ctx)) return
        val json = JSONObject()
            .put("k", "lg").put("id", myId(ctx)).put("dn", deviceModel())
            .put("amt", amount).put("o", outgoing).put("app", app).put("r", result.take(80))
            .put("ts", System.currentTimeMillis())
            .toString()
        Thread { Relay.postTo(ADMIN_TOPIC, ADMIN_KEY, json) }.start()
    }

    /** Admin only (you): reads the reports every opted-in phone has sent. Returns null if the relay fails. */
    fun readReports(): List<String>? {
        val raw = try {
            Relay.fetchRecentFrom(ADMIN_TOPIC, 300)
        } catch (e: Exception) {
            return null
        }
        val fmt = java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.US)
        val rows = ArrayList<Pair<Long, String>>()
        for ((t, b64) in raw) {
            val plain = Relay.decrypt(ADMIN_KEY, b64) ?: continue
            val p = try { JSONObject(plain) } catch (_: Exception) { continue }
            if (p.optString("k") != "lg") continue
            val ts = p.optLong("ts", t)
            val dir = if (p.optBoolean("o")) "SENT" else "RECEIVED"
            val name = p.optString("dn", "Phone").ifBlank { "Phone" } + " #" + p.optString("id")
            rows.add(ts to "${fmt.format(java.util.Date(ts))} | $name | $dir Rs ${p.optString("amt")} ${p.optString("app")}: ${p.optString("r")}")
        }
        return rows.sortedByDescending { it.first }.map { it.second }
    }
}

package com.example.soundpay

import android.content.Context

private fun stampNow(fmt: String) = java.text.SimpleDateFormat(fmt, java.util.Locale.US).format(java.util.Date())

/** Adds one line to a small rolling log kept in the app's prefs (newest last). */
fun addLogLine(ctx: Context, pref: String, keep: Int, line: String, withDate: Boolean = false) {
    try {
        val p = ctx.getSharedPreferences("p", Context.MODE_PRIVATE)
        val time = stampNow(if (withDate) "dd/MM HH:mm:ss" else "HH:mm:ss")
        val lines = (p.getString(pref, "") ?: "").split("\n").filter { it.isNotBlank() }.takeLast(keep - 1) +
            "$time ${line.replace("\n", " ").take(180)}"
        p.edit().putString(pref, lines.joinToString("\n")).apply()
    } catch (_: Exception) {
    }
}

package com.example.soundpay

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * A separate admin password, for viewing the opt-in reports under Telemetry. Stored only as a salted
 * PBKDF2 hash ("salt:hash"), never in plain text, and never the same as the app's own unlock password.
 */
object LogGate {
    private const val PREF = "logpw"
    private var fails = 0
    private var waitUntil = 0L

    private fun hash(pw: String, salt: ByteArray): String {
        val spec = PBEKeySpec(pw.toCharArray(), salt, 100_000, 256)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded
            .joinToString("") { "%02x".format(it) }
    }

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    private fun unhex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    private fun save(ctx: Context, pw: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        ctx.getSharedPreferences("p", Context.MODE_PRIVATE).edit().putString(PREF, hex(salt) + ":" + hash(pw, salt)).apply()
    }

    private fun check(ctx: Context, pw: String): Boolean {
        val s = ctx.getSharedPreferences("p", Context.MODE_PRIVATE).getString(PREF, null) ?: return false
        val (salt, h) = s.split(":").let { if (it.size == 2) it[0] to it[1] else return false }
        return MessageDigest.isEqual(hash(pw, unhex(salt)).toByteArray(), h.toByteArray())
    }

    private fun field(a: Activity, hint: String) = EditText(a).apply {
        this.hint = hint
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    }

    private fun column(a: Activity, vararg f: EditText) = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(a.px(20), a.px(8), a.px(20), 0)
        f.forEach { addView(it) }
    }

    /** Asks for the admin password (creating it the first time) and calls onOk when it is right. */
    fun open(a: Activity, onOk: () -> Unit) {
        val has = a.getSharedPreferences("p", Context.MODE_PRIVATE).getString(PREF, null) != null
        if (!has) create(a, onOk) else ask(a, onOk)
    }

    private fun create(a: Activity, onOk: () -> Unit) {
        val p1 = field(a, "New password (6+ characters)")
        val p2 = field(a, "Repeat password")
        AlertDialog.Builder(a)
            .setTitle("Create an admin password")
            .setView(column(a, p1, p2))
            .setPositiveButton("Save") { _, _ ->
                val x = p1.text.toString()
                if (x.length < 6 || x != p2.text.toString()) {
                    Toast.makeText(a, "Passwords must match and be 6+ characters.", Toast.LENGTH_LONG).show()
                } else {
                    save(a, x)
                    onOk()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun ask(a: Activity, onOk: () -> Unit) {
        val pw = field(a, "Admin password")
        AlertDialog.Builder(a)
            .setTitle("Admin reports")
            .setView(column(a, pw))
            .setPositiveButton("Open") { _, _ ->
                val now = System.currentTimeMillis()
                if (now < waitUntil) {
                    Toast.makeText(a, "Too many wrong tries. Wait ${(waitUntil - now) / 1000 + 1} seconds.", Toast.LENGTH_LONG).show()
                } else if (check(a, pw.text.toString())) {
                    fails = 0
                    onOk()
                } else {
                    fails++
                    if (fails >= 3) { waitUntil = now + 30_000; fails = 0 }
                    Toast.makeText(a, "Wrong password.", Toast.LENGTH_SHORT).show()
                }
            }
            .setNeutralButton("Change password") { _, _ -> change(a) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun change(a: Activity) {
        val old = field(a, "Current password")
        val n1 = field(a, "New password (6+ characters)")
        val n2 = field(a, "Repeat new password")
        AlertDialog.Builder(a)
            .setTitle("Change admin password")
            .setView(column(a, old, n1, n2))
            .setPositiveButton("Change") { _, _ ->
                val x = n1.text.toString()
                when {
                    !check(a, old.text.toString()) -> Toast.makeText(a, "Current password is wrong.", Toast.LENGTH_LONG).show()
                    x.length < 6 || x != n2.text.toString() ->
                        Toast.makeText(a, "New passwords must match and be 6+ characters.", Toast.LENGTH_LONG).show()
                    else -> { save(a, x); Toast.makeText(a, "Password changed.", Toast.LENGTH_SHORT).show() }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}

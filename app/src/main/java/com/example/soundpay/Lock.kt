package com.example.soundpay

import android.app.Activity
import android.content.Context
import android.content.Intent
import java.security.MessageDigest
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Keeps the app unusable until the person is verified.
 *  - With FIREBASE_API_KEY set (see Auth): an email + password account, verified by Google's servers.
 *    Remove the user in the Firebase console and the app locks again within about an hour.
 *  - Without it: a local activation password, stored only as a salted PBKDF2 hash (100,000 rounds).
 *    This stops casual copies; someone who takes the app apart can still try guesses offline, so use a long
 *    password, or use the account login above.
 * Nothing runs while locked: no notification reading, no speech, no connection to any server.
 */
object Lock {
    private const val HASH = "f73b53deac646be8adb9d90abf5a9a6a59d06f885810fcb51da0194901f832bf"
    private val SALT = "soundpay-lock-salt-v3".toByteArray(Charsets.UTF_8)

    private fun hash(pw: String): String {
        val spec = PBEKeySpec(pw.toCharArray(), SALT, 100_000, 256)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded
            .joinToString("") { "%02x".format(it) }
    }

    fun check(pw: String): Boolean =
        MessageDigest.isEqual(hash(pw).toByteArray(Charsets.UTF_8), HASH.toByteArray(Charsets.UTF_8))

    fun unlocked(ctx: Context): Boolean =
        if (Auth.required) Auth.signedIn()
        else ctx.getSharedPreferences("p", Context.MODE_PRIVATE).getBoolean("unlocked_v2", false)

    /** Call after a correct password or a successful sign-in. */
    fun unlock(ctx: Context) {
        if (!Auth.required) {
            ctx.getSharedPreferences("p", Context.MODE_PRIVATE).edit().putBoolean("unlocked_v2", true).apply()
        }
        Relay.allowed = true
    }

    /** Locks the app again (sign out). */
    fun lock(ctx: Context) {
        ctx.getSharedPreferences("p", Context.MODE_PRIVATE).edit().remove("unlocked_v2").apply()
        if (Auth.required) Auth.signOut(ctx)
        Relay.allowed = false
    }

    /** Call first in every screen's onCreate: returns false (and opens the password screen) while locked. */
    fun require(activity: Activity): Boolean {
        if (unlocked(activity)) return true
        activity.startActivity(Intent(activity, LockActivity::class.java))
        activity.finish()
        return false
    }
}

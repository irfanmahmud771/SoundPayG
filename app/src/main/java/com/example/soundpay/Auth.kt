package com.example.soundpay

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Optional account login, checked by Google's servers (Firebase Authentication).
 * Turn it on by pasting your project's Web API key below. The API key only identifies your project; it is
 * not a secret. The passwords stay on Google's servers and you add or remove users in the Firebase console.
 * While the placeholder is in place, the app uses the local activation password instead (see Lock).
 */
const val FIREBASE_API_KEY = "YOUR-API-KEY"

object Auth {
    val required: Boolean get() = !FIREBASE_API_KEY.contains("YOUR")

    @Volatile private var idToken: String? = null
    @Volatile private var expiresAt = 0L // seconds
    @Volatile private var refresh: String? = null

    fun load(ctx: Context) {
        refresh = ctx.getSharedPreferences("p", Context.MODE_PRIVATE).getString("auth_refresh", null)
    }

    fun signedIn(): Boolean = refresh != null

    fun email(ctx: Context): String =
        ctx.getSharedPreferences("p", Context.MODE_PRIVATE).getString("auth_email", "") ?: ""

    private fun call(url: String, body: String, json: Boolean): JSONObject {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 15_000
        c.requestMethod = "POST"
        c.doOutput = true
        c.setRequestProperty("Content-Type", if (json) "application/json" else "application/x-www-form-urlencoded")
        try {
            c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.readText() ?: "{}"
            val o = try { JSONObject(text) } catch (_: Exception) { JSONObject() }
            if (code !in 200..299) {
                throw IllegalStateException(o.optJSONObject("error")?.optString("message") ?: "HTTP $code")
            }
            return o
        } finally {
            c.disconnect()
        }
    }

    /** Signs in. Returns null on success, or a message to show. Call from a background thread. */
    fun signIn(ctx: Context, email: String, password: String): String? = try {
        val o = call(
            "https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=$FIREBASE_API_KEY",
            JSONObject().put("email", email.trim()).put("password", password).put("returnSecureToken", true).toString(),
            true
        )
        idToken = o.getString("idToken")
        expiresAt = System.currentTimeMillis() / 1000 + o.optLong("expiresIn", 3600)
        refresh = o.getString("refreshToken")
        ctx.getSharedPreferences("p", Context.MODE_PRIVATE).edit()
            .putString("auth_refresh", refresh).putString("auth_email", email.trim()).apply()
        null
    } catch (e: IllegalStateException) {
        val m = e.message ?: ""
        when {
            m.contains("INVALID_LOGIN_CREDENTIALS") || m.contains("INVALID_PASSWORD") || m.contains("EMAIL_NOT_FOUND") ->
                "Wrong email or password."
            m.contains("USER_DISABLED") -> "This account is disabled."
            m.contains("TOO_MANY_ATTEMPTS") -> "Too many attempts. Try again later."
            m.contains("INVALID_EMAIL") -> "That is not a valid email address."
            else -> "Sign-in failed ($m)."
        }
    } catch (e: Exception) {
        "No connection. Check the internet and try again."
    }

    /** A valid token for the database, refreshed when it is about to expire. Null if not signed in. */
    @Synchronized
    fun token(ctx: Context?): String? {
        val r = refresh ?: return null
        val now = System.currentTimeMillis() / 1000
        val t = idToken
        if (t != null && now < expiresAt - 300) return t
        return try {
            val o = call(
                "https://securetoken.googleapis.com/v1/token?key=$FIREBASE_API_KEY",
                "grant_type=refresh_token&refresh_token=" + URLEncoder.encode(r, "UTF-8"),
                false
            )
            idToken = o.getString("id_token")
            expiresAt = now + o.optLong("expires_in", 3600)
            val nr = o.optString("refresh_token")
            if (nr.isNotEmpty() && nr != r) {
                refresh = nr
                ctx?.getSharedPreferences("p", Context.MODE_PRIVATE)?.edit()?.putString("auth_refresh", nr)?.apply()
            }
            idToken
        } catch (e: IllegalStateException) {
            // The account was disabled or deleted, or the sign-in expired: lock the app again.
            val m = e.message ?: ""
            if (m.contains("USER_DISABLED") || m.contains("USER_NOT_FOUND") || m.contains("TOKEN_EXPIRED") ||
                m.contains("INVALID_REFRESH_TOKEN")
            ) {
                if (ctx != null) signOut(ctx)
            }
            null
        } catch (e: Exception) {
            idToken?.takeIf { now < expiresAt } // offline: keep using the token while it is still valid
        }
    }

    fun signOut(ctx: Context) {
        idToken = null
        refresh = null
        expiresAt = 0
        ctx.getSharedPreferences("p", Context.MODE_PRIVATE).edit().remove("auth_refresh").apply()
        Relay.allowed = false
    }
}

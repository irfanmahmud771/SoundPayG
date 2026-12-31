package com.example.soundpay

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.util.Base64
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Default free public relay (ntfy.sh). Only encrypted text passes through it. */
const val RELAY = "https://ntfy.sh"

/**
 * YOUR server. Create a Firebase Realtime Database with your own Gmail account and paste its address here
 * (see the setup steps). Everyone who installs this APK then links phones with no setup.
 * Leave the placeholder to use the free public relay ntfy.sh instead.
 */
const val DEFAULT_SERVER = "https://soundpay-7b71a-default-rtdb.firebaseio.com"

/** role: "s" = sharing (sending) phone, "r" = receiving phone. */
data class Device(val id: String, val name: String, val time: Long, val online: Boolean, val role: String = "r")

/** One message read from the relay. time is in seconds. */
data class Msg(val id: String, val time: Long, val message: String)

/** The relay answered with an HTTP error (429 = too many requests). */
class RelayHttpException(val code: Int) : java.io.IOException("HTTP $code")

/**
 * Carries the encrypted messages between phones.
 * Default server: ntfy.sh. Optional: your own Firebase Realtime Database (no request limits for a shop).
 * A link code is "topic:key" for ntfy.sh, or "topic:key:host" for Firebase, so a phone that scans the QR
 * automatically uses the same server as the sharing phone.
 */
object Relay {
    private val rnd = SecureRandom()

    /** Last relay problem, shown to the user. */
    @Volatile
    var lastProblem: String = ""

    /** The built-in server: your Firebase address from DEFAULT_SERVER, or ntfy.sh while it is a placeholder. */
    val defaultBase: String
        get() = if (DEFAULT_SERVER.contains("YOUR-PROJECT")) RELAY else DEFAULT_SERVER.trimEnd('/')

    /** Server in use: RELAY (ntfy.sh) or a Firebase Realtime Database URL. */
    @Volatile
    var base: String = defaultBase

    fun isFirebase(): Boolean = base != RELAY

    /** False until the activation password has been entered: no connection to any server is made. */
    @Volatile
    var allowed: Boolean = false

    private fun requireAllowed() {
        if (!allowed) throw java.io.IOException("locked")
    }

    /** Empty = the built-in server, "ntfy" = ntfy.sh, anything else = that Firebase address. */
    fun normalizeBase(raw: String): String {
        var u = raw.trim().trimEnd('/')
        if (u.isEmpty()) return defaultBase
        if (u.equals("ntfy", ignoreCase = true)) return RELAY
        if (!u.startsWith("http")) u = "https://$u"
        return u
    }

    /** What is saved on the phone for a server: nothing for the built-in one. */
    private fun prefValue(b: String): String = when (b) {
        defaultBase -> ""
        RELAY -> "ntfy"
        else -> b
    }

    fun loadConfig(ctx: Context) {
        base = normalizeBase(ctx.getSharedPreferences("p", Context.MODE_PRIVATE).getString("relay_url", "") ?: "")
    }

    /** Saves the server. A changed server needs new link codes, so old links are cleared. Returns true if changed. */
    fun setBase(ctx: Context, raw: String): Boolean {
        val b = normalizeBase(raw)
        val changed = b != base
        val e = ctx.getSharedPreferences("p", Context.MODE_PRIVATE).edit()
            .putString("relay_url", prefValue(b))
        if (changed) e.remove("share_code").remove("listen_code").remove("listen_name").remove("since").remove("lastId")
        e.apply()
        base = b
        return changed
    }

    /** Uses the server named in a scanned link code (none = ntfy.sh). Returns true if this phone's server changed. */
    fun adoptBase(ctx: Context, code: String): Boolean {
        val parts = code.trim().split(":")
        // A code without a host comes from a phone that uses ntfy.sh.
        val b = if (parts.size == 3) normalizeBase(parts[2]) else RELAY
        if (b == base) return false
        ctx.getSharedPreferences("p", Context.MODE_PRIVATE).edit()
            .putString("relay_url", prefValue(b))
            .remove("share_code") // an old sharing code belongs to the old server
            .apply()
        base = b
        return true
    }

    /**
     * How long a background loop waits before reconnecting: 5 s after a clean drop, then doubling up to
     * 5 min after failures, and at least 3 min when the relay answered 429 (too many requests).
     */
    fun backoffMs(fails: Int, limited: Boolean): Long {
        val b = minOf(5_000L shl minOf(fails, 6), 300_000L)
        return if (limited) maxOf(b, 180_000L) else b
    }

    /** New link code = random secret topic + random AES key (+ server host for Firebase). */
    fun newCode(): String {
        val chars = "abcdefghijklmnopqrstuvwxyz0123456789"
        val topic = "sp" + (1..26).map { chars[rnd.nextInt(chars.length)] }.joinToString("")
        val key = ByteArray(16).also { rnd.nextBytes(it) }
        val code = topic + ":" + key.joinToString("") { "%02x".format(it) }
        return if (isFirebase()) code + ":" + base.removePrefix("https://").removePrefix("http://") else code
    }

    /** Returns (topic, keyHex) or null if the code is not valid. */
    fun parse(code: String): Pair<String, String>? {
        val parts = code.trim().split(":")
        if (parts.size !in 2..3) return null
        val topic = parts[0]
        val key = parts[1]
        if (!Regex("[a-z0-9]{6,64}").matches(topic)) return null
        if (!Regex("[0-9a-f]{32}").matches(key)) return null
        if (parts.size == 3 && !Regex("[A-Za-z0-9.\\-]{3,120}").matches(parts[2])) return null
        return topic to key
    }

    private fun keyBytes(hex: String) = ByteArray(hex.length / 2) {
        hex.substring(it * 2, it * 2 + 2).toInt(16).toByte()
    }

    fun encrypt(keyHex: String, plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes(keyHex), "AES"))
        val ct = c.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(c.iv + ct, Base64.NO_WRAP)
    }

    fun decrypt(keyHex: String, b64: String): String? = try {
        val all = Base64.decode(b64, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(keyBytes(keyHex), "AES"),
            GCMParameterSpec(128, all.copyOfRange(0, 12))
        )
        String(c.doFinal(all, 12, all.size - 12), Charsets.UTF_8)
    } catch (e: Exception) {
        null
    }

    // ------------------------------------------------------------------ transport

    private fun open(url: String): HttpURLConnection {
        requireAllowed()
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 15_000
        return c
    }

    /** Firebase: ask for the newest messages in the channel (no index needed). */
    private fun fbUrl(topic: String, limit: Int) =
        "$base/$topic.json?orderBy=%22%24key%22&limitToLast=$limit" + fbAuth('&')

    /** With account login on, every Firebase request carries the signed-in user's token. */
    private fun fbAuth(sep: Char): String {
        if (!Auth.required) return ""
        val t = Auth.token(appContext) ?: throw java.io.IOException("not signed in")
        return "${sep}auth=$t"
    }

    /** Set by App; used only to save a refreshed sign-in token. */
    @Volatile
    var appContext: Context? = null

    /**
     * Sends one encrypted message once. Returns the server time in seconds when wantTime is true
     * (otherwise the phone's time). Throws on any error.
     */
    private fun postOnce(topic: String, b64: String, wantTime: Boolean): Long {
        requireAllowed()
        if (!isFirebase()) {
            val c = open("$base/$topic")
            try {
                c.requestMethod = "POST"
                c.doOutput = true
                c.outputStream.use { it.write(b64.toByteArray(Charsets.UTF_8)) }
                val status = c.responseCode
                if (status !in 200..299) throw RelayHttpException(status)
                val t = try { JSONObject(c.inputStream.bufferedReader().readText()).optLong("time") } catch (_: Exception) { 0L }
                return if (t > 0) t else System.currentTimeMillis() / 1000
            } finally {
                c.disconnect()
            }
        }
        val c = open("$base/$topic.json" + fbAuth('?'))
        val name: String
        try {
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            val body = JSONObject().put("m", b64).put("t", JSONObject().put(".sv", "timestamp")).toString()
            c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val status = c.responseCode
            if (status !in 200..299) throw RelayHttpException(status)
            name = JSONObject(c.inputStream.bufferedReader().readText()).optString("name")
        } finally {
            c.disconnect()
        }
        if (wantTime && name.isNotEmpty()) {
            val g = open("$base/$topic/$name/t.json" + fbAuth('?'))
            try {
                if (g.responseCode == 200) {
                    val ms = g.inputStream.bufferedReader().readText().trim().toLongOrNull()
                    if (ms != null && ms > 0) return ms / 1000
                }
            } finally {
                g.disconnect()
            }
        }
        return System.currentTimeMillis() / 1000
    }

    private fun describe(e: Exception): String = when {
        e is RelayHttpException && e.code == 429 -> "The relay is limiting requests (HTTP 429). Wait a few minutes."
        e is RelayHttpException && (e.code == 401 || e.code == 403) ->
            "The server refused access (HTTP ${e.code}). Check the Firebase rules."
        e is RelayHttpException -> "The relay answered HTTP ${e.code}."
        else -> "No connection to the relay (${e.javaClass.simpleName})."
    }

    /** Posts one encrypted message. Returns the relay's timestamp (seconds), or -1 if it failed. */
    private fun post(topic: String, key: String, json: String, tries: Int, wantTime: Boolean = false): Long {
        val body = encrypt(key, json)
        for (attempt in 1..tries) {
            try {
                val t = postOnce(topic, body, wantTime)
                lastProblem = ""
                return t
            } catch (e: Exception) {
                lastProblem = describe(e)
                if (e is RelayHttpException && e.code == 429) return -1 // retrying only makes the limit worse
            }
            if (attempt < tries) Thread.sleep(3000L * attempt)
        }
        return -1
    }

    /**
     * Admin telemetry only: posts once straight to the developer's own fixed Firebase project
     * (not the user's chosen relay server). Best effort; never throws.
     */
    fun postTo(topic: String, keyHex: String, json: String) {
        try {
            val body = encrypt(keyHex, json)
            val c = URL("$defaultBase/$topic.json").openConnection() as HttpURLConnection
            c.connectTimeout = 10_000
            c.readTimeout = 15_000
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            val payload = JSONObject().put("m", body).put("t", JSONObject().put(".sv", "timestamp")).toString()
            c.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            c.responseCode
            c.disconnect()
        } catch (_: Exception) {
        }
    }

    /** Admin telemetry only: reads recent (time, encrypted message) pairs from that same fixed project. Throws on errors. */
    fun fetchRecentFrom(topic: String, limit: Int = 300): List<Pair<Long, String>> {
        val c = URL("$defaultBase/$topic.json?orderBy=%22%24key%22&limitToLast=$limit").openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 15_000
        try {
            val code = c.responseCode
            if (code != 200) throw RelayHttpException(code)
            val text = c.inputStream.bufferedReader().readText().trim()
            if (text == "null" || text.isEmpty()) return emptyList()
            val all = JSONObject(text)
            val out = ArrayList<Pair<Long, String>>()
            all.keys().forEach { k ->
                val o = all.optJSONObject(k) ?: return@forEach
                out.add(o.optLong("t") to o.optString("m"))
            }
            return out
        } finally {
            c.disconnect()
        }
    }

    /** Reads the channel's recent messages (about the last 12 hours). Throws on errors. */
    private fun fetchRecent(topic: String): List<Msg> {
        val out = ArrayList<Msg>()
        if (!isFirebase()) {
            val c = open("$base/$topic/json?poll=1&since=12h")
            try {
                val code = c.responseCode
                if (code == 404) return out // nobody has posted yet
                if (code != 200) throw RelayHttpException(code)
                c.inputStream.bufferedReader().useLines { lines ->
                    for (line in lines) {
                        val o = try { JSONObject(line) } catch (_: Exception) { continue }
                        if (o.optString("event") != "message") continue
                        out.add(Msg(o.optString("id"), o.optLong("time"), o.optString("message")))
                    }
                }
            } finally {
                c.disconnect()
            }
            return out
        }
        val c = open(fbUrl(topic, 100))
        try {
            val code = c.responseCode
            if (code != 200) throw RelayHttpException(code)
            val text = c.inputStream.bufferedReader().readText().trim()
            if (text == "null" || text.isEmpty()) return out
            val all = JSONObject(text)
            val keys = all.keys().asSequence().toList().sorted()
            val cutoff = System.currentTimeMillis() / 1000 - 12 * 3600
            for (k in keys) {
                val o = all.optJSONObject(k) ?: continue
                val t = o.optLong("t") / 1000
                if (t < cutoff) continue
                out.add(Msg(k, t, o.optString("m")))
            }
        } finally {
            c.disconnect()
        }
        return out
    }

    /**
     * Keeps a connection open and hands every new message to onLine as an ntfy-style JSON line
     * {"event":"message","id":..,"time":..,"message":..}. Returns when the connection ends or keep() is false.
     * Throws on errors (RelayHttpException for HTTP errors). since: seconds; older messages are skipped.
     */
    fun stream(topic: String, since: Long, keep: () -> Boolean, onLine: (String) -> Unit) {
        requireAllowed()
        if (!isFirebase()) {
            val c = URL("$base/$topic/json" + if (since > 0) "?since=$since" else "").openConnection() as HttpURLConnection
            c.connectTimeout = 15_000
            c.readTimeout = 120_000 // the relay sends a keep-alive about every 45 s
            try {
                val code = c.responseCode
                if (code != 200) throw RelayHttpException(code)
                c.inputStream.bufferedReader().use { r ->
                    while (keep()) {
                        val line = r.readLine() ?: break
                        if (line.isNotBlank()) onLine(line)
                    }
                }
            } finally {
                c.disconnect()
            }
            return
        }
        // Firebase: server-sent events
        val c = URL(fbUrl(topic, 20)).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 120_000 // Firebase sends a keep-alive about every 30 s
        c.setRequestProperty("Accept", "text/event-stream")
        fun emit(id: String, o: JSONObject) {
            val m = o.optString("m")
            val t = o.optLong("t") / 1000
            if (m.isEmpty() || (since > 0 && t < since)) return
            onLine(JSONObject().put("event", "message").put("id", id).put("time", t).put("message", m).toString())
        }
        try {
            val code = c.responseCode
            if (code != 200) throw RelayHttpException(code)
            var event = ""
            c.inputStream.bufferedReader().use { r ->
                while (keep()) {
                    val line = r.readLine() ?: break
                    if (line.startsWith("event:")) { event = line.substring(6).trim(); continue }
                    if (!line.startsWith("data:")) continue
                    if (event != "put" && event != "patch") continue
                    val d = try { JSONObject(line.substring(5).trim()) } catch (_: Exception) { continue }
                    val path = d.optString("path")
                    val data = d.opt("data") as? JSONObject ?: continue
                    if (path == "/") {
                        data.keys().asSequence().toList().sorted().forEach { k -> data.optJSONObject(k)?.let { emit(k, it) } }
                    } else if (path.count { it == '/' } == 1) {
                        emit(path.substring(1), data)
                    }
                }
            }
        } finally {
            c.disconnect()
        }
    }

    // ------------------------------------------------------------------ messages

    /** Sends one payment event (encrypted) to the linked phone, if sharing is on. */
    fun push(ctx: Context, amount: String, outgoing: Boolean, app: String, name: String, txid: String, card: Boolean = false, atm: Boolean = false) {
        val saved = ctx.getSharedPreferences("p", Context.MODE_PRIVATE).getString("share_code", null) ?: return
        val (topic, key) = parse(saved) ?: return
        val json = JSONObject()
            .put("a", amount).put("o", outgoing).put("app", app).put("n", name).put("t", txid)
            .put("sn", myName(ctx)).put("c", card).put("x", atm)
            .toString()
        Thread {
            val t = post(topic, key, json, 3)
            val what = (if (outgoing) "SENT" else "RECEIVED") + " Rs $amount " + app
            val line = if (t >= 0) "$what: shared OK" else "$what: share FAILED ($lastProblem)"
            addLogLine(ctx, "shared_log", 20, line, true)
            addLogLine(ctx, "events", 40, "SHARED $line")
            if (t >= 0) cleanup(ctx, topic)
        }.start()
    }

    private const val KEEP_MS = 15L * 24 * 3600 * 1000
    private const val PUSH_CHARS = "-0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ_abcdefghijklmnopqrstuvwxyz"

    /** Firebase push ids start with 8 characters that encode the creation time; this builds that prefix for a time. */
    private fun pushPrefix(ms: Long): String {
        var n = ms
        val out = CharArray(8)
        for (i in 7 downTo 0) { out[i] = PUSH_CHARS[(n % 64).toInt()]; n /= 64 }
        return String(out)
    }

    /**
     * Firebase only: deletes shared messages older than 15 days (at most 50 per run, once a day).
     * Needs the delete rule published in Firebase (see the rules given with this version).
     */
    fun cleanup(ctx: Context, topic: String) {
        if (!isFirebase() || !allowed) return
        val prefs = ctx.getSharedPreferences("p", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - prefs.getLong("clean_at", 0L) < 24L * 3600 * 1000) return
        try {
            val end = pushPrefix(now - KEEP_MS)
            val g = open("$base/$topic.json?orderBy=%22%24key%22&endAt=%22$end%22&limitToFirst=50" + fbAuth('&'))
            val keys = ArrayList<String>()
            try {
                if (g.responseCode != 200) throw RelayHttpException(g.responseCode)
                val j = JSONObject(g.inputStream.bufferedReader().readText().ifBlank { "{}" })
                j.keys().forEach { keys.add(it) }
            } finally {
                g.disconnect()
            }
            var deleted = 0
            for (k in keys) {
                val d = open("$base/$topic/$k.json" + fbAuth('?'))
                try {
                    d.requestMethod = "DELETE"
                    if (d.responseCode in 200..299) deleted++
                } finally {
                    d.disconnect()
                }
            }
            if (keys.size < 50) prefs.edit().putLong("clean_at", now).apply() // done for today; else continue next time
            if (keys.isNotEmpty()) addLogLine(ctx, "events", 40, "CLEANUP deleted $deleted old shared messages (15+ days)")
        } catch (e: Exception) {
            addLogLine(ctx, "events", 40, "CLEANUP failed: ${e.javaClass.simpleName} ${(e as? RelayHttpException)?.code ?: ""}")
            prefs.edit().putLong("clean_at", now - 20L * 3600 * 1000).apply() // try again in about 4 hours
        }
    }

    /** A random id that identifies this phone in the "Connected devices" list. */
    fun deviceId(ctx: Context): String {
        val prefs = ctx.getSharedPreferences("p", Context.MODE_PRIVATE)
        prefs.getString("dev_id", null)?.let { return it }
        val id = ByteArray(4).also { rnd.nextBytes(it) }.joinToString("") { "%02x".format(it) }
        prefs.edit().putString("dev_id", id).apply()
        return id
    }

    private fun deviceName(): String =
        (Build.MANUFACTURER.replaceFirstChar { it.uppercase() } + " " + Build.MODEL).trim()

    /** Name shown on other phones: the one you typed, else the phone's own name (e.g. "Honor 8X"). */
    fun myName(ctx: Context): String {
        ctx.getSharedPreferences("p", Context.MODE_PRIVATE).getString("my_name", null)
            ?.takeIf { it.isNotBlank() }?.let { return it }
        val own = try {
            Settings.Global.getString(ctx.contentResolver, "device_name")
        } catch (_: Exception) {
            null
        }
        return if (!own.isNullOrBlank()) own.trim() else deviceName()
    }

    /**
     * Receiver phone: tells the sharing phone "I am here" (kind "hb") or "I left" (kind "bye").
     * Uses the link code saved on this phone.
     */
    fun announce(ctx: Context, kind: String) {
        val saved = ctx.getSharedPreferences("p", Context.MODE_PRIVATE).getString("listen_code", null) ?: return
        val (topic, key) = parse(saved) ?: return
        val json = JSONObject().put("k", kind).put("id", deviceId(ctx)).put("dn", myName(ctx)).toString()
        Thread { post(topic, key, json, 2) }.start()
    }

    /** Asks every linked phone to answer right now. Returns the relay time of the ping. */
    fun ping(topic: String, key: String, from: String = "s"): Long =
        post(topic, key, JSONObject().put("k", "ping").put("from", from).toString(), 2, true)

    /** Sharing phone: tells the receiving phones "I am here" (answer to a receiver's ping). */
    fun senderHello(ctx: Context) {
        val saved = ctx.getSharedPreferences("p", Context.MODE_PRIVATE).getString("share_code", null) ?: return
        val (topic, key) = parse(saved) ?: return
        val json = JSONObject().put("k", "sh").put("id", deviceId(ctx)).put("dn", myName(ctx)).toString()
        Thread { post(topic, key, json, 2) }.start()
    }

    /** Sharing phone: tells one linked phone to stop receiving. Returns the relay time, or -1 on failure. */
    fun remove(topic: String, key: String, deviceId: String): Long =
        post(topic, key, JSONObject().put("k", "remove").put("id", deviceId).toString(), 3, true)

    /**
     * Reads the answers. Returns null if the relay can't be reached.
     * wanted: "hb" = receiving phones, "sh" = the sharing phone, "all" = both (role tells which).
     */
    fun devices(topic: String, key: String, pingTime: Long, wanted: String = "hb"): List<Device>? {
        val kinds = HashMap<String, String>()
        val names = HashMap<String, String>()
        val times = HashMap<String, Long>()
        val msgs = try {
            fetchRecent(topic)
        } catch (e: Exception) {
            lastProblem = describe(e)
            return null
        }
        for (m in msgs) {
            val plain = decrypt(key, m.message) ?: continue
            val p = try { JSONObject(plain) } catch (_: Exception) { continue }
            val k = p.optString("k")
            if (k != "hb" && k != "bye" && k != "sh") continue
            val id = p.optString("id")
            if (id.isEmpty()) continue
            if (m.time >= (times[id] ?: 0L)) {
                times[id] = m.time
                kinds[id] = k
                names[id] = p.optString("dn", "Phone")
            }
        }

        val now = System.currentTimeMillis() / 1000
        return times.keys
            .filter { if (wanted == "all") kinds[it] == "hb" || kinds[it] == "sh" else kinds[it] == wanted }
            .map { id ->
                val t = times[id] ?: 0L
                val online = if (pingTime > 0) t >= pingTime else now - t < 90
                Device(id, names[id] ?: "Phone", t, online, if (kinds[id] == "sh") "s" else "r")
            }
            .sortedWith(compareByDescending<Device> { it.online }.thenByDescending { it.time })
    }

    // ------------------------------------------------------------------ Relay check

    /** Reads a channel's recent messages and summarises them. */
    private fun summarise(topic: String, key: String): String = try {
        val now = System.currentTimeMillis() / 1000
        var bad = 0
        val counts = HashMap<String, Int>()
        val latest = LinkedHashMap<String, String>()
        val msgs = fetchRecent(topic)
        for (m in msgs) {
            val p = decrypt(key, m.message)?.let { try { JSONObject(it) } catch (_: Exception) { null } }
            if (p == null) { bad++; continue }
            val k = p.optString("k").ifEmpty { "payment" }
            counts[k] = (counts[k] ?: 0) + 1
            if (k == "hb" || k == "sh") latest[p.optString("dn", "?") + " [$k]"] = "${now - m.time} s ago"
        }
        "messages=${msgs.size} (cannot decrypt=$bad) kinds=$counts\n    last seen: " +
            (if (latest.isEmpty()) "no hb/sh yet" else latest.entries.joinToString("; ") { "${it.key} ${it.value}" })
    } catch (e: Exception) {
        "READ FAILED: " + (if (e is RelayHttpException) "HTTP ${e.code}" else e.javaClass.simpleName + " " + (e.message ?: ""))
    }

    /** Step-by-step test of the relay and of this phone's links. Takes about 15 seconds. */
    fun diagnose(ctx: Context): String {
        val out = StringBuilder()
        val prefs = ctx.getSharedPreferences("p", Context.MODE_PRIVATE)
        val (topic, key) = parse(newCode())!!
        out.append("Server: ").append(if (isFirebase()) "Firebase" else "ntfy.sh").append("\n\n")
        out.append("1. Reach the relay\n   send: ")
        val t0 = System.currentTimeMillis()
        try {
            postOnce(topic, encrypt(key, "{\"k\":\"test\"}"), false)
            out.append("OK in ${System.currentTimeMillis() - t0} ms\n")
        } catch (e: Exception) {
            out.append("FAILED: ").append(if (e is RelayHttpException) "HTTP ${e.code}" else e.javaClass.simpleName + " " + (e.message ?: "")).append('\n')
        }
        out.append("   read back: ").append(summarise(topic, key)).append('\n')

        prefs.getString("share_code", null)?.let { parse(it) }?.let { (t, k) ->
            out.append("\n2. Phones I send to (Sen)\n")
            val p = ping(t, k, "s")
            out.append("   ping sent: ").append(if (p > 0) "ok" else "FAILED").append('\n')
            Thread.sleep(6000)
            out.append("   ").append(summarise(t, k)).append('\n')
        } ?: out.append("\n2. Sharing is OFF on this phone.\n")

        prefs.getString("listen_code", null)?.let { parse(it) }?.let { (t, k) ->
            out.append("\n3. Phone I receive from (Rec)\n")
            val p = ping(t, k, "r")
            out.append("   ping sent: ").append(if (p > 0) "ok" else "FAILED").append('\n')
            Thread.sleep(6000)
            out.append("   ").append(summarise(t, k)).append('\n')
        } ?: out.append("\n3. Not receiving from another phone.\n")

        if (out.contains("429")) {
            out.append("\nHTTP 429 means the free relay (ntfy.sh) is limiting this network. " +
                "Use your own Firebase server (Relay server button) to avoid the limit.\n")
        }
        if (out.contains("HTTP 401") || out.contains("HTTP 403")) {
            out.append("\nThe Firebase rules refuse access. Paste the SoundPay rules in Firebase > Realtime Database > Rules.\n")
        }
        out.append("\nIf a phone says \"no hb/sh yet\", that phone's app is not answering: open SoundPay on it, " +
            "allow Notification Access (sharing phone), set Battery to Unrestricted, and keep internet on.")
        return out.toString()
    }
}

fun startLink(ctx: Context) {
    val i = Intent(ctx, LinkService::class.java)
    if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
}

fun stopLink(ctx: Context) {
    ctx.stopService(Intent(ctx, LinkService::class.java))
}

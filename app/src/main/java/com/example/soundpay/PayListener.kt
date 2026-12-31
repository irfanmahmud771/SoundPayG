package com.example.soundpay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ComponentName
import android.content.pm.ServiceInfo
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.speech.tts.TextToSpeech
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class PayListener : NotificationListenerService(), TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = null
    private var ready = false
    private var usedEngine: String? = null
    private var pending: (() -> Unit)? = null

    @Volatile
    private var watching = false

    /** A payment announced a moment ago, used to catch the same payment arriving a second time. */
    private class Recent(val key: String, val time: Long, val txid: String, val pkg: String, val app: String)

    private val recent = ArrayList<Recent>()

    private val incoming = Regex(
        "(received|credited|deposited|money in|incoming|mosool|موصول)",
        RegexOption.IGNORE_CASE
    )
    private val outgoing = Regex(
        "(sent|debited|paid to|paid|transferred|withdrawn|used for|spent|purchase|charged|transaction of|withdrawal|swiped|payment of|has been made)",
        RegexOption.IGNORE_CASE
    )

    // "Rs 5", "Rs. 5.0", "PKR 2,000", "PKR.5.00", "rupees 100"
    private val amountBefore = Regex(
        "\\b(?:rs|pkr|rupees)\\.?\\s*:?\\s*([0-9][0-9,]*(?:\\.[0-9]+)?)",
        RegexOption.IGNORE_CASE
    )

    // "for the amount 29595.00", "amount of 500"
    private val amountWord = Regex(
        "\\bamount\\s*(?:of\\s*)?:?\\s*([0-9][0-9,]*(?:\\.[0-9]+)?)",
        RegexOption.IGNORE_CASE
    )

    // "500 Rs", "500 PKR", "500 rupees"
    private val amountAfter = Regex(
        "([0-9][0-9,]*(?:\\.[0-9]+)?)\\s*(?:rs|pkr|rupees)\\b",
        RegexOption.IGNORE_CASE
    )

    private fun log(s: String) {
        getSharedPreferences("p", MODE_PRIVATE).edit().putString("last", s).apply()
        trace(s)
    }

    /** Keeps the last 40 events (shown in Home > Event log) so a missed alert can be explained. */
    private fun trace(s: String) = addLogLine(this, "events", 40, s)

    // One-time-password messages are never read, shared, saved or forwarded. A finished payment that only carries
    // a "never share your OTP" warning still passes, because it says the payment has been made.
    private val otpWord = Regex("(?i)(\\botp\\b|one[- ]?time (password|pin|code)|verification code|security code)")
    private val doneWord = Regex(
        "(?i)(has been (debited|credited|received|charged|made|sent|paid|transferred|withdrawn)|debited with|credited with|used for)"
    )

    private val paymentLike = Regex("(?i)(pkr|rupee|\\brs\\b|amount|a/c|card|debit|credit)")

    /** All the readable text of a notification: title, text, long text, sub text, list lines and chat messages. */
    private fun fullText(e: android.os.Bundle): String {
        val parts = ArrayList<CharSequence?>()
        parts.add(e.getCharSequence(Notification.EXTRA_TITLE))
        parts.add(e.getCharSequence(Notification.EXTRA_TEXT))
        parts.add(e.getCharSequence(Notification.EXTRA_BIG_TEXT))
        parts.add(e.getCharSequence(Notification.EXTRA_SUB_TEXT))
        try {
            e.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.forEach { parts.add(it) }
            @Suppress("DEPRECATION")
            e.getParcelableArray(Notification.EXTRA_MESSAGES)?.forEach {
                (it as? android.os.Bundle)?.getCharSequence("text")?.let { t -> parts.add(t) }
            }
        } catch (_: Exception) {
        }
        return parts.filterNotNull().map { it.toString() }.filter { it.isNotBlank() }.distinct().joinToString(" ")
    }

    private fun prefEngine(): String? = getSharedPreferences("p", MODE_PRIVATE).getString("engine", null)

    /** (Re)starts the voice engine. Used at start-up, and again when the engine stops working. */
    private fun startTts() {
        ready = false
        tts?.shutdown()
        usedEngine = prefEngine()
        tts = newTts(this, this)
    }

    override fun onCreate() {
        super.onCreate()
        startTts()
        startWatcher()
    }

    override fun onInit(status: Int) {
        ready = status == TextToSpeech.SUCCESS
        if (ready) {
            tts?.let { watchTts(it, this) }
            pending?.invoke()
            pending = null
        } else if (usedEngine != null) {
            // The engine chosen in Settings is gone: go back to the phone's default engine.
            getSharedPreferences("p", MODE_PRIVATE).edit().remove("engine").apply()
            startTts()
        } else {
            log("Voice engine failed to start")
        }
    }

    override fun onListenerConnected() {
        instance = this
        log("Listener connected, waiting for payments")
        applyKeep()
    }

    /** The phone dropped the listener (common on battery savers): ask Android to connect it again at once. */
    override fun onListenerDisconnected() {
        log("Listener disconnected, reconnecting")
        try {
            requestRebind(ComponentName(this, PayListener::class.java))
        } catch (_: Exception) {
        }
    }

    /**
     * "Instant alerts": while on, SoundPay shows a tiny silent notification. That keeps the phone from
     * putting the app to sleep, so payment notifications are read the moment they arrive.
     */
    fun applyKeep() {
        try {
            if (!getSharedPreferences("p", MODE_PRIVATE).getBoolean("keepalive", true)) {
                stopForeground(true)
                return
            }
            if (Build.VERSION.SDK_INT >= 26) {
                getSystemService(NotificationManager::class.java).createNotificationChannel(
                    NotificationChannel("keep", "SoundPay is listening", NotificationManager.IMPORTANCE_MIN)
                )
            }
            val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "keep") else Notification.Builder(this)
            val n = b.setSmallIcon(android.R.drawable.stat_notify_chat)
                .setContentTitle("SoundPay is listening for payments")
                .setOngoing(true)
                .build()
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(2, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(2, n)
            }
        } catch (e: Exception) {
            log("Instant alerts could not start: ${e.javaClass.simpleName}")
        }
    }

    companion object {
        /** Apps whose notifications are never read (email, for example). */
        private val ignoredApps = setOf("com.microsoft.office.outlook")

        @Volatile
        var instance: PayListener? = null
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        watching = false
        tts?.shutdown()
        super.onDestroy()
    }

    /**
     * While this phone shares its alerts, listen on the share channel so a linked phone can ask
     * "are you there?" and see this phone as Connected.
     */
    private fun startWatcher() {
        if (watching) return
        watching = true
        Thread { watchLoop() }.start()
    }

    private fun watchLoop() {
        val prefs = getSharedPreferences("p", MODE_PRIVATE)
        var fails = 0
        var limited = false
        while (watching) {
            val parsed = Relay.parse(prefs.getString("share_code", "") ?: "")
            if (parsed == null || !Relay.allowed) {
                Thread.sleep(10_000)
                continue
            }
            val (topic, key) = parsed
            val baseAtStart = Relay.base
            var got = false
            try {
                // Leave the stream when sharing is switched off, the code changes or the server changes.
                val keep = {
                    watching && Relay.parse(prefs.getString("share_code", "") ?: "")?.first == topic &&
                        Relay.base == baseAtStart
                }
                Relay.stream(topic, 0L, keep) { line ->
                    if (!got) { got = true; fails = 0; limited = false }
                    answerPing(line, key)
                }
            } catch (e: Exception) {
                fails++
                limited = (e as? RelayHttpException)?.code == 429
            }
            if (!got && !limited) fails++
            if (watching) Thread.sleep(Relay.backoffMs(fails, limited))
        }
    }

    private fun answerPing(line: String, key: String) {
        val o = try { JSONObject(line) } catch (_: Exception) { return }
        if (o.optString("event") != "message") return
        if (Math.abs(System.currentTimeMillis() / 1000 - o.optLong("time")) > 600) return
        val plain = Relay.decrypt(key, o.optString("message")) ?: return
        val p = try { JSONObject(plain) } catch (_: Exception) { return }
        if (p.optString("k") == "ping" && (p.optString("from") == "r" || p.optString("from") == "a")) Relay.senderHello(this)
    }

    /** Speaks the payment. If the voice engine fails, restarts it and tries once more. */
    private fun announce(lang: String, amount: String, isOutgoing: Boolean, app: String, name: String, short: String, card: Boolean = false, atm: Boolean = false) {
        val tag = if (isOutgoing) "SENT" else "RECEIVED"
        fun report(r: String) {
            log("SPOKE $tag Rs $amount app=$app name=$name [$r] $short")
            Telemetry.report(this, amount, isOutgoing, app, r.take(40))
        }

        val t = tts
        if (ready && t != null && prefEngine() == usedEngine) {
            val r = speakPayment(t, lang, amount, isOutgoing, spokenApp(app), name, this, card, atm)
            if (!r.contains("speak=ERROR")) {
                report(r)
                return
            }
        }
        // The voice engine stopped or was changed: restart it, then speak.
        pending = {
            tts?.let { report("retry: " + speakPayment(it, lang, amount, isOutgoing, spokenApp(app), name, this, card, atm)) }
        }
        startTts()
    }

    /**
     * Returns the reason if this alert is the same payment as one already handled, else null.
     *  - Same transaction ID as a saved payment: duplicate.
     *  - Same amount and direction within 5 minutes from a DIFFERENT source (SMS app vs bank app):
     *    duplicate, even if the two alerts show different reference numbers.
     *  - Same source repeating the alert within 15 seconds without a transaction ID to tell them apart:
     *    duplicate (the app just re-posted the notification).
     */
    private fun duplicateReason(
        key: String, txid: String, stampKey: String, pkg: String, app: String, now: Long, db: Db
    ): String? {
        // Same reference number, or the same date+time to the second: the same payment, however late it arrives.
        if (txid.isNotEmpty() && db.hasTx(txid)) return "same amount and reference number"
        if (stampKey.isNotEmpty() && db.hasStamp(stampKey)) return "same date and time stamp"
        recent.removeAll { now - it.time > 300_000 }
        for (r in recent) {
            if (r.key != key) continue
            if (txid.isNotEmpty() && txid == r.txid) return "same amount and reference number"
            val sameApp = app == r.app || app == "Bank" || r.app == "Bank"
            if (r.pkg != pkg && sameApp) return "already announced from another source (SMS / app)"
            if (r.pkg == pkg && (txid.isEmpty() || r.txid.isEmpty()) && now - r.time < 15_000) {
                return "repeated notification"
            }
        }
        return null
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName) return
        if (sbn.packageName in ignoredApps) return
        if (!Lock.unlocked(this)) return
        val n = sbn.notification ?: return

        val e = n.extras
        val text = fullText(e)
        if (otpWord.containsMatchIn(text) && !doneWord.containsMatchIn(text)) {
            trace("${sbn.packageName}: IGNORED (OTP message, text hidden)")
            return
        }
        val like = paymentLike.containsMatchIn(text)
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) {
            if (like) trace("${sbn.packageName}: skipped (group summary) ${text.take(80)}")
            return
        }
        if (like) trace("${sbn.packageName}: seen ${text.take(120)}")

        val isIncoming = incoming.containsMatchIn(text)
        val isOutgoing = !isIncoming && outgoing.containsMatchIn(text)
        val raw = (amountBefore.find(text) ?: amountAfter.find(text) ?: amountWord.find(text))?.groupValues?.get(1)
        if (raw == null && !isIncoming && !isOutgoing) return

        val short = "${sbn.packageName}: ${text.take(120)}"
        if (!isIncoming && !isOutgoing) { log("IGNORED (not a payment) $short"); return }
        if (raw == null) { log("IGNORED (no amount found) $short"); return }

        val a = raw.replace(",", "")
        val amount = if ('.' in a) a.trimEnd('0').trimEnd('.') else a

        val txid = extractTxId(text)
        val stamp = extractStamp(text)
        val app = detectApp(sbn.packageName, text)
        val db = Db(this)
        val key = (if (isOutgoing) "out:" else "in:") + amount
        val now = System.currentTimeMillis()

        val stampKey = if (stamp.isEmpty()) "" else "$key|$stamp"
        // Reference number together with direction and amount: the same ref with another amount is a new payment.
        val refKey = if (txid.isEmpty()) "" else "$key|$txid"
        val why = duplicateReason(key, refKey, stampKey, sbn.packageName, app, now, db)
        if (why != null) {
            log("IGNORED (duplicate: $why) $short")
            return
        }
        recent.add(Recent(key, now, refKey, sbn.packageName, app))

        val name = extractName(text)

        // Save to the history on this phone.
        try {
            db.add(amount.toDoubleOrNull() ?: 0.0, isOutgoing, app, name, text.take(200), refKey, stampKey)
        } catch (ex: Exception) {
            log("Could not save history: ${ex.message}")
        }

        // Send an encrypted copy to the linked phone (only if sharing is switched on).
        val card = isCardSpend(text)
        val atm = isOutgoing && isAtm(text)
        Relay.push(this, amount, isOutgoing, app, name, txid, card, atm)

        val lang = getSharedPreferences("p", MODE_PRIVATE).getString("lang", "ur") ?: "ur"
        announce(lang, amount, isOutgoing, app, name, short, card, atm)

        // Forward the original notification text, exactly as received, by SMS (SMS tab).
        if (SmsForward.enabled(this)) {
            val r = try { SmsForward.send(this, text) } catch (ex: Exception) { "failed ${ex.javaClass.simpleName}" }
            trace("SMS forward: $r")
        }
    }
}

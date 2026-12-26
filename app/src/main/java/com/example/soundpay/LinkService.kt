package com.example.soundpay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.speech.tts.TextToSpeech
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Runs on the second phone: listens for encrypted payment events and speaks them. */
class LinkService : Service(), TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = null
    private var ready = false

    @Volatile
    private var running = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        tts = newTts(this, this)
    }

    override fun onInit(status: Int) {
        ready = status == TextToSpeech.SUCCESS
        if (ready) tts?.let { watchTts(it, this) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startAsForeground()
        val code = getSharedPreferences("p", MODE_PRIVATE).getString("listen_code", null)
        if (code == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!running) {
            running = true
            Thread { loop() }.start()
            // Tell the sharing phone we are connected now, then every 30 minutes.
            Thread {
                var i = 0
                while (running) {
                    if (i % 180 == 0) Relay.announce(this, "hb")
                    Thread.sleep(10_000)
                    i++
                }
            }.start()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        tts?.shutdown()
        super.onDestroy()
    }

    private fun startAsForeground() {
        val channel = "link"
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(channel, "Linked phone", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channel)
        else Notification.Builder(this)
        val n = builder
            .setContentTitle("SoundPay is listening")
            .setContentText("Receiving payment alerts from your linked phone")
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(1, n)
        }
    }

    private fun loop() {
        val prefs = getSharedPreferences("p", MODE_PRIVATE)
        var fails = 0
        var limited = false
        while (running) {
            val (topic, key) = Relay.parse(prefs.getString("listen_code", "") ?: "") ?: break
            val baseAtStart = Relay.base
            var got = false
            try {
                val since = prefs.getLong("since", 0L)
                Relay.stream(topic, since, { running && Relay.base == baseAtStart }) { line ->
                    if (!got) { got = true; fails = 0; limited = false }
                    handleLine(line, key, prefs)
                }
            } catch (e: Exception) {
                // network problem or rate limit: wait longer each time, then reconnect
                fails++
                limited = (e as? RelayHttpException)?.code == 429
            }
            if (!got && !limited) fails++
            if (running) Thread.sleep(Relay.backoffMs(fails, limited))
        }
        running = false
    }

    private fun handleLine(line: String, key: String, prefs: SharedPreferences) {
        if (!Lock.unlocked(this)) return
        val o = try { JSONObject(line) } catch (_: Exception) { return }
        if (o.optString("event") != "message") return

        val id = o.optString("id")
        if (id == prefs.getString("lastId", "")) return
        val time = o.optLong("time")
        prefs.edit().putString("lastId", id).putLong("since", time).apply()

        val plain = Relay.decrypt(key, o.optString("message")) ?: return
        val p = try { JSONObject(plain) } catch (_: Exception) { return }

        // Control messages: the sharing phone asks "who is there?", other phones say hello.
        when (p.optString("k")) {
            "ping" -> {
                // Only the sharing phone's pings ("from" missing or "s") are answered, not other receivers'.
                if (p.optString("from") != "r" && Math.abs(System.currentTimeMillis() / 1000 - time) < 600) {
                    Relay.announce(this, "hb")
                }
                return
            }
            "sh" -> {
                val dn = p.optString("dn")
                if (dn.isNotBlank()) prefs.edit().putString("listen_name", dn).apply()
                return
            }
            "remove" -> {
                // The sharing phone removed this phone from its device list.
                if (p.optString("id") == Relay.deviceId(this)) {
                    Relay.announce(this, "bye")
                    prefs.edit()
                        .remove("listen_code").remove("listen_name").remove("since").remove("lastId")
                        .putString("last", "Removed by the sharing phone. Scan its QR code again to reconnect.")
                        .apply()
                    running = false
                    stopSelf()
                }
                return
            }
            "hb", "bye" -> return
        }

        val amount = p.optString("a")
        val outgoing = p.optBoolean("o")
        val app = p.optString("app", "Bank")
        val name = p.optString("n")
        val txid = p.optString("t")
        val sender = p.optString("sn")
        if (sender.isNotEmpty()) prefs.edit().putString("listen_name", sender).apply()
        if (amount.isEmpty()) return

        val db = Db(this)
        if (txid.isNotEmpty() && db.hasTx(txid)) return
        db.add(amount.toDoubleOrNull() ?: 0.0, outgoing, app, name, "via linked phone", txid)

        // Old events (phone was offline for a while) are saved but not spoken.
        val fresh = System.currentTimeMillis() / 1000 - time < 600
        if (fresh && ready) {
            val lang = prefs.getString("lang", "ur") ?: "ur"
            tts?.let { speakPayment(it, lang, amount, outgoing, spokenApp(app), name, this, p.optBoolean("c"), p.optBoolean("x")) }
        }
        prefs.edit().putString(
            "last",
            "LINKED PHONE: ${if (outgoing) "SENT" else "RECEIVED"} Rs $amount app=$app name=$name"
        ).apply()
    }
}

package com.example.soundpay

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Home screen. */
class MainActivity : Activity() {

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var usedEngine: String? = null
    private lateinit var status: TextView
    private lateinit var last: TextView
    private lateinit var testResult: TextView
    private lateinit var recentBox: LinearLayout
    private var navRoot: View? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Lock.require(this)) return
        showIcon(this)
        val prefs = getSharedPreferences("p", MODE_PRIVATE)
        // The Roman Urdu option was removed: anyone who had it now gets Urdu.
        if (prefs.getString("lang", "ur") == "ro") prefs.edit().putString("lang", "ur").apply()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(16), px(16), px(16), px(24))
        }

        status = TextView(this).apply { textSize = 20f }
        root.addView(status)

        root.addView(
            TextView(this).apply {
                text = "Voice language"
                textSize = 16f
                setTextColor(MUTED)
            },
            lp(px(18))
        )
        // One inline row: Urdu, English, Punjabi, Sindhi (tap to pick, like the segmented control in Settings).
        val langDark = 0xFF0B3D2E.toInt()
        val seg = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(px(6), px(6), px(6), px(6))
            background = roundBg(this@MainActivity, 0xFFFDFBF4.toInt(), 22, 0xFFD9CDAE.toInt())
        }
        val segText = ArrayList<TextView>()
        val segCodes = listOf("ur", "en", "pa", "sd")
        fun paintSeg() {
            val cur = prefs.getString("lang", "ur")
            segText.forEachIndexed { i, t ->
                val on = segCodes[i] == cur || (cur !in segCodes && i == 0)
                t.setTextColor(if (on) WHITE else MUTED)
                t.background = if (on) roundBg(this@MainActivity, langDark, 16) else null
            }
        }
        listOf("اردو" to "ur", "English" to "en", "Punjabi" to "pa", "Sindhi" to "sd").forEach { (label, code) ->
            val t = TextView(this).apply {
                text = label
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(0, px(12), 0, px(12))
                setOnClickListener { prefs.edit().putString("lang", code).apply(); paintSeg() }
            }
            segText.add(t)
            seg.addView(t, box(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        paintSeg()
        root.addView(seg, lp(px(6)))

        root.addView(
            primaryButton(this, "Test voice (Rs 500)") {
                val t = tts
                testResult.text = if (ttsReady && t != null) {
                    val r = speakPayment(
                        t, prefs.getString("lang", "ur") ?: "ur", "500", false, "Jazz Cash", "Irfan Mahmud", this
                    )
                    "Test: $r" + if ("ERROR" in r || "MISSING" in r) {
                        "\n\nThe voice engine could not speak the chosen language. In Settings > Tips tap " +
                            "\"Voice engine\" to try another engine, or install English / Urdu voice data."
                    } else {
                        ""
                    }
                } else {
                    "Voice engine not ready"
                }
            },
            lp(px(12))
        )
        testResult = TextView(this).apply { textSize = 13f; setTextColor(MUTED) }
        root.addView(testResult, lp(px(6)))

        // Recent transactions
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(
            TextView(this).apply {
                text = "RECENT TRANSACTIONS"
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setTextColor(MUTED)
                letterSpacing = 0.08f
            },
            box(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        header.addView(
            TextView(this).apply {
                text = "History  →"
                textSize = 16f
                setTypeface(null, Typeface.BOLD)
                setTextColor(GREEN)
                setPadding(px(10), px(8), 0, px(8))
                setOnClickListener { startActivity(Intent(this@MainActivity, HistoryActivity::class.java)) }
            }
        )
        root.addView(header, lp(px(22)))

        recentBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(recentBox)

        root.addView(
            TextView(this).apply {
                text = "Last event:"
                textSize = 13f
                setTextColor(MUTED)
            },
            lp(px(22))
        )
        last = TextView(this).apply { textSize = 12f; setTextColor(MUTED) }
        root.addView(last)
        root.addView(
            outlineButton(this, "Event log (why an alert was missed)") {
                val log = getSharedPreferences("p", MODE_PRIVATE).getString("events", "")
                    .orEmpty().ifBlank { "No events yet." }
                AlertDialog.Builder(this)
                    .setTitle("Event log")
                    .setMessage(log)
                    .setPositiveButton("OK", null)
                    .setNegativeButton("Clear") { _, _ ->
                        getSharedPreferences("p", MODE_PRIVATE).edit().remove("events").apply()
                        android.widget.Toast.makeText(this, "Event log cleared", android.widget.Toast.LENGTH_SHORT).show()
                    }
                    .setNeutralButton("Share") { _, _ ->
                        startActivity(
                            Intent.createChooser(
                                Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, log),
                                "Share event log"
                            )
                        )
                    }
                    .show()
            },
            lp(px(14))
        )

        val nav = withNav(this, ScrollView(this).apply { addView(root) }, 0)
        navRoot = nav
        setContentView(nav)
    }

    override fun onResume() {
        super.onResume()
        val prefs = getSharedPreferences("p", MODE_PRIVATE)
        val enabled = notificationAccessOn(this)
        status.text = if (enabled) "Access is ON" else "Access is OFF"
        status.setTextColor(if (enabled) 0xFF2E7D32.toInt() else 0xFFC62828.toInt())
        status.setTypeface(null, Typeface.BOLD)
        if (enabled) {
            try {
                NotificationListenerService.requestRebind(ComponentName(this, PayListener::class.java))
            } catch (_: Exception) {
            }
        }
        last.text = prefs.getString("last", "Nothing yet")

        // Keep listening for the linked phone's alerts if this phone is set up as the receiver.
        if (prefs.getString("listen_code", null) != null) {
            try {
                startLink(this)
            } catch (_: Exception) {
            }
        }

        refreshRecent()
        updateNavBadge(navRoot, this)

        // (Re)start the test voice if it is not running, or the engine was changed in Settings.
        if (tts == null || usedEngine != prefs.getString("engine", null)) initTts()
    }

    /** The five newest payments, each with a Replay button. */
    private fun refreshRecent() {
        recentBox.removeAllViews()
        val rows = try { Db(this).all(5) } catch (_: Exception) { emptyList() }
        if (rows.isEmpty()) {
            recentBox.addView(
                TextView(this).apply {
                    text = "No payments yet. They appear here as soon as an alert is heard."
                    textSize = 15f
                    setTextColor(MUTED)
                },
                lp(px(12))
            )
            return
        }
        rows.forEach { p ->
            recentBox.addView(
                txCard(this, p) { replayPayment(this, tts, ttsReady, p) },
                lp(px(12))
            )
        }
    }

    private fun initTts() {
        ttsReady = false
        tts?.shutdown()
        usedEngine = getSharedPreferences("p", MODE_PRIVATE).getString("engine", null)
        tts = newTts(this) {
            ttsReady = it == TextToSpeech.SUCCESS
            if (ttsReady) {
                tts?.let { t ->
                    watchTts(t, this)
                    Health.checkVoice(this, t)
                }
                runOnUiThread { updateNavBadge(navRoot, this) }
            }
        }
    }

    override fun onDestroy() {
        tts?.shutdown()
        super.onDestroy()
    }
}

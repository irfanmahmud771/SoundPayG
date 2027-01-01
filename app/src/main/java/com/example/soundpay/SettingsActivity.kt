package com.example.soundpay

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.View
import android.content.res.ColorStateList
import android.os.Handler
import android.os.Looper
import android.widget.ImageView
import android.widget.SeekBar
import android.widget.Switch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

fun notificationAccessOn(ctx: Context): Boolean =
    Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners")
        ?.contains(ctx.packageName) == true

/** Shows the app icon next to the app name in the top bar. */
fun showIcon(a: Activity) {
    a.actionBar?.let {
        it.setDisplayShowHomeEnabled(true)
        it.setIcon(R.drawable.ic_logo)
    }
}

/** Settings screen: "Soundbox Health" meter with a Core checklist and a Tips tab. */
class SettingsActivity : Activity() {

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var tab = 0
    private var mainTab = 0
    private var lastSig = ""
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var checkedText: TextView
    private lateinit var healthBox: LinearLayout
    private lateinit var voiceBox: LinearLayout
    private lateinit var mainText: Array<TextView>
    private lateinit var mainLine: Array<View>
    private val ticker = object : Runnable {
        override fun run() {
            recheck(false)
            handler.postDelayed(this, 3000)
        }
    }
    private lateinit var gauge: GaugeView
    private lateinit var pct: TextView
    private lateinit var verdict: TextView
    private lateinit var tabText: Array<TextView>
    private lateinit var tabLine: Array<View>
    private lateinit var body: LinearLayout
    private var navRoot: View? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Lock.require(this)) return
        showIcon(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(16), px(16), px(16), px(24))
        }

        root.addView(
            TextView(this).apply {
                text = "Settings"
                textSize = 26f
                setTypeface(null, Typeface.BOLD)
                setTextColor(INK)
            }
        )

        // Main tabs: Soundbox Health | Voice Studio
        val mainTabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val mt = ArrayList<TextView>()
        val ml = ArrayList<View>()
        listOf("Soundbox Health", "Voice Studio").forEachIndexed { i, n ->
            val column = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setOnClickListener { mainTab = i; refresh() }
            }
            val t = TextView(this).apply {
                text = n
                textSize = 17f
                gravity = Gravity.CENTER
                setPadding(0, px(14), 0, px(12))
            }
            val line = View(this)
            column.addView(t, lp())
            column.addView(line, box(LinearLayout.LayoutParams.MATCH_PARENT, px(3)))
            mainTabs.addView(column, box(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            mt.add(t); ml.add(line)
        }
        mainText = mt.toTypedArray()
        mainLine = ml.toTypedArray()
        root.addView(mainTabs, lp(px(10)))

        healthBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        voiceBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(healthBox)
        root.addView(voiceBox)

        gauge = GaugeView(this)
        healthBox.addView(gauge, lp(px(12)))

        pct = TextView(this).apply {
            textSize = 46f
            gravity = Gravity.CENTER
            setTypeface(null, Typeface.BOLD)
        }
        healthBox.addView(pct, lp(px(4)))

        verdict = TextView(this).apply {
            textSize = 18f
            gravity = Gravity.CENTER
            setTypeface(null, Typeface.BOLD)
            setTextColor(MUTED)
        }
        healthBox.addView(verdict, lp(px(4)))

        // Last checked time + Recheck button
        val checkedRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        checkedText = TextView(this).apply { textSize = 14f; setTextColor(MUTED) }
        checkedRow.addView(checkedText, box(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        checkedRow.addView(
            outlineButton(this, "Recheck now") { recheck(true) },
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
        healthBox.addView(checkedRow, lp(px(14)))

        // Core | Tips tabs
        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val names = listOf("Core", "Tips")
        val texts = ArrayList<TextView>()
        val lines = ArrayList<View>()
        names.forEachIndexed { i, n ->
            val column = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setOnClickListener { setTab(i) }
            }
            val t = TextView(this).apply {
                text = n
                textSize = 18f
                gravity = Gravity.CENTER
                setPadding(0, px(14), 0, px(12))
            }
            val line = View(this)
            column.addView(t, lp())
            column.addView(line, box(LinearLayout.LayoutParams.MATCH_PARENT, px(3)))
            tabs.addView(column, box(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            texts.add(t)
            lines.add(line)
        }
        tabText = texts.toTypedArray()
        tabLine = lines.toTypedArray()
        healthBox.addView(tabs, lp(px(10)))

        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, px(14), 0, 0)
        }
        healthBox.addView(body)
        buildVoiceStudio()

        // App version, so you can tell which build is installed.
        val version = try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
        } catch (_: Exception) {
            "?"
        }
        root.addView(
            TextView(this).apply {
                text = "SoundPay v$version"
                textSize = 14f
                gravity = Gravity.CENTER
                setTextColor(MUTED)
            },
            lp(px(28))
        )
        if (Auth.required) {
            root.addView(
                TextView(this).apply {
                    text = "Signed in as " + Auth.email(this@SettingsActivity)
                    textSize = 13f
                    gravity = Gravity.CENTER
                    setTextColor(MUTED)
                },
                lp(px(4))
            )
        }
        root.addView(
            outlineButton(this, "View reports (admin)") { viewAdminReports() },
            lp(px(10))
        )
        if (Auth.required) {
            root.addView(
                outlineButton(this, "Sign out", RED) {
                    stopLink(this)
                    Lock.lock(this)
                    startActivity(Intent(this, LockActivity::class.java))
                    finishAffinity()
                },
                lp(px(14))
            )
        }

        val nav = withNav(this, ScrollView(this).apply { addView(root) }, 3)
        navRoot = nav
        setContentView(nav)
        initTts()
    }

    private fun initTts() {
        ttsReady = false
        tts?.shutdown()
        tts = newTts(this) {
            ttsReady = it == TextToSpeech.SUCCESS
            if (ttsReady) tts?.let { t -> Health.checkVoice(this, t) }
            runOnUiThread { refresh() }
        }
    }

    private fun setTab(i: Int) {
        tab = i
        refresh()
    }

    /** Re-reads every check and redraws the meter, tabs and cards. */
    private fun refresh() {
        val checks = Health.checks(this)
        val score = checks.count { it.ok } * 100 / checks.size
        val color = when {
            score >= 100 -> 0xFF1FA463.toInt()
            score >= 50 -> ORANGE
            else -> 0xFFD92D20.toInt()
        }
        gauge.percent = score
        gauge.accent = color
        pct.text = "$score%"
        pct.setTextColor(color)
        verdict.text = when {
            score >= 100 -> "Excellent (Ready for alerts)"
            score >= 50 -> "Good (Might miss alerts)"
            else -> "Poor (Will miss alerts)"
        }

        healthBox.visibility = if (mainTab == 0) View.VISIBLE else View.GONE
        voiceBox.visibility = if (mainTab == 1) View.VISIBLE else View.GONE
        for (i in 0..1) {
            val on = i == mainTab
            mainText[i].setTextColor(if (on) 0xFF0B3D2E.toInt() else MUTED)
            mainText[i].setTypeface(null, if (on) Typeface.BOLD else Typeface.NORMAL)
            mainLine[i].setBackgroundColor(if (on) 0xFF0B3D2E.toInt() else 0xFFE4DFD3.toInt())
        }
        lastSig = signature(checks)
        stamp()

        for (i in 0..1) {
            val on = i == tab
            tabText[i].setTextColor(if (on) 0xFF0B3D2E.toInt() else MUTED)
            tabText[i].setTypeface(null, if (on) Typeface.BOLD else Typeface.NORMAL)
            tabLine[i].setBackgroundColor(if (on) 0xFF0B3D2E.toInt() else 0xFFE4DFD3.toInt())
        }

        body.removeAllViews()
        if (tab == 0) {
            checks.forEach { body.addView(healthCard(it), lp(px(12))) }
        } else {
            tipsBody()
        }
        updateNavBadge(navRoot, this)
    }

    private fun signature(c: List<Check>) = c.joinToString("") { if (it.ok) "1" else "0" } + tab + mainTab

    private fun stamp() {
        checkedText.text = "Last checked " + SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
    }

    /** Looks at every check again. Redraws only when something changed (or when force is true). */
    private fun recheck(force: Boolean) {
        if (isFinishing || isDestroyed) return
        val c = Health.checks(this)
        if (force || signature(c) != lastSig) refresh() else stamp()
    }

    // ------------------------------------------------------------ Voice Studio tab

    private val DARK = 0xFF0B3D2E.toInt()

    private fun heading(t: String) = TextView(this).apply {
        text = t
        textSize = 19f
        setTypeface(null, Typeface.BOLD)
        setTextColor(DARK)
    }

    private fun seek(max: Int, start: Int, onChange: (Int) -> Unit, onStop: (Int) -> Unit) =
        SeekBar(this).apply {
            this.max = max
            progress = start
            progressTintList = ColorStateList.valueOf(DARK)
            thumbTintList = ColorStateList.valueOf(DARK)
            progressBackgroundTintList = ColorStateList.valueOf(0xFFDDD3C0.toInt())
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) { onChange(p) }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) { onStop(progress) }
            })
        }

    /**
     * For the app owner only: reads the reports phones have sent after opting in under Privacy.
     * Behind a separate admin password (set the first time this is opened).
     */
    private fun viewAdminReports() {
        if (!Telemetry.configured()) {
            AlertDialog.Builder(this)
                .setTitle("View reports")
                .setMessage("This build has no admin channel set up.")
                .setPositiveButton("OK", null)
                .show()
            return
        }
        LogGate.open(this) {
            val progress = AlertDialog.Builder(this)
                .setTitle("Reports")
                .setMessage("Loading...")
                .setCancelable(false)
                .show()
            Thread {
                val rows = Telemetry.readReports()
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    progress.dismiss()
                    if (rows == null) {
                        AlertDialog.Builder(this)
                            .setTitle("Reports")
                            .setMessage("Could not reach the relay. " + Relay.lastProblem)
                            .setPositiveButton("OK", null)
                            .show()
                        return@runOnUiThread
                    }
                    val body = rows.joinToString("\n").ifBlank { "No phone has opted in yet." }
                    AlertDialog.Builder(this)
                        .setTitle("Reports from opted-in phones")
                        .setMessage(body)
                        .setPositiveButton("Close", null)
                        .setNeutralButton("Share") { _, _ ->
                            startActivity(
                                Intent.createChooser(
                                    Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, body),
                                    "Share"
                                )
                            )
                        }
                        .show()
                }
            }.start()
        }
    }

    private fun buildVoiceStudio() {
        val prefs = getSharedPreferences("p", MODE_PRIVATE)
        val v = voiceBox
        v.setPadding(0, px(14), 0, 0)

        // ---- Audio Output
        v.addView(heading("Audio Output"))
        val boostRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        boostRow.addView(
            TextView(this).apply { text = "Boost Alert Volume"; textSize = 19f; setTextColor(INK) },
            box(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        val volLabel = TextView(this).apply { textSize = 19f; setTextColor(INK) }
        val volBar = seek(100, prefs.getInt("volume", 100), {
            volLabel.text = "Target Volume: $it%"
        }, {
            prefs.edit().putInt("volume", maxOf(it, 10)).apply()
        })
        val extraLabel = TextView(this).apply { textSize = 19f; setTextColor(INK) }
        val extraBar = seek(100, prefs.getInt("extra", 50), {
            extraLabel.text = "Extra boost: +$it% louder"
        }, {
            prefs.edit().putInt("extra", it).apply()
        })
        val boost = Switch(this).apply {
            isChecked = prefs.getBoolean("boost", true)
            thumbTintList = ColorStateList.valueOf(WHITE)
            trackTintList = ColorStateList.valueOf(DARK)
            setOnCheckedChangeListener { _, on ->
                prefs.edit().putBoolean("boost", on).apply()
                volLabel.alpha = if (on) 1f else 0.4f
                volBar.isEnabled = on
                volBar.alpha = if (on) 1f else 0.4f
                extraLabel.alpha = if (on) 1f else 0.4f
                extraBar.isEnabled = on
                extraBar.alpha = if (on) 1f else 0.4f
            }
        }
        boostRow.addView(boost)
        v.addView(boostRow, lp(px(14)))
        volLabel.text = "Target Volume: ${prefs.getInt("volume", 100)}%"
        volLabel.alpha = if (boost.isChecked) 1f else 0.4f
        volBar.isEnabled = boost.isChecked
        volBar.alpha = if (boost.isChecked) 1f else 0.4f
        v.addView(volLabel, lp(px(18)))
        v.addView(volBar, lp(px(8)))
        extraLabel.text = "Extra boost: +${prefs.getInt("extra", 50)}% louder"
        extraLabel.alpha = if (boost.isChecked) 1f else 0.4f
        extraBar.isEnabled = boost.isChecked
        extraBar.alpha = if (boost.isChecked) 1f else 0.4f
        v.addView(extraLabel, lp(px(18)))
        v.addView(extraBar, lp(px(8)))
        v.addView(
            TextView(this).apply {
                text = "Temporarily sets your phone's media volume to this level while a payment is announced, " +
                    "then puts it back. Extra boost makes the voice louder than the phone's maximum " +
                    "(very high values can sound distorted)."
                textSize = 14f
                setTextColor(MUTED)
            },
            lp(px(8))
        )

        // ---- Voice Language
        v.addView(heading("Voice Language"), lp(px(26)))
        val seg = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(px(6), px(6), px(6), px(6))
            background = roundBg(this@SettingsActivity, 0xFFFDFBF4.toInt(), 22, 0xFFD9CDAE.toInt())
        }
        val segText = ArrayList<TextView>()
        val segCodes = listOf("pa", "sd", "ur", "en")
        fun paintSeg() {
            val cur = prefs.getString("lang", "ur")
            segText.forEachIndexed { i, t ->
                val on = segCodes[i] == cur || (cur !in segCodes && i == 0)
                t.setTextColor(if (on) WHITE else MUTED)
                t.background = if (on) roundBg(this@SettingsActivity, DARK, 16) else null
            }
        }
        listOf("Punjabi" to "pa", "Sindhi" to "sd", "Urdu" to "ur", "English" to "en").forEach { (label, code) ->
            val t = TextView(this).apply {
                text = label
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(0, px(14), 0, px(14))
                setOnClickListener { prefs.edit().putString("lang", code).apply(); paintSeg() }
            }
            segText.add(t)
            seg.addView(t, box(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        paintSeg()
        v.addView(seg, lp(px(12)))
        v.addView(
            TextView(this).apply {
                text = "Punjabi and Sindhi are written in Roman letters and read with the English voice. " +
                    "The wording is a first draft — use Test voice and tell the developer what to correct."
                textSize = 13f
                setTextColor(MUTED)
            },
            lp(px(8))
        )

        // ---- Tuning
        v.addView(heading("Tuning"), lp(px(26)))
        // Speed 0.5x to 2.5x, pitch 0.5x to 2.0x, in steps of 0.1
        val speedLabel = TextView(this).apply { textSize = 19f; setTextColor(INK) }
        val speedBar = seek(20, Math.round((prefs.getFloat("speed", 1.0f) - 0.5f) * 10), {
            speedLabel.text = "Speed: ${"%.1f".format(Locale.US, 0.5f + it / 10f)}x"
        }, {
            prefs.edit().putFloat("speed", 0.5f + it / 10f).apply()
        })
        speedLabel.text = "Speed: ${"%.1f".format(Locale.US, prefs.getFloat("speed", 1.0f))}x"
        v.addView(speedLabel, lp(px(14)))
        v.addView(speedBar, lp(px(8)))

        val pitchLabel = TextView(this).apply { textSize = 19f; setTextColor(INK) }
        val pitchBar = seek(15, Math.round((prefs.getFloat("pitch", 1.0f) - 0.5f) * 10), {
            pitchLabel.text = "Pitch: ${"%.1f".format(Locale.US, 0.5f + it / 10f)}x"
        }, {
            prefs.edit().putFloat("pitch", 0.5f + it / 10f).apply()
        })
        pitchLabel.text = "Pitch: ${"%.1f".format(Locale.US, prefs.getFloat("pitch", 1.0f))}x"
        v.addView(pitchLabel, lp(px(18)))
        v.addView(pitchBar, lp(px(8)))

        // ---- Calls
        v.addView(heading("During phone calls"), lp(px(26)))
        val callRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        callRow.addView(
            TextView(this).apply { text = "Wait until the call ends"; textSize = 19f; setTextColor(INK) },
            box(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        callRow.addView(
            Switch(this).apply {
                isChecked = prefs.getBoolean("callhold", true)
                thumbTintList = ColorStateList.valueOf(WHITE)
                trackTintList = ColorStateList.valueOf(DARK)
                setOnCheckedChangeListener { _, on -> prefs.edit().putBoolean("callhold", on).apply() }
            }
        )
        v.addView(callRow, lp(px(12)))
        v.addView(
            TextView(this).apply {
                text = "Payment announcements are kept in a queue while you are on a call (or the phone is ringing) " +
                    "and are spoken one by one when the call ends."
                textSize = 14f
                setTextColor(MUTED)
            },
            lp(px(8))
        )

        // ---- Instant alerts
        v.addView(heading("Instant alerts"), lp(px(26)))
        val keepRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        keepRow.addView(
            TextView(this).apply { text = "Keep SoundPay awake"; textSize = 19f; setTextColor(INK) },
            box(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        keepRow.addView(
            Switch(this).apply {
                isChecked = prefs.getBoolean("keepalive", true)
                thumbTintList = ColorStateList.valueOf(WHITE)
                trackTintList = ColorStateList.valueOf(DARK)
                setOnCheckedChangeListener { _, on ->
                    prefs.edit().putBoolean("keepalive", on).apply()
                    PayListener.instance?.applyKeep()
                }
            }
        )
        v.addView(keepRow, lp(px(12)))
        // ---- Privacy (opt-in sharing with the app owner)
        v.addView(heading("Privacy"), lp(px(26)))
        val adminRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        adminRow.addView(
            TextView(this).apply { text = "Share my activity with the app owner"; textSize = 19f; setTextColor(INK) },
            box(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        val adminSwitch = Switch(this).apply {
            isChecked = prefs.getBoolean("share_admin", false)
            thumbTintList = ColorStateList.valueOf(WHITE)
            trackTintList = ColorStateList.valueOf(DARK)
        }
        adminRow.addView(adminSwitch)
        v.addView(adminRow, lp(px(12)))
        val adminNote = TextView(this).apply {
            textSize = 14f
            setTextColor(MUTED)
        }
        fun refreshAdminNote() {
            adminNote.text = if (prefs.getBoolean("share_admin", false))
                "ON. Each alert you hear also sends the app owner: your phone's model, the time, the amount, " +
                    "the bank and whether it spoke correctly. Never the sender/recipient name or the original message. " +
                    "Turn the switch off at any time to stop."
            else
                "OFF. Turn this on only if you want the app owner to see how SoundPay is working on your phone " +
                    "(amount, bank and time of each alert). It never sends who paid you or what the notification said."
        }
        refreshAdminNote()
        v.addView(adminNote, lp(px(8)))
        adminSwitch.setOnCheckedChangeListener { sw, on ->
            if (on) {
                AlertDialog.Builder(this)
                    .setTitle("Share activity with the app owner?")
                    .setMessage(
                        "If you turn this on, every alert SoundPay speaks will also send the app owner:\n\n" +
                            "• your phone's model\n• the date and time\n• the amount\n• the bank\n" +
                            "• whether it spoke correctly\n\n" +
                            "It will NEVER send who paid you or sent the money, or the original notification text.\n\n" +
                            "You can turn this off again at any time."
                    )
                    .setCancelable(false)
                    .setPositiveButton("I agree, turn it on") { _, _ ->
                        prefs.edit().putBoolean("share_admin", true).apply()
                        refreshAdminNote()
                    }
                    .setNegativeButton("Cancel") { _, _ ->
                        sw.isChecked = false
                    }
                    .show()
            } else {
                prefs.edit().putBoolean("share_admin", false).apply()
                refreshAdminNote()
            }
        }

        v.addView(
            TextView(this).apply {
                text = "Shows a small silent notification so the phone does not put SoundPay to sleep. " +
                    "Payments are then read the moment they arrive."
                textSize = 14f
                setTextColor(MUTED)
            },
            lp(px(8))
        )

        // ---- Test
        v.addView(
            primaryButton(this, "Test voice (Rs 500)") {
                val t = tts
                if (ttsReady && t != null) {
                    val r = speakPayment(
                        t, prefs.getString("lang", "ur") ?: "ur", "500", false, "Jazz Cash", "Irfan Mahmud", this
                    )
                    if ("ERROR" in r || "MISSING" in r) {
                        Toast.makeText(this, "The voice could not speak: $r", Toast.LENGTH_LONG).show()
                    }
                } else {
                    Toast.makeText(this, "Voice engine not ready", Toast.LENGTH_SHORT).show()
                }
            },
            lp(px(26))
        )
    }

    private fun iconFor(id: String): Int = when (id) {
        "notif" -> R.drawable.ic_bell
        "battery" -> R.drawable.ic_battery
        "autostart" -> R.drawable.ic_sync
        else -> R.drawable.ic_mic
    }

    /** A check card: tinted green with a tick when fine, tinted red with a Fix button when not. */
    private fun healthCard(c: Check): View {
        val ok = c.ok
        val accent = if (ok) 0xFF1F9D6B.toInt() else RED
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(16), px(16), px(16), px(16))
            background = roundBg(
                this@SettingsActivity,
                if (ok) 0xFFECF3EE.toInt() else 0xFFF8ECEA.toInt(),
                22,
                if (ok) 0xFFA8D5BF.toInt() else 0xFFE3B9B3.toInt()
            )
        }
        card.addView(
            ImageView(this).apply {
                setImageResource(iconFor(c.id))
                setColorFilter(accent)
                setPadding(px(15), px(15), px(15), px(15))
                background = ovalBg(if (ok) 0xFFD2EBDD.toInt() else 0xFFEFD5D1.toInt())
            },
            LinearLayout.LayoutParams(px(56), px(56))
        )
        val text = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(14), 0, px(10), 0)
        }
        text.addView(
            TextView(this).apply {
                this.text = c.title
                textSize = 19f
                setTypeface(null, Typeface.BOLD)
                setTextColor(INK)
            }
        )
        text.addView(
            TextView(this).apply {
                this.text = c.desc
                textSize = 14f
                setTextColor(MUTED)
            },
            lp(px(4))
        )
        card.addView(text, box(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        if (ok) {
            card.addView(
                TextView(this).apply {
                    this.text = "✓"
                    textSize = 22f
                    setTextColor(WHITE)
                    setTypeface(null, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    background = ovalBg(0xFF1FB574.toInt())
                },
                LinearLayout.LayoutParams(px(40), px(40))
            )
        } else {
            card.addView(
                TextView(this).apply {
                    this.text = "Fix"
                    textSize = 16f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(WHITE)
                    gravity = Gravity.CENTER
                    background = roundBg(this@SettingsActivity, RED, 12)
                    setPadding(px(26), px(12), px(26), px(12))
                    setOnClickListener { fix(c.id) }
                },
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            )
        }
        return card
    }

    private fun fix(id: String) {
        when (id) {
            "notif" -> startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            "battery" -> if (Health.backgroundRestricted(this)) {
                // Battery is set to "Restricted": open this app's info page to change it to Unrestricted.
                startActivity(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:$packageName")
                    )
                )
            } else {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
            "autostart" -> {
                getSharedPreferences("p", MODE_PRIVATE).edit().putBoolean("autostart_pending", true).apply()
                Health.openAutoStart(this)
            }
            else -> openTtsSettings()
        }
    }

    private fun openTtsSettings() {
        try {
            startActivity(Intent("com.android.settings.TTS_SETTINGS"))
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }

    // ---------------------------------------------------------------- Tips tab

    private fun simpleCard(title: String, desc: String, button: String?, onClick: () -> Unit): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(16), px(16), px(16), px(16))
            background = roundBg(this@SettingsActivity, CARD, 22, CARD_LINE)
        }
        val text = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        text.addView(
            TextView(this).apply {
                this.text = title
                textSize = 18f
                setTypeface(null, Typeface.BOLD)
                setTextColor(INK)
            }
        )
        text.addView(
            TextView(this).apply {
                this.text = desc
                textSize = 14f
                setTextColor(MUTED)
            },
            lp(px(4))
        )
        card.addView(text, box(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        if (button != null) {
            card.addView(
                outlineButton(this, button) { onClick() },
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = px(10) }
            )
        }
        return card
    }

    private fun engineLabel(): String {
        val t = tts
        val current = getSharedPreferences("p", MODE_PRIVATE).getString("engine", null) ?: t?.defaultEngine
        return t?.engines?.firstOrNull { it.name == current }?.label ?: current ?: "default"
    }

    private fun cycleEngine() {
        val t = tts
        if (!ttsReady || t == null) {
            Toast.makeText(this, "Voice engine not ready", Toast.LENGTH_SHORT).show()
            return
        }
        val list = t.engines
        if (list.size < 2) {
            Toast.makeText(this, "Only one voice engine is installed on this phone.", Toast.LENGTH_LONG).show()
            return
        }
        val prefs = getSharedPreferences("p", MODE_PRIVATE)
        val current = prefs.getString("engine", null) ?: t.defaultEngine
        val i = list.indexOfFirst { it.name == current }
        val next = list[(i + 1) % list.size]
        prefs.edit().putString("engine", next.name).apply()
        Toast.makeText(this, "Switched to ${next.label}. Go to Home and tap Test voice.", Toast.LENGTH_LONG).show()
        initTts()
    }

    private fun tipsBody() {
        body.addView(
            simpleCard(
                "Voice engine",
                "Using: ${engineLabel()}. If alerts are silent, try another engine.",
                "Switch"
            ) { cycleEngine() },
            lp(px(12))
        )
        body.addView(
            simpleCard(
                "Phone voice settings",
                "Install or update English and Urdu voice data.",
                "Open"
            ) { openTtsSettings() },
            lp(px(12))
        )
        val tips = listOf(
            "Keep the volume up" to "Alerts play on the media volume, not the ringer volume.",
            "Lock SoundPay in recent apps" to "Open the recent-apps list and lock SoundPay so the phone does not close it.",
            "Stay online for linked phones" to "Phones that receive your alerts need mobile data or Wi-Fi.",
            "Turn off power saving at the shop" to "Battery saver modes can stop apps from running in the background.",
            "Test after changing language" to "Tap Test voice on Home after switching between Urdu and English."
        )
        tips.forEach { (title, desc) ->
            body.addView(simpleCard(title, desc, null) {}, lp(px(12)))
        }
    }

    override fun onResume() {
        super.onResume()
        val prefs = getSharedPreferences("p", MODE_PRIVATE)
        if (prefs.getBoolean("autostart_pending", false)) {
            prefs.edit().remove("autostart_pending").apply()
            AlertDialog.Builder(this)
                .setTitle("Auto-start")
                .setMessage("Did you allow SoundPay to start automatically?")
                .setPositiveButton("Yes, allowed") { _, _ ->
                    prefs.edit().putBoolean("autostart_ok", true).apply()
                    refresh()
                }
                .setNegativeButton("Not yet", null)
                .show()
        }
        refresh()
        handler.removeCallbacks(ticker)
        handler.postDelayed(ticker, 3000)
    }

    override fun onPause() {
        handler.removeCallbacks(ticker)
        super.onPause()
    }

    override fun onDestroy() {
        tts?.shutdown()
        super.onDestroy()
    }
}

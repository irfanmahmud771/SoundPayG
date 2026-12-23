package com.example.soundpay

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Full payment history, newest first, with a Replay button on every payment. */
class HistoryActivity : Activity() {

    private lateinit var db: Db
    private var tts: TextToSpeech? = null
    private var ready = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Lock.require(this)) return
        db = Db(this)
        showIcon(this)
        tts = newTts(this) {
            ready = it == TextToSpeech.SUCCESS
            if (ready) tts?.let { t -> watchTts(t, this) }
        }
        render()
    }

    override fun onDestroy() {
        tts?.shutdown()
        super.onDestroy()
    }

    private fun render() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(16), px(16), px(16), px(24))
        }

        root.addView(
            TextView(this).apply {
                text = "Payment history"
                textSize = 26f
                setTypeface(null, Typeface.BOLD)
                setTextColor(INK)
            }
        )

        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val today = cal.timeInMillis
        cal.set(Calendar.DAY_OF_MONTH, 1)
        val month = cal.timeInMillis

        val summary = TextView(this).apply {
            textSize = 16f
            setTextColor(INK)
            setPadding(px(16), px(14), px(16), px(14))
            background = roundBg(this@HistoryActivity, CARD, 20, CARD_LINE)
            text = "Today:  received Rs ${money(db.total(false, today))}   |   sent Rs ${money(db.total(true, today))}\n" +
                "This month:  received Rs ${money(db.total(false, month))}   |   sent Rs ${money(db.total(true, month))}"
        }
        root.addView(summary, lp(px(14)))

        val rows = db.all()

        root.addView(
            outlineButton(this, "Share history (CSV text)") {
                val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                val sb = StringBuilder("time,type,amount,app,name\n")
                rows.forEach {
                    sb.append(fmt.format(Date(it.time))).append(',')
                        .append(if (it.outgoing) "sent" else "received").append(',')
                        .append(it.amount).append(',').append(it.source).append(',')
                        .append(it.party.replace(",", " ")).append('\n')
                }
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "SoundPay history")
                    putExtra(Intent.EXTRA_TEXT, sb.toString())
                }
                startActivity(Intent.createChooser(send, "Save or share history"))
            },
            lp(px(12))
        )

        root.addView(
            outlineButton(this, "Clear history", RED) {
                AlertDialog.Builder(this)
                    .setMessage("Delete all saved payments from this phone?")
                    .setPositiveButton("Delete") { _, _ -> db.clear(); render() }
                    .setNegativeButton("Cancel", null)
                    .show()
            },
            lp(px(10))
        )

        if (rows.isEmpty()) {
            root.addView(
                TextView(this).apply {
                    text = "No payments saved yet."
                    textSize = 15f
                    setTextColor(MUTED)
                },
                lp(px(18))
            )
        }
        rows.forEach { p ->
            root.addView(txCard(this, p) { replayPayment(this, tts, ready, p) }, lp(px(12)))
        }

        setContentView(ScrollView(this).apply {
            setBackgroundColor(CREAM)
            addView(root)
        })
    }
}

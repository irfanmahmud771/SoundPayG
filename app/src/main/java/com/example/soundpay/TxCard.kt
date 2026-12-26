package com.example.soundpay

import android.content.Context
import android.graphics.Typeface
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** "Today, 07:20 pm", "Yesterday, 07:20 pm" or "18 Dec, 07:20 pm". */
fun dateLabel(t: Long): String {
    val time = SimpleDateFormat("hh:mm a", Locale.US).format(Date(t)).lowercase(Locale.US)
    val then = Calendar.getInstance().apply { timeInMillis = t }
    val today = Calendar.getInstance()
    val yesterday = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
    fun same(a: Calendar, b: Calendar) =
        a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
    return when {
        same(then, today) -> "Today, $time"
        same(then, yesterday) -> "Yesterday, $time"
        else -> SimpleDateFormat("dd MMM", Locale.US).format(Date(t)) + ", " + time
    }
}

/** The amount as it is read aloud: 50 or 12.5. */
fun speakText(amount: Double): String =
    if (amount == Math.floor(amount)) amount.toLong().toString() else amount.toString()

/** Speaks a saved payment again, in the language chosen on the Home screen. */
fun replayPayment(ctx: Context, tts: TextToSpeech?, ready: Boolean, p: Payment) {
    if (!ready || tts == null) {
        Toast.makeText(ctx, "Voice engine not ready", Toast.LENGTH_SHORT).show()
        return
    }
    val lang = ctx.getSharedPreferences("p", Context.MODE_PRIVATE).getString("lang", "ur") ?: "ur"
    val r = speakPayment(tts, lang, speakText(p.amount), p.outgoing, spokenApp(p.source), p.party, ctx, isCardSpend(p.text), p.outgoing && isAtm(p.text))
    if (r.contains("ERROR")) {
        Toast.makeText(ctx, "The voice engine could not speak. See Settings > Tips.", Toast.LENGTH_LONG).show()
    }
}

/** One transaction card: arrow, name, bank, time, amount and a Replay button. */
fun txCard(ctx: Context, p: Payment, onReplay: () -> Unit): View {
    val accent = if (p.outgoing) RED else 0xFF1B7A34.toInt()
    val soft = if (p.outgoing) 0xFFF8E8E4.toInt() else 0xFFE6F1E9.toInt()
    val bank = p.source.ifEmpty { "Bank" }

    val card = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(ctx.px(14), ctx.px(14), ctx.px(14), ctx.px(14))
        background = roundBg(ctx, CARD, 20, CARD_LINE)
    }

    card.addView(
        TextView(ctx).apply {
            text = if (p.outgoing) "↗" else "↙"
            textSize = 26f
            setTextColor(accent)
            gravity = Gravity.CENTER
            background = ovalBg(soft)
        },
        LinearLayout.LayoutParams(ctx.px(54), ctx.px(54))
    )

    val middle = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(ctx.px(12), 0, ctx.px(6), 0)
    }
    middle.addView(
        TextView(ctx).apply {
            text = when {
                p.outgoing && isAtm(p.text) -> "ATM Withdrawal"
                p.party.isNotEmpty() && p.outgoing -> "To ${p.party}"
                p.party.isNotEmpty() -> "From ${p.party}"
                p.outgoing -> "Payment sent"
                else -> "Payment received"
            }
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(INK)
        }
    )
    middle.addView(
        TextView(ctx).apply {
            text = if (p.outgoing) "from $bank" else "in $bank"
            textSize = 15f
            setTextColor(MUTED)
        },
        lp(ctx.px(2))
    )
    middle.addView(
        TextView(ctx).apply {
            text = dateLabel(p.time)
            textSize = 13f
            setTextColor(0xFF8A8A84.toInt())
        },
        lp(ctx.px(8))
    )
    card.addView(middle, box(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

    val right = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.END
    }
    right.addView(
        TextView(ctx).apply {
            text = (if (p.outgoing) "- Rs " else "+ Rs ") + money(p.amount)
            textSize = 19f
            setTypeface(null, Typeface.BOLD)
            setTextColor(accent)
            gravity = Gravity.END
        }
    )
    val replay = TextView(ctx).apply {
        text = "Replay"
        textSize = 15f
        setTypeface(null, Typeface.BOLD)
        setTextColor(0xFF0F3D2E.toInt())
        gravity = Gravity.CENTER_VERTICAL
        background = roundBg(ctx, 0xFFE8EDE8.toInt(), 22)
        setPadding(ctx.px(16), ctx.px(10), ctx.px(18), ctx.px(10))
        compoundDrawablePadding = ctx.px(8)
        ctx.getDrawable(R.drawable.ic_speaker)?.mutate()?.let { d ->
            d.setTint(0xFF0F3D2E.toInt())
            d.setBounds(0, 0, ctx.px(18), ctx.px(18))
            setCompoundDrawablesRelative(d, null, null, null)
        }
        setOnClickListener { onReplay() }
    }
    right.addView(replay, lp(ctx.px(10)))
    card.addView(
        right,
        LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
    )
    return card
}

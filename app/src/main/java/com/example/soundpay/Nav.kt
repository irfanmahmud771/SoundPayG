package com.example.soundpay

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Wraps a screen's content with the cream background and the bottom bar (Home, Devices, SMS, Settings).
 * selected: 0 Home, 1 Devices, 2 SMS, 3 Settings. An orange dot on Settings means the health check found something to fix.
 */
fun withNav(a: Activity, content: View, selected: Int): View {
    val column = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(CREAM)
    }
    column.addView(content, box(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

    val bar = LinearLayout(a).apply {
        orientation = LinearLayout.HORIZONTAL
        val r = a.px(24).toFloat()
        background = GradientDrawable().apply {
            setColor(WHITE)
            cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        }
        elevation = a.px(10).toFloat()
        setPadding(a.px(8), a.px(10), a.px(8), a.px(10))
    }

    val labels = listOf("Home", "Devices", "SMS", "Settings")
    val icons = listOf(R.drawable.ic_home, R.drawable.ic_devices, R.drawable.ic_sms, R.drawable.ic_settings)
    var badge: View? = null

    for (i in 0..3) {
        val tint = if (i == selected) GREEN else 0xFF8A8F8B.toInt()
        val item = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setOnClickListener { goTo(a, selected, i) }
        }
        val frame = FrameLayout(a)
        frame.addView(
            ImageView(a).apply {
                setImageResource(icons[i])
                setColorFilter(tint)
            },
            FrameLayout.LayoutParams(a.px(26), a.px(26), Gravity.CENTER)
        )
        if (i == 3) {
            val dot = View(a).apply { background = ovalBg(ORANGE) }
            frame.addView(
                dot,
                FrameLayout.LayoutParams(a.px(9), a.px(9), Gravity.TOP or Gravity.END)
            )
            badge = dot
        }
        item.addView(
            frame,
            LinearLayout.LayoutParams(a.px(30), a.px(28))
        )
        item.addView(
            TextView(a).apply {
                text = labels[i]
                textSize = 13f
                setTextColor(tint)
                if (i == selected) setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
            },
            lp(a.px(2))
        )
        bar.addView(item, box(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
    }

    column.addView(
        bar,
        LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
    )
    column.tag = badge
    updateNavBadge(column, a)
    return column
}

/** Shows or hides the orange dot on the Settings tab. Call from onResume. */
fun updateNavBadge(root: View?, ctx: Context) {
    val dot = root?.tag as? View ?: return
    dot.visibility = if (Health.score(ctx) < 100) View.VISIBLE else View.GONE
}

private fun goTo(a: Activity, from: Int, to: Int) {
    if (from == to) return
    val cls = when (to) {
        0 -> MainActivity::class.java
        1 -> DevicesActivity::class.java
        2 -> SmsActivity::class.java
        else -> SettingsActivity::class.java
    }
    val i = Intent(a, cls)
    i.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
    if (to == 0) i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    a.startActivity(i)
    // Devices, SMS and Settings replace each other, so Back always returns to Home.
    if (from != 0 && to != 0) a.finish()
}

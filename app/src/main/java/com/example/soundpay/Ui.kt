package com.example.soundpay

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.widget.Button
import android.widget.LinearLayout

// Colours shared by all screens
val CREAM = 0xFFFAF8F3.toInt()
val GREEN = 0xFF1B5E20.toInt()
val RED = 0xFFB42318.toInt()
val ORANGE = 0xFFF59E0B.toInt()
val CARD = 0xFFFFFDF7.toInt()
val CARD_LINE = 0xFFEADFC8.toInt()
val INK = 0xFF1A1A1A.toInt()
val MUTED = 0xFF6B6B66.toInt()
val WHITE = 0xFFFFFFFF.toInt()

/** dp to pixels. */
fun Context.px(n: Int): Int = (n * resources.displayMetrics.density).toInt()

fun roundBg(ctx: Context, fill: Int, radiusDp: Int, stroke: Int? = null): GradientDrawable =
    GradientDrawable().apply {
        setColor(fill)
        cornerRadius = ctx.px(radiusDp).toFloat()
        if (stroke != null) setStroke(ctx.px(1), stroke)
    }

fun ovalBg(fill: Int): GradientDrawable = GradientDrawable().apply {
    shape = GradientDrawable.OVAL
    setColor(fill)
}

/** Layout params: full width, with a top margin in pixels. */
fun lp(topPx: Int = 0): LinearLayout.LayoutParams =
    LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    ).apply { topMargin = topPx }

fun box(w: Int, h: Int, weight: Float = 0f): LinearLayout.LayoutParams =
    LinearLayout.LayoutParams(w, h, weight)

fun primaryButton(ctx: Context, label: String, onClick: () -> Unit): Button = Button(ctx).apply {
    text = label
    isAllCaps = false
    textSize = 15f
    setTextColor(WHITE)
    background = roundBg(ctx, GREEN, 14)
    stateListAnimator = null
    minHeight = ctx.px(48)
    setOnClickListener { onClick() }
}

fun outlineButton(ctx: Context, label: String, color: Int = GREEN, onClick: () -> Unit): Button = Button(ctx).apply {
    text = label
    isAllCaps = false
    textSize = 15f
    setTextColor(color)
    background = roundBg(ctx, WHITE, 14, color)
    stateListAnimator = null
    minHeight = ctx.px(48)
    setOnClickListener { onClick() }
}

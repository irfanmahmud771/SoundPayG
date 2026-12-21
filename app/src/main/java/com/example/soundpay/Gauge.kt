package com.example.soundpay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View

/** Half-circle health meter with a needle, like a speedometer. */
class GaugeView(ctx: Context) : View(ctx) {

    var percent: Int = 0
        set(v) {
            field = v.coerceIn(0, 100)
            invalidate()
        }

    var accent: Int = 0xFFF59E0B.toInt()
        set(v) {
            field = v
            invalidate()
        }

    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = 0xFFEAE2D3.toInt()
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFF111111.toInt()
    }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFFFFFFFF.toInt()
    }
    private val needle = Path()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val stroke = w * 0.07f
        val r = w * 0.38f
        setMeasuredDimension(w, (r + stroke * 2.4f).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val stroke = w * 0.07f
        val r = w * 0.38f
        val cx = w / 2f
        val cy = r + stroke

        track.strokeWidth = stroke
        fill.strokeWidth = stroke
        fill.color = accent

        val rect = RectF(cx - r, cy - r, cx + r, cy + r)
        canvas.drawArc(rect, 180f, 180f, false, track)
        if (percent > 0) canvas.drawArc(rect, 180f, 180f * percent / 100f, false, fill)

        // needle: a thin triangle from the hub to just past the arc
        val angle = Math.toRadians(180.0 + 180.0 * percent / 100.0)
        val len = r * 1.06f
        val tipX = cx + (len * Math.cos(angle)).toFloat()
        val tipY = cy + (len * Math.sin(angle)).toFloat()
        val side = angle + Math.PI / 2
        val half = w * 0.012f
        needle.reset()
        needle.moveTo(tipX, tipY)
        needle.lineTo(cx + (half * Math.cos(side)).toFloat(), cy + (half * Math.sin(side)).toFloat())
        needle.lineTo(cx - (half * Math.cos(side)).toFloat(), cy - (half * Math.sin(side)).toFloat())
        needle.close()
        canvas.drawPath(needle, ink)

        canvas.drawCircle(cx, cy, stroke * 0.62f, ink)
        canvas.drawCircle(cx, cy, stroke * 0.26f, dot)
    }
}

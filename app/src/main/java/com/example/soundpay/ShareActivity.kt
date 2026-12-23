package com.example.soundpay

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter

/** Shows the QR code that the other phone scans to receive this phone's payment alerts. */
class ShareActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Lock.require(this)) return
        showIcon(this)
        val prefs = getSharedPreferences("p", MODE_PRIVATE)
        val saved = prefs.getString("share_code", null)
        val code = if (saved != null && Relay.parse(saved) != null) saved
        else Relay.newCode().also { prefs.edit().putString("share_code", it).apply() }

        val pad = (16 * resources.displayMetrics.density).toInt()
        val gap = (14 * resources.displayMetrics.density).toInt()
        val side = resources.displayMetrics.widthPixels - 2 * pad
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        fun add(v: View, topGap: Int = gap) {
            root.addView(
                v,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = topGap }
            )
        }

        root.addView(TextView(this).apply { text = "Link another phone"; textSize = 24f })
        add(TextView(this).apply {
            text = "Install SoundPay on the other phone, open Devices, tap \"Receive alerts from another phone " +
                "(scan QR)\" and scan this code. Both phones need internet."
        })

        root.addView(
            ImageView(this).apply { setImageBitmap(qr("SOUNDPAY:$code|" + Relay.myName(this@ShareActivity).replace(Regex("[|:]"), " "), 700)) },
            LinearLayout.LayoutParams(side, side).apply { topMargin = gap }
        )

        add(TextView(this).apply {
            text = "Code for manual entry:\n$code\n\nKeep this private. Anyone with this code can read your alerts."
            setTextIsSelectable(true)
            textSize = 13f
        })

        add(Button(this).apply {
            text = "Make a new code (unlinks the other phone)"
            setOnClickListener {
                prefs.edit().putString("share_code", Relay.newCode()).apply()
                recreate()
            }
        })

        add(Button(this).apply {
            text = "Stop sharing"
            setOnClickListener {
                prefs.edit().remove("share_code").apply()
                finish()
            }
        })

        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun qr(text: String, size: Int): Bitmap {
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
        val px = IntArray(size * size)
        for (y in 0 until size) {
            for (x in 0 until size) {
                px[y * size + x] = if (m.get(x, y)) Color.BLACK else Color.WHITE
            }
        }
        return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
    }
}

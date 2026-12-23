package com.example.soundpay

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/** Sign-in screen: email + password (checked by Firebase) or, without it, the activation password. */
class LockActivity : Activity() {
    private var wrong = 0

    private fun openApp() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Lock.unlocked(this)) {
            openApp()
            return
        }
        val accountMode = Auth.required
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(CREAM)
            setPadding(px(24), px(72), px(24), px(24))
        }
        root.addView(
            TextView(this).apply {
                text = "SoundPay"
                textSize = 30f
                setTypeface(null, Typeface.BOLD)
                setTextColor(GREEN)
                gravity = Gravity.CENTER
            }
        )
        root.addView(
            TextView(this).apply {
                text = if (accountMode) "Sign in to use this app." else "Enter the password to activate this app."
                textSize = 16f
                setTextColor(MUTED)
                gravity = Gravity.CENTER
            },
            lp(px(10))
        )
        val email = EditText(this).apply {
            hint = "Email"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            setSingleLine()
        }
        if (accountMode) root.addView(email, lp(px(28)))
        val input = EditText(this).apply {
            hint = "Password"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine()
        }
        root.addView(input, lp(px(if (accountMode) 8 else 28)))
        val error = TextView(this).apply { textSize = 14f; setTextColor(RED); gravity = Gravity.CENTER }
        root.addView(error, lp(px(8)))
        val button = primaryButton(this, if (accountMode) "Sign in" else "Unlock") {}

        fun fail(message: String) {
            wrong++
            input.setText("")
            error.text = message
            if (wrong >= 3) { // slow down guessing
                button.isEnabled = false
                error.text = "$message Wait 30 seconds."
                Handler(Looper.getMainLooper()).postDelayed({
                    button.isEnabled = true
                    error.text = ""
                }, 30_000)
            }
        }

        button.setOnClickListener {
            if (accountMode) {
                button.isEnabled = false
                error.text = "Signing in..."
                val e = email.text.toString()
                val p = input.text.toString()
                Thread {
                    val result = Auth.signIn(this, e, p)
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        if (result == null) {
                            Lock.unlock(this)
                            openApp()
                        } else {
                            button.isEnabled = true
                            fail(result)
                        }
                    }
                }.start()
            } else if (Lock.check(input.text.toString())) {
                Lock.unlock(this)
                openApp()
            } else {
                fail("Wrong password.")
            }
        }
        root.addView(button, lp(px(16)))
        setContentView(root)
    }
}

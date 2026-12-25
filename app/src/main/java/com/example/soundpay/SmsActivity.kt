package com.example.soundpay

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Bundle
import android.provider.ContactsContract
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/** SMS tab: forwards each detected payment notification, exactly as received, to the saved numbers. */
class SmsActivity : Activity() {

    private lateinit var nameBox: EditText
    private lateinit var numbersBox: EditText
    private lateinit var onSwitch: Switch
    private lateinit var subtitle: TextView
    private lateinit var lastLine: TextView
    private lateinit var simGroup: RadioGroup
    private var navRoot: View? = null
    private var afterPermission: (() -> Unit)? = null

    private val prefs get() = getSharedPreferences("p", MODE_PRIVATE)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Lock.require(this)) return
        showIcon(this)

        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        // Header
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(16), px(16), px(16), px(8))
        }
        head.addView(TextView(this).apply {
            text = "SMS"
            textSize = 26f
            setTypeface(null, Typeface.BOLD)
            setTextColor(INK)
        })
        subtitle = TextView(this).apply { textSize = 14f; setTextColor(MUTED) }
        head.addView(subtitle)
        page.addView(head, lp())

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(16), 0, px(16), px(16))
        }

        // Card 1: Channel name / status
        val c1 = card()
        val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row1.addView(label("Channel Name/Status"))
        nameBox = EditText(this).apply {
            setSingleLine()
            hint = "Name"
            textSize = 16f
            setText(prefs.getString("sms_name", ""))
        }
        row1.addView(nameBox, box(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = px(10); rightMargin = px(10) })
        onSwitch = Switch(this).apply { isChecked = prefs.getBoolean("sms_on", false) }
        row1.addView(onSwitch)
        c1.addView(row1)
        body.addView(c1, lp())

        // Card 2: SIM slot
        val c2 = card()
        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row2.addView(label("SIM Slot"))
        simGroup = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        val names = listOf("Same source", "SIM1", "SIM2")
        val saved = prefs.getInt("sms_sim", 0)
        for (i in 0..2) {
            simGroup.addView(RadioButton(this).apply {
                id = 100 + i
                text = names[i]
                textSize = 15f
                isChecked = i == saved
            })
        }
        row2.addView(simGroup, box(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = px(12) })
        c2.addView(row2)
        body.addView(c2, lp(px(10)))

        // Card 3: Numbers
        val c3 = card()
        c3.addView(label("Receive Mobile Phone Numbers"))
        val row3 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        numbersBox = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_PHONE
            hint = "03001234567;03111234567"
            textSize = 16f
            setText(prefs.getString("sms_numbers", ""))
        }
        row3.addView(numbersBox, box(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row3.addView(Button(this).apply {
            text = "Phone"
            isAllCaps = false
            setTextColor(WHITE)
            background = roundBg(this@SmsActivity, 0xFF78909C.toInt(), 6)
            stateListAnimator = null
            setOnClickListener { pickContact() }
        }, box(LinearLayout.LayoutParams.WRAP_CONTENT, px(44)).apply { leftMargin = px(8) })
        c3.addView(row3, lp(px(6)))
        c3.addView(TextView(this).apply {
            text = "Tips:\n1. Separate numbers with ; or , e.g. 03001234567;03111234567\n" +
                "2. The SMS contains the notification text exactly as received.\n" +
                "3. Your SMS plan charges apply."
            textSize = 12.5f
            setTextColor(MUTED)
        }, lp(px(10)))
        body.addView(c3, lp(px(10)))

        lastLine = TextView(this).apply { textSize = 13f; setTextColor(MUTED) }
        body.addView(lastLine, lp(px(12)))

        page.addView(ScrollView(this).apply { addView(body) }, box(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        // Bottom buttons: Delete, Save, Test
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(px(12), px(8), px(12), px(12))
        }
        fun bb(text: String, color: Int, onClick: () -> Unit) = Button(this).apply {
            this.text = text
            isAllCaps = false
            textSize = 15f
            setTextColor(WHITE)
            background = roundBg(this@SmsActivity, color, 8)
            stateListAnimator = null
            setOnClickListener { onClick() }
        }
        val m = { LinearLayout.LayoutParams(0, px(48), 1f).apply { leftMargin = px(4); rightMargin = px(4) } }
        bar.addView(bb("Delete", 0xFF90A4AE.toInt()) { confirmDelete() }, m())
        bar.addView(bb("Save", 0xFF2F95DC.toInt()) { save(true) }, m())
        bar.addView(bb("Test", 0xFF2DCDB2.toInt()) { test() }, m())
        page.addView(bar, lp())

        val nav = withNav(this, page, 2)
        navRoot = nav
        setContentView(nav)
        refreshTexts()
    }

    override fun onResume() {
        super.onResume()
        refreshTexts()
        updateNavBadge(navRoot, this)
    }

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = roundBg(this@SmsActivity, WHITE, 10, CARD_LINE)
        setPadding(px(14), px(14), px(14), px(14))
    }

    private fun label(t: String) = TextView(this).apply {
        text = t
        textSize = 16f
        setTypeface(null, Typeface.BOLD)
        setTextColor(INK)
    }

    private fun refreshTexts() {
        val n = prefs.getString("sms_name", "") ?: ""
        subtitle.text = "Edit sender: " + (if (n.isBlank()) "SoundPay" else n)
        val last = prefs.getString("sms_last", "") ?: ""
        lastLine.text = if (last.isEmpty()) "No SMS sent yet." else "Last SMS: $last"
    }

    private fun selectedSim(): Int = (simGroup.checkedRadioButtonId - 100).coerceIn(0, 2)

    /** Saves the form. Asks for SMS (and phone) permission when forwarding is on. */
    private fun save(toast: Boolean) {
        prefs.edit()
            .putString("sms_name", nameBox.text.toString().trim())
            .putString("sms_numbers", numbersBox.text.toString().trim())
            .putInt("sms_sim", selectedSim())
            .putBoolean("sms_on", onSwitch.isChecked)
            .apply()
        refreshTexts()
        if (onSwitch.isChecked && SmsForward.numbers(this).isEmpty()) {
            Toast.makeText(this, "Saved. Add at least one phone number to start forwarding.", Toast.LENGTH_LONG).show()
        } else if (toast) {
            Toast.makeText(this, if (onSwitch.isChecked) "Saved. Forwarding is ON." else "Saved. Forwarding is OFF.", Toast.LENGTH_SHORT).show()
        }
        if (onSwitch.isChecked) ensurePermission(null)
    }

    private fun ensurePermission(then: (() -> Unit)?) {
        val need = mutableListOf<String>()
        if (!SmsForward.hasSendPermission(this)) need.add(Manifest.permission.SEND_SMS)
        if (selectedSim() != 0 && checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.READ_PHONE_STATE)
        }
        if (need.isEmpty()) { then?.invoke(); return }
        afterPermission = then
        requestPermissions(need.toTypedArray(), 77)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != 77) return
        val next = afterPermission
        afterPermission = null
        if (SmsForward.hasSendPermission(this)) next?.invoke()
        else Toast.makeText(this, "SMS permission is needed to forward alerts.", Toast.LENGTH_LONG).show()
    }

    private fun test() {
        save(false)
        if (SmsForward.numbers(this).isEmpty()) {
            Toast.makeText(this, "Add a phone number first.", Toast.LENGTH_SHORT).show()
            return
        }
        ensurePermission {
            val r = SmsForward.send(this, "SoundPay test: SMS forwarding works.")
            refreshTexts()
            Toast.makeText(this, "Test SMS: $r", Toast.LENGTH_LONG).show()
        }
    }

    private fun confirmDelete() {
        AlertDialog.Builder(this)
            .setTitle("Delete SMS settings?")
            .setMessage("This clears the name and phone numbers and switches forwarding off.")
            .setPositiveButton("Delete") { _, _ ->
                prefs.edit().remove("sms_name").remove("sms_numbers").remove("sms_sim")
                    .remove("sms_last").putBoolean("sms_on", false).apply()
                nameBox.setText("")
                numbersBox.setText("")
                onSwitch.isChecked = false
                simGroup.check(100)
                refreshTexts()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun pickContact() {
        try {
            startActivityForResult(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI), 78)
        } catch (e: Exception) {
            Toast.makeText(this, "No contacts app found. Type the number instead.", Toast.LENGTH_LONG).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 78 || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            contentResolver.query(uri, arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val num = c.getString(0).filter { it.isDigit() || it == '+' }
                    val cur = numbersBox.text.toString().trim().trimEnd(';', ',')
                    numbersBox.setText(if (cur.isEmpty()) num else "$cur;$num")
                }
            }
        } catch (e: Exception) {
            Toast.makeText(this, "Could not read that contact. Type the number instead.", Toast.LENGTH_LONG).show()
        }
    }
}

package com.example.soundpay

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning

/**
 * Devices screen.
 *  - Sharing phone: link another phone with a QR code, see the phones that are connected, remove one.
 *  - Receiving phone: see the sharing phone's name and whether it is connected. Linking is switched off.
 */
class DevicesActivity : Activity() {

    private lateinit var thisPhone: TextView
    private lateinit var thisStatus: TextView
    private lateinit var shareText: TextView
    private lateinit var msg: TextView
    private lateinit var list: LinearLayout
    private lateinit var stopShare: View
    private lateinit var stopRecv: View
    private lateinit var linkButtons: List<View>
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
                text = "Devices"
                textSize = 26f
                setTypeface(null, Typeface.BOLD)
                setTextColor(INK)
            }
        )

        // This phone's name (shown on the other phone)
        val mine = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(16), px(12), px(12), px(12))
            background = roundBg(this@DevicesActivity, CARD, 20, CARD_LINE)
        }
        thisPhone = TextView(this).apply {
            textSize = 16f
            setTextColor(INK)
        }
        thisStatus = TextView(this).apply { textSize = 14f }
        val mineText = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        mineText.addView(thisPhone)
        mineText.addView(thisStatus, lp(px(3)))
        mine.addView(mineText, box(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        mine.addView(
            outlineButton(this, "Rename") { rename() },
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
        root.addView(mine, lp(px(14)))

        root.addView(section("Link another phone"), lp(px(22)))

        // All three buttons look the same, so none appears "selected".
        val bShare = outlineButton(this, "Share alerts to another phone (show QR)") {
            startActivity(Intent(this, ShareActivity::class.java))
        }
        val bScan = outlineButton(this, "Receive alerts from another phone (scan QR)") { scan() }
        val bManual = outlineButton(this, "Enter link code manually") { manual() }
        linkButtons = listOf(bShare, bScan, bManual)
        root.addView(bShare, lp(px(10)))
        root.addView(bScan, lp(px(10)))
        root.addView(bManual, lp(px(10)))

        shareText = TextView(this).apply { textSize = 15f; setTextColor(MUTED) }
        root.addView(shareText, lp(px(16)))

        stopRecv = outlineButton(this, "Stop receiving from linked phone", RED) { stopReceiving() }
        root.addView(stopRecv, lp(px(10)))

        stopShare = outlineButton(this, "Stop sharing this phone's alerts", RED) {
            getSharedPreferences("p", MODE_PRIVATE).edit().remove("share_code").apply()
            refreshInfo()
            loadDevices()
        }
        root.addView(stopShare, lp(px(10)))

        msg = TextView(this).apply { textSize = 14f; setTextColor(MUTED) }
        root.addView(msg, lp(px(8)))

        root.addView(section("Connected devices"), lp(px(22)))
        root.addView(outlineButton(this, "Refresh connected devices") { loadDevices() }, lp(px(10)))
        root.addView(outlineButton(this, "Check relay (find problems)") { checkRelay() }, lp(px(10)))
        root.addView(outlineButton(this, "Relay server (Firebase)") { relayServer() }, lp(px(10)))
        root.addView(outlineButton(this, "Shared alerts (last 20)") { sharedLog() }, lp(px(10)))
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(list, lp(px(4)))

        val nav = withNav(this, ScrollView(this).apply { addView(root) }, 1)
        navRoot = nav
        setContentView(nav)
    }

    override fun onResume() {
        super.onResume()
        refreshInfo()
        loadDevices()
        updateNavBadge(navRoot, this)
    }

    private fun section(label: String) = TextView(this).apply {
        text = label
        textSize = 20f
        setTypeface(null, Typeface.BOLD)
        setTextColor(INK)
    }

    private fun stopReceiving() {
        Relay.announce(this, "bye") // tell the other phone we left
        getSharedPreferences("p", MODE_PRIVATE).edit()
            .remove("listen_code").remove("listen_name").remove("since").remove("lastId").apply()
        stopLink(this)
        refreshInfo()
        loadDevices()
    }

    private fun isReceiving(prefs: SharedPreferences) = prefs.getString("listen_code", null) != null

    private fun refreshInfo() {
        val prefs = getSharedPreferences("p", MODE_PRIVATE)
        thisPhone.text = "This phone: ${Relay.myName(this)}"
        val sendingNow = prefs.getString("share_code", null) != null
        val receivingNow = isReceiving(prefs)
        thisStatus.text = when {
            sendingNow && receivingNow -> "● Sending and receiving alerts"
            sendingNow -> "● Sending alerts"
            receivingNow -> "● Receiving alerts"
            else -> "○ Not linked"
        }
        thisStatus.setTextColor(if (sendingNow || receivingNow) 0xFF2E7D32.toInt() else MUTED)
        thisStatus.setTypeface(null, if (sendingNow || receivingNow) Typeface.BOLD else Typeface.NORMAL)

        val receiving = isReceiving(prefs)
        val sharing = prefs.getString("share_code", null) != null
        val from = prefs.getString("listen_name", null)?.takeIf { it.isNotBlank() } ?: "a linked phone"
        shareText.text = if (sharing) "Sharing this phone's alerts: ON" else "Sharing this phone's alerts: OFF"
        stopRecv.visibility = if (receiving) View.VISIBLE else View.GONE
        stopShare.visibility = if (sharing) View.VISIBLE else View.GONE

    }

    private fun rename() {
        val input = EditText(this).apply {
            setText(Relay.myName(this@DevicesActivity))
            setSelection(text.length)
        }
        AlertDialog.Builder(this)
            .setTitle("Name of this phone")
            .setMessage("Other phones show this name, for example Honor 8X.")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                val v = input.text.toString().trim()
                val e = getSharedPreferences("p", MODE_PRIVATE).edit()
                if (v.isEmpty()) e.remove("my_name") else e.putString("my_name", v)
                e.apply()
                refreshInfo()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun ago(seconds: Long): String = when {
        seconds < 60 -> "just now"
        seconds < 3600 -> "${seconds / 60} min ago"
        seconds < 86400 -> "${seconds / 3600} h ago"
        else -> "${seconds / 86400} days ago"
    }

    private fun note(text: String, color: Int) {
        list.addView(
            TextView(this).apply {
                this.text = text
                textSize = 15f
                setTextColor(color)
            },
            lp(px(10))
        )
    }

    /** One phone: name and status, with a Remove button on the sharing phone. */
    private fun deviceCard(d: Device, now: Long, removable: Boolean): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(16), px(14), px(12), px(14))
            background = roundBg(this@DevicesActivity, CARD, 20, CARD_LINE)
        }
        val text = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        text.addView(
            TextView(this).apply {
                this.text = d.name + if (d.role == "s") " (Rec)" else " (Sen)"
                textSize = 18f
                setTypeface(null, Typeface.BOLD)
                setTextColor(INK)
            }
        )
        text.addView(
            TextView(this).apply {
                when {
                    d.online -> {
                        this.text = "● Connected"
                        setTextColor(0xFF2E7D32.toInt())
                        setTypeface(null, Typeface.BOLD)
                    }
                    d.time == 0L -> {
                        this.text = "○ No answer yet (that phone may be off or offline)"
                        setTextColor(RED)
                    }
                    else -> {
                        this.text = "○ Offline, last seen ${ago(now - d.time)}"
                        setTextColor(RED)
                    }
                }
                textSize = 14f
            },
            lp(px(3))
        )
        card.addView(text, box(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        if (removable) {
            card.addView(
                outlineButton(this, "Remove", RED) {
                    if (d.role == "s") confirmStopReceiving(d.name) else removeDevice(d)
                },
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = px(8) }
            )
        }
        return card
    }

    /**
     * "Connected devices" lists only the other phones this phone is linked with:
     *   Name (Sen) = this phone sends alerts to it,   Name (Rec) = this phone receives alerts from it.
     * A phone can do both at once.
     */
    private fun loadDevices() {
        list.removeAllViews()
        val prefs = getSharedPreferences("p", MODE_PRIVATE)
        val share = prefs.getString("share_code", null)?.let { Relay.parse(it) }
        val listen = prefs.getString("listen_code", null)?.let { Relay.parse(it) }
        if (share == null && listen == null) {
            note("This phone is not linked. Tap \"Share alerts to another phone\" to show a QR code.", MUTED)
            return
        }
        note("Checking connected devices...", MUTED)
        Thread {
            // Ask both links first, wait once, then read both answers.
            val t1 = share?.let { Relay.ping(it.first, it.second, "s") } ?: 0L
            val t2 = listen?.let { Relay.ping(it.first, it.second, "r") } ?: 0L
            Thread.sleep(6000)
            var receivers = share?.let { Relay.devices(it.first, it.second, maxOf(t1, 0L), "hb") }
            var sender = listen?.let { Relay.devices(it.first, it.second, maxOf(t2, 0L), "sh") }
            if ((receivers?.none { it.online } == true) || (listen != null && sender?.none { it.online } == true)) {
                Thread.sleep(5000) // slow phone or network: read the answers once more
                if (share != null) receivers = Relay.devices(share.first, share.second, maxOf(t1, 0L), "hb")
                if (listen != null) sender = Relay.devices(listen.first, listen.second, maxOf(t2, 0L), "sh")
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                list.removeAllViews()
                if ((share != null && receivers == null) || (listen != null && sender == null)) {
                    note("Could not reach the relay. " + Relay.lastProblem + " Tap Refresh later.", RED)
                    return@runOnUiThread
                }
                val now = System.currentTimeMillis() / 1000
                var shown = 0
                // Phones I send to (Sen)
                receivers?.filter { it.time > prefs.getLong("rm_${it.id}", 0L) }?.forEach {
                    list.addView(deviceCard(it.copy(role = "r"), now, true), lp(px(10)))
                    shown++
                }
                // The phone I receive from (Rec)
                if (listen != null) {
                    val answered = sender?.firstOrNull()
                    if (answered != null && answered.name.isNotBlank()) {
                        prefs.edit().putString("listen_name", answered.name).apply()
                    }
                    val saved = prefs.getString("listen_name", null)?.takeIf { it.isNotBlank() } ?: "Sharing phone"
                    val d = (answered ?: Device("sender", saved, 0L, false)).copy(role = "s")
                    list.addView(deviceCard(d, now, true), lp(px(10)))
                    shown++
                }
                if (shown == 0) {
                    note(
                        "No phone has connected yet. On the other phone open Devices, tap " +
                            "\"Receive alerts from another phone (scan QR)\" and scan the code.",
                        MUTED
                    )
                }
            }
        }.start()
    }

    private fun sharedLog() {
        val log = getSharedPreferences("p", MODE_PRIVATE).getString("shared_log", "").orEmpty()
        AlertDialog.Builder(this)
            .setTitle("Shared alerts")
            .setMessage(log.ifBlank { "Nothing shared yet from this phone." })
            .setPositiveButton("OK", null)
            .setNegativeButton("Clear") { _, _ ->
                getSharedPreferences("p", MODE_PRIVATE).edit().remove("shared_log").apply()
            }
            .show()
    }

    private fun relayServer() {
        val input = EditText(this).apply {
            hint = "https://your-project-default-rtdb.firebaseio.com"
            setText(if (Relay.base == Relay.defaultBase) "" else if (Relay.isFirebase()) Relay.base else "ntfy")
        }
        AlertDialog.Builder(this)
            .setTitle("Relay server")
            .setMessage(
                "Advanced. Leave empty to use the server built into this app. " +
                    "Type ntfy to use the free public relay ntfy.sh, or paste another Firebase address. " +
                    "Changing the server clears existing links, so link the phones again."
            )
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                val changed = Relay.setBase(this, input.text.toString())
                stopLink(this)
                msg.text = if (changed) "Server saved. Show a new QR code and scan it on the other phone."
                else "Server unchanged."
                refreshInfo()
                loadDevices()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun checkRelay() {
        msg.text = "Checking the relay, please wait about 15 seconds..."
        Thread {
            val report = try { Relay.diagnose(this) } catch (e: Exception) { "Check failed: ${e.message}" }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                msg.text = ""
                AlertDialog.Builder(this)
                    .setTitle("Relay check")
                    .setMessage(report)
                    .setPositiveButton("OK", null)
                    .show()
            }
        }.start()
    }

    private fun confirmStopReceiving(name: String) {
        AlertDialog.Builder(this)
            .setTitle("Remove $name?")
            .setMessage("This phone will stop speaking $name's alerts. You can link again by scanning its QR code.")
            .setPositiveButton("Remove") { _, _ -> stopReceiving() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun removeDevice(d: Device) {
        val prefs = getSharedPreferences("p", MODE_PRIVATE)
        val parsed = prefs.getString("share_code", null)?.let { Relay.parse(it) } ?: return
        AlertDialog.Builder(this)
            .setTitle("Remove ${d.name}?")
            .setMessage("It will stop receiving your alerts. It can connect again by scanning your QR code.")
            .setPositiveButton("Remove") { _, _ ->
                Thread {
                    val t = Relay.remove(parsed.first, parsed.second, d.id)
                    val at = if (t > 0) t else System.currentTimeMillis() / 1000
                    prefs.edit().putLong("rm_${d.id}", at).apply()
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        msg.text = if (t > 0) {
                            "Removed ${d.name}."
                        } else {
                            "Could not reach the relay, so ${d.name} was only hidden and may keep receiving. " +
                                "Make a new QR code to cut it off for sure."
                        }
                        loadDevices()
                    }
                }.start()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun scan() {
        val options = GmsBarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
            .build()
        GmsBarcodeScanning.getClient(this, options).startScan()
            .addOnSuccessListener { linkFrom(it.rawValue ?: "") }
            .addOnFailureListener {
                // No camera scanner (for example no Google Play services): ask for the code instead.
                msg.text = "QR scanner is not available (${it.message}). Paste the link code instead."
                manual()
            }
    }

    private fun manual() {
        val input = EditText(this).apply { hint = "Paste the link code" }
        AlertDialog.Builder(this)
            .setTitle("Link code")
            .setView(input)
            .setPositiveButton("Link") { _, _ -> linkFrom(input.text.toString()) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** raw is "SOUNDPAY:code|Phone name" from the QR, or just the code when typed. */
    private fun linkFrom(raw: String) {
        val body = raw.trim().removePrefix("SOUNDPAY:")
        val code = body.substringBefore("|").trim()
        val name = if ('|' in body) body.substringAfter("|").trim() else ""
        if (Relay.parse(code) == null) {
            msg.text = "That is not a valid SoundPay link code."
            return
        }
        Relay.adoptBase(this, code) // use the same server as the sharing phone
        val e = getSharedPreferences("p", MODE_PRIVATE).edit()
            .putString("listen_code", code).remove("since").remove("lastId")
        if (name.isNotEmpty()) e.putString("listen_name", name) else e.remove("listen_name")
        e.apply()
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7)
        }
        stopLink(this)
        startLink(this)
        refreshInfo()
        loadDevices()
        msg.text = "Linked. This phone will now speak the other phone's alerts."
    }
}

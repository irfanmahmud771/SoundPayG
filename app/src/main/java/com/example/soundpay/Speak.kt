package com.example.soundpay

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.audiofx.LoudnessEnhancer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/** Creates the voice engine, using the engine chosen in Settings (if any). */
fun newTts(ctx: Context, onInit: TextToSpeech.OnInitListener): TextToSpeech {
    val engine = ctx.getSharedPreferences("p", Context.MODE_PRIVATE).getString("engine", null)
    return if (engine != null) TextToSpeech(ctx, onInit, engine) else TextToSpeech(ctx, onInit)
}

/**
 * lang: "ur" = Urdu, "en" = English, "pa" = Roman Punjabi, "sd" = Roman Sindhi (anything else is Urdu).
 * Punjabi and Sindhi are written in Roman (Latin) letters and spoken with the English voice, because the
 * phone has no dedicated Punjabi/Sindhi voice for the script used in Pakistan. If the phone has no Urdu
 * voice, an Urdu message is spoken in English instead.
 * app: spoken app/bank name (e.g. "Jazz Cash"). name: sender or recipient (may be empty).
 * Returns a short status text for the "Last event" line.
 */
fun speakPayment(
    tts: TextToSpeech,
    lang: String,
    amount: String,
    outgoing: Boolean = false,
    app: String = "Bank",
    name: String = "",
    ctx: Context? = null,
    card: Boolean = false,
    atm: Boolean = false
): String {
    // On a call (or the phone is ringing): keep the announcement in a queue and speak it when the call ends.
    if (ctx != null && ctx.getSharedPreferences("p", Context.MODE_PRIVATE).getBoolean("callhold", true) &&
        CallQueue.busy(ctx)
    ) {
        CallQueue.add(ctx.applicationContext) { speakPayment(tts, lang, amount, outgoing, app, name, ctx, card, atm) }
        return "queued: a call is in progress, will speak when it ends"
    }
    // mode picks the wording below; voice picks which TTS locale actually speaks it.
    var mode = if (lang == "pa" || lang == "sd") lang else if (lang == "en") "en" else "ur"
    var info = ""
    if (mode == "ur") {
        val loc = Locale("ur", "PK")
        if (tts.isLanguageAvailable(loc) >= TextToSpeech.LANG_AVAILABLE) {
            tts.setLanguage(loc)
        } else {
            mode = "en"
            info = " urdu-voice=MISSING(spoke English)"
        }
    }
    if (mode != "ur") {
        // Punjabi (Roman) and Sindhi (Roman) are read with the English voice, since the phone has no
        // separate voice for them in the script used here.
        var r = tts.setLanguage(Locale.US)
        if (r < TextToSpeech.LANG_AVAILABLE) r = tts.setLanguage(Locale.ENGLISH)
        if (r < TextToSpeech.LANG_AVAILABLE) r = tts.setLanguage(Locale.getDefault())
        if (r < TextToSpeech.LANG_AVAILABLE) info += " voice-data=MISSING"
    }

    val who = name.trim()
    // Punjabi and Sindhi say the amount as number words, not as digits read by the English voice.
    val spokenAmount = when (mode) {
        "pa" -> Numbers.punjabi(amount)
        "sd" -> Numbers.sindhi(amount)
        else -> amount
    }
    val msg = if (atm && outgoing && mode == "pa") {
        "Tuhade $app account cho $spokenAmount rupaye kadhe gaye ne"
    } else if (atm && outgoing && mode == "sd") {
        "Tawhan jo $app account mai $spokenAmount rupya kadhyo wiyo aahay"
    } else if (atm && outgoing && mode == "ur") {
        "آپ کے $app اکاؤنٹ سے اے ٹی ایم کے ذریعے $amount روپے نکالے گئے ہیں"
    } else if (atm && outgoing) {
        "From your $app account, $amount rupees were withdrawn at an ATM"
    } else if (card && !outgoing && mode == "pa") {
        "Tuhade $app credit card di $spokenAmount rupaye di payment mil gayi ae"
    } else if (card && !outgoing && mode == "sd") {
        "Tawhan jo $app credit card ji $spokenAmount rupya ji payment mil wiyi aahay"
    } else if (card && !outgoing && mode == "ur") {
        // card bill payment received
        "آپ کے $app کریڈٹ کارڈ کی $amount روپے کی ادائیگی وصول ہو گئی ہے"
    } else if (card && !outgoing) {
        "Your $app credit card payment of $amount rupees has been received"
    } else if (card && mode == "pa") {
        "Tuhade $app card toh $spokenAmount rupaye" + (if (who.isNotEmpty()) " $who te" else "") + " kharch ho gaye ne"
    } else if (card && mode == "sd") {
        "Tawhan jo $app card tan $spokenAmount rupya" + (if (who.isNotEmpty()) " $who te" else "") + " kharch thi wiyo aahay"
    } else if (card && mode == "ur") {
        "آپ کے $app کارڈ سے $amount روپے" + (if (who.isNotEmpty()) " $who پر" else "") + " خرچ ہو گئے ہیں"
    } else if (card) {
        "Your $app card was used for $amount rupees" + (if (who.isNotEmpty()) " at $who" else "")
    } else if (mode == "pa") {
        if (outgoing) "Tuhade $app account cho $spokenAmount rupaye" +
            (if (who.isNotEmpty()) " $who nu" else "") + " bhej ditte gaye ne"
        else "Tuhade $app account vich $spokenAmount rupaye" +
            (if (who.isNotEmpty()) " $who valo" else "") + " aa gaye ne"
    } else if (mode == "sd") {
        if (outgoing) "Tawhan jo $app account mai $spokenAmount rupya" +
            (if (who.isNotEmpty()) " $who khe" else "") + " moklayo wiyo aahay"
        else "Tawhan jo $app account mein $spokenAmount rupya" +
            (if (who.isNotEmpty()) " $who taraf khan" else "") + " aaya aahay"
    } else if (mode == "ur") {
        if (outgoing) "آپ کے $app اکاؤنٹ سے $amount روپے" +
            (if (who.isNotEmpty()) " $who کو" else "") + " بھیج دیے گئے ہیں"
        else "آپ کے $app اکاؤنٹ میں" +
            (if (who.isNotEmpty()) " $who کے بھیجے ہوئے" else "") + " $amount روپے وصول ہو گئے ہیں"
    } else {
        if (outgoing) "From your $app account, $amount rupees sent" +
            (if (who.isNotEmpty()) " to $who" else "")
        else "In your $app account, $amount rupees received" +
            (if (who.isNotEmpty()) " from $who" else "")
    }

    tts.setAudioAttributes(
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
    )
    if (ctx != null) {
        val p = ctx.getSharedPreferences("p", Context.MODE_PRIVATE)
        tts.setSpeechRate(p.getFloat("speed", 1.0f).coerceIn(0.3f, 3.0f))
        tts.setPitch(p.getFloat("pitch", 1.0f).coerceIn(0.3f, 2.5f))
        VolumeBoost.start(ctx)
    }
    val params = Bundle()
    val session = VolumeBoost.session
    if (session != 0) params.putInt(TextToSpeech.Engine.KEY_PARAM_SESSION_ID, session)
    val r = tts.speak(msg, TextToSpeech.QUEUE_ADD, params, "pay")
    if (r != TextToSpeech.SUCCESS && ctx != null) VolumeBoost.finish(ctx)
    return "mode=$mode speak=${if (r == TextToSpeech.SUCCESS) "ok" else "ERROR"} engine=${tts.defaultEngine}$info"
}

/** Writes any speech error into the "Last event" line so it can be seen in the app. */
fun watchTts(tts: TextToSpeech, ctx: Context) {
    tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {}
        override fun onDone(utteranceId: String?) { VolumeBoost.finish(ctx) }
        override fun onError(utteranceId: String?) {
            VolumeBoost.finish(ctx)
            ctx.getSharedPreferences("p", Context.MODE_PRIVATE).edit()
                .putString("last", "VOICE ERROR: the voice engine could not speak. Check Text-to-speech settings.")
                .apply()
        }
    })
}

/**
 * "Boost Alert Volume": while an announcement plays, the media volume is set to the chosen level,
 * then put back. Several queued announcements share one boost.
 */
object VolumeBoost {
    private var enhancer: LoudnessEnhancer? = null

    /** Audio session of the loudness boost (0 = none). The voice is played on this session. */
    @Volatile
    var session = 0
    private var saved = -1
    private var pending = 0
    private val handler = Handler(Looper.getMainLooper())

    @Synchronized
    fun start(ctx: Context) {
        val p = ctx.getSharedPreferences("p", Context.MODE_PRIVATE)
        if (!p.getBoolean("boost", true)) return
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (saved < 0) saved = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        pending++
        val target = (max * p.getInt("volume", 100).coerceIn(0, 100) / 100f).toInt().coerceIn(1, max)
        try { am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0) } catch (_: Exception) {}
        // Extra boost above the phone's maximum: +50% means about 1.5 times the loudness (about +3.5 dB).
        val extra = p.getInt("extra", 50).coerceIn(0, 100)
        if (enhancer == null && extra > 0) {
            try {
                val id = am.generateAudioSessionId()
                val e = LoudnessEnhancer(id)
                e.setTargetGain((2000 * Math.log10(1.0 + extra / 100.0)).toInt()) // milli-decibels
                e.enabled = true
                enhancer = e
                session = id
            } catch (_: Exception) {
                enhancer = null
                session = 0
            }
        }
        // Safety: always restore, even if the engine never reports "done".
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({ restore(ctx) }, 45_000)
    }

    @Synchronized
    fun finish(ctx: Context) {
        if (saved < 0) return
        if (pending > 0) pending--
        if (pending == 0) handler.postDelayed({ restore(ctx) }, 400)
    }

    @Synchronized
    private fun restore(ctx: Context) {
        if (saved < 0) return
        if (pending > 0 && handler.hasMessages(0).not()) { /* timeout case: restore anyway */ }
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        try { am.setStreamVolume(AudioManager.STREAM_MUSIC, saved, 0) } catch (_: Exception) {}
        try { enhancer?.release() } catch (_: Exception) {}
        enhancer = null
        session = 0
        saved = -1
        pending = 0
        handler.removeCallbacksAndMessages(null)
    }
}

/**
 * Keeps announcements while the phone is busy with a call, and speaks them when the call is over.
 * "Busy" = a phone call, a voice/video call in another app, or the phone ringing.
 */
object CallQueue {
    private class Job(val time: Long, val run: () -> Unit)

    private val items = ArrayList<Job>()
    private val handler = Handler(Looper.getMainLooper())
    private var polling = false

    fun busy(ctx: Context): Boolean {
        val mode = (ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager).mode
        return mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION ||
            mode == AudioManager.MODE_RINGTONE
    }

    @Synchronized
    fun add(ctx: Context, run: () -> Unit) {
        items.add(Job(System.currentTimeMillis(), run))
        if (!polling) {
            polling = true
            handler.postDelayed({ tick(ctx) }, 2000)
        }
    }

    @Synchronized
    private fun tick(ctx: Context) {
        if (busy(ctx)) {
            handler.postDelayed({ tick(ctx) }, 2000)
            return
        }
        val now = System.currentTimeMillis()
        val todo = items.toList()
        items.clear()
        polling = false
        // Alerts older than an hour are dropped; the rest are spoken in order.
        todo.filter { now - it.time < 3_600_000 }.forEach { it.run() }
    }
}

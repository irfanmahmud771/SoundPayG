package com.example.soundpay

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.util.Locale

data class Payment(
    val id: Long,
    val time: Long,
    val amount: Double,
    val outgoing: Boolean,
    val source: String,
    val party: String,
    val text: String
)

private val apps = listOf(
    "telenor" to "Easypaisa", "easypaisa" to "Easypaisa",
    "jazz" to "JazzCash", "mobilink" to "JazzCash",
    "hbl" to "HBL", "ubl" to "UBL", "meezan" to "Meezan",
    "sadapay" to "SadaPay", "nayapay" to "NayaPay", "payvay" to "PayVay",
    "alfalah" to "Alfalah", "mcb" to "MCB", "allied" to "Allied", "askari" to "Askari"
)

/** Finds which app or bank account the payment belongs to (from the app's package name, else from the text). */
fun detectApp(pkg: String, text: String): String {
    val p = pkg.lowercase(Locale.ROOT)
    apps.firstOrNull { p.contains(it.first) }?.let { return it.second }
    val t = text.lowercase(Locale.ROOT)
    // "from your HBL A/C", "in your Easypaisa account" tells us whose account it is.
    Regex("your\\s+([a-z]+)").findAll(t).forEach { m ->
        val w = m.groupValues[1]
        apps.firstOrNull { w.contains(it.first) }?.let { return it.second }
    }
    if (Regex("\\babl\\b").containsMatchIn(t)) return "Allied"
    apps.firstOrNull { t.contains(it.first) }?.let { return it.second }
    return "Bank"
}

/** App name as it should be pronounced. */
fun spokenApp(a: String): String = when (a) {
    "JazzCash" -> "Jazz Cash"
    "Easypaisa" -> "Easy Paisa"
    "SadaPay" -> "Sada Pay"
    "NayaPay" -> "Naya Pay"
    "PayVay" -> "Pay Vay"
    else -> a
}

private val nameRe = Regex(
    "\\b(?i:sent to|paid to|transferred to|received from|credited by|sent by|from|to)\\s+" +
        "([A-Z][A-Za-z.'\\-]*(?:\\s+[A-Z][A-Za-z.'\\-]*)*)"
)
private val stopWords = setOf(
    "iban", "bank", "limited", "ltd", "account", "a/c", "easypaisa", "jazzcash", "raast", "with", "in", "via"
)

private val cardWord = Regex("(?i)\\bcard\\b")
private val spendWord = Regex("(?i)(used for|spent|purchase|charged|transaction of|swiped)")

private val payWord = Regex("(?i)\\bpayment\\b")

/**
 * True for a card alert: a purchase ("Your Bank Alfalah card (29999) used for PKR 1,836.00 ...") or a card bill
 * payment ("Your Bank Alfalah Credit Card payment for the amount 29595.00 has been received ...").
 */
fun isCardSpend(text: String): Boolean =
    cardWord.containsMatchIn(text) && (spendWord.containsMatchIn(text) || payWord.containsMatchIn(text))

private val atmWord = Regex("(?i)\\batm\\b")
private val cashWord = Regex("(?i)(withdraw|cash)")

/** True for an ATM cash withdrawal alert ("... debited with PKR 3,000.00 ... for ATM Cash Withdrawal"). */
fun isAtm(text: String): Boolean = atmWord.containsMatchIn(text) && cashWord.containsMatchIn(text)

private val pkWord = Regex("(?i)pk(\\d.*)?")

// Card spending: "card (29999) used for PKR 1,836.00 on 25/12/2026 at 02:49 at CrispyCrust RAWLPNDI PK."
private val merchantRe = Regex(
    "(?i:\\bused for\\b|\\bspent\\b|\\bpurchase\\b|\\bcharged\\b|\\bswiped\\b|\\bpayment of\\b)[^\\n]*?\\bat\\s+" +
        "([A-Z][A-Za-z0-9&.'\\-]*(?:\\s+[A-Z][A-Za-z0-9&.'\\-]*)*)"
)

/** Takes the words of a name and stops where the name ends (bank words, an IBAN "PK...", a full stop). */
private fun nameWords(group: String): List<String> {
    val out = ArrayList<String>()
    for (w in group.split(Regex("\\s+"))) {
        val bare = w.trimEnd('.')
        if (bare.isEmpty() || bare.lowercase(Locale.ROOT) in stopWords || pkWord.matches(bare)) break
        out.add(bare)
        if (w.endsWith(".") && w.length > 2) break // the sentence ended here
        if (out.size == 4) break
    }
    return out
}

private fun title(words: List<String>) =
    words.joinToString(" ") { w -> w.lowercase(Locale.ROOT).replaceFirstChar { it.uppercase() } }

/** Sender, recipient or shop name from the alert text, e.g. "Irfan Mahmud". Empty if none found. */
fun extractName(text: String): String {
    merchantRe.find(text)?.let { m ->
        val words = nameWords(m.groupValues[1])
        if (words.isNotEmpty()) return title(words)
    }
    for (m in nameRe.findAll(text)) {
        val words = nameWords(m.groupValues[1])
        if (words.isNotEmpty()) return title(words)
    }
    return ""
}

private val txRe = Regex(
    "\\b(?:trx|txn|tx|transaction|tid|ref(?:erence)?)\\s*(?:id|no\\.?|number)?\\s*[:#.\\-]?\\s*" +
        "([A-Za-z0-9]*[0-9][A-Za-z0-9]*)",
    RegexOption.IGNORE_CASE
)

/**
 * Transaction ID from the alert, digits or letters+digits:
 * "Trx ID 60310091579", "Tx ID 2215141627", "TXN ID SM20205149C92FB1". Empty if none (or too short, like "Ref:8543").
 */
fun extractTxId(text: String): String {
    for (m in txRe.findAll(text)) {
        val v = m.groupValues[1]
        if (v.length >= 6) return v.uppercase(Locale.ROOT)
    }
    return ""
}

private val stampRe = Regex(
    "\\b(?:\\d{1,2}[/\\-][A-Za-z0-9]{1,3}[/\\-]\\d{2,4}[ T,]+(?:at\\s+)?\\d{1,2}:\\d{2}:\\d{2}(?:\\s*[AaPp][Mm])?" +
        "|\\d{4}-\\d{2}-\\d{2}[ T]+(?:at\\s+)?\\d{1,2}:\\d{2}:\\d{2})"
)

/**
 * The date and time written in the alert, to the second ("20/12/2026 20:52:14"), reduced to letters and digits.
 * The SMS and the app notification for one payment carry the same stamp. Empty if the alert has none.
 */
fun extractStamp(text: String): String {
    val m = stampRe.find(text) ?: return ""
    return m.value.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "")
}

fun money(d: Double): String =
    if (d == Math.floor(d)) String.format(Locale.US, "%,.0f", d) else String.format(Locale.US, "%,.2f", d)

/** Local payment history stored on the phone (SQLite). Nothing leaves the device. */
class Db(ctx: Context) : SQLiteOpenHelper(ctx.applicationContext, "history.db", null, 4) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE pay(id INTEGER PRIMARY KEY AUTOINCREMENT, time INTEGER, " +
                "amount REAL, outgoing INTEGER, source TEXT, text TEXT, party TEXT, txid TEXT, stamp TEXT)"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) db.execSQL("ALTER TABLE pay ADD COLUMN party TEXT")
        if (oldVersion < 3) db.execSQL("ALTER TABLE pay ADD COLUMN txid TEXT")
        if (oldVersion < 4) db.execSQL("ALTER TABLE pay ADD COLUMN stamp TEXT")
    }

    fun add(
        amount: Double, outgoing: Boolean, source: String, party: String, text: String,
        txid: String = "", stamp: String = ""
    ) {
        val v = ContentValues().apply {
            put("time", System.currentTimeMillis())
            put("amount", amount)
            put("outgoing", if (outgoing) 1 else 0)
            put("source", source)
            put("party", party)
            put("text", text)
            put("txid", txid)
            put("stamp", stamp)
        }
        writableDatabase.insert("pay", null, v)
    }

    /** True if a payment with this transaction ID was already saved. */
    fun hasTx(txid: String): Boolean {
        readableDatabase.rawQuery("SELECT 1 FROM pay WHERE txid=? LIMIT 1", arrayOf(txid)).use {
            return it.moveToFirst()
        }
    }

    /** True if a payment with this direction + amount + date/time stamp was already saved. */
    fun hasStamp(stampKey: String): Boolean {
        readableDatabase.rawQuery("SELECT 1 FROM pay WHERE stamp=? LIMIT 1", arrayOf(stampKey)).use {
            return it.moveToFirst()
        }
    }

    fun all(limit: Int = 500): List<Payment> {
        val out = ArrayList<Payment>()
        readableDatabase.rawQuery(
            "SELECT id,time,amount,outgoing,source,party,text FROM pay ORDER BY time DESC LIMIT $limit", null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    Payment(
                        c.getLong(0), c.getLong(1), c.getDouble(2), c.getInt(3) == 1,
                        c.getString(4) ?: "", c.getString(5) ?: "", c.getString(6) ?: ""
                    )
                )
            }
        }
        return out
    }

    fun total(outgoing: Boolean, since: Long): Double {
        readableDatabase.rawQuery(
            "SELECT COALESCE(SUM(amount),0) FROM pay WHERE outgoing=? AND time>=?",
            arrayOf(if (outgoing) "1" else "0", since.toString())
        ).use { c ->
            c.moveToFirst()
            return c.getDouble(0)
        }
    }

    fun clear() {
        writableDatabase.delete("pay", null, null)
    }
}

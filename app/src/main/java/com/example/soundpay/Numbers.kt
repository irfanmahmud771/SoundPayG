package com.example.soundpay

/**
 * Turns a plain rupee amount ("16350", "500", "150.5") into Roman-script number words for the Punjabi
 * and Sindhi voice options, e.g. 16350 -> "solaan hazar tinn so panjah", 500 -> "panj so".
 * This is a first-draft reading (lakh/crore grouping, as amounts are normally said in Pakistan).
 *
 * Punjabi 1-99 is transliterated from the Urdu-Wikipedia "پنجابی گنتی ۱۰۰ تک" page the developer
 * sent (Shahmukhi script has no vowel marks, so the exact spelling is still an interpretation, and
 * where the page gave two spellings the first was used). Sindhi still uses a simpler tens+ones
 * reading. Neither has been checked by a native speaker — please correct anything that sounds wrong.
 */
object Numbers {

    // Punjabi 1-99, the real counting words (not built from tens + ones). Index 0 is unused.
    private val pa1to99 = arrayOf(
        "", "ikk", "do", "tinn", "chaar", "panj", "chhe", "satt", "ath", "nau", "das",
        "yaraan", "baraan", "teraan", "chaudaan", "pandraan", "solaan", "sataraan", "athaaraan", "unni", "vih",
        "ikki", "baai", "teyi", "chauvi", "panji", "chhabbi", "sataai", "athaai", "unatti", "tih",
        "ikatti", "batti", "teti", "chaunti", "painti", "chhatti", "sainti", "athatti", "unatali", "chaali",
        "ikatali", "batali", "tartali", "chartali", "panjtali", "chhiali", "santali", "athtali", "unanja", "panjah",
        "ikaunja", "baunja", "taraunja", "charaunja", "pachaunja", "chhaunja", "sataunja", "athaunja", "unaath", "sath",
        "ikaath", "baath", "tareeth", "chauntth", "painth", "chhiaath", "sataath", "athaath", "unhattar", "sattar",
        "ikhattar", "bahattar", "tahattar", "chauhattar", "panjhattar", "chhahattar", "satahattar", "athattar", "unaasi", "assi",
        "ikaasi", "biaasi", "taraasi", "churaasi", "panjaasi", "chhiaasi", "sataasi", "athaasi", "unanve", "nawve",
        "ikaanve", "bianve", "taraanve", "churaanve", "pachaanve", "chhiaanve", "sataanve", "athaanve", "ninyanve"
    )

    private val sdOnes = listOf(
        "sifar", "hik", "ba", "trey", "chaar", "panj", "chhay", "sat", "ath", "nau"
    )
    private val sdTeens = listOf(
        "dah", "yarhan", "barhan", "terhan", "chauda", "pandrahan", "soreh", "satrahan", "arrah", "anvih"
    )
    private val sdTens = listOf(
        "", "", "vih", "teeh", "chaleeh", "panjaah", "sath", "sattar", "assi", "navve"
    )

    /** 0-99 in Punjabi, the real counting words. */
    private fun paTwoDigit(n: Int): String = if (n == 0) "sifar" else pa1to99[n]

    /** 0-999 in Punjabi, using "hundred" = so. */
    private fun paThreeDigit(n: Int): String {
        val h = n / 100
        val r = n % 100
        val parts = ArrayList<String>()
        if (h > 0) parts.add(pa1to99[h] + " so")
        if (r > 0) parts.add(paTwoDigit(r))
        return parts.joinToString(" ")
    }

    /** 0-99 in Sindhi (tens + ones; a simpler reading than Punjabi's real words, for now). */
    private fun sdTwoDigit(n: Int): String = when {
        n < 10 -> sdOnes[n]
        n < 20 -> sdTeens[n - 10]
        n % 10 == 0 -> sdTens[n / 10]
        else -> sdTens[n / 10] + " " + sdOnes[n % 10]
    }

    /** 0-999 in Sindhi. */
    private fun sdThreeDigit(n: Int): String {
        val h = n / 100
        val r = n % 100
        val parts = ArrayList<String>()
        if (h > 0) parts.add(sdOnes[h] + " so")
        if (r > 0) parts.add(sdTwoDigit(r))
        return parts.joinToString(" ")
    }

    /** Whole number (up to crores) in words, using the Indo-Pak lakh/crore grouping. */
    private fun words(n: Long, twoDigit: (Int) -> String, threeDigit: (Int) -> String, thousand: String, lakh: String, crore: String, zero: String): String {
        if (n == 0L) return zero
        var rest = n
        val crorePart = rest / 10_000_000; rest %= 10_000_000
        val lakhPart = rest / 100_000; rest %= 100_000
        val thousandPart = rest / 1_000; rest %= 1_000
        val parts = ArrayList<String>()
        if (crorePart > 0) parts.add(twoDigit(crorePart.toInt().coerceIn(0, 99)) + " " + crore)
        if (lakhPart > 0) parts.add(twoDigit(lakhPart.toInt()) + " " + lakh)
        if (thousandPart > 0) parts.add(twoDigit(thousandPart.toInt()) + " " + thousand)
        if (rest > 0) parts.add(threeDigit(rest.toInt()))
        return parts.joinToString(" ")
    }

    /** Digits 0-9 spoken one by one, for the paisa part after a decimal point. */
    private fun digits(s: String, ones: (Int) -> String): String = s.mapNotNull { c ->
        c.digitToIntOrNull()?.let { ones(it) }
    }.joinToString(" ")

    /** e.g. "16350" -> "solaan hazar tinn so panjah". Falls back to the plain digits if parsing fails. */
    fun punjabi(amount: String): String {
        val clean = amount.replace(",", "").trim()
        val parts = clean.split(".", limit = 2)
        val whole = parts[0].toLongOrNull() ?: return amount
        var out = words(whole, ::paTwoDigit, ::paThreeDigit, "hazar", "lakh", "crore", "sifar")
        if (parts.size > 1 && parts[1].isNotBlank() && parts[1].any { it != '0' }) {
            out += " ate " + digits(parts[1]) { paTwoDigit(it) }
        }
        return out
    }

    /** e.g. "16350" -> "soreh hazar trey so panjaah". Falls back to the plain digits if parsing fails. */
    fun sindhi(amount: String): String {
        val clean = amount.replace(",", "").trim()
        val parts = clean.split(".", limit = 2)
        val whole = parts[0].toLongOrNull() ?: return amount
        var out = words(whole, ::sdTwoDigit, ::sdThreeDigit, "hazar", "lakh", "crore", "sifar")
        if (parts.size > 1 && parts[1].isNotBlank() && parts[1].any { it != '0' }) {
            out += " ain " + digits(parts[1]) { sdOnes[it] }
        }
        return out
    }
}

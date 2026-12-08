package de.dsadm.klartext.core.transcription

import de.dsadm.klartext.core.UnicodeRegex

import java.util.Locale

/**
 * Writes spoken German times as times: speech recognition puts down what was said, so
 * "sechzehn Uhr fünfundvierzig bis siebzehn Uhr fünf" came out as "16 Uhr 45 bis 17 Uhr 5"
 * (feedback on Blitztext Mac 1.16.4). Becomes "16:45 bis 17:05 Uhr". Plain string code, only
 * German, and only an hour 0 to 23 with "Uhr" and minutes 0 to 59 right after it; "um 10 Uhr"
 * and "um 10 Uhr 3 Personen" stay as they are.
 */
object SpokenTime {
    /**
     * "16 Uhr 45" -> "16:45 Uhr". The minutes must end the clause or be followed by a
     * lower-case word: a capitalised word after them is a noun the number counts.
     * `UnicodeRegex` makes `\b`, `\d` and `\s` Unicode-aware like ICU's.
     */
    private val time =
        UnicodeRegex("""(?<![\d:.,])\b([01]?\d|2[0-3]) Uhr (\d{1,2})\b(?![\d:.,]\d)(?=$|[^\s\p{L}\d]|\s+\p{Ll})""")

    /**
     * The same with number words, as Parakeet writes them: "neun Uhr dreißig". Same lookahead
     * as [time], so only what [time] would turn into a time gets digits.
     */
    private val wordTime =
        UnicodeRegex("""(?<![\p{L}\d])(\p{L}+) Uhr (\p{L}+)(?![\p{L}\d])(?=$|[^\s\p{L}\d]|\s+\p{Ll})""")

    private val doubleUhr = UnicodeRegex("""\b(\d{1,2}:\d{2}) Uhr (bis) (\d{1,2}:\d{2}) Uhr\b""")

    fun format(text: String, language: String): String {
        if (!language.lowercase().startsWith("de")) return text
        val digits = wordsToDigits(text)
        val builder = StringBuilder(digits)
        // Back to front, so earlier ranges stay valid.
        for (match in time.findAll(digits).toList().asReversed()) {
            // Swift's `Int(_:)` only reads ASCII digits.
            val hour = asciiInt(match.groupValues[1]) ?: continue
            val minute = asciiInt(match.groupValues[2]) ?: continue
            if (minute >= 60) continue
            builder.replace(
                match.range.first,
                match.range.last + 1,
                String.format(Locale.ROOT, "%d:%02d Uhr", hour, minute),
            )
        }
        // "16:45 Uhr bis 17:05 Uhr" -> "16:45 bis 17:05 Uhr".
        return doubleUhr.replace(builder.toString(), "$1 $2 $3 Uhr")
    }

    /** "neun Uhr dreißig" -> "9 Uhr 30", only for an hour 0 to 23 and minutes 1 to 59. */
    private fun wordsToDigits(text: String): String = wordTime.replace(text) { match ->
        val hour = hourWord(match.groupValues[1].lowercase())
        val minute = match.groupValues[2].lowercase().takeIf { it != "ein" }?.let(SpokenNumbers::below100)
        if (hour == null || minute == null || hour > 23 || minute > 59) match.value else "$hour Uhr $minute"
    }

    private fun hourWord(word: String): Int? = when (word) {
        "null" -> 0
        "ein", "eins" -> 1
        else -> SpokenNumbers.below100(word)
    }

    private fun asciiInt(digits: String): Int? =
        if (digits.isNotEmpty() && digits.all { it in '0'..'9' }) digits.toInt() else null
}

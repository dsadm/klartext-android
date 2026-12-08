package de.dsadm.klartext.core.transcription

import de.dsadm.klartext.core.UnicodeRegex

import de.dsadm.klartext.core.text.LanguageGuess

/**
 * Writes dictated e-mail addresses as addresses: "test at outlook punkt com" or
 * "max punkt meier ät firma.de" become "test@outlook.com" and "max.meier@firma.de".
 * Only text that ends in a known top-level domain is touched, so an "at" in a normal
 * sentence stays as it is.
 */
object SpokenEmailAddress {
    private val topLevelDomains = listOf(
        "com", "de", "net", "org", "io", "eu", "at", "ch", "info", "biz", "co", "uk", "fr", "it",
        "es", "nl", "be", "dk", "se", "no", "fi", "pl", "cz", "app", "ai", "dev", "me", "tv", "email",
    )

    /**
     * Words that make the next "Punkt" the noun at the start of a sentence ("Letzter
     * Punkt"), so they cannot become the first part of an address. Inside a sentence the
     * case tells: a lowercase word before a capital "Punkt" ("ein wichtiger Punkt").
     */
    private val nounMarkers = listOf(
        "der", "den", "dem", "des", "ein", "einen", "einem", "kein", "keinen", "dieser", "diesen",
        "jeder", "jeden", "welcher", "erster", "zweiter", "dritter", "letzter", "nächster",
        "wichtiger", "weiterer", "anderer", "neuer", "offener", "springender", "toter",
    )

    /**
     * Case-insensitive with Unicode case folding ("Ät"), and `UnicodeRegex` for Unicode `\s`, as ICU's
     * `NSRegularExpression` with `.caseInsensitive` behaves.
     */
    private val pattern: Regex = run {
        // A label: letters, digits and the characters addresses use inside a name.
        val label = """[\p{L}\p{N}_%+-]+"""
        // Parakeet puts commas where you pause: "Max, Punkt, Muster, at, Beispiel".
        val spokenDot = """,?\s+(?:punkt|dot),?\s+"""
        val markers = nounMarkers.joinToString("|")
        // Before the "at" a written dot must not have spaces, or a sentence end would join
        // the address. A label followed by a spoken dot must not make it the noun "Punkt".
        val noun = """(?:$markers)$spokenDot|(?-i:\p{Ll}[\p{L}\p{N}_%+-]*\s+Punkt\s)"""
        val local = """(?:(?!$noun)$label(?:$spokenDot|\.))*$label"""
        val at = """,?\s+(?:at|ät),?\s+|\s*@\s*"""
        val tld = topLevelDomains.joinToString("|")
        // Recognizers sometimes put a space next to the last dot ("outlook. com"). After
        // such a dot the top-level domain has to be lowercase or end the text, because a
        // capital letter there usually starts the next sentence ("at this. It is").
        val spacedEnd = """(?:\s\.\s?|\.\s)(?:(?-i:(?:$tld))|(?:$tld)(?=[.!?]?\s*$))"""
        val domain = """$label(?:(?:$spokenDot|\.)$label)*(?:(?:$spokenDot|\.)(?:$tld)|$spacedEnd)"""
        val address = """(?<![\p{L}\p{N}_%+.@-])($local)($at)($domain)(?![\p{L}\p{N}])"""
        UnicodeRegex("(?iu)$address")
    }

    private val germanDot = Regex("""(?i)\bpunkt\b""")

    private val anyDot = UnicodeRegex("""(?iu),?\s+(?:punkt|dot),?\s+|\s*\.\s*""")

    fun format(text: String): String {
        val matches = pattern.findAll(text).toList()
        if (matches.isEmpty()) return text

        // A plain "at" is an ordinary word in English ("find us at blackboat.com"), so it
        // only counts outside English text. The text around the addresses decides; a
        // dictation that is just an address counts as one.
        val english = isEnglish(matches, text)

        val result = StringBuilder(text)
        // Back to front, so earlier ranges stay valid.
        for (match in matches.asReversed()) {
            val local = match.groups[1]?.value ?: continue
            val at = match.groups[2]?.value ?: continue
            val domain = match.groups[3]?.value ?: continue
            // A spoken "Punkt" in the address itself says German, whatever the rest looks like.
            val saysGerman = germanDot.containsMatchIn(match.value)
            if (english && !saysGerman && trimmingWhitespaces(at).lowercase().trim(',') == "at") continue
            val address = joined(local) + "@" + joined(domain)
            result.replace(match.range.first, match.range.last + 1, address.lowercase())
        }
        return result.toString()
    }

    /** "max punkt meier" or "outlook . com" without spaces and with written dots. */
    private fun joined(part: String): String = anyDot.replace(part, ".").replace(" ", "")

    /** Foundation's `CharacterSet.whitespaces`: space separators and tab, not newlines. */
    private fun trimmingWhitespaces(text: String): String =
        text.trim { it == '\t' || Character.getType(it) == Character.SPACE_SEPARATOR.toInt() }

    /** [LanguageGuess] stands in for Apple's `NLLanguageRecognizer`. */
    private fun isEnglish(matches: List<MatchResult>, text: String): Boolean {
        val context = StringBuilder(text)
        for (match in matches.asReversed()) {
            context.replace(match.range.first, match.range.last + 1, " ")
        }
        val hypotheses = LanguageGuess.hypotheses(context.toString())
        val english = hypotheses[LanguageGuess.Language.ENGLISH] ?: 0.0
        return english >= 0.2 && english > (hypotheses[LanguageGuess.Language.GERMAN] ?: 0.0)
    }
}

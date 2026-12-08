package de.dsadm.klartext.core.support

import de.dsadm.klartext.core.UnicodeRegex

import de.dsadm.klartext.core.text.LanguageGuess
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.text.BreakIterator
import java.util.Locale

/**
 * How Klartext writes German. [SWISS] is the spelling of Switzerland and Liechtenstein:
 * "ss" instead of "ß", large numbers with an apostrophe, amounts with a decimal point and
 * quotation marks as «…». [AUTOMATIC] follows the region and language set in the system.
 */
@Serializable
enum class GermanVariant(val rawValue: String) {
    @SerialName("automatic") AUTOMATIC("automatic"),
    @SerialName("standard") STANDARD("standard"),
    @SerialName("swiss") SWISS("swiss"),
    ;

    val id: String get() = rawValue

    /** "Automatisch" names the one of the other two it stands for on this device. */
    fun label(systemIsSwiss: Boolean = Companion.systemIsSwiss): String = when (this) {
        AUTOMATIC -> if (systemIsSwiss) "Automatisch (Schweiz)" else "Automatisch (Deutsch)"
        STANDARD -> "Deutsch"
        SWISS -> "Deutsch (Schweiz)"
    }

    fun isSwiss(systemIsSwiss: Boolean = Companion.systemIsSwiss): Boolean = when (this) {
        AUTOMATIC -> systemIsSwiss
        STANDARD -> false
        SWISS -> true
    }

    companion object {
        /** Switzerland and Liechtenstein both write German without "ß". */
        val swissRegions: Set<String> = setOf("CH", "LI")

        /**
         * The system is set to Switzerland or Liechtenstein: by the region, or by the first
         * preferred language, e.g. "Deutsch (Schweiz)". The keyboard layout does not count.
         *
         * On the JVM/Android the default locale is the first preferred language, so it serves
         * as both.
         */
        val systemIsSwiss: Boolean
            get() {
                val locale = Locale.getDefault()
                return isSwiss(locale = locale, preferredLanguages = listOf(locale.toLanguageTag()))
            }

        /**
         * The region honours a region set apart from the language: the Unicode extension "rg"
         * ("de-DE-u-rg-chzzzz", macOS "de_DE@rg=chzzzz"), as Swift's `Locale.region` does.
         */
        fun isSwiss(locale: Locale, preferredLanguages: List<String>): Boolean {
            val region = region(locale)
            if (region != null && region in swissRegions) return true
            val first = preferredLanguages.firstOrNull() ?: return false
            val language = Locale.forLanguageTag(first.replace('_', '-'))
            return when (language.language) {
                "gsw" -> true
                "de" -> language.country.uppercase(Locale.ROOT) in swissRegions
                else -> false
            }
        }

        private fun region(locale: Locale): String? {
            val override = locale.getUnicodeLocaleType("rg")
            if (override != null && override.length >= 2) return override.substring(0, 2).uppercase(Locale.ROOT)
            return locale.country.takeIf { it.isNotEmpty() }?.uppercase(Locale.ROOT)
        }

        /** The text under the setting "Schreibweise"; `system` is e.g. "Android". */
        fun explanation(system: String): String =
            "Deutsch (Schweiz) schreibt ss statt ß, gliedert grosse Zahlen mit Apostroph (12’500), " +
                "Beträge mit Punkt (CHF 23.50) und Anführungszeichen als «…», auch in den " +
                "KI-Modi und Meeting-Zusammenfassungen. Schweizer Wörter wie Velo bleiben stehen. Automatisch " +
                "folgt Region und Sprache von $system: In der Schweiz und in Liechtenstein gilt Deutsch (Schweiz), " +
                "sonst Deutsch."

        /** The setting, for the writing modes, which have no access to it. */
        @Volatile
        var current: GermanVariant = AUTOMATIC
    }
}

/**
 * Swiss spelling for text Klartext writes, after the usage in Switzerland and
 * Liechtenstein and the Schreibweisungen of the Federal Chancellery: "ss" instead of "ß";
 * numbers of five or more digits grouped with an apostrophe (12’500), shorter ones not
 * (1000); amounts with a decimal point (CHF 23.50); quotation marks as «…» and ‹…›.
 * A pure string step: only what it changes is touched, and numbers and quotation marks
 * change only in German text.
 */
object SwissSpelling {
    /**
     * Added to the instruction of the writing modes and German meeting summaries when Swiss
     * spelling applies. The amounts are pairs that keep their currency: examples that were
     * all Franken made small models turn "Euro" into "Franken". Swiss words are kept, not
     * asked for: a list of them made models swap the speaker's words. Numbers that identify
     * something are named because [apply] cannot undo a grouping the model already made.
     * [apply] runs on the answer as well.
     */
    val modelInstruction: String = """
        Schweizer Rechtschreibung, wie in der Schweiz und in Liechtenstein. Sie regelt nur, wie deutscher Text geschrieben wird: Die Sprache bleibt, und die Wortwahl des Sprechers auch. Es ist Hochdeutsch, keine Mundart.
        - Immer «ss» statt «ß»: Strasse, gross, heisst.
        - Zahlen ab fünf Stellen mit Apostroph ’ gliedern, vierstellige nicht: 12’500 und 1’250’000, aber 1000. Das gilt nur für Mengen und Beträge: Postleitzahlen, Jahreszahlen, Daten, Uhrzeiten sowie Telefon-, Konto-, AHV-, IBAN- und Versionsnummern bleiben, wie sie sind (80331 München).
        - Geldbeträge in jeder Währung mit Dezimalpunkt zwischen Franken und Rappen, Euro und Cent usw. Betrag und Währung bleiben, wie gesprochen: Euro bleibt Euro, Franken bleibt Franken, auch wenn es um die Schweiz geht; rechne nichts um und tausch keine Währung aus. So wird es geschrieben:
          CHF 23,50 → CHF 23.50
          23,50 Franken → 23.50 Franken
          Fr. 20,– → Fr. 20.–
          € 23,40 → € 23.40
          23,40 Euro → 23.40 Euro
          ${'$'} 23,50 → ${'$'} 23.50
          12.500,50 Franken → 12’500.50 Franken
        - Das Komma bleibt bei Bruchteilen eines Rappens oder Cents (0,13 Rappen), bei Millionen und Milliarden (4,16 Mio. CHF) und bei anderen Dezimalzahlen (3,5 Prozent).
        - Anführungszeichen als «…», innere als ‹…›.
        - Schweizer Wörter sind korrektes Hochdeutsch, zum Beispiel Velo, Trottoir, parkieren, Lavabo, Spital, Billett. Lass sie stehen und ersetze sie nicht durch bundesdeutsche Wörter. Umgekehrt ersetzt du auch keine Wörter durch Schweizer Wörter.
    """.trimIndent()

    fun addingRules(to: String, isSwiss: Boolean): String =
        if (isSwiss) to + "\n\n" + modelInstruction else to

    fun apply(text: String): String {
        var result = text
            .replace("ß", "ss")
            .replace("ẞ", "SS")
        if (isClearlyNotGerman(result)) return result
        result = regroupingNumbers(result)
        result = withDecimalPointInAmounts(result)
        result = groupingPlainAmounts(result)
        result = withGuillemets(result)
        return result
    }

    // Language

    /**
     * Short texts and numbers alone say too little about their language; they count as German.
     * [LanguageGuess] stands in for Apple's `NLLanguageRecognizer`.
     */
    private fun isClearlyNotGerman(text: String): Boolean {
        if (graphemeCount(text) < 24) return false
        val language = LanguageGuess.dominant(text) ?: return false
        if (language == LanguageGuess.Language.GERMAN) return false
        return (LanguageGuess.hypotheses(text)[language] ?: 0.0) >= 0.8
    }

    /** Swift's `String.count`: user-perceived characters, not UTF-16 units. */
    private fun graphemeCount(text: String): Int {
        val iterator = BreakIterator.getCharacterInstance(Locale.ROOT)
        iterator.setText(text)
        var count = 0
        while (iterator.next() != BreakIterator.DONE) count++
        return count
    }

    // Numbers

    /** The Swiss thousands separator, the typographic apostrophe. */
    const val groupSeparator = "’"

    /**
     * All patterns go through `UnicodeRegex` so that `\b`, `\d` and `\s` are Unicode-aware like ICU's in
     * `NSRegularExpression`; Java's defaults are ASCII-only.
     */
    private fun regex(pattern: String, vararg options: RegexOption) = UnicodeRegex(pattern, options.toSet())

    /**
     * "1.250.000", "12 500" with fixed spaces, or "12'500" with the straight apostrophe some
     * models write. Not a version ("2.100.3"), a number with a leading zero
     * ("044.668.18.00"), or one that goes on in digits.
     */
    private val groupedNumber =
        regex("""(?<![\d.,'’])[1-9]\d{0,2}(?:[.'\x{00A0}\x{202F}]\d{3})+(?![\d'’]|\.\d)""")

    /** Words after which a number is an account, customer or reference number, not an amount. */
    private val identifierBefore =
        regex("""(?i)\b(?:konto\p{L}*|iban|ahv|nr|\p{L}*nummer|referenz\p{L}*)\b[.:#\s-]{0,4}$""")

    private const val currencyBefore = """(?<!\p{L})(?:CHF|SFr\.|Fr\.|EUR|Euro|USD|GBP|€|\$|£)\s?"""
    private const val currencyAfter = """\s?(?:CHF|Fr\.|Franken|EUR|Euro|USD|Dollar|GBP|€|\$|£)(?!\p{L})"""
    private const val integerPart = """(?:[1-9]\d{0,2}(?:’\d{3})+|\d+)"""

    /**
     * Dots and fixed spaces in numbers become apostrophes from five digits on; a
     * four-digit number is written without a separator ("1.000" becomes "1000").
     */
    fun regroupingNumbers(text: String): String =
        replacingMatches(groupedNumber, text) { match, before ->
            if (identifierBefore.containsMatchIn(before)) null else grouped(match.filter { it.isDigit() })
        }

    /**
     * "CHF 23,50" and "23,50 Franken" become "CHF 23.50" and "23.50 Franken", in any
     * currency. Fractions of a Rappen or Cent ("0,13 Rappen") and amounts in millions
     * ("4,16 Mio. CHF") keep their comma, as the Federal Chancellery writes them.
     */
    fun withDecimalPointInAmounts(text: String): String {
        val before = regex(
            "($currencyBefore)($integerPart),(\\d{2}(?!\\d)|–)(?!\\s?(?:Mio|Millionen|Mrd|Milliarden))",
        )
        val after = regex("(?<![\\d.,’])($integerPart),(\\d{2})(?=$currencyAfter)")
        val pointBefore = before.replace(text, "$1$2.$3")
        return after.replace(pointBefore, "$1.$2")
    }

    /**
     * An amount of five or more digits written without separators or with plain spaces:
     * "CHF 12500", "12500 Franken", "1 250 000 Euro". Without a currency a long number is
     * more often a postcode, a phone or an account number, so it stays.
     */
    fun groupingPlainAmounts(text: String): String {
        val digits = "(?:[1-9]\\d{0,2}(?: \\d{3})+|\\d{5,})"
        val before = regex("(?<=$currencyBefore)$digits(?![\\d’'])")
        val after = regex("(?<![\\d.,’'])$digits(?=(?:\\.(?:\\d{2}|–))?$currencyAfter)")
        val groupedBefore = replacingMatches(before, text) { match, _ -> grouped(match.filter { it.isDigit() }) }
        return replacingMatches(after, groupedBefore) { match, _ -> grouped(match.filter { it.isDigit() }) }
    }

    /** Five or more digits in groups of three from the right; up to four stay together. */
    private fun grouped(digits: String): String {
        if (digits.length <= 4) return digits
        val groups = ArrayDeque<String>()
        var end = digits.length
        while (end > 0) {
            val start = maxOf(0, end - 3)
            groups.addFirst(digits.substring(start, end))
            end = start
        }
        return groups.joinToString(groupSeparator)
    }

    // Quotation marks

    private val quotationRules: List<Pair<Regex, String>> = listOf(
        // German „…“ and ‚…‘.
        regex("„([^„“”\\n]*)[“”]") to "«$1»",
        regex("‚([^‚‘’\\n]*)[‘’]") to "‹$1›",
        // English “…”, which language models like to write.
        regex("“([^“”\\n]*)”") to "«$1»",
        // Straight "…" only as a pair around words, so 27" or a lone mark stays.
        regex("""(^|[\s(\[–—-])"([^"\n]+?)"(?=$|[\s.,;:!?)\]–—-])""", RegexOption.MULTILINE) to "$1«$2»",
    )

    fun withGuillemets(text: String): String =
        quotationRules.fold(text) { result, (expression, template) -> expression.replace(result, template) }

    // Helpers

    /** Replaces each match with `transform(match, text before it)`; null keeps the match. */
    private fun replacingMatches(
        expression: Regex,
        text: String,
        transform: (String, String) -> String?,
    ): String {
        val result = StringBuilder(text)
        // From the end, so earlier ranges stay valid.
        for (match in expression.findAll(text).toList().asReversed()) {
            val range = match.range
            val before = result.substring(0, range.first).takeLast(30)
            val replacement = transform(match.value, before) ?: continue
            result.replace(range.first, range.last + 1, replacement)
        }
        return result.toString()
    }
}

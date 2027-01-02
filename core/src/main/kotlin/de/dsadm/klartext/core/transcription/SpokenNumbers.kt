package de.dsadm.klartext.core.transcription

import de.dsadm.klartext.core.UnicodeRegex

import java.text.Normalizer

/**
 * Writes spoken German numbers as digits, but only where that is safe. Speech recognition
 * sometimes puts down what was said ("zwölftausendfünfhundert Franken"), and the Swiss
 * spelling can only group digits ("12’500 Franken"). Plain string code, German only.
 *
 * What becomes digits:
 * - compound number words with hundert or tausend ("dreihundertzwanzig" -> "320",
 *   "zwölftausendfünfhundert" -> "12500", "neunzehnhundertneunundachtzig" -> "1989"), also
 *   when the recognizer split them at a magnitude ("zwölf tausend fünfhundert");
 * - Million and Milliarde with their multiplier. An exact multiple keeps the word, because
 *   that is how it is read and written: "zwei Millionen" -> "2 Millionen", "eine Milliarde"
 *   -> "1 Milliarde", "zweihundert Millionen" -> "200 Millionen". With anything after it, the
 *   digits are written in full: "zwei Millionen dreihunderttausend" -> "2300000";
 * - any number word directly before a unit or currency ("zwanzig Euro" -> "20 Euro",
 *   "fünf Prozent" -> "5 Prozent", "ein Kilometer" -> "1 Kilometer"), also after a currency
 *   code or sign ("CHF zwanzig" -> "CHF 20");
 * - decimals with a unit or a Million after them ("drei Komma fünf Prozent" ->
 *   "3,5 Prozent", "zwei Komma fünf Millionen" -> "2,5 Millionen");
 * - a number next to a converted one in a range ("zwanzig bis dreissig Euro" ->
 *   "20 bis 30 Euro", "zwischen fünf und zehn Prozent" -> "zwischen 5 und 10 Prozent").
 *
 * What stays: small numbers on their own ("zwei Personen", "zehn Minuten", "eins", "ein
 * Haus"), a lone "hundert" or "tausend" without a unit ("tausend Dank"), ordinals and
 * adverbs ("zweihundertste", "zweimal", "hunderte"), times ("zwölf Uhr"), anything glued
 * to a hyphen, slash, at sign or dot ("Zwanzig-Euro-Schein", addresses), and "zwei Euro
 * fünfzig" or "ein Meter achtzig", where the number after the unit belongs to it. The
 * Swiss grouping (12’500) is not done here but by `SwissSpelling`, which runs afterwards.
 *
 * Offsets are UTF-16 indices, as `NSString` offsets are in the Swift original.
 */
object SpokenNumbers {
    fun format(text: String, language: String): String {
        if (!language.lowercase().startsWith("de")) return text
        return Scanner(decimalsInDigits(text)).run()
    }

    // Vocabulary (declared before the regex below, which reads `unitWords` during init)

    private val units: List<Pair<String, Int>> = listOf(
        "ein" to 1, "zwei" to 2, "drei" to 3, "vier" to 4, "fünf" to 5,
        "sechs" to 6, "sieben" to 7, "acht" to 8, "neun" to 9,
    )
    private val teens: Map<String, Int> = mapOf(
        "zehn" to 10, "elf" to 11, "zwölf" to 12, "dreizehn" to 13, "vierzehn" to 14, "fünfzehn" to 15,
        "sechzehn" to 16, "siebzehn" to 17, "achtzehn" to 18, "neunzehn" to 19,
    )
    private val tens: List<Pair<String, Int>> = listOf(
        "zwanzig" to 20, "dreißig" to 30, "dreissig" to 30, "vierzig" to 40, "fünfzig" to 50,
        "sechzig" to 60, "siebzig" to 70, "achtzig" to 80, "neunzig" to 90,
    )

    /**
     * 1 to 99 as one word: "fünf", "zwölf", "zwanzig", "einundzwanzig". "ein" is only here
     * because "einhundert" and "einundzwanzig" need it; alone it stays an article.
     */
    private val below100: Map<String, Int> = buildMap {
        put("eins", 1)
        for ((word, value) in units) put(word, value)
        for ((word, value) in teens) put(word, value)
        for ((word, value) in tens) put(word, value)
        for ((unit, u) in units) {
            for ((ten, t) in tens) put(unit + "und" + ten, u + t)
        }
    }

    /** 1 to 99 for one lowercase number word ("fünf", "dreißig", "fünfundvierzig"), else null. */
    internal fun below100(word: String): Int? = below100[word]

    /** Digits after "Komma". */
    private val digitWords: Map<String, Char> = mapOf(
        "null" to '0', "eins" to '1', "zwei" to '2', "drei" to '3', "vier" to '4',
        "fünf" to '5', "sechs" to '6', "sieben" to '7', "acht" to '8', "neun" to '9',
    )

    private val articles: Set<String> = setOf("ein", "eine", "einen")

    /** Before Million and Milliarde, where "mit einer Million" is a count as well. */
    private val scaleArticles: Set<String> = setOf("ein", "eine", "einen", "einem", "einer")

    /**
     * Words after which a number is a measure or an amount. Times ("Uhr", "Minuten"),
     * counts ("Personen", "Stück", "Mal") and the like are not on it: "zwei Personen" stays.
     */
    private val unitWords: Set<String> = setOf(
        "euro", "cent", "cents", "franken", "rappen", "dollar", "dollars", "chf", "eur", "usd", "gbp",
        "prozent", "prozentpunkt", "prozentpunkte", "prozentpunkten", "promille",
        "kilometer", "kilometern", "meter", "metern", "zentimeter", "zentimetern", "millimeter",
        "millimetern", "dezimeter", "quadratmeter", "quadratmetern", "kubikmeter", "kubikmetern",
        "hektar", "km", "cm", "mm",
        "kilogramm", "gramm", "kilo", "kilos", "milligramm", "tonnen", "kg",
        "liter", "litern", "milliliter", "millilitern", "ml",
        "grad", "watt", "kilowatt", "megawatt", "kilowattstunden", "hertz", "megahertz", "gigahertz",
        "kilobyte", "megabyte", "gigabyte", "terabyte", "mb", "gb", "tb",
    )

    /**
     * "3, 5 Prozent" and "3 Komma 5 Prozent" (a recognizer that writes the digits but not the
     * decimal comma) -> "3,5 Prozent". One digit after the comma, a unit right behind it,
     * and not the item of a list ("3, 5, 7 Prozent").
     *
     * `UnicodeRegex` makes `\d` Unicode-aware like ICU's; `(?iu)` is ICU's Unicode case folding.
     */
    private val digitDecimal: Regex = run {
        val unitAlternatives = unitWords.sortedByDescending { it.length }.joinToString("|")
        UnicodeRegex(
            """(?iu)(?<![\d.,’'\p{L}/@-])(?<!\d, )(\d{1,3})(?:, Komma,? | Komma,? |, )(\d)(?=(?: ?%| (?:""" +
                unitAlternatives + """))(?![\p{L}\d-]))""",
        )
    }

    private fun decimalsInDigits(text: String): String = digitDecimal.replace(text, "$1,$2")

    // Number words

    private data class Compound(
        val value: Int,
        val hasMagnitude: Boolean,
        /** "hundert" or "tausend" alone, without a multiplier. */
        val isBare: Boolean,
    )

    /** 1 to 999, or with `years` up to 9999 ("neunzehnhundert"). */
    private fun hundreds(word: String, years: Boolean): Int? {
        if (word.isEmpty()) return null
        below100[word]?.let { return it }
        val marker = word.indexOf("hundert")
        if (marker < 0) return null
        val left = word.substring(0, marker)
        val right = word.substring(marker + "hundert".length)
        var multiplier = 1
        if (left.isNotEmpty()) {
            val m = below100[left] ?: return null
            if (m > (if (years) 99 else 9)) return null
            multiplier = m
        }
        var rest = 0
        if (right.isNotEmpty()) {
            if (right.contains("hundert")) return null
            rest = below100[right] ?: return null
        }
        return multiplier * 100 + rest
    }

    /**
     * A whole word that is a number below a million. Null for anything else, so "hunderte",
     * "tausendfach", "zweihundertste" and "dreitausender" never match.
     */
    private fun compound(word: String): Compound? {
        below100[word]?.let { return Compound(value = it, hasMagnitude = false, isBare = false) }
        val marker = word.indexOf("tausend")
        if (marker >= 0) {
            val left = word.substring(0, marker)
            val right = word.substring(marker + "tausend".length)
            if (right.contains("tausend")) return null
            var multiplier = 1
            if (left.isNotEmpty()) multiplier = hundreds(left, years = false) ?: return null
            var rest = 0
            if (right.isNotEmpty()) rest = hundreds(right, years = false) ?: return null
            return Compound(
                value = multiplier * 1000 + rest,
                hasMagnitude = true,
                isBare = left.isEmpty() && right.isEmpty(),
            )
        }
        if (word.contains("hundert")) {
            val value = hundreds(word, years = true) ?: return null
            return Compound(value = value, hasMagnitude = true, isBare = word == "hundert")
        }
        return null
    }

    // Scanning

    /** A word and its UTF-16 range `[start, end)` in the text. */
    private data class Token(val start: Int, val end: Int, val word: String)

    /** A run of number words and what it is worth. */
    private data class Group(
        val value: Int,
        val last: Int,
        val hasMagnitude: Boolean,
        val isBare: Boolean,
        val isArticle: Boolean,
    )

    private data class Phrase(
        val first: Int,
        val last: Int,
        val replacement: String,
        var converts: Boolean,
        /** A decimal we could not read: nothing in it is converted. */
        val isBlocked: Boolean = false,
    )

    private val wordPattern = Regex("""[\p{L}\p{M}]+""")

    private val currencyBeforePattern = UnicodeRegex("""(?:^|[\s(„"«])(?:CHF|EUR|USD|GBP|SFr\.|Fr\.|€|\$|£) ?$""")

    private class Scanner(val text: String) {
        private val tokens: List<Token> = wordPattern.findAll(text).map {
            Token(
                start = it.range.first,
                end = it.range.last + 1,
                word = Normalizer.normalize(it.value, Normalizer.Form.NFC).lowercase(),
            )
        }.toList()

        // Run

        fun run(): String {
            if (tokens.isEmpty()) return text
            val phrases = mutableListOf<Phrase>()
            var i = 0
            while (i < tokens.size) {
                val phrase = phrase(i)
                if (phrase != null) {
                    phrases.add(phrase)
                    i = phrase.last + 1
                } else {
                    i += 1
                }
            }
            if (phrases.isEmpty()) return text
            // A number next to a converted one in a range is written the same way.
            for (k in phrases.size - 2 downTo 0) {
                if (phrases[k].converts || phrases[k].isBlocked || !phrases[k + 1].converts) continue
                if (isRange(phrases[k], phrases[k + 1])) phrases[k].converts = true
            }
            val result = StringBuilder(text)
            for (p in phrases.asReversed()) {
                if (!p.converts) continue
                val start = tokens[p.first].start
                val end = tokens[p.last].end
                if (!standsAlone(start, end)) continue
                result.replace(start, end, p.replacement)
            }
            return result.toString()
        }

        /** "zwanzig bis dreissig Euro", "zwischen fünf und zehn Prozent". */
        private fun isRange(left: Phrase, right: Phrase): Boolean {
            if (right.isBlocked || left.last + 2 != right.first || !joined(left.last) || !joined(left.last + 1)) {
                return false
            }
            return when (tokens[left.last + 1].word) {
                "bis" -> true
                "und" -> left.first > 0 && joined(left.first - 1) && tokens[left.first - 1].word == "zwischen"
                else -> false
            }
        }

        // Phrases

        private fun phrase(i: Int): Phrase? = decimalPhrase(i) ?: wholePhrase(i)

        /**
         * "drei Komma fünf Prozent" -> "3,5 Prozent". Only with a unit or a Million after
         * it; anything else ("drei Komma fünfzig") is left exactly as it was said.
         *
         * Parakeet writes the spoken "Komma" as a punctuation comma: "Drei, fünf Prozent."
         * That shape counts as well, but only when a single digit word follows the comma and
         * a unit directly after it, and never inside a list ("drei, fünf, sieben Prozent").
         */
        private fun decimalPhrase(i: Int): Phrase? {
            val whole = group(i, maxValue = 999_999) ?: return null
            if (whole.isArticle || whole.last + 1 >= tokens.size) return null
            val after = whole.last + 1
            val gap = gapText(whole.last)
            val first: Int
            if (tokens[after].word == "komma" && (gap == " " || gap == ", ")) {
                // "Komma" spoken, with or without a comma around it.
                // Nothing after it ("dreihundert Komma"): not ours either.
                if (after + 1 >= tokens.size) {
                    return Phrase(first = i, last = after, replacement = "", converts = false, isBlocked = true)
                }
                if (gapText(after) != " " && gapText(after) != ", ") return null
                first = after + 1
            } else if (gap == ", " && whole.value <= 999 &&
                digitWords[tokens[after].word] != null && !continuesList(i)
            ) {
                // "Drei, fünf Prozent": the comma is the "Komma".
                val digit = digitWords[tokens[after].word] ?: return null
                if (!(unitFollows(after) || symbolFollows(after))) return null
                return phrase(i, after, "${whole.value},$digit")
            } else {
                return null
            }
            val digits = StringBuilder()
            var j = first
            while (j < tokens.size && (j == first || joined(j - 1))) {
                val digit = digitWords[tokens[j].word] ?: break
                digits.append(digit)
                j += 1
            }
            fun blocked(through: Int) =
                Phrase(first = i, last = through, replacement = "", converts = false, isBlocked = true)
            if (digits.isEmpty()) {
                // "Komma" followed by another number ("drei Komma fünfzig"): not ours.
                val other = group(first, maxValue = 999_999)
                if (other != null) return blocked(through = other.last)
                return blocked(through = whole.last + 1)
            }
            val number = "${whole.value},$digits"
            if (j < tokens.size && joined(j - 1)) {
                val word = tokens[j].word
                if (word == "millionen" || word == "million") return phrase(i, j, "$number Millionen")
                if (word == "milliarden" || word == "milliarde") return phrase(i, j, "$number Milliarden")
            }
            if (unitFollows(j - 1) || symbolFollows(j - 1)) {
                return phrase(i, j - 1, number)
            }
            return blocked(through = j - 1)
        }

        /**
         * The number at token `i` is the next item of a list: "drei, fünf, sieben Prozent",
         * "3, 5, 7 Prozent".
         */
        private fun continuesList(i: Int): Boolean {
            val start = tokens[i].start
            if (start < 2 || text.substring(start - 2, start) != ", ") return false
            if (start >= 3 && isDigit(text[start - 3])) return true
            if (i <= 0 || tokens[i - 1].end != start - 2) return false
            val word = tokens[i - 1].word
            return compound(word) != null || word in articles || word == "null"
        }

        /** The text between token `k` and `k + 1`. */
        private fun gapText(k: Int): String = text.substring(tokens[k].end, tokens[k + 1].start)

        private fun phrase(first: Int, last: Int, replacement: String) =
            Phrase(first = first, last = last, replacement = replacement, converts = true)

        private fun wholePhrase(i: Int): Phrase? {
            // Million and Milliarde with their multiplier, then what is left.
            var index = i
            // Long: up to 999 Milliarden plus the rest exceed Int.
            var total = 0L
            val scales = mutableListOf<Pair<Int, String>>()
            for ((single, plural, factor) in listOf(
                Triple("Milliarde", "Milliarden", 1_000_000_000L),
                Triple("Million", "Millionen", 1_000_000L),
            )) {
                if (index >= tokens.size) continue
                val multiplier = group(index, maxValue = 999, articles = scaleArticles) ?: continue
                val word = if (multiplier.value == 1) single else plural
                if (multiplier.value < 1 || multiplier.last + 1 >= tokens.size || !joined(multiplier.last) ||
                    tokens[multiplier.last + 1].word != word.lowercase()
                ) {
                    continue
                }
                total += multiplier.value * factor
                scales.add(multiplier.value to word)
                index = multiplier.last + 2
            }
            if (scales.isNotEmpty()) {
                var last = index - 1
                var exact = true
                if (index < tokens.size && joined(index - 1)) {
                    val rest = group(index, maxValue = 999_999)
                    if (rest != null && rest.hasMagnitude && !rest.isArticle) {
                        total += rest.value
                        last = rest.last
                        exact = false
                    }
                }
                val replacement = if (exact && scales.size == 1) {
                    "${scales[0].first} ${scales[0].second}"
                } else {
                    total.toString()
                }
                return Phrase(first = i, last = last, replacement = replacement, converts = true)
            }
            val number = group(i, maxValue = 999_999) ?: return null
            val alone = number.hasMagnitude && !number.isBare
            val measured = unitFollows(number.last) || symbolFollows(number.last) ||
                (!number.isArticle && currencyPrecedes(i))
            // "ein" and "eine" are articles unless a unit follows; a bare "hundert" or
            // "tausend" is often a manner of speaking ("tausend Dank").
            val converts = if (number.isArticle) measured else (alone || measured)
            return Phrase(first = i, last = number.last, replacement = number.value.toString(), converts = converts)
        }

        /** The longest run of number words from `i`: one word, or words split at a magnitude. */
        private fun group(i: Int, maxValue: Int, articles: Set<String> = SpokenNumbers.articles): Group? {
            if (i >= tokens.size) return null
            val first = tokens[i].word
            if (first == "null") {
                return Group(value = 0, last = i, hasMagnitude = false, isBare = false, isArticle = false)
            }
            var current = first
            var parsed: Compound = compound(first)
                ?: return if (first in articles) {
                    Group(value = 1, last = i, hasMagnitude = false, isBare = false, isArticle = true)
                } else {
                    null
                }
            var last = i
            while (last + 1 < tokens.size && joined(last)) {
                val next = compound(tokens[last + 1].word) ?: break
                val word = tokens[last + 1].word
                val endsOnMagnitude = current.endsWith("hundert") || current.endsWith("tausend")
                val startsOnMagnitude = word.startsWith("hundert") || word.startsWith("tausend")
                // Split at a magnitude only: "drei hundert", "zwölftausend fünfhundert", but
                // never "fünf zehn" or "zwei drei". A single digit belongs to it only before a
                // unit: "zweihundert fünf Euro", but not "zwölftausend fünf Leute".
                val boundary = if (endsOnMagnitude) {
                    startsOnMagnitude || next.hasMagnitude || next.value >= 10 || unitWordAfter(last + 1) || symbolFollows(last + 1)
                } else {
                    startsOnMagnitude
                }
                if (!boundary) break
                val together = compound(current + word) ?: break
                current += word
                parsed = together
                last += 1
            }
            if (parsed.value > maxValue) return null
            return Group(
                value = parsed.value, last = last, hasMagnitude = parsed.hasMagnitude, isBare = parsed.isBare,
                isArticle = last == i && first == "ein",
            )
        }

        // Units

        /**
         * A unit follows token `k` as the next word, not part of a longer compound, and
         * no number of its own follows it ("zwei Euro fünfzig", "ein Meter achtzig").
         */
        private fun unitFollows(k: Int): Boolean {
            if (!unitWordAfter(k)) return false
            val u = k + 1
            if (u + 1 < tokens.size && joined(u)) {
                val next = group(u + 1, maxValue = 999_999)
                if (next != null && !next.isArticle) return false
            }
            return true
        }

        /** A unit is the next word after token `k`, not part of a longer compound. */
        private fun unitWordAfter(k: Int): Boolean {
            val u = k + 1
            if (u >= tokens.size || !joined(k) || tokens[u].word !in unitWords) return false
            val end = tokens[u].end
            return !(end + 1 < text.length && text[end] == '-' && isLetter(text[end + 1]))
        }

        /** "zwanzig %", "dreissig €". */
        private fun symbolFollows(k: Int): Boolean {
            var position = tokens[k].end
            if (position < text.length && text[position] == ' ') position += 1
            if (position >= text.length) return false
            return text[position] in "%€$£"
        }

        /** "CHF zwanzig", "€ zwanzig". */
        private fun currencyPrecedes(i: Int): Boolean {
            val location = tokens[i].start
            val prefix = text.substring(maxOf(0, location - 8), location)
            return currencyBeforePattern.containsMatchIn(prefix)
        }

        // Boundaries

        /** Token k and k + 1 are separated by one space. */
        private fun joined(k: Int): Boolean {
            if (k < 0 || k + 1 >= tokens.size) return false
            val end = tokens[k].end
            return tokens[k + 1].start == end + 1 && text[end] == ' '
        }

        /** Foundation's `CharacterSet.letters`: letters and marks; a lone surrogate is none. */
        private fun isLetter(unit: Char): Boolean {
            if (unit.isSurrogate()) return false
            return unit.isLetter() || when (Character.getType(unit).toByte()) {
                Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK -> true
                else -> false
            }
        }

        private fun isDigit(unit: Char): Boolean = unit in '0'..'9'

        /**
         * Not glued to a hyphen, slash, at sign, dot or digit: "Zwanzig-Euro-Schein",
         * "tausend@firma.de", "www.zwanzig.de", "tausend/zwanzig".
         */
        private fun standsAlone(start: Int, end: Int): Boolean {
            if (start > 0) {
                val before = text[start - 1]
                if (isDigit(before) || isLetter(before)) return false
                if (before in "-@._/\\#'’") return false
            }
            if (end < text.length) {
                val after = text[end]
                if (isDigit(after)) return false
                if (after in "-@_/\\") return false
                if (after == '.' && end + 1 < text.length) {
                    val next = text[end + 1]
                    if (isLetter(next) || isDigit(next)) return false
                }
            }
            return true
        }
    }
}

package de.dsadm.klartext.core.text

import de.dsadm.klartext.core.UnicodeRegex

import de.dsadm.klartext.core.support.SwissSpelling
import de.dsadm.klartext.core.transcription.SpokenEmailAddress
import de.dsadm.klartext.core.transcription.SpokenNumbers
import de.dsadm.klartext.core.transcription.SpokenTime
import java.text.BreakIterator
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Local cleanup of a raw transcript before it is pasted or handed to a language model.
 *
 * Order matters: hesitation sounds go first so they can never be read as part of a term,
 * then the user's fixed replacements, then dictated e-mail addresses are written as
 * addresses, then German times and number words are written as digits, then words that
 * clearly mean one of the user's custom terms get the user's spelling, and finally stutters
 * and stray punctuation are tidied. Everything runs on the device in plain string code and
 * only touches the words it changes; spacing and line breaks elsewhere stay exactly as
 * dictated.
 */
data class TranscriptPostProcessor(
    val customTerms: List<String> = emptyList(),
    val replacements: List<TermReplacement> = emptyList(),
    val correctCustomTerms: Boolean = true,
    val removeFillerWords: Boolean = true,
    val language: String = "de",
    /**
     * Minimum [termSimilarity] for a fuzzy term correction. On that scale the misheard
     * "Clawd" scores 0.82 against "Claude", while real words a dictionary might not know
     * stay below 0.67 ("glaube" and "Klause" against "Claude", "Kopie" 0.58 against
     * "Copper"); 0.74 sits in the middle of that gap. Exact matches (same letters) always
     * apply.
     */
    val correctionThreshold: Double = 0.74,
    /** Returns true when a single word is a correctly spelled dictionary word. */
    val isDictionaryWord: (String) -> Boolean = { false },
    /** Swiss spelling ("ss", 12’500, CHF 23.50, «…») as the very last step. */
    val swissSpelling: Boolean = false,
) {
    fun process(text: String): String {
        // One language for every step below: the setting, or with "Automatisch erkennen"
        // the language of this transcript. Resolved once, so no step can miss it.
        val language = resolvedLanguage(language, text)
        var result = text
        if (removeFillerWords) {
            result = Companion.removeFillerWords(result, language)
        }
        // Fixed rules first, so the fuzzy matcher sees the intended spelling.
        result = applyReplacements(replacements, result)
        // Addresses before the fuzzy matcher, which then leaves them alone: an address is
        // exact, a similar-sounding term would send the mail somewhere else.
        result = SpokenEmailAddress.format(result)
        // "16 Uhr 45" -> "16:45 Uhr", German only.
        result = SpokenTime.format(result, language = language)
        // "zwölftausendfünfhundert Franken" -> "12500 Franken", "zwanzig Euro" -> "20 Euro",
        // German only and before the Swiss grouping at the end.
        result = SpokenNumbers.format(result, language = language)
        if (correctCustomTerms) {
            result = applyCustomTerms(
                result,
                customTerms = customTerms,
                threshold = correctionThreshold,
                isDictionaryWord = isDictionaryWord,
            )
        }
        val normalized = normalize(result, capitalizeFirstLetterLike = text)
        return if (swissSpelling) SwissSpelling.apply(normalized) else normalized
    }

    companion object {
        // Replacements

        private val spokenWordSeparator = UnicodeRegex("""[\s\-]+""")

        /**
         * Case-insensitive, whole words only; spaces and hyphens between the spoken words
         * may vary ("n acht n", "N-acht-N"). Longer rules win over shorter overlapping ones.
         */
        fun applyReplacements(replacements: List<TermReplacement>, text: String): String {
            val rules = replacements
                .map { it.spoken.trim() to it.written }
                .filter { it.first.isNotEmpty() }
                .sortedByDescending { graphemes(it.first).size }
            if (rules.isEmpty()) return text

            var result = text
            for ((spoken, written) in rules) {
                val words = spoken.split(spokenWordSeparator).filter { it.isNotEmpty() }.map(::ignoringSharpS)
                if (words.isEmpty()) continue
                val pattern = UnicodeRegex.FLAG + """(?iu)(?<![\p{L}\p{N}])""" + words.joinToString("""[\s\-]+""") + """(?![\p{L}\p{N}])""" +
                    // The recognizer ends a dictation with a period. After a signature over several
                    // lines ("Gute Grüße\nAnna") or a written side with its own punctuation
                    // ("z. B.") that period is wrong, so it goes with the spoken words.
                    if (swallowsFinalPeriod(written)) """(?:\.(?=\s*\z))?""" else ""
                result = Regex(pattern).replace(result, Regex.escapeReplacement(written))
            }
            return result
        }

        /** The word as a pattern in which "ß" also matches "SS"; Java's case folding does not know that, ICU's does. */
        private fun ignoringSharpS(word: String): String =
            word.split('ß', 'ẞ').joinToString("(?:ß|ẞ|ss)") { Regex.escape(it) }

        /**
         * True when a period right after this written side, at the very end of a dictation,
         * would be wrong: the written side spans several lines or already ends in punctuation.
         */
        private fun swallowsFinalPeriod(written: String): Boolean {
            val characters = graphemes(written.trim { isWhitespace(it.code) })
            val last = characters.lastOrNull() ?: return false
            return characters.any(::isNewline) || last in setOf(".", "!", "?", "…", ":", ";", ",")
        }

        // Custom Terms

        /**
         * Recognizers split names ("Hub Spot"), spell digits out ("n acht n") and write what
         * they hear ("Clawd"). Up to three neighbouring words are tried as one candidate.
         */
        private const val maxWordsPerCandidate = 3

        /**
         * With fewer letters one changed sound already makes another word ("Jams" vs. "Jamf"),
         * so shorter words and terms are only corrected when the letters are the same.
         */
        private const val minimumFuzzyLength = 5

        /**
         * Gives every word or group of words that clearly means a custom term the term's
         * spelling. Candidates are scored with [termSimilarity]; the best ones win, and on a tie
         * the longer span. A fuzzy match never changes real dictionary words, so "Cloud" stays
         * "Cloud" next to the term "Claude". Punctuation and whitespace outside the replaced
         * words stay untouched.
         */
        fun applyCustomTerms(
            text: String,
            customTerms: List<String>,
            threshold: Double,
            isDictionaryWord: (String) -> Boolean = { false },
        ): String {
            val matcher = TermMatcher(customTerms)
            if (matcher.isEmpty) return text
            val tokens = tokenize(text)
            // E-mail addresses get no key, so no term ever replaces one.
            val keys = tokens.map { token ->
                val core = text.substring(token.coreStart, token.coreEnd)
                if (core.contains("@")) IntArray(0) else matchKey(core)
            }

            val candidates = mutableListOf<TermCandidate>()
            for (first in tokens.indices) {
                if (keys[first].isEmpty()) continue
                var key = IntArray(0)
                for (last in first until min(first + maxWordsPerCandidate, tokens.size)) {
                    if (last > first) {
                        // Punctuation or a line break between two words keeps them apart.
                        val previous = tokens[last - 1]
                        val current = tokens[last]
                        if (previous.hasTrailingPunctuation || current.hasLeadingPunctuation ||
                            current.followsLineBreak || keys[last].isEmpty()
                        ) {
                            break
                        }
                    }
                    key += keys[last]
                    val match = matcher.bestMatch(key, words = last - first + 1, minimumScore = threshold) ?: continue
                    if (!match.isExact && match.score < threshold) continue
                    candidates.add(TermCandidate(first, last, match))
                }
            }
            if (candidates.isEmpty()) return text

            candidates.sortWith(
                compareByDescending<TermCandidate> { it.match.score }
                    .thenByDescending { it.wordCount }
                    .thenBy { it.first },
            )

            val claimed = BooleanArray(tokens.size)
            val knownWords = HashMap<String, Boolean>()
            fun isKnown(word: String): Boolean = knownWords.getOrPut(word) { isDictionaryWord(word) }

            class Edit(val start: Int, val end: Int, val term: String)
            val edits = mutableListOf<Edit>()
            for (candidate in candidates) {
                val span = candidate.first..candidate.last
                if (span.any { claimed[it] }) continue
                // Every candidate taken here claims its words, even when it changes nothing (the
                // term is already right, or the words are real ones), so no weaker candidate
                // around it can swallow them ("Hab Spot an" after "Hab Spot" was kept).
                for (index in span) claimed[index] = true
                // Fuzzy matches only change unknown words. Several words count as known when
                // written as one they are a word ("Black Box") or when each of them is ("über
                // den"); same letters as the term ("Hub Spot") still join, being exact.
                if (!candidate.match.isExact) {
                    val words = span.map { text.substring(tokens[it].coreStart, tokens[it].coreEnd) }
                    if (isKnown(dictionaryForm(words)) || words.all(::isKnown)) continue
                }
                val start = tokens[candidate.first].coreStart
                val end = tokens[candidate.last].coreEnd
                var term = matcher.terms[candidate.match.term]
                if (!candidate.match.isExact) {
                    term += genitiveEnding(text.substring(start, end), correctedTo = term, score = candidate.match.score)
                }
                // NFC: Swift compares strings by canonical equivalence.
                if (nfc(text.substring(start, end)) != nfc(term)) {
                    edits.add(Edit(start, end, term))
                }
            }
            if (edits.isEmpty()) return text

            edits.sortBy { it.start }
            val result = StringBuilder()
            var position = 0
            for (edit in edits) {
                result.append(text, position, edit.start)
                result.append(edit.term)
                position = edit.end
            }
            result.append(text, position, text.length)
            return result.toString()
        }

        /**
         * The genitive ending ("s", or "'s" as written) that [words] carry on top of a misheard
         * [term], so "Reinholds" becomes "Reinholdts". It only shapes the correction of words
         * that already matched with [score], and is empty unless
         * - the term is written with a capital ("terraform" stays exactly as in the dictionary),
         * - the term takes an s: after s, ß, x, z and "ce" German only writes an apostrophe,
         * - the words are closer to the term without their s. Otherwise the s is more likely a
         *   misheard last sound ("Behrens" for "Behrendt").
         */
        private fun genitiveEnding(words: String, correctedTo: String, score: Double): String {
            val term = graphemes(correctedTo)
            if (!words.endsWith("s", ignoreCase = true) || term.none(::isUppercase) || !isLetter(term.last())) return ""
            val key = String(matchKey(correctedTo).map { it.toChar() }.toCharArray())
            if (key.isEmpty() || key.last() in "sxz" || key.endsWith("ce")) return ""
            val stem = words.dropLast(1).removeSuffix("'").let { if (it.length == words.length - 1) it.removeSuffix("’") else it }
            if (termSimilarity(stem, correctedTo) <= score) return ""
            return words.substring(stem.length).lowercase()
        }

        private fun nfc(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFC)

        /**
         * How surely [candidate] (one or more words) means [term], from 0 to 1.
         *
         * 1 means the same letters once case, umlaut spelling (ä/ae, ß/ss), spaces and
         * punctuation are ignored; digits in the term may also be spoken in German or English
         * ("n acht n", "n eight n" for "n8n"). Otherwise the score is the geometric mean of
         * two similarities, each `1 - edits / longer length`:
         * - spelling: Damerau-Levenshtein distance of the letters,
         * - sound: the same distance of the phonetic codes (`soundCode`).
         * The geometric mean needs both to agree: "Kobber" sounds like "Copper" (sound 1.0) but
         * half its letters differ (spelling 0.5), so it scores 0.71 instead of an average of 0.75.
         *
         * The score is 0 when fuzzy matching makes no sense: fewer than five letters, digits,
         * a different first sound (recognizers rarely miss it), the term plus an ending
         * ("Magnussens" is already right) or only the start of the term ("Magnus" is a name of
         * its own; one missing letter as in "Claud" is still allowed). Several words must also
         * start with the term's first letter: a split term keeps it, a word placed in front
         * ("in Hubspott") does not, even when that word starts with the same sound.
         */
        fun termSimilarity(candidate: String, term: String): Double {
            val words = splitOnWhitespace(candidate).size
            return TermMatcher(listOf(term)).bestMatch(matchKey(candidate), words, minimumScore = 0.0)?.score ?: 0.0
        }

        /** Similarity of the plain letters, 1 for "Müller" and "MUELLER". */
        fun spellingSimilarity(lhs: String, rhs: String): Double = similarity(matchKey(lhs), matchKey(rhs))

        /** Similarity of the phonetic codes, 1 for "Kopper" and "Copper". */
        fun soundSimilarity(lhs: String, rhs: String): Double =
            similarity(soundCode(matchKey(lhs)), soundCode(matchKey(rhs)))

        private fun similarity(lhs: IntArray, rhs: IntArray): Double {
            val length = max(lhs.size, rhs.size)
            if (length == 0) return 1.0
            return 1 - editDistance(lhs, rhs).toDouble() / length
        }

        private val germanDigitNames =
            listOf("null", "eins", "zwei", "drei", "vier", "fuenf", "sechs", "sieben", "acht", "neun")
        private val englishDigitNames =
            listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine")

        /**
         * The custom terms prepared once per call: every spelling a term may be dictated in,
         * a lookup for exact matches and the fuzzy spellings grouped by their first sound.
         */
        private class TermMatcher(rawTerms: List<String>) {
            class Spelling(val term: Int, val key: IntArray, val code: IntArray)

            class Match(val term: Int, val score: Double, val isExact: Boolean)

            val terms = mutableListOf<String>()
            private val exact = HashMap<List<Int>, Int>()
            private val fuzzyByFirstSound = HashMap<Int, MutableList<Spelling>>()

            val isEmpty: Boolean get() = terms.isEmpty()

            init {
                for (raw in rawTerms) {
                    val term = raw.trim()
                    val key = matchKey(term)
                    if (key.isEmpty() || terms.contains(term)) continue
                    val index = terms.size
                    terms.add(term)
                    for (spelling in spokenForms(key)) {
                        exact.putIfAbsent(spelling.asList(), index)
                        if (!allowsFuzzyMatch(spelling)) continue
                        val code = soundCode(spelling)
                        val firstSound = code.firstOrNull() ?: continue
                        fuzzyByFirstSound.getOrPut(firstSound) { mutableListOf() }
                            .add(Spelling(index, spelling, code))
                    }
                }
            }

            /**
             * The best term for a candidate key made of [words] words. Fuzzy scores below
             * [minimumScore] may be cut short and come back as null, so pass 0 to always get
             * the true score.
             */
            fun bestMatch(key: IntArray, words: Int, minimumScore: Double): Match? {
                if (key.isEmpty()) return null
                exact[key.asList()]?.let { return Match(it, 1.0, isExact = true) }
                if (!allowsFuzzyMatch(key)) return null
                val code = soundCode(key)
                val firstSound = code.firstOrNull() ?: return null
                val spellings = fuzzyByFirstSound[firstSound] ?: return null

                var best: Match? = null
                var bestLength = 0
                for (spelling in spellings) {
                    if (words != 1 && spelling.key.first() != key.first()) continue
                    val score = fuzzyScore(key, code, spelling.key, spelling.code, minimumScore)
                    if (score <= 0) continue
                    // Closest first; on a tie the longer term, then the one listed first.
                    val current = best
                    if (current != null &&
                        (score < current.score || (score == current.score && spelling.key.size <= bestLength))
                    ) {
                        continue
                    }
                    best = Match(spelling.term, score, isExact = false)
                    bestLength = spelling.key.size
                }
                return best
            }

            companion object {
                /**
                 * The key itself plus, when it contains digits, the digits spelled out in German
                 * and in English.
                 */
                private fun spokenForms(key: IntArray): List<IntArray> {
                    if (key.none(::isAsciiDigit)) return listOf(key)
                    val spelled = listOf(germanDigitNames, englishDigitNames).map { names ->
                        key.flatMap { value ->
                            if (isAsciiDigit(value)) names[value - 48].codePoints().toArray().asList() else listOf(value)
                        }.toIntArray()
                    }
                    return listOf(key) + spelled
                }
            }
        }

        private class TermCandidate(val first: Int, val last: Int, val match: TermMatcher.Match) {
            val wordCount: Int get() = last - first + 1
        }

        private fun isAsciiDigit(value: Int): Boolean = value in 48..57

        /** Digits are never fuzzy: "Web2" is not a misheard "Web3". */
        private fun allowsFuzzyMatch(key: IntArray): Boolean =
            key.size >= minimumFuzzyLength && key.none(::isAsciiDigit)

        /** See [termSimilarity]. Returns 0 as soon as the score cannot reach [minimumScore]. */
        private fun fuzzyScore(
            candidate: IntArray, candidateCode: IntArray,
            term: IntArray, termCode: IntArray,
            minimumScore: Double,
        ): Double {
            val firstSound = candidateCode.firstOrNull() ?: return 0.0
            if (firstSound != termCode.firstOrNull()) return 0.0

            // score = sqrt(spelling * sound), so each part must reach minimumScore² on its own.
            // Cheap bounds come first: this runs for every candidate and term.
            val needed = max(minimumScore, 0.0) * max(minimumScore, 0.0)
            val length = max(candidate.size, term.size)
            if (abs(candidate.size - term.size) > allowedEdits(length, needed)) return 0.0

            val codeLength = max(candidateCode.size, termCode.size)
            val soundLimit = allowedEdits(codeLength, needed)
            val soundEdits = editDistance(candidateCode, termCode, soundLimit)
            if (soundEdits > soundLimit || soundEdits >= codeLength) return 0.0
            val sound = 1 - soundEdits.toDouble() / codeLength

            val spellingLimit = allowedEdits(length, needed / sound)
            val spellingEdits = editDistance(candidate, term, spellingLimit)
            if (spellingEdits > spellingLimit || spellingEdits >= length) return 0.0
            val spelling = 1 - spellingEdits.toDouble() / length

            if (candidate.size > term.size && candidate.startsWith(term)) return 0.0
            if (term.size - candidate.size > 1 && term.startsWith(candidate)) return 0.0
            return sqrt(spelling * sound)
        }

        private fun IntArray.startsWith(prefix: IntArray): Boolean =
            prefix.size <= size && prefix.indices.all { this[it] == prefix[it] }

        /** Most edits a string of [length] may have and still reach [similarity]. */
        private fun allowedEdits(length: Int, similarity: Double): Int =
            max(floor((1 - similarity) * length + 1e-9).toInt(), 0)

        /** Several words written as one the way a dictionary expects ("Black Box" -> "Blackbox"). */
        private fun dictionaryForm(words: List<String>): String {
            val first = words.firstOrNull() ?: return ""
            return first + words.drop(1).joinToString("") { it.lowercase() }
        }

        // Spelling and Sound

        /**
         * Letters and digits only, lowercased, umlauts spelled out (ä -> ae, ß -> ss) and other
         * accents dropped, so "Müller", "MUELLER" and "Mül-ler" compare equal. Works on code
         * points, like the Swift original on Unicode scalars.
         */
        private fun matchKey(text: String): IntArray {
            val key = ArrayList<Int>(text.length)
            text.codePoints().forEach { scalar ->
                when (scalar) {
                    in 'a'.code..'z'.code, in '0'.code..'9'.code -> key.add(scalar)
                    in 'A'.code..'Z'.code -> key.add(scalar + 32)
                    'ä'.code, 'Ä'.code -> key += listOf(97, 101)
                    'ö'.code, 'Ö'.code -> key += listOf(111, 101)
                    'ü'.code, 'Ü'.code -> key += listOf(117, 101)
                    'ß'.code, 'ẞ'.code -> key += listOf(115, 115)
                    else -> {
                        if (scalar == 0x308 && key.lastOrNull() in listOf(97, 111, 117)) {
                            key.add(101) // a decomposed umlaut, "u" followed by a combining diaeresis
                        } else if (scalar >= 128 && Character.isAlphabetic(scalar)) {
                            val folded = Normalizer.normalize(String(Character.toChars(scalar)).lowercase(), Normalizer.Form.NFD)
                            folded.codePoints().filter(Character::isAlphabetic).forEach { key.add(it) }
                        }
                    }
                }
            }
            return key.toIntArray()
        }

        /**
         * Cologne phonetics: a sound code built for German names, so "Meier" and "Mayr" or
         * "Kopper" and "Copper" get the same code.
         */
        fun colognePhonetics(word: String): String = cologneCode(matchKey(word)).joinToString("")

        /**
         * The code the matcher compares: Cologne phonetics, except that a "w" after a vowel and
         * before a consonant or the end is read as part of the vowel. That is how English names
         * ("Shaw", "Brown") and recognizer spellings like "Clawd" sound, and northern German
         * names too ("Pankow"). Plain Cologne codes would hear an extra "v" there.
         */
        private fun soundCode(key: IntArray): IntArray {
            fun isVowel(letter: Int?) = letter != null && LetterSet.vowels.contains(letter)
            val letters = ArrayList<Int>(key.size)
            for ((index, letter) in key.withIndex()) {
                val next = if (index + 1 < key.size) key[index + 1] else null
                if (letter == 119 && isVowel(letters.lastOrNull()) && !isVowel(next)) continue // w
                letters.add(letter)
            }
            return cologneCode(letters.toIntArray())
        }

        /**
         * Letters map to digits by sound (vowels 0, b/p 1, d/t 2, f/v/w 3, g/k/q 4, l 5, m/n 6,
         * r 7, s/z 8; c, d, t, p and x depend on their neighbours, h is silent). Repeated digits
         * count once and vowels only at the start. Letters outside a-z and digits are skipped.
         * Umlauts arrive spelled out (ä -> ae), which only departs from the published rules for
         * a "c" right before an umlaut.
         */
        private fun cologneCode(key: IntArray): IntArray {
            val letters = key.filter { it in 97..122 }
            val code = ArrayList<Int>()
            var lastDigit: Int? = null
            fun emit(digit: Int) {
                if (digit != lastDigit && (digit != 0 || code.isEmpty())) code.add(digit)
                lastDigit = digit
            }

            for (index in letters.indices) {
                // 0 stands for "no letter" and is in none of the sets.
                val previous = if (index > 0) letters[index - 1] else 0
                val next = if (index + 1 < letters.size) letters[index + 1] else 0

                when (letters[index].toChar()) {
                    'a', 'e', 'i', 'j', 'o', 'u', 'y' -> emit(0)
                    'b' -> emit(1)
                    'p' -> emit(if (next == 104) 3 else 1) // h
                    'd', 't' -> emit(if (LetterSet.csz.contains(next)) 8 else 2)
                    'f', 'v', 'w' -> emit(3)
                    'g', 'k', 'q' -> emit(4)
                    'c' -> {
                        val hard = if (index == 0) {
                            LetterSet.ahkloqrux.contains(next)
                        } else {
                            !LetterSet.sz.contains(previous) && LetterSet.ahkoqux.contains(next)
                        }
                        emit(if (hard) 4 else 8)
                    }
                    'x' -> {
                        if (!LetterSet.ckq.contains(previous)) emit(4)
                        emit(8)
                    }
                    'l' -> emit(5)
                    'm', 'n' -> emit(6)
                    'r' -> emit(7)
                    's', 'z' -> emit(8)
                    else -> continue // h
                }
            }
            return code.toIntArray()
        }

        /** The neighbour sets of the Cologne rules as bit masks over a-z, cheap to test. */
        private class LetterSet(letters: String) {
            private val mask: Int = letters.fold(0) { mask, letter -> mask or (1 shl (letter.code - 97)) }

            fun contains(letter: Int): Boolean = letter in 97..122 && (mask shr (letter - 97)) and 1 == 1

            companion object {
                val vowels = LetterSet("aeiouy")
                val csz = LetterSet("csz")
                val sz = LetterSet("sz")
                val ckq = LetterSet("ckq")
                val ahkoqux = LetterSet("ahkoqux")
                val ahkloqrux = LetterSet("ahkloqrux")
            }
        }

        /**
         * Optimal string alignment distance (Damerau-Levenshtein): insertions, deletions,
         * substitutions and swaps of two neighbouring characters cost 1 each. Counts code points,
         * like the Swift original counts Unicode scalars.
         */
        fun editDistance(lhs: String, rhs: String): Int =
            editDistance(lhs.codePoints().toArray(), rhs.codePoints().toArray())

        /** Stops early and returns `limit + 1` once the distance is certain to exceed [limit]. */
        private fun editDistance(lhs: IntArray, rhs: IntArray, limit: Int = Int.MAX_VALUE): Int {
            if (lhs.isEmpty() || rhs.isEmpty()) return max(lhs.size, rhs.size)
            if (abs(lhs.size - rhs.size) > limit) return limit + 1

            // Three rows of the table in one buffer: two rows up (for swaps), previous, current.
            val width = rhs.size + 1
            val rows = IntArray(3 * width)
            var twoRowsUp = 0
            var previous = width
            var current = 2 * width
            for (j in 0 until width) rows[previous + j] = j
            for (i in 1..lhs.size) {
                rows[current] = i
                var rowMinimum = i
                for (j in 1 until width) {
                    val substitution = rows[previous + j - 1] + (if (lhs[i - 1] == rhs[j - 1]) 0 else 1)
                    var value = min(min(rows[previous + j] + 1, rows[current + j - 1] + 1), substitution)
                    if (i > 1 && j > 1 && lhs[i - 1] == rhs[j - 2] && lhs[i - 2] == rhs[j - 1]) {
                        value = min(value, rows[twoRowsUp + j - 2] + 1)
                    }
                    rows[current + j] = value
                    rowMinimum = min(rowMinimum, value)
                }
                if (rowMinimum > limit) return limit + 1
                val oldTwoRowsUp = twoRowsUp
                twoRowsUp = previous
                previous = current
                current = oldTwoRowsUp
            }
            return rows[previous + rhs.size]
        }

        // Filler Words

        /**
         * Hesitation sounds that are no word in any language, removed whatever the language.
         * They also cover German, whose remaining candidates are all real words: "um" (um 10 Uhr),
         * "eh" (das ist eh egal), "mhm" and "mh" (yes), "ah", "oh", "na" and "hä" (they carry
         * meaning). "ähem" is left out too, people write it on purpose.
         */
        private val fillerSounds = setOf("äh", "ähm", "äm", "öh", "öhm", "ehm", "uhm", "hm")

        /**
         * Sounds that are fillers in one language but words elsewhere: "um" is a German
         * preposition, "uh" an interjection in some languages. English "er" stays everywhere,
         * it is a German pronoun and "ER" a hospital ward; "eh" stays as in "nice, eh?".
         */
        private val fillerWordsByLanguage = mapOf("en" to setOf("uh", "um", "erm"))

        /**
         * The language setting that means "detect per transcript"; the app exposes it in the
         * transcription settings.
         */
        const val automaticLanguage = "auto"

        /**
         * The language code the language-dependent steps work with: the setting as given, or
         * for [automaticLanguage] "en" when the recognizer sees English, "de" otherwise. Only
         * these two have rules of their own, and on a short dictation the recognizer guesses
         * freely ("ok" comes back Polish), so everything else counts as German, like
         * `PromptLanguage` does for the mode instructions. [LanguageGuess] stands in for
         * Apple's `NLLanguageRecognizer`.
         */
        fun resolvedLanguage(language: String, text: String): String {
            val code = languageCode(language)
            if (code != automaticLanguage) return language
            return if (LanguageGuess.dominant(text) == LanguageGuess.Language.ENGLISH) "en" else "de"
        }

        private fun languageCode(language: String): String = language.lowercase().takeWhile { it.isLetter() }

        /**
         * Removes whole-word hesitation sounds, ignoring case and stretched letters ("Ähhm",
         * "HMMM"), together with a comma right after them. [normalize] tidies the rest.
         *
         * A filler that opened a sentence hands its capital to the next word: recognizers write
         * the word after "Ähm," in lowercase, so "hätte. Ähm, alle Achtung" would otherwise turn
         * into "hätte. alle Achtung". See [startsSentence] for what counts as a sentence start.
         */
        fun removeFillerWords(text: String, language: String): String {
            // Callers resolve "auto" via `resolvedLanguage`; this handles a direct call as well.
            val code = languageCode(resolvedLanguage(language, text))
            val fillers = fillerSounds + (fillerWordsByLanguage[code] ?: emptySet())

            val result = StringBuilder()
            var position = 0
            var removedAny = false
            var capitalizeNextWord = false
            for (token in tokenize(text)) {
                if (!token.hasCore) continue
                val word = text.substring(token.coreStart, token.coreEnd)
                val characters = graphemes(word)
                // NFC: Swift compares strings by canonical equivalence, so a decomposed "ä" counts.
                val isFiller = characters.all(::isLetter) &&
                    withoutRepeatedLetters(Normalizer.normalize(word.lowercase(), Normalizer.Form.NFC)) in fillers
                if (!isFiller) {
                    // "iPhone" or an address keeps its spelling.
                    if (capitalizeNextWord && isLowercase(characters.first()) &&
                        characters.drop(1).none(::isUppercase) && !word.contains("@")
                    ) {
                        result.append(text, position, token.coreStart).append(characters.first().uppercase())
                        position = token.coreStart + characters.first().length
                    }
                    capitalizeNextWord = false
                    continue
                }
                var end = token.coreEnd
                if (end < text.length && text[end] == ',') end++
                result.append(text, position, token.coreStart)
                // The line so far is enough: a line break starts a sentence anyway.
                val line = result.substring(max(result.lastIndexOf("\n"), 0))
                if (startsSentence(line, fillerIsCapitalized = isUppercase(characters.first()))) capitalizeNextWord = true
                // A filler that opened a line takes its space along, so the line starts with the word.
                if (graphemes(line).lastOrNull()?.let(::isNewline) == true) {
                    while (end < text.length && (text[end] == ' ' || text[end] == '\t')) end++
                }
                position = end
                removedAny = true
            }
            if (!removedAny) return text
            result.append(text, position, text.length)
            return result.toString()
        }

        /**
         * True when a filler right after [before] opened a sentence: after ".", "!" or "?", or at
         * the start of a line. Quotes and brackets around it do not matter. An ellipsis is a pause
         * inside the sentence, and a period after an abbreviation ("z. B.", "usw.", "z.B.") or a
         * number ("am 3.") ends none. At the very start of the text the filler's own case decides,
         * like [normalize] does for the first word, so a transcript in lowercase stays lowercase.
         */
        private fun startsSentence(before: String, fillerIsCapitalized: Boolean): Boolean {
            val rest = graphemes(before).toMutableList()
            while (rest.isNotEmpty() && (isWhitespace(rest.last()) || rest.last() in sentenceWrappers)) {
                if (isNewline(rest.last())) return true
                rest.removeAt(rest.lastIndex)
            }
            val last = rest.lastOrNull() ?: return fillerIsCapitalized
            if (last == "!" || last == "?") return true
            if (last != ".") return false
            rest.removeAt(rest.lastIndex)
            if (rest.lastOrNull() == ".") return false
            // The word before the period, without quotes or brackets in front ("war's", "(z").
            val word = rest.takeLastWhile { !isWhitespace(it) }.dropWhile { it in sentenceWrappers }
            val letters = word.filter { isLetter(it) || isNumber(it) }
            if (letters.isEmpty()) return true
            if (letters.size == 1 || letters.all(::isNumber) || "." in word) return false
            return word.joinToString("").lowercase() !in sentenceAbbreviations
        }

        /** Quotes and brackets that may stand between a sentence end and the next sentence. */
        private val sentenceWrappers =
            setOf("\"", "'", "„", "“", "”", "‚", "‘", "’", "«", "»", "‹", "›", "(", ")", "[", "]")

        /**
         * Abbreviations whose period ends no sentence. Single letters ("z. B.", "d. h.") and
         * forms with an inner period ("z.B.", "e.g.") are recognized without a list.
         */
        private val sentenceAbbreviations = setOf(
            "abs", "bspw", "bzw", "ca", "dr", "etc", "evtl", "exkl", "ff", "fr", "ggf", "hr", "inkl",
            "mio", "mr", "mrd", "mrs", "ms", "nr", "prof", "sog", "st", "str", "tel", "usw", "vgl", "vs", "zzgl",
        )

        private fun withoutRepeatedLetters(word: String): String {
            val result = mutableListOf<String>()
            for (character in graphemes(word)) {
                if (character != result.lastOrNull()) result.add(character)
            }
            return result.joinToString("")
        }

        // Normalization

        /**
         * "ich ich ich ich glaube" -> "ich glaube": three or more equal words in a row (case and
         * punctuation ignored) are a stutter. The first one stays with its case, the last one
         * hands over its punctuation. Two in a row are valid German ("das das"), and a sentence
         * end in between means deliberate repetition ("Nein. Nein. Nein."). Digits count, so
         * "Q1, Q2, Q3" is a list; a bare number is never a stutter.
         */
        fun collapseStutters(text: String): String {
            val tokens = tokenize(text)
            val words = tokens.map { token ->
                val characters = graphemes(text.substring(token.coreStart, token.coreEnd))
                if (characters.none(::isLetter)) "" else characters.filter { isLetter(it) || isNumber(it) }.joinToString("").lowercase()
            }

            val result = StringBuilder()
            var position = 0
            var collapsedAny = false
            var first = 0
            while (first < tokens.size) {
                var last = first
                while (words[first].isNotEmpty() && last + 1 < tokens.size && words[last + 1] == words[first] &&
                    !endsSentence(tokens[last], text)
                ) {
                    last++
                }
                if (last - first >= 2) {
                    result.append(text, position, tokens[first].coreEnd)
                    position = tokens[last].coreEnd
                    collapsedAny = true
                }
                first = last + 1
            }
            if (!collapsedAny) return text
            result.append(text, position, text.length)
            return result.toString()
        }

        private fun endsSentence(token: Token, text: String): Boolean {
            val trailing = text.substring(token.coreEnd, token.end)
            // An ellipsis is a pause inside the sentence, which is where stutters happen.
            if (trailing.endsWith("...") || trailing.endsWith("…")) return false
            return trailing.any { it in ".!?" }
        }

        private val spacesBeforePunctuation = Regex("""[ \t]+([,.])""")
        private val repeatedCommas = Regex(""",{2,}""")
        private val leadingPunctuation = Regex("""^[,. \t]+""")
        private val repeatedSpaces = Regex("""[ \t]{2,}""")

        fun normalize(text: String, capitalizeFirstLetterLike: String): String {
            var result = collapseStutters(text)
            // Remove orphaned punctuation left behind by filler removal (", , ok" -> ", ok").
            result = spacesBeforePunctuation.replace(result, "$1")
            result = repeatedCommas.replace(result, ",")
            result = leadingPunctuation.replace(result, "")
            result = repeatedSpaces.replace(result, " ")
            result = result.trim { it.isWhitespace() }

            // An e-mail address at the start stays lowercase.
            val firstWord = result.takeWhile { !it.isWhitespace() }
            val originalFirstLetter = graphemes(capitalizeFirstLetterLike).firstOrNull(::isLetter)
            val first = graphemes(result).firstOrNull()
            if (originalFirstLetter != null && isUppercase(originalFirstLetter) && !firstWord.contains("@") &&
                first != null && isLowercase(first)
            ) {
                result = first.uppercase() + result.substring(first.length)
            }
            return result
        }

        // Tokens

        /**
         * Text between whitespace, with the word inside it (`core`, first to last letter or
         * digit) kept apart from the punctuation around it, so edits never move a comma,
         * period or bracket. Offsets are UTF-16 indices into the text, always on grapheme
         * boundaries.
         */
        private class Token(
            val start: Int,
            val end: Int,
            /** Equal to [coreEnd] (empty) when the token has no letter or digit, like a lone dash. */
            val coreStart: Int,
            val coreEnd: Int,
            val followsLineBreak: Boolean,
        ) {
            val hasCore: Boolean get() = coreStart < coreEnd
            val hasLeadingPunctuation: Boolean get() = coreStart > start
            val hasTrailingPunctuation: Boolean get() = coreEnd < end
        }

        /** Works on graphemes, like Swift on `Character`s. */
        private fun tokenize(text: String): List<Token> {
            val boundaries = graphemeBoundaries(text)
            val count = boundaries.size - 1
            fun character(index: Int) = text.substring(boundaries[index], boundaries[index + 1])

            val tokens = mutableListOf<Token>()
            var index = 0
            var sawLineBreak = false
            while (index < count) {
                val character = character(index)
                if (isWhitespace(character)) {
                    sawLineBreak = sawLineBreak || isNewline(character)
                    index++
                    continue
                }
                val start = index
                var coreStart = -1
                var coreEnd = start
                while (index < count && !isWhitespace(character(index))) {
                    val current = character(index)
                    if (isLetter(current) || isNumber(current)) {
                        if (coreStart < 0) coreStart = index
                        coreEnd = index + 1
                    }
                    index++
                }
                if (coreStart < 0) coreStart = start
                tokens.add(Token(boundaries[start], boundaries[index], boundaries[coreStart], boundaries[coreEnd], sawLineBreak))
                sawLineBreak = false
            }
            return tokens
        }

        // Characters

        /** UTF-16 offsets of every grapheme boundary, including 0 and the text length. */
        private fun graphemeBoundaries(text: String): IntArray {
            val iterator = BreakIterator.getCharacterInstance(Locale.ROOT)
            iterator.setText(text)
            val boundaries = ArrayList<Int>(text.length + 1)
            var boundary = iterator.first()
            while (boundary != BreakIterator.DONE) {
                boundaries.add(boundary)
                boundary = iterator.next()
            }
            return boundaries.toIntArray()
        }

        /** Swift's `Character`s: user-perceived characters. */
        private fun graphemes(text: String): List<String> {
            val boundaries = graphemeBoundaries(text)
            return (0 until boundaries.size - 1).map { text.substring(boundaries[it], boundaries[it + 1]) }
        }

        // Swift's Character properties look at the first Unicode scalar.
        private fun isWhitespace(character: String): Boolean = isWhitespace(character.codePointAt(0))

        private val newlines = setOf(0x0A, 0x0B, 0x0C, 0x0D, 0x85, 0x2028, 0x2029)

        private fun isNewline(character: String): Boolean = character.codePointAt(0) in newlines

        private fun isLetter(character: String): Boolean = Character.isLetter(character.codePointAt(0))

        private fun isNumber(character: String): Boolean = when (Character.getType(character.codePointAt(0))) {
            Character.DECIMAL_DIGIT_NUMBER.toInt(), Character.LETTER_NUMBER.toInt(), Character.OTHER_NUMBER.toInt() -> true
            else -> false
        }

        private fun isUppercase(character: String): Boolean = Character.isUpperCase(character.codePointAt(0))

        private fun isLowercase(character: String): Boolean = Character.isLowerCase(character.codePointAt(0))

        /** Swift's `Character.isWhitespace`: the Unicode White_Space property. */
        private fun isWhitespace(codePoint: Int): Boolean =
            Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint)

        private fun splitOnWhitespace(text: String): List<String> {
            val words = mutableListOf<String>()
            val word = StringBuilder()
            text.codePoints().forEach { codePoint ->
                if (isWhitespace(codePoint)) {
                    if (word.isNotEmpty()) words.add(word.toString())
                    word.setLength(0)
                } else {
                    word.appendCodePoint(codePoint)
                }
            }
            if (word.isNotEmpty()) words.add(word.toString())
            return words
        }
    }
}

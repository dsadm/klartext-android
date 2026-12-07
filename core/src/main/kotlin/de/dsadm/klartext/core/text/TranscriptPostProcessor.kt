package de.dsadm.klartext.core.text

import java.text.Normalizer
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
    fun process(text: String): String = TODO()

    companion object {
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

        // Characters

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

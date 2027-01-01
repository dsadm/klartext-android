package de.dsadm.klartext.core.text

import java.text.BreakIterator
import java.text.Normalizer

/**
 * Fits a dictation into the text around the cursor: a space where words would touch, a
 * capital letter at a sentence start, a lowercase function word mid-sentence and no
 * period where the sentence goes on. Only the edges of the dictation change.
 *
 * Plain rules instead of the language model, so it also works for word-for-word dictation.
 *
 * Swift works on characters (grapheme clusters); this port splits strings into graphemes
 * wherever the Swift looks at single characters, so umlauts with combining marks, "\r\n"
 * and emoji count as one character like there.
 */
object InsertionFitter {
    /**
     * Leaves room to keep typing after a dictation at a known field end. [before] has to show
     * text: an app that reports an empty value for a field that has text looks the same as an
     * empty field, and guessing there puts a space into the middle of the text. Null means the
     * field could not be read.
     */
    fun appendingSpaceAtFieldEnd(text: String, before: String?, after: String?, hasSelection: Boolean): String {
        if (before == null || droppingInvisibleEnd(before).isEmpty() || after == null || after.isNotEmpty() || hasSelection) return text
        val last = graphemes(text).lastOrNull() ?: return text
        return if (last.isWhitespace()) text else "$text "
    }

    fun fit(text: String, before: String, after: String): String {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return text
        return fitVisible(trimmed, droppingInvisibleEnd(before), after.trimStart { it in invisibles })
    }

    private fun fitVisible(text: String, before: String, after: String): String {
        var result = text

        if (startsSentence(before)) {
            result = uppercasingFirstLetter(result)
        } else if (continuesSentence(before)) {
            result = lowercasingFunctionWord(result)
        }

        if (needsSpaceBefore(result, before)) {
            result = " $result"
        }

        val next = graphemes(after).firstOrNull()
        if (next != null) {
            if (hasPeriodAtEnd(result) && next.isOneOf(".,;:!?")) {
                result = result.dropLast(1)
            } else if (hasPeriodAtEnd(result) && sentenceContinues(after) && endsWithWord(result)) {
                result = result.dropLast(1)
            }
            if (next.isLetter() || next.isNumber() || next.isOneOf("„(")) {
                result += " "
            }
        }
        return result
    }

    // Invisible characters

    /**
     * Characters that take no room. One Markdown editor reports an empty line as U+200B, so the
     * text before the cursor there ends in "\n\u200B"; counted as a letter, it gave the
     * dictation a leading space.
     */
    private const val invisibles = "\u200B\u200C\u200D\u2060\uFEFF"

    private fun droppingInvisibleEnd(text: String): String = text.trimEnd { it in invisibles }

    // Sentence position

    /** Text before the cursor without trailing spaces; line breaks stay. */
    private fun trimmedBefore(before: String): List<String> {
        val characters = graphemes(before).toMutableList()
        while (characters.lastOrNull()?.let { it == " " || it == "\t" || it == " " } == true) {
            characters.removeAt(characters.lastIndex)
        }
        return characters
    }

    private fun startsSentence(before: String): Boolean {
        val last = trimmedBefore(before).lastOrNull() ?: return true
        return last.isNewline() || last.isOneOf(".!?…")
    }

    private fun continuesSentence(before: String): Boolean {
        val last = trimmedBefore(before).lastOrNull() ?: return false
        return last.isLetter() || last.isNumber() || last.isOneOf(",;-–")
    }

    /** The text after the cursor goes on with a lowercase word on the same line. */
    private fun sentenceContinues(after: String): Boolean {
        val first = graphemes(after).firstOrNull { it != " " && it != "\t" } ?: return false
        return first.isLetter() && first.isLowercase()
    }

    /** The last word has at least four letters, so "usw." or "z. B." keep their period. */
    private fun endsWithWord(text: String): Boolean {
        val body = graphemes(text).dropLast(1)
        val lastWord = body.asReversed().takeWhile { it.isLetter() }
        return lastWord.size >= 4 && body.lastOrNull()?.isLetter() == true
    }

    /** Swift's `hasSuffix(".")`: the last character is a bare period. */
    private fun hasPeriodAtEnd(text: String): Boolean = graphemes(text).lastOrNull() == "."

    // Spacing

    private fun needsSpaceBefore(text: String, before: String): Boolean {
        val characters = graphemes(before)
        val previous = characters.lastOrNull() ?: return false
        if (previous.isWhitespace()) return false
        val first = graphemes(text).firstOrNull() ?: return false
        if (first.isOneOf(",.;:!?)]}…")) return false
        if (previous.isOneOf("([{„‚@#_")) return false
        val beforePrevious = characters.getOrNull(characters.size - 2)
        val previousStandsAlone = beforePrevious == null || beforePrevious.isWhitespace() || beforePrevious.isOneOf("([{")
        // "gut - und" is a dash and wants a space, "E-" or "und/" join the next word.
        if (previous.isOneOf("-/–")) {
            return previousStandsAlone
        }
        // A straight or curly quote opens when nothing or a space comes before it.
        if (previous.isOneOf("\"'“‘«»")) {
            return !previousStandsAlone
        }
        return true
    }

    // Capitalization

    private fun uppercasingFirstLetter(text: String): String {
        val first = graphemes(text).firstOrNull() ?: return text
        if (!first.isLowercase()) return text
        return first.uppercase() + text.substring(first.length)
    }

    /**
     * "Und dann" becomes "und dann" after "Ich gehe heim". Nouns keep their capital,
     * and so do "Sie", "Ihr" and "I", whose meaning depends on it.
     */
    private fun lowercasingFunctionWord(text: String): String {
        val word = graphemes(text).takeWhile { it.isLetter() }
        val first = word.firstOrNull() ?: return text
        // Swift compares strings by canonical equivalence; NFC stands in for it.
        val lowercased = Normalizer.normalize(word.joinToString("").lowercase(), Normalizer.Form.NFC)
        if (!first.isUppercase() || !word.drop(1).all { it.isLowercase() } || lowercased !in functionWords) {
            return text
        }
        return first.lowercase() + text.substring(first.length)
    }

    val functionWords: Set<String> = setOf(
        // German
        "aber", "als", "also", "am", "an", "auch", "auf", "aus", "außerdem", "bei", "bin", "bis", "bitte",
        "da", "dabei", "dafür", "damit", "danach", "dann", "darum", "das", "dass", "dein", "deine", "dem",
        "den", "denn", "der", "des", "deshalb", "die", "dies", "diese", "diesem", "diesen", "dieser", "dieses",
        "doch", "du", "durch", "eigentlich", "ein", "eine", "einem", "einen", "einer", "eines", "er", "es",
        "etwa", "falls", "für", "gegen", "gerade", "gern", "gerne", "heute", "hier", "ich", "im", "in", "ins",
        "ist", "ja", "jetzt", "kein", "keine", "man", "mein", "meine", "mit", "nach", "natürlich", "nicht",
        "noch", "nun", "nur", "ob", "oder", "ohne", "schon", "sehr", "sind", "so", "sonst", "sowie", "statt",
        "trotzdem", "um", "und", "uns", "unser", "unsere", "unter", "vielleicht", "vom", "von", "vor", "war",
        "was", "weil", "wenn", "wer", "wie", "wir", "wo", "zu", "zum", "zur", "zwar",
        // English
        "a", "about", "after", "also", "and", "are", "as", "at", "be", "because", "but", "by", "for", "from",
        "if", "is", "it", "its", "just", "maybe", "my", "not", "of", "on", "or", "our", "than", "that", "the",
        "then", "there", "these", "they", "this", "those", "to", "we", "what", "when", "where", "which",
        "while", "who", "with", "you", "your",
    )

    // Swift `Character` stand-ins. A grapheme is a non-empty String; its properties follow
    // the first Unicode scalar, like Swift's `Character` properties do.

    private fun graphemes(text: String): List<String> {
        if (text.isEmpty()) return emptyList()
        val iterator = BreakIterator.getCharacterInstance()
        iterator.setText(text)
        val result = ArrayList<String>(text.length)
        var start = iterator.first()
        var end = iterator.next()
        while (end != BreakIterator.DONE) {
            result += text.substring(start, end)
            start = end
            end = iterator.next()
        }
        return result
    }

    private fun String.firstScalar(): Int = codePointAt(0)

    /** One of the single characters in [characters]. */
    private fun String.isOneOf(characters: String): Boolean = length == 1 && this[0] in characters

    private fun String.isLetter(): Boolean = Character.isAlphabetic(firstScalar())

    private fun String.isNumber(): Boolean = when (Character.getType(firstScalar()).toByte()) {
        Character.DECIMAL_DIGIT_NUMBER, Character.LETTER_NUMBER, Character.OTHER_NUMBER -> true
        else -> false
    }

    private fun String.isLowercase(): Boolean =
        if (codePointCount(0, length) == 1) Character.isLowerCase(firstScalar()) else lowercase() == this && uppercase() != this

    private fun String.isUppercase(): Boolean =
        if (codePointCount(0, length) == 1) Character.isUpperCase(firstScalar()) else uppercase() == this && lowercase() != this

    /** Unicode White_Space, like Swift's `Character.isWhitespace`. */
    private fun String.isWhitespace(): Boolean {
        val scalar = firstScalar()
        return Character.isSpaceChar(scalar) || scalar in 0x09..0x0D || scalar == 0x85
    }

    private fun String.isNewline(): Boolean =
        this == "\r\n" || (length == 1 && this[0] in "\n\r\u000B\u000C\u0085  ")
}

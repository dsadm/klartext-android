package de.dsadm.klartext.core.ai

/**
 * Removes deadlines a language model added to the to-dos of a meeting summary although the
 * transcript never mentions them. Small on-device models like to fill "(bis Freitag)" behind
 * a to-do even when nobody named a day. In doubt a deadline stays: when one of its words was
 * said, when it is only a number, or when summary and transcript are in different languages.
 */
object InventedDeadlineFilter {
    /** Words that carry no date of their own ("bis spätestens Ende ..."). */
    private val fillers: Set<String> = setOf(
        "bis", "zum", "zur", "am", "an", "im", "in", "der", "die", "das", "des", "dem", "den",
        "spätestens", "ca", "etwa", "frist", "termin",
        "by", "on", "until", "before", "due", "the", "of", "at", "deadline",
    )

    /**
     * A bullet ("- ", "* ", "• ", "– ", "1. ") ending in a parenthesis, maybe followed by
     * punctuation. Group 1 is the bullet without the parenthesis, group 2 its content.
     * `\s` and `\d` are spelled out with ICU's (NSRegularExpression's) Unicode meaning.
     */
    private const val SPACE = "[\\t\\n\\u000B\\f\\r\\p{Z}]"
    private val bulletWithParenthesis = Regex(
        """^($SPACE*(?:[-*•–]|\p{Nd}+[.)])$SPACE+.*?)$SPACE*\(([^()]*)\)[\t\n\u000B\f\r\p{Z}.,;!]*$""",
    )

    /**
     * @param sameLanguage Summary and transcript are in the same language. Only then they can be
     *   compared word by word; "by Friday" would otherwise lose its "(bis Freitag)".
     */
    fun filtered(summary: String, transcript: String, sameLanguage: Boolean): String {
        if (!sameLanguage) return summary
        val spoken = words(transcript).toSet()
        var inToDos = false
        return summary
            .split("\n")
            .map { line ->
                val heading = heading(line)
                if (heading != null) {
                    inToDos = heading == "to-dos" || heading == "todos" || heading == "to-do"
                    line
                } else if (inToDos) {
                    keepingNamedDeadline(line, spoken)
                } else {
                    line
                }
            }
            .joinToString("\n")
    }

    /** Splits at everything that is not in Foundation's `CharacterSet.alphanumerics` (L*, M*, N*). */
    private fun words(text: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        text.lowercase().codePoints().forEach { cp ->
            if (isAlphanumeric(cp)) {
                current.appendCodePoint(cp)
            } else if (current.isNotEmpty()) {
                result += current.toString()
                current.clear()
            }
        }
        if (current.isNotEmpty()) result += current.toString()
        return result
    }

    private fun isAlphanumeric(cp: Int): Boolean = when (Character.getType(cp).toByte()) {
        Character.UPPERCASE_LETTER, Character.LOWERCASE_LETTER, Character.TITLECASE_LETTER,
        Character.MODIFIER_LETTER, Character.OTHER_LETTER,
        Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK,
        Character.DECIMAL_DIGIT_NUMBER, Character.LETTER_NUMBER, Character.OTHER_NUMBER,
        -> true
        else -> false
    }

    private fun isMark(cp: Int): Boolean = when (Character.getType(cp).toByte()) {
        Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK -> true
        else -> false
    }

    private fun isNumber(cp: Int): Boolean = when (Character.getType(cp).toByte()) {
        Character.DECIMAL_DIGIT_NUMBER, Character.LETTER_NUMBER, Character.OTHER_NUMBER -> true
        else -> false
    }

    /** Swift counts characters (grapheme clusters): combining marks belong to their base. */
    private fun characterCount(word: String): Int = word.codePoints().filter { !isMark(it) }.count().toInt()

    /** Every character is a number; a combining mark belongs to the character before it. */
    private fun isOnlyNumbers(word: String): Boolean = word.codePoints().allMatch { isNumber(it) || isMark(it) }

    /** "To-dos", "**To-dos:**" or "## Entscheidungen" become their bare lowercased name. */
    private fun heading(line: String): String? {
        // Foundation's `.whitespaces` is tab and the space separators (Zs), not line breaks.
        val bare = line
            .trim { it in "#*: " || it == '\t' || Character.getType(it) == Character.SPACE_SEPARATOR.toInt() }
            .lowercase()
        val headings = listOf("zusammenfassung", "entscheidungen", "to-dos", "todos", "to-do")
        return if (bare in headings) bare else null
    }

    private fun keepingNamedDeadline(line: String, spoken: Set<String>): String {
        val match = bulletWithParenthesis.find(line) ?: return line
        val bullet = match.groups[1]?.value ?: return line
        val inside = match.groups[2]?.value ?: return line

        // Numbers are not checked: a spoken "dreiundzwanzigsten" can come back as "23.".
        val deadlineWords = words(inside)
            .filter { characterCount(it) >= 2 && it !in fillers && !isOnlyNumbers(it) }
        if (deadlineWords.isEmpty()) return line

        // Whole spoken words, so "ende" is not found in "Kalender". A prefix is enough to
        // keep "Freitag" when someone said "freitags" or "Freitagabend".
        val wasSaid = deadlineWords.any { word -> spoken.any { it.startsWith(word) } }
        return if (wasSaid) line else bullet
    }
}

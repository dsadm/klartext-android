package de.dsadm.klartext.core.support

import de.dsadm.klartext.core.text.TermReplacement
import java.text.BreakIterator

/**
 * Moves the dictionary between devices as plain text through the clipboard (a note, a message,
 * a share). Ported from Blitztext's `DictionaryTransfer.swift` (MIT); the text format is the same,
 * so a dictionary copied in Blitztext pastes into Klartext and back.
 *
 * Format: one term per line, then one line per replacement as "spoken -> written". Line breaks in
 * the written side are written as "\n", backslashes as "\\".
 * Nothing here touches settings or the clipboard; callers pass in copies of the dictionary
 * lists to [merge] and save them, so a change is saved exactly like a manual edit.
 */
object DictionaryTransfer {
    data class Entries(
        val terms: List<String> = emptyList(),
        val replacements: List<TermReplacement> = emptyList(),
        /**
         * The text has term lines that read like sentences (for example a dictation left on the
         * clipboard). Nothing was taken from it, so it cannot fill the dictionary with prose.
         */
        val rejectedAsProse: Boolean = false,
    ) {
        val isEmpty: Boolean get() = terms.isEmpty() && replacements.isEmpty()
    }

    /** What [merge] added, and what it found. */
    data class MergeResult(
        /** Terms and replacements that were not in the dictionary yet. */
        val addedTerms: Int = 0,
        val addedReplacements: Int = 0,
        /** Entries read from the text, new or not. */
        val found: Int = 0,
        /**
         * Pasted rules that were left out because a rule with the same spoken text but a
         * different written side already exists (the existing one stays).
         */
        val keptDifferentReplacements: Int = 0,
        val rejectedAsProse: Boolean = false,
    ) {
        /** The line shown after an import. */
        val message: String
            get() {
                if (rejectedAsProse) {
                    return "Das sieht nach normalem Text aus, nicht nach einem Wörterbuch. Es wurde nichts hinzugefügt."
                }
                if (found == 0) {
                    return "Im Text steht kein Wörterbuch. Erwartet wird ein Begriff pro Zeile, Ersetzungen als „gesprochen -> geschrieben“."
                }
                var sentence = if (addedTerms == 0 && addedReplacements == 0) {
                    "Alles davon steht schon im Wörterbuch."
                } else {
                    val terms = if (addedTerms == 1) "1 Begriff" else "$addedTerms Begriffe"
                    val rules = if (addedReplacements == 1) "1 Ersetzung" else "$addedReplacements Ersetzungen"
                    when {
                        addedReplacements == 0 -> "$terms hinzugefügt."
                        addedTerms == 0 -> "$rules hinzugefügt."
                        else -> "$terms und $rules hinzugefügt."
                    }
                }
                if (keptDifferentReplacements > 0) {
                    val rules = if (keptDifferentReplacements == 1) "1 Ersetzung" else "$keptDifferentReplacements Ersetzungen"
                    sentence += " $rules nicht übernommen, weil sie hier anders geschrieben wird."
                }
                return sentence
            }
    }

    /**
     * Separators between spoken and written side. The first one in a line counts, so the
     * written side may contain another arrow.
     */
    private val separators = listOf("→", "->", "=>", "\t")

    const val EXPORT_SEPARATOR = " -> "

    /**
     * A term is a name or a short phrase. Longer lines, or several words ending in a
     * sentence mark, are prose.
     */
    private const val MAX_TERM_WORDS = 5
    private const val MAX_TERM_LENGTH = 60

    /** Line breaks as in Foundation's `CharacterSet.newlines`. */
    private val newlines = Regex("[\n\u000B\u000C\r\u0085  ]")

    /** All terms first, then all replacements. Empty entries are left out. */
    fun format(terms: List<String>, replacements: List<TermReplacement>): String {
        val lines = terms
            .map { it.trim() }
            .filter { it.isNotEmpty() && firstSeparator(it) == null }
            .toMutableList()
        for (rule in replacements) {
            val spoken = rule.spoken.trim()
            val written = rule.written.trim()
            if (spoken.isEmpty() || written.isEmpty() || firstSeparator(spoken) != null) continue
            lines.add(spoken + EXPORT_SEPARATOR + escapeWritten(written))
        }
        return lines.joinToString("\n")
    }

    /**
     * Entries [format] leaves out: a term or a spoken side that contains a separator would
     * come back as a different rule on the other device, because the text has no escaping.
     */
    fun unexportableCount(terms: List<String>, replacements: List<TermReplacement>): Int =
        terms.count { firstSeparator(it.trim()) != null } +
            replacements.count { firstSeparator(it.spoken.trim()) != null }

    /** The line shown after "Kopieren". */
    fun copyMessage(terms: List<String>, replacements: List<TermReplacement>): String {
        val skipped = unexportableCount(terms, replacements)
        val termCount = terms.size - terms.count { firstSeparator(it.trim()) != null }
        val ruleCount = replacements.size - replacements.count { firstSeparator(it.spoken.trim()) != null }
        var message = "$termCount ${if (termCount == 1) "Begriff" else "Begriffe"} und " +
            "$ruleCount ${if (ruleCount == 1) "Ersetzung" else "Ersetzungen"} kopiert."
        if (skipped > 0) {
            message += " $skipped ${if (skipped == 1) "Eintrag enthält" else "Einträge enthalten"} einen Pfeil oder Tab " +
                "und ${if (skipped == 1) "wurde" else "wurden"} nicht kopiert."
        }
        return message
    }

    /**
     * Reads a pasted text. A line with a separator and text on both sides is a replacement,
     * any other non-empty line is a term. A line with a separator but one empty side is
     * skipped, so a half-typed rule never becomes a term with an arrow in it. If any term
     * line reads like a sentence, the whole text is rejected ([Entries.rejectedAsProse]).
     */
    fun parse(text: String): Entries {
        val terms = mutableListOf<String>()
        val replacements = mutableListOf<TermReplacement>()
        for (rawLine in text.split(newlines)) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            val split = firstSeparator(line)
            if (split == null) {
                if (looksLikeProse(line)) return Entries(rejectedAsProse = true)
                terms.add(line)
                continue
            }
            val spoken = line.substring(0, split.first).trim()
            val written = line.substring(split.last + 1).trim()
            if (spoken.isEmpty() || written.isEmpty()) continue
            replacements.add(TermReplacement(spoken = spoken, written = unescapeWritten(written)))
        }
        return Entries(terms = terms, replacements = replacements)
    }

    /**
     * Adds what is new and keeps everything else as it is: nothing is replaced or removed.
     * A term is new when no identical term exists (case-sensitive, like the manual field); a
     * replacement is new when no rule has the same spoken text ignoring case, so an existing
     * rule keeps its written side. Inside one text the first entry wins.
     *
     * [terms] and [replacements] are changed in place (Swift `inout`).
     */
    fun merge(
        entries: Entries,
        terms: MutableList<String>,
        replacements: MutableList<TermReplacement>,
    ): MergeResult {
        var addedTerms = 0
        var addedReplacements = 0
        var keptDifferent = 0
        val knownTerms = terms.toHashSet()
        for (term in entries.terms) {
            if (knownTerms.add(term)) {
                terms.add(term)
                addedTerms += 1
            }
        }
        val knownWritten = HashMap<String, String>()
        for (rule in replacements) knownWritten.putIfAbsent(rule.id, rule.written)
        for (rule in entries.replacements) {
            val existing = knownWritten[rule.id]
            if (existing != null) {
                if (existing != rule.written) keptDifferent += 1
                continue
            }
            knownWritten[rule.id] = rule.written
            replacements.add(rule)
            addedReplacements += 1
        }
        return MergeResult(
            addedTerms = addedTerms,
            addedReplacements = addedReplacements,
            found = entries.terms.size + entries.replacements.size,
            keptDifferentReplacements = keptDifferent,
            rejectedAsProse = entries.rejectedAsProse,
        )
    }

    /** A written side over several lines fits on one line and comes back unchanged. */
    private fun escapeWritten(written: String): String =
        written.replace("\\", "\\\\").replace("\r\n", "\n").replace(newlines, "\\\\n")

    /**
     * Reverses [escapeWritten]. Any other backslash stays as it is, so older texts with a lone
     * backslash read as before.
     */
    private fun unescapeWritten(text: String): String =
        escapes.replace(text) { if (it.value == "\\n") "\n" else "\\" }

    private val escapes = Regex("""\\n|\\\\""")

    private fun looksLikeProse(line: String): Boolean {
        val words = line.indices.count { index ->
            !line[index].isWhitespace() && (index == 0 || line[index - 1].isWhitespace())
        }
        if (words > MAX_TERM_WORDS || characterCount(line) > MAX_TERM_LENGTH) return true
        return words > 1 && line.last() in ".!?:;"
    }

    /** Swift's `String.count`: grapheme clusters, not UTF-16 units. */
    private fun characterCount(text: String): Int {
        val iterator = BreakIterator.getCharacterInstance()
        iterator.setText(text)
        var count = 0
        while (iterator.next() != BreakIterator.DONE) count += 1
        return count
    }

    /** Range (inclusive) of the separator that starts first in [line], or null. */
    private fun firstSeparator(line: String): IntRange? =
        separators
            .mapNotNull { separator ->
                val start = line.indexOf(separator)
                if (start < 0) null else start until start + separator.length
            }
            .minByOrNull { it.first }
}

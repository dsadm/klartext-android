package de.dsadm.klartext.core.text

import kotlinx.serialization.Serializable

/** A fixed rule: whenever [spoken] appears as whole words, write [written] instead. */
@Serializable
data class TermReplacement(val spoken: String, val written: String) {
    val id: String get() = spoken.lowercase()

    /** Ported from Blitztext's `TermReplacement` (MIT). */
    companion object {
        private val lineBreaks = Regex("\r\n|[\n\r]")

        /**
         * A rule as typed in the Wörterbuch: the spoken side on one line, the written side may span
         * several lines (a signature), with "\n" line breaks and no blank edges.
         */
        fun cleaned(spoken: String, written: String) = TermReplacement(
            spoken = spoken.replace(lineBreaks, " ").trim(),
            written = written.replace(lineBreaks, "\n").trim(),
        )

        /**
         * Saves [rule] in [rules], one rule per spoken text. An edited rule ([replacing] is its id
         * before the edit) keeps its place, a new one goes to the end; another rule with the same
         * spoken text is replaced.
         */
        fun saving(rule: TermReplacement, replacing: String? = null, rules: List<TermReplacement>): List<TermReplacement> {
            val index = rules.indexOfFirst { it.id == replacing }
            if (replacing == null || index < 0) return rules.filterNot { it.id == rule.id } + rule
            return rules.mapIndexedNotNull { i, other -> if (i == index) rule else other.takeIf { it.id != rule.id } }
        }
    }
}

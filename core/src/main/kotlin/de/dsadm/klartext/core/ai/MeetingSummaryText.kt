package de.dsadm.klartext.core.ai

/**
 * Instructions and text handling for meeting summaries, ported from Blitztext's
 * `MeetingSummarizer`. Long transcripts are noted part by part first, and the notes are combined
 * afterwards. Unlike Blitztext, the instructions name speakers the way the transcript does.
 */
object MeetingSummaryText {
    /** Some text with the words it starts with in every part it lands in, e.g. "Anna: ". */
    data class Passage(val text: String, val lead: String = "")

    /** [first] and [second] are the names an unnamed speaker has in the transcript, e.g. "Sprecher 1". */
    fun finalInstruction(language: PromptLanguage, first: String, second: String): String = when (language) {
        PromptLanguage.GERMAN -> """
            Du erhältst das Transkript eines Meetings oder Notizen daraus. Wer spricht, ist mit Namen oder als „$first“, „$second“ markiert. Korrigiert sich jemand beim Sprechen, gilt nur die korrigierte Fassung.
            Schreibe auf Deutsch genau diese drei Abschnitte:

            Zusammenfassung
            Drei bis fünf klare Sätze: worum es ging und was herauskam.

            Entscheidungen
            Spiegelstriche mit „- “. Nur Festlegungen, auf die sich die Runde geeinigt hat, keine Aufgaben. Gab es keine, schreibe „- Keine“.

            To-dos
            Spiegelstriche im Format „- Wer: Was“. „Wer“ ist der Name oder „$first“, „$second“ wie im Transkript. Sagt jemand „mache ich“ oder „übernehme ich“, ist diese Person zuständig. Nur wenn wirklich niemand genannt ist, schreibe „Offen“. Nennt das Transkript für eine Aufgabe eine Frist, hänge sie in Klammern an, mit den Worten aus dem Transkript. Nennt es keine, lass die Klammer weg. Gab es keine Aufgaben, schreibe „- Keine“.

            Erfinde nichts dazu, vor allem keine Termine, Fristen, Namen oder Zahlen. Keine weiteren Abschnitte, keine Einleitung.
        """.trimIndent()
        PromptLanguage.ENGLISH -> """
            You receive the transcript of a meeting or notes taken from it. Speakers are marked by name or as "$first", "$second". When someone corrects themselves while speaking, only the corrected version counts.
            Write exactly these three sections in English:

            Summary
            Three to five clear sentences: what it was about and what came out of it.

            Decisions
            Bullet points starting with "- ". Only what the group agreed on, no tasks. If there were none, write "- None".

            To-dos
            Bullet points in the format "- Who: What". "Who" is the name or "$first", "$second" as in the transcript. Whoever says "I'll do it" or "I'll take that" is responsible. Only if really nobody is named, write "Open". If the transcript names a deadline for a task, add it in brackets, in the words of the transcript. If it names none, leave the brackets out. If there were no tasks, write "- None".

            Do not invent anything, above all no dates, deadlines, names or numbers. No other sections, no introduction.
        """.trimIndent()
    }

    fun partInstruction(language: PromptLanguage): String = when (language) {
        PromptLanguage.GERMAN -> """
            Du erhältst einen Ausschnitt aus dem Transkript eines Meetings. Wer spricht, ist markiert. Korrigiert sich jemand beim Sprechen, gilt nur die korrigierte Fassung.
            Halte in knappen Stichpunkten fest: besprochene Themen, getroffene Entscheidungen und genannte Aufgaben mit der zuständigen Person.
            Behalte Namen, Zahlen, Termine und Fristen, die im Ausschnitt stehen. Erfinde nichts dazu. Nur die Stichpunkte, keine Einleitung.
        """.trimIndent()
        PromptLanguage.ENGLISH -> """
            You receive an excerpt from the transcript of a meeting. Speakers are marked. When someone corrects themselves while speaking, only the corrected version counts.
            Note in short bullet points: topics discussed, decisions made and tasks named with the person responsible.
            Keep names, numbers, dates and deadlines that are in the excerpt. Do not invent anything. Only the bullet points, no introduction.
        """.trimIndent()
    }

    /**
     * [passages] in parts of at most [limit] characters. Parts end between passages; only a passage
     * too long for a part is cut, at a sentence end if there is one. Nothing but white space at a
     * cut is left out.
     */
    fun parts(passages: List<Passage>, limit: Int): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        for (passage in passages) {
            for (piece in pieces(passage, limit)) {
                if (current.isNotEmpty() && current.length + SEPARATOR.length + piece.length > limit) {
                    result += current.toString()
                    current.clear()
                }
                if (current.isNotEmpty()) current.append(SEPARATOR)
                current.append(piece)
            }
        }
        if (current.isNotEmpty()) result += current.toString()
        return result
    }

    private fun pieces(passage: Passage, limit: Int): List<String> {
        val lead = passage.lead
        // At least two characters, so that a cut never has to split an emoji.
        val room = limit - lead.length
        require(room >= 2) { "No room for text next to the speaker" }
        val pieces = mutableListOf<String>()
        var rest = passage.text.trim()
        while (rest.length > room) {
            val cut = cut(rest, room)
            pieces += lead + rest.substring(0, cut).trimEnd()
            rest = rest.substring(cut).trimStart()
        }
        if (rest.isNotEmpty()) pieces += lead + rest
        return pieces
    }

    /** Where to cut [text], longer than [room]: after a sentence, else between words, else anywhere. */
    private fun cut(text: String, room: Int): Int {
        val ends = (room downTo 1).asSequence().filter { text[it].isWhitespace() }
        ends.firstOrNull { text[it - 1] in SENTENCE_ENDS }?.let { return it }
        ends.firstOrNull()?.let { return it }
        return if (text[room].isLowSurrogate() && text[room - 1].isHighSurrogate()) room - 1 else room
    }

    /** Small models sometimes echo parts of the instruction or leave placeholder bullets. */
    fun cleaned(summary: String): String = summary
        .lines()
        .map { it.trim() }
        .filter { line -> ECHOES.none { it in line } && line !in PLACEHOLDERS }
        .joinToString("\n")
        .replace(Regex("\n{3,}"), "\n\n")
        .trim()

    private const val SEPARATOR = "\n\n"
    private const val SENTENCE_ENDS = ".!?…"
    private val PLACEHOLDERS = setOf("- Offen", "- Offen:", "- Open", "- Open:")
    private val ECHOES = listOf(
        "Erfinde nichts dazu", "Keine weiteren Abschnitte", "Spiegelstriche im Format", "Drei bis fünf klare Sätze",
        "lass die Klammer weg", "Spiegelstriche mit „- “",
        "Do not invent anything", "No other sections", "Bullet points in the format", "Three to five clear sentences",
        "leave the brackets out", "Bullet points starting with \"- \"",
    )
}

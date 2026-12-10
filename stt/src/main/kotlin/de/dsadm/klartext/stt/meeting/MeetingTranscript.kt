package de.dsadm.klartext.stt.meeting

/**
 * The finished transcript of a meeting: turns plus the names the user gave to speakers.
 * Speakers without a name are shown with a default label such as "Sprecher 2".
 */
data class MeetingTranscript(
    val turns: List<SpeakerTurn>,
    val createdAt: Long,
    val names: Map<Int, String> = emptyMap(),
) {
    val speakerCount: Int get() = (turns.maxOfOrNull { it.speaker } ?: -1) + 1

    fun nameOf(speaker: Int, default: (Int) -> String): String = names[speaker] ?: default(speaker)

    /** Same transcript with [speaker] called [name] everywhere; a blank name brings the default back. */
    fun renamed(speaker: Int, name: String): MeetingTranscript {
        val trimmed = name.trim()
        return copy(names = if (trimmed.isEmpty()) names - speaker else names + (speaker to trimmed))
    }

    /** For copying and sharing: "Name: text", turns separated by a blank line. */
    fun plainText(default: (Int) -> String): String =
        turns.joinToString("\n\n") { "${nameOf(it.speaker, default)}: ${it.text}" }
}

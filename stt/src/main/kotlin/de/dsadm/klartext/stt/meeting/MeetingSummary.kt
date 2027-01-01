package de.dsadm.klartext.stt.meeting

/**
 * The summary of a meeting. [names] are the names the speakers had when it was written: after a
 * later rename the text may still use the old ones.
 */
data class MeetingSummary(
    val text: String,
    val createdAt: Long,
    val names: Map<Int, String> = emptyMap(),
)

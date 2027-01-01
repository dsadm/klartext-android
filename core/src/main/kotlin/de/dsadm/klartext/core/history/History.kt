package de.dsadm.klartext.core.history

import de.dsadm.klartext.core.Mode
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** One text Klartext wrote, kept only while the user has the history switched on. */
@Serializable
data class HistoryEntry(
    val id: String,
    val text: String,
    /** Epoch milliseconds. */
    val createdAt: Long,
    val source: Source,
    /** [Mode.id]; the mode itself may have been changed or deleted since. */
    @SerialName("mode") val modeId: String,
    /** The name of an own mode at that time, so the history still names it after it was deleted. */
    val modeName: String? = null,
) {
    @Serializable
    enum class Source { KEYBOARD, SHARE }
}

/** The retention rules: seven days, newest first, at most [MAX_ENTRIES]. */
object History {
    const val KEEP_MILLIS: Long = 7L * 24 * 60 * 60 * 1000
    const val MAX_ENTRIES: Int = 500

    fun kept(entries: List<HistoryEntry>, now: Long): List<HistoryEntry> = entries
        .filter { now - it.createdAt < KEEP_MILLIS && it.text.isNotBlank() }
        .sortedByDescending { it.createdAt }
        .take(MAX_ENTRIES)

    fun adding(entry: HistoryEntry, entries: List<HistoryEntry>, now: Long): List<HistoryEntry> =
        kept(listOf(entry) + entries, now)
}

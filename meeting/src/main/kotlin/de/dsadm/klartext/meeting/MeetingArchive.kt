package de.dsadm.klartext.meeting

import de.dsadm.klartext.stt.meeting.Meeting
import de.dsadm.klartext.stt.meeting.MeetingSummary
import de.dsadm.klartext.stt.meeting.MeetingTranscript

/** Where Meetings, their Aufnahme and their Abschrift are kept. */
interface MeetingArchive {
    suspend fun list(recordingActive: Boolean): List<Meeting>

    /** Null when the Meeting is gone. */
    suspend fun find(id: String): Meeting?

    /** Null when there is no Abschrift or it can't be read any more. */
    suspend fun transcript(id: String): MeetingTranscript?

    /** When this returns, the Abschrift is safely stored, so the Aufnahme may go after it. */
    suspend fun saveTranscript(id: String, transcript: MeetingTranscript)

    /** Null when there is no Zusammenfassung or it can't be read any more. */
    suspend fun summary(id: String): MeetingSummary?

    /** Replaces an earlier Zusammenfassung; a failure leaves it as it is. */
    suspend fun saveSummary(id: String, summary: MeetingSummary)

    suspend fun deleteAudio(id: String)

    suspend fun delete(id: String)
}

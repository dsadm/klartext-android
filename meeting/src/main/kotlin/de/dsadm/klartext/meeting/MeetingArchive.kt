package de.dsadm.klartext.meeting

import de.dsadm.klartext.stt.meeting.Meeting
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

    suspend fun deleteAudio(id: String)

    suspend fun delete(id: String)
}

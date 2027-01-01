package de.dsadm.klartext.meeting

import de.dsadm.klartext.stt.meeting.MeetingStore
import de.dsadm.klartext.stt.meeting.MeetingSummary
import de.dsadm.klartext.stt.meeting.MeetingTranscript
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The [MeetingArchive] on the device: [MeetingStore]'s encrypted files, read and written on IO. */
class StoreArchive(private val store: MeetingStore) : MeetingArchive {
    override suspend fun list(recordingActive: Boolean) = withContext(Dispatchers.IO) { store.list(recordingActive) }
    override suspend fun find(id: String) = withContext(Dispatchers.IO) { store.find(id) }
    override suspend fun transcript(id: String) = withContext(Dispatchers.IO) { store.transcript(id) }
    override suspend fun saveTranscript(id: String, transcript: MeetingTranscript) =
        withContext(Dispatchers.IO) { store.saveTranscript(id, transcript) }
    override suspend fun summary(id: String) = withContext(Dispatchers.IO) { store.summary(id) }
    override suspend fun saveSummary(id: String, summary: MeetingSummary) = withContext(Dispatchers.IO) { store.saveSummary(id, summary) }
    override suspend fun deleteAudio(id: String) = withContext(Dispatchers.IO) { store.deleteAudio(id) }
    override suspend fun delete(id: String) = withContext(Dispatchers.IO) { store.delete(id) }
}

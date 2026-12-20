package de.dsadm.klartext.share

import android.net.Uri
import de.dsadm.klartext.stt.file.AudioFileTranscriber
import de.dsadm.klartext.stt.file.FileTranscription
import de.dsadm.klartext.stt.model.ModelFiles
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

/** One shared voice message, ready to be transcribed. */
fun interface AudioSource {
    fun transcribe(): Flow<FileTranscription>
}

/** What the share screen needs of the file transcriber. A seam so ShareViewModel runs on the JVM. */
interface SharedAudio {
    /** The pause detection model, needed for long audio. */
    val vad: ModelFiles

    fun open(uri: Uri): AudioSource
}

class FileSharedAudio @Inject constructor(private val transcriber: AudioFileTranscriber) : SharedAudio {
    override val vad: ModelFiles get() = transcriber.vadStore
    override fun open(uri: Uri) = AudioSource { transcriber.transcribe(uri) }
}

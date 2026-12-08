package de.dsadm.klartext.stt.meeting

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.KeyStore
import java.util.UUID
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/** A finished (or crash-cut) meeting recording. Holds no audio content. */
data class Meeting(val id: String, val startedAt: Long, val durationMillis: Long, val sampleRate: Int)

/**
 * Meeting recordings in app-private storage (filesDir/meetings, excluded from backup):
 * `<id>.kma` holds the audio as [MeetingAudioWriter] chunks, encrypted with a key that never
 * leaves the Android Keystore; `<id>.json` holds start time, duration and sample rate only.
 */
class MeetingStore(context: Context) {
    private val dir = File(context.applicationContext.filesDir, DIR)

    fun audioFile(id: String) = File(dir, "$id.kma")
    private fun metaFile(id: String) = File(dir, "$id.json")

    /** Free space where recordings go. */
    fun usableBytes(): Long = dir.apply { mkdirs() }.usableSpace

    /** Creates the files for a new recording and returns its id plus a writer for the audio. */
    fun create(startedAt: Long, sampleRate: Int): Pair<String, MeetingAudioWriter> {
        dir.mkdirs()
        val id = UUID.randomUUID().toString()
        writeMeta(Meeting(id, startedAt, 0, sampleRate), finished = false)
        // Unbuffered on purpose: each chunk reaches the OS in the write call that seals it.
        return id to MeetingAudioWriter(FileOutputStream(audioFile(id)), secretKey())
    }

    fun finish(meeting: Meeting) = writeMeta(meeting, finished = true)

    /** Streams the audio back (Ticket 21 decodes it for the transcription). */
    fun reader(id: String, onChunk: (ShortArray) -> Unit) {
        FileInputStream(audioFile(id)).use { MeetingAudioReader(it, secretKey()).forEachChunk(onChunk) }
    }

    /**
     * All finished recordings, newest first. While a recording runs ([recordingActive]),
     * unfinished ones are left out because one of them is being written. Otherwise an
     * unfinished one was cut by the process dying: it gets its duration from the readable chunks.
     */
    fun list(recordingActive: Boolean): List<Meeting> {
        val metas = dir.listFiles { f -> f.name.endsWith(".json") }.orEmpty()
        return metas.mapNotNull { file ->
            val id = file.name.removeSuffix(".json")
            val json = try {
                JSONObject(file.readText())
            } catch (_: JSONException) {
                return@mapNotNull null
            }
            val meeting = Meeting(id, json.optLong(START), json.optLong(DURATION), json.optInt(RATE, 16_000))
            if (json.optBoolean(FINISHED)) return@mapNotNull meeting
            if (recordingActive) return@mapNotNull null
            val audio = audioFile(id)
            val samples = if (audio.isFile) FileInputStream(audio).use { MeetingAudioReader.readableSamples(it) } else 0L
            meeting.copy(durationMillis = samples * 1_000 / meeting.sampleRate).also(::finish)
        }.sortedByDescending { it.startedAt }
    }

    fun delete(id: String) {
        audioFile(id).delete()
        metaFile(id).delete()
    }

    private fun writeMeta(meeting: Meeting, finished: Boolean) {
        val json = JSONObject()
            .put(START, meeting.startedAt)
            .put(DURATION, meeting.durationMillis)
            .put(RATE, meeting.sampleRate)
            .put(FINISHED, finished)
        val temp = File(dir, "${meeting.id}.json.tmp")
        temp.writeText(json.toString())
        if (!temp.renameTo(metaFile(meeting.id))) {
            metaFile(meeting.id).delete()
            temp.renameTo(metaFile(meeting.id))
        }
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val DIR = "meetings"
        const val KEY_ALIAS = "klartext_meetings"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val START = "startedAt"
        const val DURATION = "durationMillis"
        const val RATE = "sampleRate"
        const val FINISHED = "finished"
    }
}

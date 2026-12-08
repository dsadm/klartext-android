package de.dsadm.klartext.stt.meeting

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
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

    /**
     * Creates the files for a new recording and returns its id plus a writer for the audio.
     * On failure nothing is left behind.
     */
    fun create(startedAt: Long, sampleRate: Int): Pair<String, MeetingAudioWriter> {
        val key = secretKey() // first: a keystore error must not leave files behind
        dir.mkdirs()
        val id = UUID.randomUUID().toString()
        var out: FileOutputStream? = null
        try {
            writeMeta(id, startedAt, 0, sampleRate, finished = false)
            // Unbuffered on purpose: each chunk reaches the OS in the write call that seals it.
            out = FileOutputStream(audioFile(id))
            return id to MeetingAudioWriter(out, key)
        } catch (e: Exception) {
            try {
                out?.close()
            } catch (_: IOException) {
                // already failing
            }
            delete(id)
            throw e
        }
    }

    /**
     * Marks a recording as finished with the duration that is really readable from its file.
     * A recording without a single readable chunk is deleted instead of showing up as 0:00.
     * Returns the duration, or null when it was deleted.
     */
    fun finish(id: String): Long? {
        val meta = try {
            JSONObject(metaFile(id).readText())
        } catch (_: Exception) {
            JSONObject()
        }
        val rate = meta.optInt(RATE, 16_000)
        val samples = readableSamples(id)
        if (samples == 0L) {
            delete(id)
            return null
        }
        val duration = samples.coerceAtLeast(0) * 1_000 / rate
        writeMeta(id, meta.optLong(START, audioFile(id).lastModified()), duration, rate, finished = true)
        return duration
    }

    /** Samples in complete chunks; 0 without a file, -1 when the file is garbled (kept, shown as 0:00). */
    private fun readableSamples(id: String): Long {
        val audio = audioFile(id)
        if (!audio.isFile) return 0
        return try {
            FileInputStream(audio).use { MeetingAudioReader.readableSamples(it) }
        } catch (_: MeetingAudioCorruptException) {
            -1
        }
    }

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
        val files = dir.listFiles().orEmpty()
        // Leftovers of an interrupted metadata write, and audio whose metadata is already gone
        // (delete() removes the metadata first). Never while recording: that file may be new.
        if (!recordingActive) {
            val metaIds = files.filter { it.name.endsWith(".json") }.map { it.name.removeSuffix(".json") }.toSet()
            files.filter { it.name.endsWith(".json.tmp") || (it.name.endsWith(".kma") && it.name.removeSuffix(".kma") !in metaIds) }
                .forEach { it.delete() }
        }
        val metas = files.filter { it.name.endsWith(".json") && it.isFile }
        return metas.mapNotNull { file ->
            val id = file.name.removeSuffix(".json")
            val json = try {
                JSONObject(file.readText())
            } catch (_: Exception) {
                // Garbled or deleted meanwhile.
                return@mapNotNull null
            }
            val meeting = Meeting(id, json.optLong(START), json.optLong(DURATION), json.optInt(RATE, 16_000))
            if (json.optBoolean(FINISHED)) return@mapNotNull meeting
            if (recordingActive) return@mapNotNull null
            // Cut short by the process dying: take the duration from the readable chunks.
            val duration = finish(id) ?: return@mapNotNull null
            meeting.copy(durationMillis = duration)
        }.sortedByDescending { it.startedAt }
    }

    /**
     * Metadata first: if the audio delete then fails, the recording no longer shows up and
     * [list] removes the orphaned audio later.
     */
    fun delete(id: String) {
        metaFile(id).delete()
        audioFile(id).delete()
        File(dir, "$id.json.tmp").delete()
    }

    private fun writeMeta(id: String, startedAt: Long, durationMillis: Long, sampleRate: Int, finished: Boolean) {
        val json = JSONObject()
            .put(START, startedAt)
            .put(DURATION, durationMillis)
            .put(RATE, sampleRate)
            .put(FINISHED, finished)
        val temp = File(dir, "$id.json.tmp")
        temp.writeText(json.toString())
        if (!temp.renameTo(metaFile(id))) {
            metaFile(id).delete()
            temp.renameTo(metaFile(id))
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

package de.dsadm.klartext.stt.meeting

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.util.UUID
import javax.crypto.KeyGenerator
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * A finished (or crash-cut) meeting recording. Holds no audio content.
 * [hasAudio] is false once the audio was deleted after a transcript; [hasTranscript] tells
 * whether a transcript was saved.
 */
data class Meeting(
    val id: String,
    val startedAt: Long,
    val durationMillis: Long,
    val sampleRate: Int,
    val hasAudio: Boolean = true,
    val hasTranscript: Boolean = false,
)

/** The audio of one meeting, read chunk by chunk. Close it when done. */
class MeetingAudioSource internal constructor(
    private val input: Closeable,
    private val reader: MeetingAudioReader,
) : Closeable {
    /** The next chunk of PCM16 samples, or null at the end. Throws [MeetingAudioCorruptException]. */
    fun next(): ShortArray? = reader.next()

    override fun close() = input.close()
}

/**
 * Meeting recordings in app-private storage (filesDir/meetings, excluded from backup):
 * `<id>.kma` holds the audio as [MeetingAudioWriter] chunks, encrypted with a key that never
 * leaves the Android Keystore; `<id>.json` holds start time, duration and sample rate only;
 * `<id>.kmt` holds the transcript (Ticket 21) and `<id>.kms` the summary, each AES-GCM with the
 * same key. After a transcript the audio may be deleted while the rest stays.
 */
class MeetingStore(
    private val dir: File,
    /** The AES key; on the phone from the Android Keystore, in tests a key of their own. */
    private val key: () -> SecretKey = ::keystoreKey,
    /** Recordings being written in this process; a test passes a fresh set to play a new process. */
    private val writing: MutableSet<String> = WRITING,
) {
    constructor(context: Context) : this(File(context.applicationContext.filesDir, DIR))

    fun audioFile(id: String) = File(dir, "$id.kma")
    private fun metaFile(id: String) = File(dir, "$id.json")
    private fun transcriptFile(id: String) = File(dir, "$id.kmt")
    private fun summaryFile(id: String) = File(dir, "$id.kms")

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
        // Before the first file exists, so list() can never mistake it for a crash leftover.
        writing += id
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
            writing -= id
            throw e
        }
    }

    /**
     * Marks a recording as finished with the duration that is really readable from its file.
     * A recording without a single readable chunk is deleted instead of showing up as 0:00.
     * Returns the duration, or null when it was deleted.
     */
    fun finish(id: String): Long? {
        writing -= id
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

    /** Opens the audio for reading it back chunk by chunk (for the transcription). */
    fun openAudio(id: String): MeetingAudioSource {
        val input = FileInputStream(audioFile(id))
        return try {
            MeetingAudioSource(input, MeetingAudioReader(BufferedInputStream(input, 64 * 1024), secretKey()))
        } catch (e: Exception) {
            input.close()
            throw e
        }
    }

    fun hasAudio(id: String): Boolean = audioFile(id).isFile

    /** Removes only the audio, e.g. after a successful transcript; metadata and transcript stay. */
    fun deleteAudio(id: String) {
        audioFile(id).delete()
    }

    /** One meeting by id, or null when it is gone. */
    fun find(id: String): Meeting? {
        val json = try {
            JSONObject(metaFile(id).readText())
        } catch (_: Exception) {
            return null
        }
        return meeting(id, json)
    }

    /**
     * Saves the transcript encrypted next to the meeting, replacing an earlier one. When this
     * returns, the transcript is on disk (synced), so the audio may be deleted after it.
     */
    fun saveTranscript(id: String, transcript: MeetingTranscript) {
        val json = JSONObject()
            .put(T_CREATED, transcript.createdAt)
            .put(T_NAMES, namesJson(transcript.names))
            .put(
                T_TURNS,
                JSONArray().apply { transcript.turns.forEach { put(JSONObject().put(T_SPEAKER, it.speaker).put(T_TEXT, it.text)) } },
            )
        writeSealed(transcriptFile(id), TRANSCRIPT_MAGIC, id, json)
    }

    /** Saves the summary encrypted next to the meeting, replacing an earlier one. */
    fun saveSummary(id: String, summary: MeetingSummary) {
        val json = JSONObject()
            .put(T_CREATED, summary.createdAt)
            .put(T_NAMES, namesJson(summary.names))
            .put(T_TEXT, summary.text)
        writeSealed(summaryFile(id), SUMMARY_MAGIC, id, json)
    }

    /** The saved summary, or null when there is none or it can't be read any more. */
    fun summary(id: String): MeetingSummary? = readSealed(summaryFile(id), SUMMARY_MAGIC, id) { json ->
        MeetingSummary(json.getString(T_TEXT), json.optLong(T_CREATED), names(json))
    }

    private fun namesJson(names: Map<Int, String>) =
        JSONObject().apply { names.forEach { (speaker, name) -> put(speaker.toString(), name) } }

    private fun names(json: JSONObject): Map<Int, String> {
        val names = json.optJSONObject(T_NAMES) ?: return emptyMap()
        return names.keys().asSequence().mapNotNull { key -> key.toIntOrNull()?.let { it to names.getString(key) } }.toMap()
    }

    /** Written next to [file] first, so a failure leaves the old version; synced when this returns. */
    private fun writeSealed(file: File, magic: ByteArray, id: String, json: JSONObject) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        cipher.updateAAD(aad(magic, id))
        val sealed = magic + cipher.iv + cipher.doFinal(json.toString().toByteArray(Charsets.UTF_8))
        dir.mkdirs()
        val temp = File(dir, "${file.name}.tmp")
        FileOutputStream(temp).use {
            it.write(sealed)
            it.fd.sync()
        }
        if (!temp.renameTo(file)) {
            file.delete()
            if (!temp.renameTo(file)) throw IOException("${file.extension} could not be saved")
        }
        syncDirectory()
    }

    /** Null when [file] is missing, damaged or sealed with a key that is gone. */
    private fun <T> readSealed(file: File, magic: ByteArray, id: String, read: (JSONObject) -> T): T? {
        if (!file.isFile) return null
        return try {
            val bytes = file.readBytes()
            val header = magic.size
            if (bytes.size < header + IV_BYTES || !bytes.copyOfRange(0, header).contentEquals(magic)) return null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(TAG_BITS, bytes, header, IV_BYTES))
            cipher.updateAAD(aad(magic, id))
            read(JSONObject(String(cipher.doFinal(bytes, header + IV_BYTES, bytes.size - header - IV_BYTES), Charsets.UTF_8)))
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: JSONException) {
            null
        } catch (_: IOException) {
            null
        }
    }

    /** Makes the rename durable. Best effort: not every file system lets a directory be synced. */
    private fun syncDirectory() {
        try {
            FileChannel.open(dir.toPath(), StandardOpenOption.READ).use { it.force(true) }
        } catch (_: IOException) {
            // The file itself is synced; at worst the rename is lost and the audio stays.
        } catch (_: UnsupportedOperationException) {
        } catch (_: SecurityException) {
        }
    }

    fun hasTranscript(id: String): Boolean = transcriptFile(id).isFile

    /** The saved transcript, or null when there is none or it can't be read any more (e.g. key gone). */
    fun transcript(id: String): MeetingTranscript? = readSealed(transcriptFile(id), TRANSCRIPT_MAGIC, id) { json ->
        val turns = json.getJSONArray(T_TURNS)
        MeetingTranscript(
            turns = List(turns.length()) { i ->
                val turn = turns.getJSONObject(i)
                SpeakerTurn(turn.getInt(T_SPEAKER), turn.getString(T_TEXT))
            },
            createdAt = json.optLong(T_CREATED),
            names = names(json),
        )
    }

    private fun aad(magic: ByteArray, id: String) = magic + id.toByteArray(Charsets.UTF_8)

    private fun meeting(id: String, json: JSONObject) = Meeting(
        id = id,
        startedAt = json.optLong(START),
        durationMillis = json.optLong(DURATION),
        sampleRate = json.optInt(RATE, 16_000),
        hasAudio = hasAudio(id),
        hasTranscript = hasTranscript(id),
    )

    /**
     * All finished recordings, newest first. While a recording runs ([recordingActive]),
     * unfinished ones are left out because one of them is being written. Otherwise an
     * unfinished one was cut by the process dying: it gets its duration from the readable chunks.
     */
    fun list(recordingActive: Boolean): List<Meeting> {
        val files = dir.listFiles().orEmpty()
        // Read after listing: every file seen belongs to an id that was added before it was written.
        val open = writing.toSet()
        fun isOpen(file: File) = open.any { file.name.startsWith(it) }
        // Leftovers of an interrupted write, and audio, transcripts or summaries whose metadata is already gone
        // (delete() removes the metadata first). Never while recording: that file may be new.
        if (!recordingActive) {
            val metaIds = files.filter { it.name.endsWith(".json") }.map { it.name.removeSuffix(".json") }.toSet()
            val stale = System.currentTimeMillis() - STALE_TEMP_MILLIS
            files.filter { file ->
                !isOpen(file) && file.name.endsWith(".json.tmp") ||
                    // A text being saved right now is young; an old one is left from a crash.
                    (listOf(".kmt.tmp", ".kms.tmp").any { file.name.endsWith(it) } && file.lastModified() < stale) ||
                    !isOpen(file) && listOf(".kma", ".kmt", ".kms").any { file.name.endsWith(it) && file.name.removeSuffix(it) !in metaIds }
            }.forEach { it.delete() }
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
            val meeting = meeting(id, json)
            if (json.optBoolean(FINISHED)) return@mapNotNull meeting
            if (recordingActive || id in open) return@mapNotNull null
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
        transcriptFile(id).delete()
        summaryFile(id).delete()
        File(dir, "$id.json.tmp").delete()
        File(dir, "$id.kmt.tmp").delete()
        File(dir, "$id.kms.tmp").delete()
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

    private fun secretKey(): SecretKey = key()

    private companion object {
        /** Recordings being written in this process; shared by every MeetingStore instance. */
        val WRITING: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

        fun keystoreKey(): SecretKey {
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

        const val DIR = "meetings"
        const val KEY_ALIAS = "klartext_meetings"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val START = "startedAt"
        const val DURATION = "durationMillis"
        const val RATE = "sampleRate"
        const val FINISHED = "finished"
        const val STALE_TEMP_MILLIS = 10 * 60 * 1_000L
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
        val TRANSCRIPT_MAGIC = "KMT1".toByteArray(Charsets.US_ASCII)
        val SUMMARY_MAGIC = "KMS1".toByteArray(Charsets.US_ASCII)
        const val T_CREATED = "createdAt"
        const val T_NAMES = "names"
        const val T_TURNS = "turns"
        const val T_SPEAKER = "speaker"
        const val T_TEXT = "text"
    }
}

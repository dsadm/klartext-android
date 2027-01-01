package de.dsadm.klartext.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.GeneralSecurityException
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * A Diktat whose recognition failed, kept for another try. Once that worked ([transcribed]) only
 * its text is left. Holds neither audio nor text.
 */
data class KeptDictation(val id: String, val createdAt: Long, val transcribed: Boolean = false)

/** What was spoken, and the mode it was spoken in ([de.dsadm.klartext.core.Mode.id]). */
class KeptRecording(val samples: FloatArray, val modeId: String)

/**
 * Recordings of Diktate the recognition failed on, for at most [KEEP_MILLIS] and at most
 * [MAX_RECORDINGS] of them. One file each in app-private storage, excluded from backup like
 * everything else; mode, audio and a later text are AES-GCM encrypted before they reach the disk, with a key
 * that never leaves the Android Keystore. Only the time is readable, in the file name, so that
 * expired ones go without opening them.
 */
class KeptDictations(
    filesDir: File,
    private val sealer: Sealer = KeystoreSealer(KEY_ALIAS),
    private val clock: () -> Long = System::currentTimeMillis,
) {
    constructor(context: Context) : this(context.applicationContext.filesDir)

    private val dir = File(filesDir, DIR)
    private val mutex = Mutex()
    private val state = MutableStateFlow<List<KeptDictation>?>(null)

    /** Newest first; null until [refresh] or [keep] ran once. */
    val dictations: StateFlow<List<KeptDictation>?> = state.asStateFlow()

    /** Deletes what is expired. Cheap: reads only the file names. */
    suspend fun refresh() = locked { tidy() }

    /**
     * Keeps [samples] (16 kHz mono). When this returns, they are on disk, even if the caller was
     * cancelled meanwhile.
     *
     * @throws IOException or [GeneralSecurityException] when they could not be kept; nothing is left behind then.
     */
    suspend fun keep(samples: FloatArray, modeId: String) = withContext(NonCancellable) {
        locked {
            val sealed = sealer.seal(encode(samples, modeId))
            if (!dir.isDirectory && !dir.mkdirs()) throw IOException("No folder for kept dictations")
            write(File(dir, "${clock()}_${UUID.randomUUID()}$SUFFIX"), sealed)
            tidy()
        }
    }

    /** Null when it is gone, expired or can't be opened any more; then it is deleted, too. */
    suspend fun open(id: String): KeptRecording? = locked {
        tidy()
        val file = file(id)
        if (!file.isFile) return@locked null
        try {
            decode(sealer.open(file.readBytes()))
        } catch (_: GeneralSecurityException) {
            // Key gone: nobody can ever listen to it again.
            file.delete()
            tidy()
            null
        }
    }

    /**
     * Another try worked: [text] takes the place of the recording, for the rest of its 24 hours or
     * until the user deletes it. The recording goes only once the text is on disk.
     */
    suspend fun replaceByText(id: String, text: String) = withContext(NonCancellable) {
        locked {
            write(File(dir, id + TEXT_SUFFIX), sealer.seal(text.toByteArray(Charsets.UTF_8)))
            file(id).delete()
            tidy()
        }
    }

    /** The text of a [KeptDictation.transcribed] one; null when it is gone or can't be read any more. */
    suspend fun text(id: String): String? = locked {
        val file = File(dir, id + TEXT_SUFFIX)
        try {
            if (file.isFile) String(sealer.open(file.readBytes()), Charsets.UTF_8) else null
        } catch (_: GeneralSecurityException) {
            file.delete()
            null
        } catch (_: IOException) {
            null
        }
    }

    suspend fun delete(id: String) = withContext(NonCancellable) {
        locked {
            file(id).delete()
            File(dir, id + TEXT_SUFFIX).delete()
            tidy()
        }
    }

    private suspend fun <T> locked(block: () -> T): T = withContext(Dispatchers.IO) { mutex.withLock { block() } }

    private fun write(file: File, sealed: ByteArray) {
        val temp = File(dir, file.name + TEMP)
        try {
            FileOutputStream(temp).use {
                it.write(sealed)
                it.fd.sync()
            }
            if (!temp.renameTo(file)) throw IOException("Kept dictation could not be saved")
        } finally {
            temp.delete()
        }
    }

    private fun file(id: String) = File(dir, id + SUFFIX)

    private fun tidy() {
        val now = clock()
        // Every write holds the lock until it is renamed, so a temp file here is left from a crash.
        val (kept, gone) = dir.listFiles().orEmpty().map { it to dictation(it) }.partition { (_, dictation) ->
            // A clock set back must not keep a recording longer, so a far future counts as expired.
            dictation != null && abs(now - dictation.createdAt) < KEEP_MILLIS
        }
        val newest = kept.sortedByDescending { it.second!!.createdAt }
        (gone + newest.drop(MAX_RECORDINGS)).forEach { it.first.delete() }
        state.value = newest.take(MAX_RECORDINGS).map { it.second!! }
    }

    private fun dictation(file: File): KeptDictation? {
        val suffix = listOf(SUFFIX, TEXT_SUFFIX).firstOrNull { file.name.endsWith(it) } ?: return null
        val id = file.name.removeSuffix(suffix)
        val transcribed = suffix == TEXT_SUFFIX
        // Cut short between saving the text and deleting the recording: the text wins.
        if (!transcribed && File(dir, id + TEXT_SUFFIX).isFile) return null
        return id.substringBefore('_').toLongOrNull()?.let { KeptDictation(id, it, transcribed) }
    }

    private fun encode(samples: FloatArray, modeId: String): ByteArray {
        val pcm = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach { pcm.putShort((it.coerceIn(-1f, 1f) * Short.MAX_VALUE).roundToInt().toShort()) }
        val bytes = ByteArrayOutputStream(pcm.capacity() + 64)
        DataOutputStream(bytes).run {
            writeUTF(modeId)
            write(pcm.array())
        }
        return bytes.toByteArray()
    }

    private fun decode(plain: ByteArray): KeptRecording {
        val input = DataInputStream(ByteArrayInputStream(plain))
        val modeId = input.readUTF()
        val pcm = ByteBuffer.wrap(input.readBytes()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        return KeptRecording(FloatArray(pcm.remaining()) { pcm.get(it) / Short.MAX_VALUE.toFloat() }, modeId)
    }

    companion object {
        const val KEEP_MILLIS: Long = 24L * 60 * 60 * 1000

        /** A Diktat lasts five minutes at most, so this is under 50 MB. */
        const val MAX_RECORDINGS = 5
        private const val DIR = "dictations"
        private const val SUFFIX = ".rec"
        private const val TEXT_SUFFIX = ".txt"
        private const val TEMP = ".tmp"
        private const val KEY_ALIAS = "klartext_dictations"
    }
}

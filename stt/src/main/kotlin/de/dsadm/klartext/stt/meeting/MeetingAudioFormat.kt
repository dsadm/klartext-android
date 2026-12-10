package de.dsadm.klartext.stt.meeting

import java.io.Closeable
import java.io.DataInputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypted meeting audio (16 kHz mono PCM16), written as a stream of independent chunks:
 *
 *     "KMA2" [file id: 16 random bytes]                               file header
 *     [length: Int32 BE][IV: 12 bytes][ciphertext + 16-byte tag]   repeated, length = 12 + ciphertext + tag
 *
 * Each chunk is AES-GCM with its own random IV. Magic, file id and the chunk's index go in as
 * associated data, so chunks can't be changed, swapped, dropped in the middle or moved into
 * another recording (all recordings share one key, the file id tells them apart).
 *
 * Deliberately accepted: chunks missing at the END. A chunk reaches the disk in one write, so
 * after the process dies everything up to the last complete chunk stays readable and an
 * incomplete tail is ignored; the format can't tell that apart from someone cutting the file.
 */
internal object MeetingAudioFormat {
    val MAGIC = byteArrayOf('K'.code.toByte(), 'M'.code.toByte(), 'A'.code.toByte(), '2'.code.toByte())
    const val FILE_ID_BYTES = 16
    const val TRANSFORMATION = "AES/GCM/NoPadding"
    const val IV_BYTES = 12
    const val TAG_BYTES = 16

    fun aad(fileId: ByteArray, index: Long): ByteArray =
        ByteBuffer.allocate(MAGIC.size + FILE_ID_BYTES + Long.SIZE_BYTES).put(MAGIC).put(fileId).putLong(index).array()
}

/**
 * Buffers PCM16 samples and seals every [chunkSamples] of them into one chunk.
 * Writes go straight to [out]; pass an unbuffered stream (e.g. FileOutputStream) so a chunk
 * is with the OS as soon as [write] returns. [close] seals the remainder and closes [out].
 */
class MeetingAudioWriter(
    private val out: OutputStream,
    private val key: SecretKey,
    private val chunkSamples: Int = DEFAULT_CHUNK_SAMPLES,
) : Closeable {
    private val pending = ShortArray(chunkSamples)
    private var pendingSize = 0
    private var index = 0L
    private val fileId = ByteArray(MeetingAudioFormat.FILE_ID_BYTES).also(SecureRandom()::nextBytes)

    init {
        require(chunkSamples > 0)
        out.write(MeetingAudioFormat.MAGIC + fileId)
    }

    fun write(samples: ShortArray, offset: Int, length: Int) {
        var from = offset
        val end = offset + length
        while (from < end) {
            val n = minOf(end - from, chunkSamples - pendingSize)
            System.arraycopy(samples, from, pending, pendingSize, n)
            pendingSize += n
            from += n
            if (pendingSize == chunkSamples) seal()
        }
    }

    /** Seals what is buffered as a (shorter) chunk, e.g. right before stopping. */
    fun flush() {
        if (pendingSize > 0) seal()
        out.flush()
    }

    override fun close() {
        try {
            flush()
        } finally {
            out.close()
        }
    }

    private fun seal() {
        val plain = ByteBuffer.allocate(pendingSize * 2).order(ByteOrder.LITTLE_ENDIAN)
        plain.asShortBuffer().put(pending, 0, pendingSize)
        val cipher = Cipher.getInstance(MeetingAudioFormat.TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(MeetingAudioFormat.aad(fileId, index))
        val sealed = cipher.doFinal(plain.array())
        val iv = cipher.iv
        val chunk = ByteBuffer.allocate(Int.SIZE_BYTES + iv.size + sealed.size)
            .putInt(iv.size + sealed.size).put(iv).put(sealed).array()
        // One write per chunk: either the whole chunk is in the file or the tail is incomplete.
        out.write(chunk)
        pendingSize = 0
        index++
    }

    companion object {
        /** One second at 16 kHz. */
        const val DEFAULT_CHUNK_SAMPLES = 16_000
    }
}

/** Streams the samples of a file written by [MeetingAudioWriter] back, chunk by chunk. */
class MeetingAudioReader(input: InputStream, private val key: SecretKey) {
    private val data = DataInputStream(input)
    private var fileId: ByteArray? = null
    private var index = 0L
    private var ended = false

    /**
     * Calls [onChunk] for every complete chunk in order. An incomplete tail (the process died
     * mid-write) ends the stream quietly.
     */
    fun forEachChunk(onChunk: (ShortArray) -> Unit) {
        while (true) onChunk(next() ?: return)
    }

    /**
     * The samples of the next complete chunk, or null at the end of the readable part.
     * Throws [MeetingAudioCorruptException] for a chunk that doesn't authenticate.
     */
    fun next(): ShortArray? {
        if (ended) return null
        val id = fileId ?: data.readHeader()?.also { fileId = it } ?: return end()
        val length = data.readChunkLength() ?: return end()
        val body = data.readComplete(length) ?: return end()
        val cipher = Cipher.getInstance(MeetingAudioFormat.TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(MeetingAudioFormat.TAG_BYTES * 8, body, 0, MeetingAudioFormat.IV_BYTES))
        cipher.updateAAD(MeetingAudioFormat.aad(id, index))
        val plain = try {
            cipher.doFinal(body, MeetingAudioFormat.IV_BYTES, length - MeetingAudioFormat.IV_BYTES)
        } catch (e: GeneralSecurityException) {
            // A complete chunk that doesn't authenticate: changed, reordered, from another file or key.
            throw MeetingAudioCorruptException("Abschnitt $index lässt sich nicht entschlüsseln", e)
        }
        val samples = ShortArray(plain.size / 2)
        ByteBuffer.wrap(plain).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples)
        index++
        return samples
    }

    private fun end(): ShortArray? {
        ended = true
        return null
    }

    companion object {
        /**
         * Samples in all complete chunks, read from the chunk lengths alone (GCM keeps the
         * length), so a recording cut short by a crash gets its duration back without the key.
         */
        fun readableSamples(input: InputStream): Long {
            val data = DataInputStream(input)
            if (data.readHeader() == null) return 0
            var samples = 0L
            while (true) {
                val length = data.readChunkLength() ?: return samples
                if (!data.skipComplete(length)) return samples
                samples += (length - MIN_BODY) / 2
            }
        }

        private const val MIN_BODY = MeetingAudioFormat.IV_BYTES + MeetingAudioFormat.TAG_BYTES
        /** Generous upper bound so a garbled length can't make us allocate gigabytes. */
        private const val MAX_BODY = MIN_BODY + 4 * 1024 * 1024

        /** The file id, or null when the file is empty or cut inside the header. */
        private fun DataInputStream.readHeader(): ByteArray? {
            val magic = readComplete(MeetingAudioFormat.MAGIC.size) ?: return null
            if (!magic.contentEquals(MeetingAudioFormat.MAGIC)) throw MeetingAudioCorruptException("Kein Meeting-Audio")
            return readComplete(MeetingAudioFormat.FILE_ID_BYTES)
        }

        /** Length of the next chunk body, or null at the end of the readable part. */
        private fun DataInputStream.readChunkLength(): Int? {
            val bytes = readComplete(Int.SIZE_BYTES) ?: return null
            val length = ByteBuffer.wrap(bytes).int
            // Zeros where the length belongs: the file was extended but never written.
            if (length == 0) return null
            if (length < MIN_BODY || length > MAX_BODY) throw MeetingAudioCorruptException("Ungültige Länge $length")
            return length
        }

        /** Exactly [size] bytes, or null when the stream ends before that. */
        private fun DataInputStream.readComplete(size: Int): ByteArray? {
            val bytes = ByteArray(size)
            return try {
                readFully(bytes)
                bytes
            } catch (_: EOFException) {
                null
            }
        }

        private fun DataInputStream.skipComplete(size: Int): Boolean {
            var left = size
            while (left > 0) {
                val skipped = skipBytes(left)
                if (skipped > 0) {
                    left -= skipped
                } else {
                    // skip() may stall without being at the end; one read tells.
                    if (read() < 0) return false
                    left -= 1
                }
            }
            return true
        }
    }
}

/** The file was changed, belongs to another key, or is not meeting audio at all. */
class MeetingAudioCorruptException(message: String, cause: Throwable? = null) : java.io.IOException(message, cause)

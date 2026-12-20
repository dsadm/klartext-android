package de.dsadm.klartext.core.files

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/**
 * Copies a downloaded model file into storage only the app can write, checking the bytes on the
 * way. The checksum covers exactly what was written, so the copy cannot differ from what was
 * checked, no matter what happens to the source afterwards.
 */
object VerifiedCopy {
    /**
     * Copies [source] to [target] if it has [sizeBytes] and [sha256]. Returns false and leaves
     * [target] as it was when it does not match. A read or write error (e.g. a full disk) is thrown;
     * no partial file stays behind. The source is never changed.
     */
    fun copy(source: File, target: File, sizeBytes: Long, sha256: String): Boolean {
        if (source.isFile && source.length() != sizeBytes) return false
        val dir = target.absoluteFile.parentFile ?: throw IOException("no directory for $target")
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("cannot create $dir")
        val partial = File(dir, "${target.name}.partial")
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var copied = 0L
            source.inputStream().use { input ->
                FileOutputStream(partial).use { output ->
                    val buffer = ByteArray(BUFFER_BYTES)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        copied += read
                        if (copied > sizeBytes) return false
                        digest.update(buffer, 0, read)
                        output.write(buffer, 0, read)
                    }
                    output.fd.sync()
                }
            }
            val hex = digest.digest().joinToString("") { "%02x".format(it) }
            if (copied != sizeBytes || !hex.equals(sha256, ignoreCase = true)) return false
            Files.move(partial.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            return true
        } finally {
            partial.delete()
        }
    }

    private const val BUFFER_BYTES = 1 shl 20
}

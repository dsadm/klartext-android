package de.dsadm.klartext.stt.model

import java.io.File
import java.security.MessageDigest

/** Checks downloaded model files: present, right size, right SHA-256. */
object ModelVerifier {
    /** Missing files win over corrupt ones: they have to be downloaded first anyway. */
    fun check(dir: File, spec: ModelSpec): ModelCheck {
        val missing = spec.files.filterNot { File(dir, it.name).isFile }.map { it.name }
        if (missing.isNotEmpty()) return ModelCheck.Missing(missing)
        // Size first: cheap, and catches truncated downloads without hashing ~650 MB.
        val corrupt = spec.files.filter { file ->
            val onDisk = File(dir, file.name)
            onDisk.length() != file.sizeBytes || !sha256(onDisk).equals(file.sha256, ignoreCase = true)
        }.map { it.name }
        return if (corrupt.isEmpty()) ModelCheck.Ready else ModelCheck.Corrupt(corrupt)
    }

    internal fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered(1 shl 20).use { input ->
            val buffer = ByteArray(1 shl 20)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

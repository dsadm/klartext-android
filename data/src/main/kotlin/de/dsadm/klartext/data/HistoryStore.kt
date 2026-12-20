package de.dsadm.klartext.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import de.dsadm.klartext.core.Mode
import de.dsadm.klartext.core.history.History
import de.dsadm.klartext.core.history.HistoryEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The last texts Klartext wrote, only while the user has the history switched on.
 * One file, AES-GCM encrypted with a key that never leaves the Android Keystore; excluded
 * from backup like everything else. Entries older than seven days are dropped on every
 * read and write.
 */
class HistoryStore(context: Context, private val clock: () -> Long = System::currentTimeMillis) {
    private val file = File(context.applicationContext.filesDir, FILE_NAME)
    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(HistoryEntry.serializer())
    private val state = MutableStateFlow<List<HistoryEntry>?>(null)

    /** Current entries, newest first; null until [refresh] ran once. */
    val entries: StateFlow<List<HistoryEntry>?> = state.asStateFlow()

    suspend fun refresh() = update { it }

    suspend fun add(text: String, source: HistoryEntry.Source, mode: Mode) {
        val entry = HistoryEntry(UUID.randomUUID().toString(), text.trim(), clock(), source, mode)
        update { History.adding(entry, it, clock()) }
    }

    suspend fun delete(id: String) = update { list -> list.filterNot { it.id == id } }

    /** Puts a just deleted [entry] back (undo); the retention rules still apply. */
    suspend fun restore(entry: HistoryEntry) = update { list -> list.filterNot { it.id == entry.id } + entry }

    /** Deletes every entry and the file itself, e.g. when the history is switched off. */
    suspend fun clear() = withContext(Dispatchers.IO) {
        mutex.withLock {
            file.delete()
            state.value = emptyList()
        }
    }

    private suspend fun update(change: (List<HistoryEntry>) -> List<HistoryEntry>) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val next = History.kept(change(read()), clock())
            write(next)
            state.value = next
        }
    }

    private fun read(): List<HistoryEntry> {
        if (!file.isFile) return emptyList()
        return try {
            val bytes = file.readBytes()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(TAG_BITS, bytes, 0, IV_BYTES))
            json.decodeFromString(serializer, String(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES), Charsets.UTF_8))
        } catch (_: GeneralSecurityException) {
            // Key gone (e.g. data restored onto another device): the old history is unreadable.
            file.delete()
            emptyList()
        } catch (_: IllegalArgumentException) {
            file.delete()
            emptyList()
        }
    }

    private fun write(entries: List<HistoryEntry>) {
        if (entries.isEmpty()) {
            file.delete()
            return
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val sealed = cipher.iv + cipher.doFinal(json.encodeToString(serializer, entries).toByteArray(Charsets.UTF_8))
        val temp = File(file.parentFile, "$FILE_NAME.tmp")
        temp.writeBytes(sealed)
        if (!temp.renameTo(file)) {
            file.delete()
            temp.renameTo(file)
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
        const val FILE_NAME = "history.bin"
        const val KEY_ALIAS = "klartext_history"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}

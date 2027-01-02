package de.dsadm.klartext.data

import android.content.Context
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
import java.util.UUID

/**
 * The last texts Klartext wrote, only while the user has the history switched on.
 * One file, AES-GCM encrypted with a key that never leaves the Android Keystore; excluded
 * from backup like everything else. Entries older than seven days are dropped on every
 * read and write.
 */
class HistoryStore(
    directory: File,
    private val sealer: Sealer = KeystoreSealer(KEY_ALIAS),
    private val failures: SaveFailures = SaveFailures(),
    private val clock: () -> Long = System::currentTimeMillis,
) {
    constructor(context: Context, failures: SaveFailures) : this(context.applicationContext.filesDir, failures = failures)

    private val file = File(directory, FILE_NAME)
    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(HistoryEntry.serializer())
    private val state = MutableStateFlow<List<HistoryEntry>?>(null)

    /** Current entries, newest first; null until [refresh] ran once. */
    val entries: StateFlow<List<HistoryEntry>?> = state.asStateFlow()

    /** Reads the entries and drops the old ones. Never throws: the keyboard does this whenever it starts. */
    suspend fun refresh() {
        // After a failure the screen must not wait for entries forever.
        if (!failures.attemptQuietly { update { it } }) state.compareAndSet(null, emptyList())
    }

    /** Throws when the entry can't be stored. */
    suspend fun add(text: String, source: HistoryEntry.Source, mode: Mode) {
        val entry = HistoryEntry(UUID.randomUUID().toString(), text.trim(), clock(), source, mode.id, (mode as? Mode.Custom)?.name)
        update { History.adding(entry, it, clock()) }
    }

    /** When it can't be stored, the entry stays and the user hears about it ([SaveFailures]); so does [restore]. */
    suspend fun delete(id: String) = failures.attempt { update { list -> list.filterNot { it.id == id } } }

    /** Puts a just deleted [entry] back (undo); the retention rules still apply. */
    suspend fun restore(entry: HistoryEntry) = failures.attempt { update { list -> list.filterNot { it.id == entry.id } + entry } }

    /** Deletes every entry and the file itself, e.g. when the history is switched off. */
    suspend fun clear() = withContext(Dispatchers.IO) {
        mutex.withLock {
            file.delete()
            state.value = emptyList()
        }
    }

    private suspend fun update(change: (List<HistoryEntry>) -> List<HistoryEntry>) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val stored = read()
            val next = History.kept(change(stored), clock())
            // Mostly nothing changed, and then nothing has to be written that could fail.
            if (next != stored) write(next)
            state.value = next
        }
    }

    private fun read(): List<HistoryEntry> {
        if (!file.isFile) return emptyList()
        return try {
            json.decodeFromString(serializer, String(sealer.open(file.readBytes()), Charsets.UTF_8))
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
        val sealed = sealer.seal(json.encodeToString(serializer, entries).toByteArray(Charsets.UTF_8))
        val temp = File(file.parentFile, "$FILE_NAME.tmp")
        temp.writeBytes(sealed)
        if (!temp.renameTo(file)) {
            file.delete()
            temp.renameTo(file)
        }
    }

    private companion object {
        const val FILE_NAME = "history.bin"
        const val KEY_ALIAS = "klartext_history"
    }
}

package de.dsadm.klartext.testing

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import de.dsadm.klartext.data.Sealer
import de.dsadm.klartext.data.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.extension.AfterEachCallback
import org.junit.jupiter.api.extension.BeforeEachCallback
import org.junit.jupiter.api.extension.ExtensionContext
import androidx.datastore.core.okio.OkioStorage
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.datastore.preferences.core.PreferencesSerializer
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.File
import java.io.IOException

/**
 * viewModelScope runs on Dispatchers.Main; on the JVM that is a test dispatcher. ViewModels made
 * through [keep] are cleared after each test, so their scopes don't run on into the next one.
 * Main is replaced per test, not reset: a store's disk work finishing late still finds a dispatcher.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherExtension : BeforeEachCallback, AfterEachCallback {
    private var store = ViewModelStore()
    private var count = 0

    fun <T : ViewModel> keep(viewModel: T): T {
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <V : ViewModel> create(modelClass: Class<V>): V = viewModel as V
        }
        return ViewModelProvider(store, factory)["vm${count++}", viewModel.javaClass]
    }

    override fun beforeEach(context: ExtensionContext) = Dispatchers.setMain(UnconfinedTestDispatcher())

    override fun afterEach(context: ExtensionContext) {
        store.clear()
        store = ViewModelStore()
    }
}

/**
 * The real settings, in a DataStore file in [dir] instead of the app's. Okio storage, because the
 * plain file storage can't replace the file on Windows (rename over an existing file).
 */
fun testSettings(dir: File) = SettingsRepository(testPreferences(dir))

/** The DataStore under [testSettings], for putting in what an older version stored. */
fun testPreferences(dir: File) = PreferenceDataStoreFactory.create(
    corruptionHandler = SettingsRepository.corruptionHandler,
    storage = OkioStorage(FileSystem.SYSTEM, PreferencesSerializer) { File(dir, "settings.preferences_pb").toOkioPath() },
)

/** Settings on a full disk: reading works, every change fails. */
fun fullDisk(stored: DataStore<Preferences>) = object : DataStore<Preferences> {
    override val data = stored.data
    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
        transform(stored.data.first())
        throw IOException("No space left on device")
    }
}

/** Stands in for the Android Keystore: reversible, and the bytes on disk are not the plain text. */
object ReversingSealer : Sealer {
    override fun seal(plain: ByteArray) = plain.reversedArray()
    override fun open(sealed: ByteArray) = sealed.reversedArray()
}

/**
 * Waits for a value matching [predicate]. Stores do their disk work on Dispatchers.IO, i.e. in
 * real time, so this waits in real time too (outside the virtual clock of runTest).
 */
suspend fun <T> Flow<T>.awaitFirst(predicate: (T) -> Boolean): T =
    withContext(Dispatchers.Default) { withTimeout(5_000) { first(predicate) } }

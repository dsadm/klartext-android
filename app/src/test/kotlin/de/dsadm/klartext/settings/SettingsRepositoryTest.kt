package de.dsadm.klartext.settings

import de.dsadm.klartext.core.ai.TextImprovementSettings.TextTone
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import de.dsadm.klartext.ai.ProviderConfig
import de.dsadm.klartext.ai.ProviderKind
import de.dsadm.klartext.core.Mode
import de.dsadm.klartext.data.SaveFailures
import de.dsadm.klartext.data.SettingsRepository
import de.dsadm.klartext.testing.fullDisk
import de.dsadm.klartext.testing.testPreferences
import de.dsadm.klartext.testing.testSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/** What the settings read back; lives here because the real DataStore is set up in this module. */
@OptIn(ExperimentalCoroutinesApi::class)
class SettingsRepositoryTest {
    @TempDir
    lateinit var dir: File

    private val settings by lazy { testSettings(dir) }

    private val email = Mode.Custom("custom-1", "Als E-Mail", "Schreib eine E-Mail.")

    /** Settings as an older version, or a newer one with other modes, left them. */
    private suspend fun stored(vararg values: Pair<String, String>): SettingsRepository {
        val store = testPreferences(dir)
        store.edit { prefs -> values.forEach { (key, value) -> prefs[stringPreferencesKey(key)] = value } }
        return SettingsRepository(store)
    }

    @Test
    fun `modes stored by version 0_1 are read unchanged`() = runTest {
        val read = stored("default_mode" to "GELASSEN", "app_modes" to """{"com.whatsapp":"LOCKER","org.mail":"SAUBER"}""").current()
        assertEquals(Mode.GELASSEN, read.defaultMode)
        assertEquals(mapOf("com.whatsapp" to Mode.LOCKER, "org.mail" to Mode.SAUBER), read.appModes)
        assertEquals(Mode.builtIn, read.modes)
    }

    @Test
    fun `an unknown default mode is Woertlich, an unknown app mode follows the default`() = runTest {
        val read = stored("default_mode" to "custom-weg", "app_modes" to """{"a":"custom-weg","b":"SAUBER"}""").current()
        assertEquals(Mode.WOERTLICH, read.defaultMode)
        assertEquals(mapOf("b" to Mode.SAUBER), read.appModes)
    }

    @Test
    fun `consent for meetings is for one provider and is replaced by the next`() = runTest {
        val openAi = ProviderConfig(ProviderKind.OPENAI)
        val mistral = ProviderConfig(ProviderKind.MISTRAL)
        assertFalse(settings.current().allowsMeetings(openAi))
        assertTrue(settings.current().allowsMeetings(ProviderConfig(ProviderKind.ON_DEVICE)))
        settings.allowMeetings(openAi)
        assertTrue(settings.current().allowsMeetings(openAi))
        settings.allowMeetings(mistral)
        assertFalse(settings.current().allowsMeetings(openAi))
        // Another model keeps it; going elsewhere and coming back does not.
        settings.setProvider(mistral.copy(model = "other"))
        assertTrue(settings.current().allowsMeetings(mistral))
        settings.setProvider(ProviderConfig(ProviderKind.ON_DEVICE))
        settings.setProvider(mistral)
        assertFalse(settings.current().allowsMeetings(mistral))
    }

    @Test
    fun `own modes can be default and app mode`() = runTest {
        settings.saveCustomMode(email)
        settings.setDefaultMode(email)
        settings.setAppModes(mapOf("org.mail" to email))
        val read = settings.current()
        assertEquals(Mode.builtIn + email, read.modes)
        assertEquals(email, read.defaultMode)
        assertEquals(mapOf("org.mail" to email), read.appModes)
    }

    @Test
    fun `a changed own mode keeps its place and its assignments`() = runTest {
        val list = Mode.Custom("custom-2", "Stichpunkte", "Mach eine Liste.")
        settings.saveCustomMode(email)
        settings.saveCustomMode(list)
        settings.setDefaultMode(email)
        val changed = email.copy(name = "E-Mail kurz")
        settings.saveCustomMode(changed)
        assertEquals(listOf(changed, list), settings.current().customModes)
        assertEquals(changed, settings.current().defaultMode)
    }

    @Test
    fun `deleting an own mode frees its apps and the default`() = runTest {
        settings.saveCustomMode(email)
        settings.setDefaultMode(email)
        settings.setAppModes(mapOf("org.mail" to email, "com.whatsapp" to Mode.LOCKER))
        settings.deleteCustomMode(email.id)
        val read = settings.current()
        assertEquals(emptyList<Mode.Custom>(), read.customModes)
        assertEquals(Mode.WOERTLICH, read.defaultMode)
        assertEquals(mapOf("com.whatsapp" to Mode.LOCKER), read.appModes)
    }

    @Test
    fun `deleting an own mode leaves the assignments a new user starts with`() = runTest {
        settings.saveCustomMode(email)
        settings.deleteCustomMode(email.id)
        assertEquals(SettingsRepository.DEFAULT_APP_MODES, settings.current().appModes)
    }

    @Test
    fun `quick changes don't overwrite each other`() = runTest {
        withContext(Dispatchers.Default) {
            repeat(20) { i ->
                launch { settings.updateDictionary { it.copy(terms = it.terms + "Begriff $i") } }
                launch { settings.updateAppModes { it + ("app.$i" to Mode.SAUBER) } }
            }
        }
        assertEquals(20, settings.current().dictionary.terms.size)
        assertEquals(20, settings.current().appModes.keys.count { it.startsWith("app.") })
    }

    @Test
    fun `a change that can't be saved is reported, not thrown`() = runTest {
        val errors = mutableListOf<Throwable>()
        val full = SettingsRepository(fullDisk(testPreferences(dir)), SaveFailures { errors += it })
        val told = async(UnconfinedTestDispatcher(testScheduler)) { full.failures.events.first() }
        assertFalse(full.setDefaultMode(Mode.SAUBER))
        told.await()
        assertEquals(listOf("No space left on device"), errors.map { it.message })
        assertEquals(Mode.WOERTLICH, full.current().defaultMode)
    }

    @Test
    fun `a damaged file starts over and can be saved again`() = runTest {
        File(dir, "settings.preferences_pb").writeBytes(ByteArray(40) { -1 })
        assertEquals(Mode.WOERTLICH, settings.current().defaultMode)
        assertTrue(settings.setDefaultMode(Mode.SAUBER))
        assertEquals(Mode.SAUBER, settings.current().defaultMode)
    }

    @Test
    fun `the Sauber tone starts neutral and is kept`() = runTest {
        assertEquals(TextTone.NEUTRAL, settings.current().sauberTone)
        settings.setSauberTone(TextTone.FORMAL)
        assertEquals(TextTone.FORMAL, settings.current().sauberTone)
    }
}

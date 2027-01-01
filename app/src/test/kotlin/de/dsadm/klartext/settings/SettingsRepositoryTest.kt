package de.dsadm.klartext.settings

import de.dsadm.klartext.core.ai.TextImprovementSettings.TextTone
import de.dsadm.klartext.testing.testSettings
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/** What the settings read back; lives here because the real DataStore is set up in this module. */
class SettingsRepositoryTest {
    @TempDir
    lateinit var dir: File

    private val settings by lazy { testSettings(dir) }

    @Test
    fun `the Sauber tone starts neutral and is kept`() = runTest {
        assertEquals(TextTone.NEUTRAL, settings.current().sauberTone)
        settings.setSauberTone(TextTone.FORMAL)
        assertEquals(TextTone.FORMAL, settings.current().sauberTone)
    }
}

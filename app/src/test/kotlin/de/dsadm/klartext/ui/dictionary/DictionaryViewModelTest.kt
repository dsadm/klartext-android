package de.dsadm.klartext.ui.dictionary

import de.dsadm.klartext.core.text.TermReplacement
import de.dsadm.klartext.data.Dictionary
import de.dsadm.klartext.testing.MainDispatcherExtension
import de.dsadm.klartext.testing.awaitFirst
import de.dsadm.klartext.testing.testSettings
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import org.junit.jupiter.api.io.TempDir
import java.io.File

class DictionaryViewModelTest {
    @JvmField
    @RegisterExtension
    val main = MainDispatcherExtension()

    @TempDir
    lateinit var dir: File

    private val settings by lazy { testSettings(dir) }
    private val mfg = TermReplacement("mfg", "Mit freundlichen Grüßen")
    private val lg = TermReplacement("lg", "Liebe Grüße")

    private suspend fun rules(expected: List<TermReplacement>) =
        assertEquals(expected, settings.settings.awaitFirst { it.dictionary.replacements == expected }.dictionary.replacements)

    @Test
    fun `an edited replacement keeps its place and its lines`() = runTest {
        settings.setDictionary(Dictionary(replacements = listOf(mfg, lg)))
        main.keep(DictionaryViewModel(settings)).ersetzungSpeichern(" MfG ", "Mit freundlichen Grüßen\nAnna\n", ersetzt = mfg.id)
        rules(listOf(TermReplacement("MfG", "Mit freundlichen Grüßen\nAnna"), lg))
    }

    @Test
    fun `an empty side changes nothing`() = runTest {
        settings.setDictionary(Dictionary(replacements = listOf(mfg)))
        val viewModel = main.keep(DictionaryViewModel(settings))
        viewModel.ersetzungSpeichern("mfg", " \n ", ersetzt = mfg.id)
        viewModel.ersetzungSpeichern("lg", "Liebe Grüße", ersetzt = null)
        rules(listOf(mfg, lg))
    }
}

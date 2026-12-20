package de.dsadm.klartext.ui.provider

import de.dsadm.klartext.ai.KeyVault
import de.dsadm.klartext.ai.ProviderConfig
import de.dsadm.klartext.ai.ProviderKind
import de.dsadm.klartext.ai.Providers
import de.dsadm.klartext.llm.DeviceModelFiles
import de.dsadm.klartext.llm.model.LlmModelStatus
import de.dsadm.klartext.testing.MainDispatcherExtension
import de.dsadm.klartext.testing.awaitFirst
import de.dsadm.klartext.testing.testSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import org.junit.jupiter.api.io.TempDir
import java.io.File

class ProviderViewModelTest {
    @JvmField
    @RegisterExtension
    val main = MainDispatcherExtension()

    @TempDir
    lateinit var dir: File

    private val settings by lazy { testSettings(dir) }

    private val keys = object : KeyVault {
        val stored = mutableMapOf<ProviderKind, String>()
        override fun get(kind: ProviderKind) = stored[kind]
        override fun set(kind: ProviderKind, key: String) {
            stored[kind] = key
        }
        override fun clear(kind: ProviderKind) {
            stored -= kind
        }
        override fun has(kind: ProviderKind) = kind in stored
    }

    private val gemma = object : DeviceModelFiles {
        override val status = MutableStateFlow<LlmModelStatus>(LlmModelStatus.Ready)
        var deleted = 0
        override suspend fun startDownload() {}
        override fun observe(): Flow<LlmModelStatus> = status
        override suspend fun delete() {
            deleted++
            status.value = LlmModelStatus.NotLoaded
        }
    }

    private fun viewModel() = main.keep(ProviderViewModel(settings, Providers(keys), gemma))

    @Test
    fun `saving stores the provider and the typed key`() = runTest {
        val vm = viewModel()
        backgroundScope.launch { vm.zustand.collect {} }
        vm.zustand.awaitFirst { !it.laedt }
        vm.artWaehlen(ProviderKind.OPENAI)
        vm.schluesselSetzen("sk-test")

        vm.speichern()

        val zustand = vm.zustand.awaitFirst { it.gespeichert }
        assertTrue(zustand.eingerichtet)
        assertTrue(zustand.schluesselGespeichert)
        assertEquals("", zustand.schluessel)
        assertEquals(ProviderKind.OPENAI, settings.settings.first().provider?.kind)
        assertEquals("sk-test", keys.stored[ProviderKind.OPENAI])
    }

    @Test
    fun `removing forgets the provider and every key but keeps the model`() = runTest {
        settings.setProvider(ProviderConfig(ProviderKind.ON_DEVICE))
        keys.stored[ProviderKind.OPENAI] = "sk-alt"
        val vm = viewModel()
        backgroundScope.launch { vm.zustand.collect {} }
        vm.zustand.awaitFirst { it.eingerichtet }

        vm.entfernen(modellLoeschen = false)

        vm.zustand.awaitFirst { !it.eingerichtet && it.kind == null }
        assertNull(settings.settings.first().provider)
        assertEquals(emptyMap<ProviderKind, String>(), keys.stored)
        assertEquals(0, gemma.deleted)
    }

    @Test
    fun `removing with the model also deletes it`() = runTest {
        settings.setProvider(ProviderConfig(ProviderKind.ON_DEVICE))
        val vm = viewModel()
        backgroundScope.launch { vm.zustand.collect {} }
        vm.zustand.awaitFirst { it.eingerichtet }

        vm.entfernen(modellLoeschen = true)

        vm.zustand.awaitFirst { !it.eingerichtet && it.geraetModell == LlmModelStatus.NotLoaded }
        assertEquals(1, gemma.deleted)
        assertFalse(settings.settings.first().provider != null)
    }
}

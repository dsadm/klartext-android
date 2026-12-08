package de.dsadm.klartext.ai

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class OnDeviceProviderTest {
    private val http = OkHttpClient()
    private val config = ProviderConfig(ProviderKind.ON_DEVICE)

    private fun model(ready: Boolean) = object : OnDeviceModel {
        override val isReady = ready
        override val client = ChatClient { _, user -> "lokal: $user" }
    }

    @Test
    fun `the on-device provider answers with the model on the phone, without a key`() = runTest {
        val client = ChatClients.create(config, apiKey = null, http, onDevice = model(ready = true))
        assertEquals("lokal: Hallo", client.complete("Anweisung", "Hallo"))
    }

    @Test
    fun `without the downloaded model it reports the missing model`() = runTest {
        val client = ChatClients.create(config, apiKey = null, http, onDevice = model(ready = false))
        val e = assertThrows<ProviderException> { client.complete("Anweisung", "Hallo") }
        assertEquals(ProviderError.ModelMissing, e.error)
    }

    @Test
    fun `the on-device provider needs no key and no address`() {
        assertFalse(ProviderKind.ON_DEVICE.requiresKey)
        assertEquals(ApiFamily.ON_DEVICE, ProviderKind.ON_DEVICE.apiFamily)
    }

    @Test
    fun `preparing a mode hands the provider the same instruction the rewrite uses`() = runTest {
        val prepared = mutableListOf<String>()
        val used = mutableListOf<String>()
        val client = object : ChatClient {
            override suspend fun complete(system: String, user: String): String { used += system; return "Ich komme morgen." }
            override suspend fun prepare(system: String) { prepared += system }
        }
        val rewriter = ModeRewriter(client)

        rewriter.prepare(de.dsadm.klartext.core.Mode.SAUBER, customTerms = listOf("Klartext"))
        rewriter.rewrite("ich komme morgen", de.dsadm.klartext.core.Mode.SAUBER, customTerms = listOf("Klartext"))

        assertEquals(used, prepared)
    }

    @Test
    fun `Wörtlich prepares nothing`() = runTest {
        var prepared = false
        val client = object : ChatClient {
            override suspend fun complete(system: String, user: String) = user
            override suspend fun prepare(system: String) { prepared = true }
        }
        ModeRewriter(client).prepare(de.dsadm.klartext.core.Mode.WOERTLICH, emptyList())
        assertFalse(prepared)
    }
}

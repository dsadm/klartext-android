package de.dsadm.klartext.ai

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

/** Anthropic Messages API, shapes from the API reference. */
class AnthropicClientTest {
    private val server = MockWebServer()

    @BeforeEach fun start() = server.start()
    @AfterEach fun stop() = server.close()

    private fun client(model: String = ProviderKind.ANTHROPIC.defaultModel) = ChatClients.create(
        ProviderConfig(ProviderKind.ANTHROPIC, baseUrl = server.url("/v1").toString(), model = model),
        apiKey = "sk-ant-test",
        http = OkHttpClient(),
    )

    private val documentedResponse = """
        {
          "id": "msg_013Zva2CMHLNnXjNJJKqJ2EF",
          "type": "message",
          "role": "assistant",
          "model": "claude-opus-5-5",
          "content": [
            {"type": "thinking", "thinking": "", "signature": "EqQBCgIYAhIM"},
            {"type": "text", "text": "Hallo Welt."}
          ],
          "stop_reason": "end_turn",
          "stop_sequence": null,
          "usage": {"input_tokens": 2095, "output_tokens": 503}
        }
    """.trimIndent()

    @Test
    fun `a key that no header can carry is reported, not thrown, for every provider`() = runTest {
        for (kind in listOf(ProviderKind.ANTHROPIC, ProviderKind.OPENAI, ProviderKind.GEMINI)) {
            for (key in listOf("sk-abc…xyz", "sk-ä", "sk-a\nb")) {
                val client = ChatClients.create(ProviderConfig(kind, baseUrl = server.url("/v1").toString()), key, OkHttpClient())
                assertEquals(ProviderError.InvalidKey, client.connectionTest(), "$kind")
            }
        }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `an answer cut off at the token limit is not usable`() = runTest {
        server.enqueue(MockResponse.Builder().code(200).body(documentedResponse.replace("end_turn", "max_tokens")).build())
        assertEquals(ProviderError.BadResponse, assertThrows<ProviderException> { client().complete("s", "u") }.error)
    }

    @Test
    fun `sends top-level system and one user message to messages and returns the text blocks`() = runTest {
        server.enqueue(MockResponse.Builder().code(200).body(documentedResponse).build())

        val answer = client(model = "claude-haiku-4-5").complete(system = "Sei knapp.", user = "hallo welt")

        assertEquals("Hallo Welt.", answer)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/v1/messages", request.url.encodedPath)
        assertEquals("sk-ant-test", request.headers["x-api-key"])
        assertEquals("2026-10-21", request.headers["anthropic-version"])
        assertNull(request.headers["Authorization"])
        val body = Json.parseToJsonElement(request.body!!.utf8()).jsonObject
        assertEquals("claude-haiku-4-5", body["model"]!!.jsonPrimitive.content)
        assertEquals("Sei knapp.", body["system"]!!.jsonPrimitive.content)
        assertTrue(body["max_tokens"]!!.jsonPrimitive.int > 0)
        val messages = body["messages"]!!.jsonArray.map { it.jsonObject }
        assertEquals(1, messages.size)
        assertEquals("user", messages[0]["role"]!!.jsonPrimitive.content)
        assertEquals("hallo welt", messages[0]["content"]!!.jsonPrimitive.content)
        // Haiku 4.5 rejects effort and has no server-side fallback.
        assertNull(body["output_config"])
        assertNull(body["fallbacks"])
        assertNull(request.headers["anthropic-beta"])
    }

    @Test
    fun `the default model runs at low effort with server-side fallbacks`() = runTest {
        server.enqueue(MockResponse.Builder().code(200).body(documentedResponse).build())

        client().complete("s", "u")

        val request = server.takeRequest()
        val body = Json.parseToJsonElement(request.body!!.utf8()).jsonObject
        assertEquals("claude-opus-5-5", body["model"]!!.jsonPrimitive.content)
        assertEquals("low", body["output_config"]!!.jsonObject["effort"]!!.jsonPrimitive.content)
        assertEquals("default", body["fallbacks"]!!.jsonPrimitive.content)
        assertEquals("server-side-fallback-2026-07-01", request.headers["anthropic-beta"])
    }

    @Test
    fun `a refusal is a bad response`() = runTest {
        server.enqueue(MockResponse.Builder().code(200).body(
            """{"id": "msg_1", "type": "message", "role": "assistant", "model": "claude-opus-5-5", "content": [], "stop_reason": "refusal", "stop_details": {"type": "refusal", "category": null}, "usage": {"input_tokens": 10, "output_tokens": 0}}""",
        ).build())
        assertEquals(ProviderError.BadResponse, assertThrows<ProviderException> { client().complete("s", "u") }.error)
    }

    @Test
    fun `401 authentication error is unauthorized`() = runTest {
        server.enqueue(MockResponse.Builder().code(401).body(
            """{"type": "error", "error": {"type": "authentication_error", "message": "invalid x-api-key"}}""",
        ).build())
        assertEquals(ProviderError.Unauthorized, assertThrows<ProviderException> { client().complete("s", "u") }.error)
    }

    @Test
    fun `529 overloaded is a server error`() = runTest {
        server.enqueue(MockResponse.Builder().code(529).body(
            """{"type": "error", "error": {"type": "overloaded_error", "message": "Overloaded"}}""",
        ).build())
        assertEquals(ProviderError.Server(529), assertThrows<ProviderException> { client().complete("s", "u") }.error)
    }
}

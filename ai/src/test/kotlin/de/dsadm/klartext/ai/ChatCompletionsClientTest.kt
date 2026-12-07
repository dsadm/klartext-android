package de.dsadm.klartext.ai

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** OpenAI, Mistral, OpenRouter and own servers: Chat Completions as documented by OpenAI. */
class ChatCompletionsClientTest {
    private val server = MockWebServer()

    @BeforeEach fun start() = server.start()
    @AfterEach fun stop() = server.close()

    private fun config(kind: ProviderKind = ProviderKind.OPENAI) =
        ProviderConfig(kind = kind, baseUrl = server.url("/v1").toString(), model = "gpt-test")

    // Response body as in OpenAI's API reference ("The chat completion object").
    private val documentedResponse = """
        {
          "id": "chatcmpl-B9MHDbslfkBeAs8l4bebGdFOJ6PeG",
          "object": "chat.completion",
          "created": 1741570283,
          "model": "gpt-4o-2024-08-06",
          "choices": [
            {
              "index": 0,
              "message": {
                "role": "assistant",
                "content": "Hallo Welt.",
                "refusal": null,
                "annotations": []
              },
              "logprobs": null,
              "finish_reason": "stop"
            }
          ],
          "usage": {"prompt_tokens": 1117, "completion_tokens": 46, "total_tokens": 1163}
        }
    """.trimIndent()

    @Test
    fun `sends system and user message to chat completions and returns the answer`() = runTest {
        server.enqueue(MockResponse.Builder().code(200).body(documentedResponse).build())
        val client = ChatClients.create(config(), apiKey = "sk-test", http = OkHttpClient())

        val answer = client.complete(system = "Sei knapp.", user = "hallo welt")

        assertEquals("Hallo Welt.", answer)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/v1/chat/completions", request.url.encodedPath)
        assertEquals("Bearer sk-test", request.headers["Authorization"])
        val body = Json.parseToJsonElement(request.body!!.utf8()).jsonObject
        assertEquals("gpt-test", body["model"]!!.jsonPrimitive.content)
        val messages = body["messages"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("system", "user"), messages.map { it["role"]!!.jsonPrimitive.content })
        assertEquals(listOf("Sei knapp.", "hallo welt"), messages.map { it["content"]!!.jsonPrimitive.content })
    }
}

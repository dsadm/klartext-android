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
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

/** Gemini API `generateContent`, shapes from the API reference. */
class GeminiClientTest {
    private val server = MockWebServer()

    @BeforeEach fun start() = server.start()
    @AfterEach fun stop() = server.close()

    private fun client() = ChatClients.create(
        ProviderConfig(ProviderKind.GEMINI, baseUrl = server.url("/v1beta").toString(), model = "gemini-test"),
        apiKey = "AIza-test",
        http = OkHttpClient(),
    )

    private suspend fun errorOf(client: ChatClient) = assertThrows<ProviderException> { client.complete("s", "u") }.error

    private val documentedResponse = """
        {
          "candidates": [
            {
              "content": {
                "parts": [
                  {"text": "Hallo ", "thought": false},
                  {"text": "Welt."}
                ],
                "role": "model"
              },
              "finishReason": "STOP",
              "index": 0
            }
          ],
          "usageMetadata": {"promptTokenCount": 8, "candidatesTokenCount": 3, "totalTokenCount": 11},
          "modelVersion": "gemini-test"
        }
    """.trimIndent()

    @Test
    fun `an answer cut off at the token limit is not usable`() = runTest {
        server.enqueue(MockResponse.Builder().code(200).body(documentedResponse.replace("STOP", "MAX_TOKENS")).build())
        assertEquals(ProviderError.BadResponse, errorOf(client()))
    }

    @Test
    fun `sends system instruction and user content to generateContent and joins the parts`() = runTest {
        server.enqueue(MockResponse.Builder().code(200).body(documentedResponse).build())

        val answer = client().complete(system = "Sei knapp.", user = "hallo welt")

        assertEquals("Hallo Welt.", answer)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/v1beta/models/gemini-test:generateContent", request.url.encodedPath)
        assertEquals("AIza-test", request.headers["x-goog-api-key"])
        assertNull(request.url.queryParameter("key"), "the key stays out of the URL")
        val body = Json.parseToJsonElement(request.body!!.utf8()).jsonObject
        val systemParts = body["systemInstruction"]!!.jsonObject["parts"]!!.jsonArray
        assertEquals("Sei knapp.", systemParts[0].jsonObject["text"]!!.jsonPrimitive.content)
        val contents = body["contents"]!!.jsonArray.map { it.jsonObject }
        assertEquals(1, contents.size)
        assertEquals("user", contents[0]["role"]!!.jsonPrimitive.content)
        assertEquals("hallo welt", contents[0]["parts"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content)
    }

    @Test
    fun `thought parts are not part of the answer`() = runTest {
        server.enqueue(MockResponse.Builder().code(200).body(
            """{"candidates": [{"content": {"parts": [{"text": "Ich überlege ...", "thought": true}, {"text": "Hallo Welt."}], "role": "model"}, "finishReason": "STOP"}]}""",
        ).build())
        assertEquals("Hallo Welt.", client().complete("s", "u"))
    }

    @Test
    fun `a blocked prompt is a bad response`() = runTest {
        server.enqueue(MockResponse.Builder().code(200).body(
            """{"promptFeedback": {"blockReason": "SAFETY", "safetyRatings": []}, "usageMetadata": {"promptTokenCount": 8, "totalTokenCount": 8}}""",
        ).build())
        assertEquals(ProviderError.BadResponse, errorOf(client()))
    }

    @Test
    fun `an invalid key, which Gemini answers with 400, is unauthorized`() = runTest {
        server.enqueue(MockResponse.Builder().code(400).body(
            """
            {"error": {"code": 400, "message": "API key not valid. Please pass a valid API key.", "status": "INVALID_ARGUMENT",
              "details": [{"@type": "type.googleapis.com/google.rpc.ErrorInfo", "reason": "API_KEY_INVALID", "domain": "googleapis.com",
                "metadata": {"service": "generativelanguage.googleapis.com"}}]}}
            """.trimIndent(),
        ).build())
        assertEquals(ProviderError.Unauthorized, errorOf(client()))
    }

    @Test
    fun `resource exhausted is rate limited`() = runTest {
        server.enqueue(MockResponse.Builder().code(429).body(
            """{"error": {"code": 429, "message": "Resource has been exhausted (e.g. check quota).", "status": "RESOURCE_EXHAUSTED"}}""",
        ).build())
        assertEquals(ProviderError.RateLimited, errorOf(client()))
    }

    @Test
    fun `any other 400 stays a server error`() = runTest {
        server.enqueue(MockResponse.Builder().code(400).body(
            """{"error": {"code": 400, "message": "Request contains an invalid argument.", "status": "INVALID_ARGUMENT"}}""",
        ).build())
        assertEquals(ProviderError.Server(400), errorOf(client()))
    }
}

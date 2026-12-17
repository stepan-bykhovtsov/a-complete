package dev.bykhovtsov.acomplete

import com.intellij.openapi.progress.ProcessCanceledException
import com.sun.net.httpserver.HttpServer
import dev.bykhovtsov.acomplete.client.OpenRouterClient
import dev.bykhovtsov.acomplete.client.model.ApiError
import dev.bykhovtsov.acomplete.client.model.ChatChoice
import dev.bykhovtsov.acomplete.client.model.ChatCompletionRequest
import dev.bykhovtsov.acomplete.client.model.ChatCompletionResponse
import dev.bykhovtsov.acomplete.client.model.ChatMessage
import dev.bykhovtsov.acomplete.client.model.ConnectionTestResult
import dev.bykhovtsov.acomplete.client.model.ContentItem
import dev.bykhovtsov.acomplete.client.model.ContentPart
import dev.bykhovtsov.acomplete.client.model.FileAttachment
import dev.bykhovtsov.acomplete.client.model.ImageUrl
import dev.bykhovtsov.acomplete.client.model.ModelItem
import dev.bykhovtsov.acomplete.client.model.ModelsListResponse
import dev.bykhovtsov.acomplete.client.model.OutputItem
import dev.bykhovtsov.acomplete.client.model.ResponsesApiResponse
import dev.bykhovtsov.acomplete.client.model.ResponsesRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicReference

class OpenRouterClientTest {

    private val client = OpenRouterClient(connectTimeoutSeconds = 5L)

    @Test
    fun testResolveEndpointUrl() {
        assertEquals(
            "https://openrouter.ai/api/v1/chat/completions",
            client.resolveEndpointUrl("https://openrouter.ai/api/v1")
        )
        assertEquals(
            "https://openrouter.ai/api/v1/chat/completions",
            client.resolveEndpointUrl("  https://openrouter.ai/api/v1/  ")
        )
        assertEquals(
            "https://openrouter.ai/api/v1/chat/completions",
            client.resolveEndpointUrl("https://openrouter.ai/api/v1/chat/completions")
        )
        assertEquals(
            "https://openrouter.ai/api/v1/responses",
            client.resolveEndpointUrl("https://openrouter.ai/api/v1/responses")
        )
    }

    @Test
    fun testParseStandardChatCompletionResponse() {
        val json = """
            {
              "id": "gen-12345",
              "choices": [
                {
                  "index": 0,
                  "message": {
                    "role": "assistant",
                    "content": "val answer = 42"
                  }
                }
              ]
            }
        """.trimIndent()

        val parsed = client.parseResponseText(json)
        assertEquals("val answer = 42", parsed)
    }

    @Test
    fun testParseResponsesApiResponse() {
        val json = """
            {
              "id": "gen-67890",
              "output": [
                {
                  "type": "reasoning",
                  "content": [
                    { "type": "output_text", "text": "ignored" }
                  ]
                },
                {
                  "type": "message",
                  "content": [
                    { "type": "other", "text": "ignored" },
                    { "type": "output_text", "text": "println(\"Hello World\")" },
                    { "type": "output_text", "text": "return 0" }
                  ]
                }
              ]
            }
        """.trimIndent()

        val parsed = client.parseResponseText(json)
        assertEquals("println(\"Hello World\")\nreturn 0", parsed)
    }

    @Test
    fun testParseApiErrorResponse() {
        val json = """
            {
              "error": {
                "message": "User key has insufficient balance",
                "code": 402
              }
            }
        """.trimIndent()

        try {
            client.parseResponseText(json)
            fail("Expected RuntimeException on API error")
        } catch (ex: RuntimeException) {
            assertEquals("User key has insufficient balance", ex.message)
        }
    }

    @Test
    fun testParseResponseTextErrorsAndFallbacks() {
        try {
            client.parseResponseText("{}")
            fail("Expected RuntimeException on empty JSON")
        } catch (ex: RuntimeException) {
            assertEquals("Unable to extract text from API response", ex.message)
        }

        try {
            client.parseResponseText("{\"error\": \"not a map\"}")
            fail("Expected RuntimeException on non-map error")
        } catch (ex: RuntimeException) {
            assertEquals("Unable to extract text from API response", ex.message)
        }

        try {
            client.parseResponseText("not-json-at-all")
            fail("Expected RuntimeException on invalid JSON")
        } catch (ex: RuntimeException) {
            assertEquals("Unable to extract text from API response", ex.message)
        }

        // Blank choice content falls through and fails if no responses output
        try {
            client.parseResponseText("{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"   \"}}]}")
            fail("Expected RuntimeException on blank content")
        } catch (ex: RuntimeException) {
            assertEquals("Unable to extract text from API response", ex.message)
        }
    }

    @Test
    fun testResolveModelsUrl() {
        assertEquals("https://openrouter.ai/api/v1/models", client.resolveModelsUrl("https://openrouter.ai/api/v1"))
        assertEquals("https://openrouter.ai/api/v1/models", client.resolveModelsUrl("  https://openrouter.ai/api/v1/  "))
        assertEquals("https://openrouter.ai/api/v1/models", client.resolveModelsUrl("https://openrouter.ai/api/v1/chat/completions"))
        assertEquals("https://openrouter.ai/api/v1/models", client.resolveModelsUrl("https://openrouter.ai/api/v1/responses"))
        assertEquals("https://openrouter.ai/api/v1/models", client.resolveModelsUrl("https://openrouter.ai/api/v1/models"))
    }

    @Test
    fun testParseModelsListSortedByDateDescending() {
        val json = """
            {
              "data": [
                { "id": "  model/old  ", "name": "Old Model", "created": 1600000000 },
                { "id": "model/newest", "name": "Newest Model", "created": 1800000000 },
                { "id": "model/mid", "name": "Mid Model", "created": 1700000000 },
                { "id": "model/tie-b", "created": 1700000000 },
                { "id": "model/no-date" },
                { "id": "model/newest", "created": 1800000000 },
                { "id": "   " }
              ]
            }
        """.trimIndent()

        val models = client.parseModelsList(json)
        assertEquals(listOf("model/newest", "model/mid", "model/tie-b", "model/old", "model/no-date"), models)
    }

    @Test
    fun testParseModelsListEmptyThrows() {
        try {
            client.parseModelsList("{\"data\":[]}")
            fail("Expected RuntimeException for empty models")
        } catch (ex: RuntimeException) {
            assertEquals("No models found in API response", ex.message)
        }

        try {
            client.parseModelsList("{}")
            fail("Expected RuntimeException for missing data")
        } catch (ex: RuntimeException) {
            assertEquals("No models found in API response", ex.message)
        }
    }

    @Test
    fun testMultimodalMessageSerializationAndDtos() {
        val gson = client.gson
        val parts = listOf(
            ContentPart(type = "text", text = "Generate layout"),
            ContentPart(type = "image_url", imageUrl = ImageUrl("data:image/png;base64,iVBORw0KGgoAAAANSUhEUg==")),
            ContentPart(type = "image_url", imageUrl = ImageUrl("data:application/pdf;base64,JVBERi0xLjQK"))
        )
        val request = ChatCompletionRequest(
            model = "anthropic/claude-3.5-sonnet",
            messages = listOf(
                ChatMessage(role = "system", content = "System prompt"),
                ChatMessage(role = "user", content = parts)
            ),
            temperature = 0.2,
            maxTokens = 128,
            stream = false
        )

        val json = gson.toJson(request)
        assertTrue(json.contains("\"role\":\"system\""))
        assertTrue(json.contains("\"content\":\"System prompt\""))
        assertTrue(json.contains("\"type\":\"image_url\""))
        assertTrue(json.contains("\"url\":\"data:image/png;base64,iVBORw0KGgoAAAANSUhEUg==\""))
        assertTrue(json.contains("\"url\":\"data:application/pdf;base64,JVBERi0xLjQK\""))
        assertEquals(0.2, request.temperature!!, 0.0)
        assertEquals(128, request.maxTokens)
        assertFalse(request.stream)
        assertEquals("anthropic/claude-3.5-sonnet", request.model)

        // Exercise DTOs and ChatMessage.getContentText branches
        val partMsg = ChatMessage(role = "assistant", content = listOf(ContentPart("text", "hi"), "ignored"))
        assertEquals("hi", partMsg.getContentText())
        val blankListMsg = ChatMessage(role = "assistant", content = listOf(ContentPart("text", "  ")))
        assertNull(blankListMsg.getContentText())
        val numMsg = ChatMessage(role = "assistant", content = 42)
        assertEquals("42", numMsg.getContentText())

        val respReq = ResponsesRequest("m", "in", "inst", 10, 0.5)
        assertEquals("m", respReq.model)
        assertEquals("in", respReq.input)
        assertEquals("inst", respReq.instructions)
        assertEquals(10, respReq.maxOutputTokens)
        assertEquals(0.5, respReq.temperature!!, 0.0)

        val err = ApiError("msg", 400, "bad_request")
        assertEquals("msg", err.message)
        assertEquals(400, err.code)
        assertEquals("bad_request", err.type)

        val choice = ChatChoice(0, ChatMessage("assistant", "ok"), "stop")
        assertEquals(0, choice.index)
        assertEquals("stop", choice.finishReason)

        val chatResp = ChatCompletionResponse("id1", "m1", listOf(choice), err)
        assertEquals("id1", chatResp.id)
        assertEquals("m1", chatResp.model)
        assertEquals(err, chatResp.error)

        val outItem = OutputItem("message", "assistant", listOf(ContentItem("output_text", "code")))
        assertEquals("assistant", outItem.role)
        val respApi = ResponsesApiResponse("id2", "m2", listOf(outItem), err)
        assertEquals("id2", respApi.id)
        assertEquals("m2", respApi.model)
        assertEquals(err, respApi.error)

        val modelItem = ModelItem("m1", "Model 1", 100L)
        assertEquals("Model 1", modelItem.name)
        val modelsList = ModelsListResponse(listOf(modelItem))
        assertEquals(1, modelsList.data?.size)

        val att = FileAttachment("image/png", "data:image/png;base64,AA==")
        assertEquals("image/png", att.mimeType)
        assertEquals("data:image/png;base64,AA==", att.dataUrl)

        val conn = ConnectionTestResult(true, 15L, null)
        assertTrue(conn.isSuccess)
        assertEquals(15L, conn.latencyMs)
        assertNull(conn.errorMessage)
    }

    @Test
    fun testParseChatCompletionResponseWithContentPartsList() {
        val json = """
            {
              "id": "gen-123",
              "choices": [
                {
                  "index": 0,
                  "message": {
                    "role": "assistant",
                    "content": [
                      {
                        "type": "text",
                        "text": "class HeaderView : JPanel()"
                      }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()

        val parsed = client.parseResponseText(json)
        assertEquals("class HeaderView : JPanel()", parsed)
    }

    @Test
    fun testSendCompletionSuccessAndAttachments() {
        val capturedAuth = AtomicReference<String?>()
        val capturedReferer = AtomicReference<String?>()
        val capturedTitle = AtomicReference<String?>()
        val capturedBody = AtomicReference<String?>()

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/chat/completions") { exchange ->
            capturedAuth.set(exchange.requestHeaders.getFirst("Authorization"))
            capturedReferer.set(exchange.requestHeaders.getFirst("HTTP-Referer"))
            capturedTitle.set(exchange.requestHeaders.getFirst("X-Title"))
            capturedBody.set(exchange.requestBody.bufferedReader().readText())

            val resp = """{"choices":[{"message":{"role":"assistant","content":"return 42;"}}]}""".toByteArray()
            exchange.sendResponseHeaders(200, resp.size.toLong())
            exchange.responseBody.use { it.write(resp) }
        }
        server.start()
        try {
            val baseUrl = "http://127.0.0.1:${server.address.port}/v1"

            // Text-only request
            val result = client.sendCompletion(
                apiKey = "sk-123",
                model = "test-model",
                baseUrl = baseUrl,
                systemInstruction = "sys",
                userPrompt = "usr",
                timeoutSeconds = 10
            )
            assertEquals("return 42;", result)
            assertEquals("Bearer sk-123", capturedAuth.get())
            assertEquals("https://github.com/stepan-byhkovtsov/a-complete", capturedReferer.get())
            assertEquals("A-Complete", capturedTitle.get())
            assertTrue(capturedBody.get()!!.contains("\"content\":\"usr\""))

            // Multimodal request with attachments
            val mmResult = client.sendCompletion(
                apiKey = "sk-123",
                model = "test-model",
                baseUrl = baseUrl,
                systemInstruction = "sys",
                userPrompt = "usr",
                attachments = listOf(FileAttachment("image/png", "data:image/png;base64,AA==")),
                timeoutSeconds = 10,
                indicator = TestPlatformFakes.fakeProgressIndicator(canceled = false)
            )
            assertEquals("return 42;", mmResult)
            assertTrue(capturedBody.get()!!.contains("\"type\":\"image_url\""))
            assertTrue(capturedBody.get()!!.contains("data:image/png;base64,AA=="))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun testSendCompletionHttpErrorsAndCancellation() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/err-json/chat/completions") { exchange ->
            val resp = """{"error":{"message":"Quota exceeded"}}""".toByteArray()
            exchange.sendResponseHeaders(429, resp.size.toLong())
            exchange.responseBody.use { it.write(resp) }
        }
        server.createContext("/err-text/chat/completions") { exchange ->
            val resp = "X".repeat(350).toByteArray()
            exchange.sendResponseHeaders(500, resp.size.toLong())
            exchange.responseBody.use { it.write(resp) }
        }
        server.createContext("/slow/chat/completions") { exchange ->
            Thread.sleep(400)
            val resp = """{"choices":[{"message":{"role":"assistant","content":"late"}}]}""".toByteArray()
            exchange.sendResponseHeaders(200, resp.size.toLong())
            exchange.responseBody.use { it.write(resp) }
        }
        server.start()
        try {
            val port = server.address.port

            try {
                client.sendCompletion("k", "m", "http://127.0.0.1:$port/err-json", "s", "u", timeoutSeconds = 5)
                fail("Expected RuntimeException on HTTP 429")
            } catch (ex: RuntimeException) {
                assertEquals("HTTP 429: Quota exceeded", ex.message)
            }

            try {
                client.sendCompletion("k", "m", "http://127.0.0.1:$port/err-text", "s", "u", timeoutSeconds = 5)
                fail("Expected RuntimeException on HTTP 500")
            } catch (ex: RuntimeException) {
                assertTrue(ex.message!!.startsWith("HTTP 500: "))
                assertEquals("HTTP 500: ".length + 300, ex.message!!.length)
            }

            val canceled = TestPlatformFakes.fakeProgressIndicator(canceled = true)
            try {
                client.sendCompletion("k", "m", "http://127.0.0.1:$port/slow", "s", "u", timeoutSeconds = 5, indicator = canceled)
                fail("Expected ProcessCanceledException")
            } catch (_: ProcessCanceledException) {
                // expected
            }

            // Interrupting calling thread hits InterruptedException path and preserves interrupt flag
            val testThread = Thread.currentThread()
            val interrupter = Thread {
                Thread.sleep(50)
                testThread.interrupt()
            }
            interrupter.start()
            try {
                client.sendCompletion("k", "m", "http://127.0.0.1:$port/slow", "s", "u", timeoutSeconds = 5)
                fail("Expected ProcessCanceledException on thread interrupt")
            } catch (_: ProcessCanceledException) {
                assertTrue(Thread.interrupted())
            } finally {
                Thread.interrupted()
                interrupter.join()
            }
        } finally {
            server.stop(0)
        }

        // Unreachable port triggers ExecutionException wrapper
        val deadPort = ServerSocket(0).use { it.localPort }
        try {
            client.sendCompletion("k", "m", "http://127.0.0.1:$deadPort/v1", "s", "u", timeoutSeconds = 2)
            fail("Expected RuntimeException on connection failure")
        } catch (ex: RuntimeException) {
            assertTrue(ex.message!!.startsWith("Network request failed:"))
        }
    }

    @Test
    fun testTestConnectionAndFetchAvailableModels() {
        val capturedModelsAuth = AtomicReference<String?>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/ok/chat/completions") { exchange ->
            val resp = """{"choices":[{"message":{"role":"assistant","content":"pong"}}]}""".toByteArray()
            exchange.sendResponseHeaders(200, resp.size.toLong())
            exchange.responseBody.use { it.write(resp) }
        }
        server.createContext("/bad-json/chat/completions") { exchange ->
            val resp = """{"unexpected":true}""".toByteArray()
            exchange.sendResponseHeaders(200, resp.size.toLong())
            exchange.responseBody.use { it.write(resp) }
        }
        server.createContext("/unauth/chat/completions") { exchange ->
            val resp = """{"error":{"message":"Unauthorized"}}""".toByteArray()
            exchange.sendResponseHeaders(401, resp.size.toLong())
            exchange.responseBody.use { it.write(resp) }
        }
        server.createContext("/fail503/chat/completions") { exchange ->
            val resp = "Service Unavailable".toByteArray()
            exchange.sendResponseHeaders(503, resp.size.toLong())
            exchange.responseBody.use { it.write(resp) }
        }
        server.createContext("/ok/models") { exchange ->
            capturedModelsAuth.set(exchange.requestHeaders.getFirst("Authorization"))
            val resp = """{"data":[{"id":"b","created":1},{"id":"a","created":2}]}""".toByteArray()
            exchange.sendResponseHeaders(200, resp.size.toLong())
            exchange.responseBody.use { it.write(resp) }
        }
        server.createContext("/err-json/models") { exchange ->
            val resp = """{"error":{"message":"Forbidden"}}""".toByteArray()
            exchange.sendResponseHeaders(403, resp.size.toLong())
            exchange.responseBody.use { it.write(resp) }
        }
        server.createContext("/err-text/models") { exchange ->
            val resp = "fail".toByteArray()
            exchange.sendResponseHeaders(500, resp.size.toLong())
            exchange.responseBody.use { it.write(resp) }
        }
        server.createContext("/ok299/chat/completions") { exchange ->
            val resp = """{"choices":[{"message":{"role":"assistant","content":"ok299"}}]}""".toByteArray()
            exchange.sendResponseHeaders(299, resp.size.toLong())
            exchange.responseBody.use { it.write(resp) }
        }
        server.createContext("/redir300/chat/completions") { exchange ->
            val resp = "Multiple Choices".toByteArray()
            exchange.sendResponseHeaders(300, resp.size.toLong())
            exchange.responseBody.use { it.write(resp) }
        }
        server.createContext("/ok299/models") { exchange ->
            val resp = """{"data":[{"id":"m299"}]}""".toByteArray()
            exchange.sendResponseHeaders(299, resp.size.toLong())
            exchange.responseBody.use { it.write(resp) }
        }
        server.createContext("/redir300/models") { exchange ->
            val resp = "Multiple Choices".toByteArray()
            exchange.sendResponseHeaders(300, resp.size.toLong())
            exchange.responseBody.use { it.write(resp) }
        }
        server.start()
        try {
            val port = server.address.port

            val ok = client.testConnection("k", "m", "http://127.0.0.1:$port/ok")
            assertTrue(ok.isSuccess)
            assertTrue(ok.latencyMs in 0..10_000)
            assertNull(ok.errorMessage)

            val ok299 = client.testConnection("k", "m", "http://127.0.0.1:$port/ok299")
            assertTrue(ok299.isSuccess)
            assertEquals("ok299", client.sendCompletion("k", "m", "http://127.0.0.1:$port/ok299", "s", "u", timeoutSeconds = 5))
            assertEquals(listOf("m299"), client.fetchAvailableModels("http://127.0.0.1:$port/ok299"))

            val redir300 = client.testConnection("k", "m", "http://127.0.0.1:$port/redir300")
            assertFalse(redir300.isSuccess)
            assertEquals("HTTP 300", redir300.errorMessage)
            try {
                client.sendCompletion("k", "m", "http://127.0.0.1:$port/redir300", "s", "u", timeoutSeconds = 5)
                fail("Expected RuntimeException on HTTP 300")
            } catch (ex: RuntimeException) {
                assertTrue(ex.message!!.startsWith("HTTP 300:"))
            }
            try {
                client.fetchAvailableModels("http://127.0.0.1:$port/redir300")
                fail("Expected RuntimeException on HTTP 300 for models")
            } catch (ex: RuntimeException) {
                assertEquals("Failed to fetch models: HTTP 300", ex.message)
            }

            val badJson = client.testConnection("k", "m", "http://127.0.0.1:$port/bad-json")
            assertFalse(badJson.isSuccess)
            assertEquals("Unable to extract text from API response", badJson.errorMessage)

            val unauth = client.testConnection("k", "m", "http://127.0.0.1:$port/unauth")
            assertFalse(unauth.isSuccess)
            assertEquals("Unauthorized", unauth.errorMessage)

            val fail503 = client.testConnection("k", "m", "http://127.0.0.1:$port/fail503")
            assertFalse(fail503.isSuccess)
            assertEquals("HTTP 503", fail503.errorMessage)

            // fetchAvailableModels with and without API key
            val modelsWithKey = client.fetchAvailableModels("http://127.0.0.1:$port/ok", "sk-mod")
            assertEquals(listOf("a", "b"), modelsWithKey)
            assertEquals("Bearer sk-mod", capturedModelsAuth.get())

            val modelsNoKey = client.fetchAvailableModels("http://127.0.0.1:$port/ok", "  ")
            assertEquals(listOf("a", "b"), modelsNoKey)
            assertNull(capturedModelsAuth.get())

            try {
                client.fetchAvailableModels("http://127.0.0.1:$port/err-json")
                fail("Expected RuntimeException on 403")
            } catch (ex: RuntimeException) {
                assertEquals("Failed to fetch models: Forbidden", ex.message)
            }

            try {
                client.fetchAvailableModels("http://127.0.0.1:$port/err-text")
                fail("Expected RuntimeException on 500")
            } catch (ex: RuntimeException) {
                assertEquals("Failed to fetch models: HTTP 500", ex.message)
            }
        } finally {
            server.stop(0)
        }

        val deadPort = ServerSocket(0).use { it.localPort }
        val connErr = client.testConnection("k", "m", "http://127.0.0.1:$deadPort/ok")
        assertFalse(connErr.isSuccess)
        assertTrue(connErr.latencyMs in 0..10_000)
        assertTrue(!connErr.errorMessage.isNullOrBlank())
    }
}

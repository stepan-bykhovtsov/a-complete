package dev.bykhovtsov.acomplete

import com.sun.net.httpserver.HttpServer
import dev.bykhovtsov.acomplete.mention.MentionedFile
import dev.bykhovtsov.acomplete.mention.MentionedFileType
import dev.bykhovtsov.acomplete.service.ACompleteService
import dev.bykhovtsov.acomplete.settings.ACompleteCredentials
import dev.bykhovtsov.acomplete.settings.ACompleteSettings
import dev.bykhovtsov.acomplete.util.EditorContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicReference

class ACompleteServiceTest {

    @Test
    fun testGenerateCodeValidationAndExecution() {
        val env = TestPlatformFakes.FakeAppEnvironment().install()
        try {
            val service = ACompleteService.instance
            assertSame(env.service, service)

            val emptyCtx = EditorContext(
                prompt = "   ",
                baseIndentation = "    ",
                insertionOffset = 0,
                surroundingCode = "",
                fileName = "A.kt",
                fileExtension = "kt"
            )

            // Missing API key
            try {
                service.generateCode(emptyCtx)
                fail("Expected IllegalStateException when API key is missing")
            } catch (ex: IllegalStateException) {
                assertTrue(ex.message!!.contains("API key"))
            }

            ACompleteCredentials.setApiKey("sk-service-key")

            // Empty prompt
            try {
                service.generateCode(emptyCtx)
                fail("Expected IllegalArgumentException for blank prompt")
            } catch (ex: IllegalArgumentException) {
                assertTrue(ex.message!!.contains("empty"))
            }

            val capturedReq = AtomicReference<String?>()
            val responseMode = AtomicReference("code")
            val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
            server.createContext("/v1/chat/completions") { exchange ->
                capturedReq.set(exchange.requestBody.bufferedReader().readText())
                val content = if (responseMode.get() == "blank") "   " else "```kotlin\nval x = 1\n    val y = 2\n```"
                val resp = """{"choices":[{"message":{"role":"assistant","content":${
                    com.google.gson.Gson().toJson(content)
                }}}]}""".toByteArray()
                exchange.sendResponseHeaders(200, resp.size.toLong())
                exchange.responseBody.use { it.write(resp) }
            }
            val capturedModelsAuth = AtomicReference<String?>()
            server.createContext("/v1/models") { exchange ->
                capturedModelsAuth.set(exchange.requestHeaders.getFirst("Authorization"))
                val resp = """{"data":[{"id":"m-new","created":200},{"id":"m-old","created":100}]}""".toByteArray()
                exchange.sendResponseHeaders(200, resp.size.toLong())
                exchange.responseBody.use { it.write(resp) }
            }
            server.start()
            try {
                env.settings.state.apiBaseUrl = "http://127.0.0.1:${server.address.port}/v1"
                env.settings.state.model = "my-model"
                env.settings.state.timeoutSeconds = 10

                val validCtx = EditorContext(
                    prompt = "// generate",
                    baseIndentation = "    ",
                    insertionOffset = 10,
                    surroundingCode = "// generate",
                    fileName = "A.kt",
                    fileExtension = "kt",
                    mentionedFiles = listOf(
                        MentionedFile("@file:a.txt", "a.txt", type = MentionedFileType.TEXT, mimeType = "text/plain", textContent = "hi"),
                        MentionedFile("@file:a.png", "a.png", type = MentionedFileType.IMAGE, mimeType = "image/png", base64DataUrl = "data:image/png;base64,AA=="),
                        MentionedFile("@file:a.pdf", "a.pdf", type = MentionedFileType.PDF, mimeType = "application/pdf", base64DataUrl = "data:application/pdf;base64,BB=="),
                        MentionedFile("@file:bad.png", "bad.png", type = MentionedFileType.IMAGE, mimeType = "image/png", base64DataUrl = null)
                    )
                )

                val generated = service.generateCode(validCtx, TestPlatformFakes.fakeProgressIndicator(canceled = false))
                assertEquals("    val x = 1\n        val y = 2", generated)
                val body = capturedReq.get()!!
                assertTrue(body.contains("data:image/png;base64,AA=="))
                assertTrue(body.contains("data:application/pdf;base64,BB=="))

                // Blank response from API fails response extraction
                responseMode.set("blank")
                try {
                    service.generateCode(validCtx)
                    fail("Expected RuntimeException on blank API response")
                } catch (ex: RuntimeException) {
                    assertTrue(ex.message!!.contains("Unable to extract text"))
                }

                // testConnection
                responseMode.set("code")
                val conn = service.testConnection("sk-service-key", "my-model", env.settings.state.apiBaseUrl)
                assertTrue(conn.isSuccess)

                // fetchModels updates cachedModels (with default key and explicit key)
                val fetched = service.fetchModels()
                assertEquals(listOf("m-new", "m-old"), fetched)
                assertEquals("Bearer sk-service-key", capturedModelsAuth.get())
                assertEquals(listOf("m-new", "m-old"), ACompleteSettings.instance.state.cachedModels)

                service.fetchModels(apiKey = "sk-explicit")
                assertEquals("Bearer sk-explicit", capturedModelsAuth.get())

                // getAvailableModels returns cached without hitting network
                val deadPort = ServerSocket(0).use { it.localPort }
                assertEquals(listOf("m-new", "m-old"), service.getAvailableModels("http://127.0.0.1:$deadPort/v1"))

                // getAvailableModels fetches when cache empty and falls back to emptyList on error
                ACompleteSettings.instance.state.cachedModels = emptyList()
                assertEquals(listOf("m-new", "m-old"), service.getAvailableModels())
                ACompleteSettings.instance.state.cachedModels = emptyList()
                assertTrue(service.getAvailableModels("http://127.0.0.1:$deadPort/v1").isEmpty())
            } finally {
                server.stop(0)
            }
        } finally {
            env.tearDown()
        }
    }
}

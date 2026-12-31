package com.rose.os.core.ai

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiRouterV3Test {

    @Test
    fun defaultsExcludeOllamaAndUseVerified2026CloudModels() {
        val presets = FreeProviderPresets.defaults()
        assertFalse(presets.any { it.id.contains("ollama") || it.baseUrl.contains("127.0.0.1") || it.baseUrl.contains("localhost") })
        val openRouter = presets.first { it.id == "openrouter-free" }
        assertEquals("openrouter/free", openRouter.model)
        val gemini = presets.first { it.id == "gemini-free" }
        assertEquals("gemini-helium", gemini.model)
        val groq = presets.first { it.id == "groq-free" }
        assertEquals("openai/gpt-oss-120b", groq.model)
        assertTrue(presets.any { it.id == "nvidia-free" })
        assertTrue(presets.any { it.id == "custom-openai" })
    }

    @Test
    fun sanitizersCleanPastedKeysUrlsAndGeminiModelPrefixes() {
        assertEquals("sk-or-v1-abc123", AiSanitizer.cleanApiKey("  \"Bearer sk-or-v1-abc123\n\"  "))
        assertEquals("AIzaSyXYZ", AiSanitizer.cleanApiKey("Bearer  AIzaSyXYZ"))
        assertEquals("gemini-helium", AiSanitizer.cleanModelId("models/gemini-helium "))
        assertEquals("https://openrouter.ai/api/v1", AiSanitizer.cleanBaseUrl(" https://openrouter.ai/api/v1/chat/completions/ "))
        assertEquals("https://api.groq.com/openai/v1", AiSanitizer.cleanBaseUrl("https://api.groq.com/openai/v1/"))
    }

    @Test
    fun autoDetectsProviderFromApiKeyPrefix() {
        assertEquals("openrouter-free", AiSanitizer.detectProviderId("sk-or-v1-9999"))
        assertEquals("gemini-free", AiSanitizer.detectProviderId("AIzaSyTestKey"))
        assertEquals("groq-free", AiSanitizer.detectProviderId("gsk_abcdef"))
        assertEquals("nvidia-free", AiSanitizer.detectProviderId("nvapi-123456"))
        assertEquals("custom-openai", AiSanitizer.detectProviderId("hf_abcdef"))
    }

    @Test
    fun fetchModelsFiltersOpenRouterFreeAndStripsGeminiPrefix() = runTest {
        val transport = object : HttpTransport {
            override suspend fun get(url: String, headers: Map<String, String>): HttpResponse {
                return when {
                    url.contains("openrouter.ai/api/v1/models") -> HttpResponse(
                        200,
                        """{"data":[
                            {"id":"paid/big-model","pricing":{"prompt":"0.01","completion":"0.02"}},
                            {"id":"google/gemma-4-31b-it:free","pricing":{"prompt":"0","completion":"0"}},
                            {"id":"openrouter/free","pricing":{"prompt":"0","completion":"0"}}
                        ]}"""
                    )
                    url.contains("generativelanguage.googleapis.com") -> {
                        assertEquals("AIzaTest", headers["x-goog-api-key"])
                        HttpResponse(
                            200,
                            """{"models":[
                                {"name":"models/gemini-helium","supportedGenerationMethods":["generateContent"]},
                                {"name":"models/gemini-3.8-flash","supportedGenerationMethods":["generateContent"]},
                                {"name":"models/text-embedding-004","supportedGenerationMethods":["embedContent"]}
                            ]}"""
                        )
                    }
                    else -> HttpResponse(404, "{}")
                }
            }

            override suspend fun postJson(url: String, headers: Map<String, String>, body: String) =
                HttpResponse(405, "{}")
        }

        val router = AiRouter(emptyList(), transport)
        val orModels = router.fetchAvailableModels(
            FreeProviderPresets.defaults().first { it.id == "openrouter-free" }.copy(apiKey = "sk-or-test")
        )
        assertTrue(orModels.isSuccess)
        assertEquals(listOf("openrouter/free", "google/gemma-4-31b-it:free"), orModels.getOrThrow())

        val gmModels = router.fetchAvailableModels(
            FreeProviderPresets.defaults().first { it.id == "gemini-free" }.copy(apiKey = "AIzaTest")
        )
        assertTrue(gmModels.isSuccess)
        assertEquals(listOf("gemini-helium", "gemini-3.8-flash"), gmModels.getOrThrow())
    }

    @Test
    fun geminiSkipsThoughtPartsAndUsesHeaderKey() = runTest {
        val transport = object : HttpTransport {
            override suspend fun get(url: String, headers: Map<String, String>) = HttpResponse(404, "{}")
            override suspend fun postJson(url: String, headers: Map<String, String>, body: String): HttpResponse {
                assertFalse("Key should not be leaked in URL", url.contains("key="))
                assertEquals("AIzaHeader", headers["x-goog-api-key"])
                assertTrue(url.endsWith("/models/gemini-helium:generateContent"))
                return HttpResponse(
                    200,
                    """{"candidates":[{"content":{"parts":[
                        {"text":"internal reasoning","thought":true},
                        {"text":"Hello Raza, systems online."}
                    ]}}]}"""
                )
            }
        }
        val cfg = FreeProviderPresets.defaults().first { it.id == "gemini-free" }.copy(apiKey = "AIzaHeader")
        val res = AiRouter(listOf(cfg), transport).complete(listOf(ChatMessage("user", "hi")))
        assertTrue(res.success)
        assertEquals("Hello Raza, systems online.", res.text)
    }

    @Test
    fun openAiCompatibleHandlesUserAgentError200AndReasoningFallback() = runTest {
        var sawUserAgent = false
        val transport = object : HttpTransport {
            override suspend fun get(url: String, headers: Map<String, String>) = HttpResponse(404, "{}")
            override suspend fun postJson(url: String, headers: Map<String, String>, body: String): HttpResponse {
                sawUserAgent = !headers["User-Agent"].isNullOrBlank()
                return HttpResponse(
                    200,
                    """{"choices":[{"message":{"content":null,"reasoning_content":"Recovered reasoning reply"}}]}"""
                )
            }
        }
        val cfg = FreeProviderPresets.defaults().first { it.id == "groq-free" }.copy(apiKey = "gsk_test")
        val res = AiRouter(listOf(cfg), transport).complete(listOf(ChatMessage("user", "hi")))
        assertTrue(sawUserAgent)
        assertTrue(res.success)
        assertEquals("Recovered reasoning reply", res.text)
    }

    @Test
    fun diagnosesCommonHttpFailuresInPlainEnglish() {
        assertTrue(AiSanitizer.diagnoseHttpError(401, "unauthorized").contains("Invalid", ignoreCase = true))
        assertTrue(AiSanitizer.diagnoseHttpError(402, "credits").contains("free", ignoreCase = true))
        assertTrue(AiSanitizer.diagnoseHttpError(404, "model not found").contains("Fetch Models", ignoreCase = true))
        assertTrue(AiSanitizer.diagnoseHttpError(429, "too many").contains("rate limit", ignoreCase = true))
        assertTrue(AiSanitizer.diagnoseHttpError(503, "overloaded").contains("overloaded", ignoreCase = true))
    }

    @Test
    fun autoConnectDetectsFetchesTestsAndSelectsWorkingModel() = runTest {
        val transport = object : HttpTransport {
            override suspend fun get(url: String, headers: Map<String, String>): HttpResponse {
                return HttpResponse(
                    200,
                    """{"data":[{"id":"openrouter/free","pricing":{"prompt":"0","completion":"0"}},{"id":"google/gemma-4-31b-it:free","pricing":{"prompt":"0","completion":"0"}}]}"""
                )
            }

            override suspend fun postJson(url: String, headers: Map<String, String>, body: String): HttpResponse {
                return HttpResponse(200, """{"choices":[{"message":{"content":"PONG"}}]}""")
            }
        }
        val result = AiRouter(emptyList(), transport).autoConnect("  Bearer sk-or-v1-livekey  ")
        assertTrue(result.success)
        assertEquals("openrouter-free", result.provider.id)
        assertEquals("openrouter/free", result.provider.model)
        assertEquals(2, result.availableModels.size)
    }
}

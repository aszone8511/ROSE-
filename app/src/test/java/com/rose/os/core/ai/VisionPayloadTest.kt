package com.rose.os.core.ai

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VisionPayloadTest {

    @Test
    fun analyzeImageFormatsGeminiInlineDataWithHeaderAuth() = runTest {
        var capturedUrl = ""
        var capturedBody = ""
        var capturedHeaders = emptyMap<String, String>()
        val transport = object : HttpTransport {
            override suspend fun get(url: String, headers: Map<String, String>) = HttpResponse(200, "{}")
            override suspend fun postJson(url: String, headers: Map<String, String>, body: String): HttpResponse {
                capturedUrl = url
                capturedHeaders = headers
                capturedBody = body
                return HttpResponse(
                    200,
                    """{"candidates":[{"content":{"parts":[{"text":"I see a laptop desk and notebook."}]}}]}"""
                )
            }
        }
        val gemini = AiProviderConfig(
            id = "gemini-free",
            displayName = "Google Gemini",
            type = AiProviderType.GEMINI_REST,
            baseUrl = "https://generativelanguage.googleapis.com/v1beta",
            model = "gemini-helium",
            apiKey = "AIzaTestKey123",
            priority = 2
        )
        val res = AiRouter(listOf(gemini), transport).analyzeImage(
            prompt = "Describe this scene",
            base64Jpeg = "QUJD",
            mimeType = "image/jpeg"
        )
        assertTrue(res.success)
        assertEquals("I see a laptop desk and notebook.", res.text)
        assertEquals("AIzaTestKey123", capturedHeaders["x-goog-api-key"])
        assertTrue(capturedUrl.contains("gemini-helium:generateContent"))
        assertTrue(capturedBody.contains("inlineData"))
        assertTrue(capturedBody.contains("QUJD"))
    }

    @Test
    fun analyzeImageFormatsOpenAiImageUrlAndPrefersVisionModels() = runTest {
        var capturedBody = ""
        val transport = object : HttpTransport {
            override suspend fun get(url: String, headers: Map<String, String>) = HttpResponse(200, "{}")
            override suspend fun postJson(url: String, headers: Map<String, String>, body: String): HttpResponse {
                capturedBody = body
                return HttpResponse(
                    200,
                    """{"choices":[{"message":{"content":"That is an OLED phone screen."}}]}"""
                )
            }
        }
        val groq = AiProviderConfig(
            id = "groq-free",
            displayName = "Groq",
            type = AiProviderType.OPENAI_COMPATIBLE,
            baseUrl = "https://api.groq.com/openai/v1",
            model = "openai/gpt-oss-120b",
            apiKey = "gsk_test123",
            fallbackModels = listOf("openai/gpt-oss-120b", "qwen/qwen3.8-27b")
        )
        val res = AiRouter(listOf(groq), transport).analyzeImage(
            prompt = "What is this?",
            base64Jpeg = "WFla",
            mimeType = "image/jpeg"
        )
        assertTrue(res.success)
        assertEquals("qwen/qwen3.8-27b", res.model)
        assertTrue(capturedBody.contains("image_url"))
        assertTrue(capturedBody.contains("data:image/jpeg;base64,WFla"))
    }
}

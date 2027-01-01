package com.rose.os

import com.rose.os.core.ai.AgentModelConfig
import com.rose.os.core.ai.AiProviderType
import com.rose.os.core.ai.ChatMessage
import com.rose.os.core.ai.HttpResponse
import com.rose.os.core.ai.HttpTransport
import com.rose.os.core.ai.ModelRegistry
import com.rose.os.core.ai.ModelTarget
import com.rose.os.core.ai.ProviderAccount
import com.rose.os.core.ai.VaultKeyRef
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelRegistryTest {

    @Test
    fun independentAgentTargets_routeToDistinctModels() = runTest {
        val seenUrls = mutableListOf<String>()
        val transport = object : HttpTransport {
            override suspend fun get(url: String, headers: Map<String, String>) = HttpResponse(200, "{}")
            override suspend fun postJson(url: String, headers: Map<String, String>, jsonBody: String): HttpResponse {
                seenUrls.add(url)
                return if (url.contains("generativelanguage")) {
                    HttpResponse(200, """{"candidates":[{"content":{"parts":[{"text":"gemini-ok"}]}}]}""")
                } else {
                    HttpResponse(200, """{"choices":[{"message":{"content":"groq-ok"}}]}""")
                }
            }
        }
        val secrets = mapOf("k_gem" to "AIzaFakeKey1234567890", "k_groq" to "gsk_FakeKey1234567890")
        val reg = ModelRegistry(transport = transport, secretResolver = { ref -> secrets[ref.alias].orEmpty() })
        reg.replaceAccounts(
            listOf(
                ProviderAccount("gem", "Gemini", AiProviderType.GEMINI_REST, "https://generativelanguage.googleapis.com/v1beta", VaultKeyRef("k_gem"), discoveredModels = listOf("gemini-2.5-flash")),
                ProviderAccount("groq", "Groq", AiProviderType.OPENAI_COMPATIBLE, "https://api.groq.com/openai/v1", VaultKeyRef("k_groq"), discoveredModels = listOf("llama-3.1-8b-instant"))
            )
        )
        reg.setAgentConfig(AgentModelConfig("coder", primaryTarget = ModelTarget("gem", "gemini-2.5-flash"), allowGlobalFallback = false))
        reg.setAgentConfig(AgentModelConfig("automation", primaryTarget = ModelTarget("groq", "llama-3.1-8b-instant"), allowGlobalFallback = false))

        val coderRes = reg.completeForAgent("coder", listOf(ChatMessage("user", "hi")))
        val autoRes = reg.completeForAgent("automation", listOf(ChatMessage("user", "hi")))

        assertTrue(coderRes.success)
        assertEquals("gemini-ok", coderRes.text)
        assertFalse(coderRes.fallbackUsed)
        assertTrue(autoRes.success)
        assertEquals("groq-ok", autoRes.text)
        assertFalse(autoRes.fallbackUsed)
        assertTrue(seenUrls[0].contains("generativelanguage"))
        assertTrue(seenUrls[1].contains("groq.com"))
    }

    @Test
    fun authFailure_recordsFallbackAndSkipsBrokenAccount() = runTest {
        var gemHits = 0
        val transport = object : HttpTransport {
            override suspend fun get(url: String, headers: Map<String, String>) = HttpResponse(200, "{}")
            override suspend fun postJson(url: String, headers: Map<String, String>, jsonBody: String): HttpResponse {
                return if (url.contains("generativelanguage")) {
                    gemHits++
                    HttpResponse(401, """{"error":"invalid key"}""")
                } else {
                    HttpResponse(200, """{"choices":[{"message":{"content":"fallback-ok"}}]}""")
                }
            }
        }
        val secrets = mapOf("k_gem" to "AIzaBadKey1234567890", "k_groq" to "gsk_GoodKey1234567890")
        val reg = ModelRegistry(transport = transport, secretResolver = { ref -> secrets[ref.alias].orEmpty() })
        reg.replaceAccounts(
            listOf(
                ProviderAccount("gem", "Gemini", AiProviderType.GEMINI_REST, "https://generativelanguage.googleapis.com/v1beta", VaultKeyRef("k_gem")),
                ProviderAccount("groq", "Groq", AiProviderType.OPENAI_COMPATIBLE, "https://api.groq.com/openai/v1", VaultKeyRef("k_groq"))
            )
        )
        reg.setAgentConfig(
            AgentModelConfig(
                agentId = "researcher",
                primaryTarget = ModelTarget("gem", "gemini-2.5-flash"),
                fallbackTargets = listOf(ModelTarget("gem", "gemini-2.5-pro"), ModelTarget("groq", "llama-3.1-8b-instant")),
                allowGlobalFallback = false
            )
        )

        val res = reg.completeForAgent("researcher", listOf(ChatMessage("user", "search")))
        assertTrue(res.success)
        assertTrue(res.fallbackUsed)
        assertEquals("fallback-ok", res.text)
        assertEquals(1, gemHits) // second model on 401 account skipped!
        assertEquals(1, reg.fallbackCount())
    }
}

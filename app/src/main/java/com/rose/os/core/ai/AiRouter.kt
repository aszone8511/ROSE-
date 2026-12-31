package com.rose.os.core.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

enum class AiProviderType {
    OPENAI_COMPATIBLE,
    GEMINI_REST
}

data class AiProviderConfig(
    val id: String,
    val displayName: String,
    val type: AiProviderType,
    val baseUrl: String,
    val model: String,
    val apiKey: String,
    val isFreeTier: Boolean = true,
    val priority: Int = 10,
    val enabled: Boolean = true
)

data class ChatMessage(
    val role: String,
    val content: String
)

data class HttpResponse(
    val code: Int,
    val body: String
)

interface HttpTransport {
    suspend fun get(url: String, headers: Map<String, String> = emptyMap()): HttpResponse
    suspend fun postJson(url: String, headers: Map<String, String> = emptyMap(), body: String): HttpResponse
}

class UrlConnectionTransport(
    private val connectTimeoutMs: Int = 12_000,
    private val readTimeoutMs: Int = 25_000
) : HttpTransport {
    override suspend fun get(url: String, headers: Map<String, String>): HttpResponse =
        withContext(Dispatchers.IO) {
            val conn = (URL(url).openConnection() as HttpURLConnection)
            try {
                conn.requestMethod = "GET"
                conn.connectTimeout = connectTimeoutMs
                conn.readTimeout = readTimeoutMs
                headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
                readResponse(conn)
            } catch (e: Exception) {
                HttpResponse(0, """{"error":"${e.message?.replace("\"", "'") ?: "network error"}"}""")
            } finally {
                conn.disconnect()
            }
        }

    override suspend fun postJson(url: String, headers: Map<String, String>, body: String): HttpResponse =
        withContext(Dispatchers.IO) {
            val conn = (URL(url).openConnection() as HttpURLConnection)
            try {
                conn.requestMethod = "POST"
                conn.connectTimeout = connectTimeoutMs
                conn.readTimeout = readTimeoutMs
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
                conn.outputStream.use { os ->
                    os.write(body.toByteArray(Charsets.UTF_8))
                }
                readResponse(conn)
            } catch (e: Exception) {
                HttpResponse(0, """{"error":"${e.message?.replace("\"", "'") ?: "network error"}"}""")
            } finally {
                conn.disconnect()
            }
        }

    private fun readResponse(conn: HttpURLConnection): HttpResponse {
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = if (stream != null) {
            BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
        } else {
            ""
        }
        return HttpResponse(code, text)
    }
}

data class AiCompletionResult(
    val success: Boolean,
    val text: String,
    val providerId: String? = null,
    val model: String? = null,
    val error: String? = null
)

object FreeProviderPresets {
    fun defaults(): List<AiProviderConfig> = listOf(
        AiProviderConfig(
            id = "openrouter-free",
            displayName = "OpenRouter (Free Models)",
            type = AiProviderType.OPENAI_COMPATIBLE,
            baseUrl = "https://openrouter.ai/api/v1",
            model = "meta-llama/llama-3.3-70b-instruct:free",
            apiKey = "",
            isFreeTier = true,
            priority = 1
        ),
        AiProviderConfig(
            id = "gemini-free",
            displayName = "Google Gemini (Free Tier)",
            type = AiProviderType.GEMINI_REST,
            baseUrl = "https://generativelanguage.googleapis.com/v1beta",
            model = "gemini-2.0-flash",
            apiKey = "",
            isFreeTier = true,
            priority = 2
        ),
        AiProviderConfig(
            id = "groq-free",
            displayName = "Groq (Free Fast Tier)",
            type = AiProviderType.OPENAI_COMPATIBLE,
            baseUrl = "https://api.groq.com/openai/v1",
            model = "llama-3.3-70b-versatile",
            apiKey = "",
            isFreeTier = true,
            priority = 3
        ),
        AiProviderConfig(
            id = "local-ollama",
            displayName = "Local Ollama / Termux",
            type = AiProviderType.OPENAI_COMPATIBLE,
            baseUrl = "http://127.0.0.1:11434/v1",
            model = "qwen2.5:1.5b",
            apiKey = "",
            isFreeTier = true,
            priority = 4
        )
    )
}

class AiRouter(
    private val configs: List<AiProviderConfig>,
    private val transport: HttpTransport = UrlConnectionTransport()
) {
    suspend fun complete(
        messages: List<ChatMessage>,
        systemPrompt: String? = null
    ): AiCompletionResult {
        val eligible = configs
            .filter { it.enabled && it.isFreeTier }
            .filter { it.baseUrl.startsWith("http://127.0.0.1") || it.baseUrl.startsWith("http://localhost") || it.apiKey.isNotBlank() }
            .sortedBy { it.priority }

        if (eligible.isEmpty()) {
            return AiCompletionResult(
                success = false,
                text = "No free AI provider is configured yet. Open Settings -> AI Providers to add a free OpenRouter, Gemini, or Groq API key—or start Ollama locally in Termux.",
                error = "NO_PROVIDER_CONFIGURED"
            )
        }

        val errors = mutableListOf<String>()
        for (provider in eligible) {
            val response = when (provider.type) {
                AiProviderType.OPENAI_COMPATIBLE -> callOpenAiCompatible(provider, messages, systemPrompt)
                AiProviderType.GEMINI_REST -> callGemini(provider, messages, systemPrompt)
            }
            if (response.success) return response
            errors.add("${provider.displayName}: ${response.error ?: "failed"}")
        }

        return AiCompletionResult(
            success = false,
            text = "All configured free AI providers failed.\n" + errors.joinToString("\n"),
            error = "ALL_PROVIDERS_FAILED"
        )
    }

    suspend fun testProvider(provider: AiProviderConfig): AiCompletionResult {
        val isLocal = provider.baseUrl.startsWith("http://127.0.0.1") || provider.baseUrl.startsWith("http://localhost")
        if (!isLocal && provider.apiKey.isBlank()) {
            return AiCompletionResult(false, "API key is empty. Paste a free key first.", provider.id, provider.model, "EMPTY_KEY")
        }
        val start = System.currentTimeMillis()
        val res = when (provider.type) {
            AiProviderType.OPENAI_COMPATIBLE -> callOpenAiCompatible(
                provider,
                listOf(ChatMessage("user", "Reply with exactly PONG")),
                systemPrompt = "You are a connectivity test. Output PONG."
            )
            AiProviderType.GEMINI_REST -> callGemini(
                provider,
                listOf(ChatMessage("user", "Reply with exactly PONG")),
                systemPrompt = "You are a connectivity test. Output PONG."
            )
        }
        val ms = System.currentTimeMillis() - start
        return if (res.success) {
            res.copy(text = "Connected in ${ms}ms — ${res.text.take(60)}")
        } else {
            res.copy(text = "Failed (${ms}ms): ${res.error ?: "unknown"}")
        }
    }

    private suspend fun callOpenAiCompatible(
        provider: AiProviderConfig,
        messages: List<ChatMessage>,
        systemPrompt: String?
    ): AiCompletionResult {
        val msgArray = JSONArray()
        if (!systemPrompt.isNullOrBlank()) {
            msgArray.put(JSONObject().put("role", "system").put("content", systemPrompt))
        }
        messages.forEach { msg ->
            msgArray.put(JSONObject().put("role", msg.role).put("content", msg.content))
        }
        val payload = JSONObject()
            .put("model", provider.model)
            .put("messages", msgArray)
            .put("temperature", 0.4)
            .toString()

        val headers = mutableMapOf<String, String>()
        if (provider.apiKey.isNotBlank()) {
            headers["Authorization"] = "Bearer ${provider.apiKey}"
        }
        if (provider.baseUrl.contains("openrouter.ai")) {
            headers["HTTP-Referer"] = "https://github.com/aszone8511/ROSE-"
            headers["X-Title"] = "ROSE OS"
        }

        val url = provider.baseUrl.trimEnd('/') + "/chat/completions"
        val res = transport.postJson(url, headers, payload)
        if (res.code !in 200..299) {
            return AiCompletionResult(false, "", provider.id, provider.model, "HTTP ${res.code}: ${res.body.take(180)}")
        }
        return try {
            val json = JSONObject(res.body)
            val text = json.getJSONArray("choices")
                .getJSONObject(0)
                .getJSONObject("message")
                .getString("content")
                .trim()
            AiCompletionResult(true, text, provider.id, provider.model)
        } catch (e: Exception) {
            AiCompletionResult(false, "", provider.id, provider.model, "Malformed JSON: ${e.message}")
        }
    }

    private suspend fun callGemini(
        provider: AiProviderConfig,
        messages: List<ChatMessage>,
        systemPrompt: String?
    ): AiCompletionResult {
        val contents = JSONArray()
        messages.forEach { msg ->
            val role = if (msg.role == "assistant") "model" else "user"
            contents.put(
                JSONObject()
                    .put("role", role)
                    .put("parts", JSONArray().put(JSONObject().put("text", msg.content)))
            )
        }
        val body = JSONObject().put("contents", contents)
        if (!systemPrompt.isNullOrBlank()) {
            body.put(
                "systemInstruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt)))
            )
        }

        val url = "${provider.baseUrl.trimEnd('/')}/models/${provider.model}:generateContent?key=${provider.apiKey}"
        val res = transport.postJson(url, emptyMap(), body.toString())
        if (res.code !in 200..299) {
            return AiCompletionResult(false, "", provider.id, provider.model, "HTTP ${res.code}: ${res.body.take(180)}")
        }
        return try {
            val json = JSONObject(res.body)
            val text = json.getJSONArray("candidates")
                .getJSONObject(0)
                .getJSONObject("content")
                .getJSONArray("parts")
                .getJSONObject(0)
                .getString("text")
                .trim()
            AiCompletionResult(true, text, provider.id, provider.model)
        } catch (e: Exception) {
            AiCompletionResult(false, "", provider.id, provider.model, "Malformed Gemini JSON: ${e.message}")
        }
    }
}

data class LessonEntry(
    val id: String,
    val context: String,
    val problem: String,
    val improvement: String,
    val createdAtMs: Long = System.currentTimeMillis()
)

class SelfImprovementEngine(initialLessons: List<LessonEntry> = emptyList()) {
    private val lock = Any()
    private val entries = initialLessons.toMutableList()

    fun recordFailure(context: String, error: String, alternativeSuggestion: String): LessonEntry {
        val entry = LessonEntry(
            id = "lesson-${System.currentTimeMillis()}-${entries.size + 1}",
            context = context,
            problem = error,
            improvement = alternativeSuggestion
        )
        synchronized(lock) { entries.add(0, entry) }
        return entry
    }

    fun lessons(): List<LessonEntry> = synchronized(lock) { entries.toList() }

    fun buildPromptHints(limit: Int = 5): String {
        val top = synchronized(lock) { entries.take(limit) }
        if (top.isEmpty()) return ""
        return "Lessons from previous operations:\n" +
            top.joinToString("\n") { "- When '${it.context}', avoid '${it.problem}' -> try: ${it.improvement}" }
    }
}

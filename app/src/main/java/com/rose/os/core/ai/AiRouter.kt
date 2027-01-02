package com.rose.os.core.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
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
    val enabled: Boolean = true,
    val fallbackModels: List<String> = emptyList(),
    val getKeyUrl: String = ""
)

data class ChatMessage(
    val role: String,
    val content: String
)

data class HttpResponse(
    val code: Int,
    val body: String,
    val headers: Map<String, String> = emptyMap()
) {
    fun header(name: String): String? =
        headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
}

interface HttpTransport {
    suspend fun get(url: String, headers: Map<String, String> = emptyMap()): HttpResponse
    suspend fun postJson(url: String, headers: Map<String, String> = emptyMap(), body: String): HttpResponse
    suspend fun putJson(url: String, headers: Map<String, String> = emptyMap(), body: String): HttpResponse =
        HttpResponse(405, """{"error":{"message":"PUT not supported by transport"}}""")
    suspend fun patchJson(url: String, headers: Map<String, String> = emptyMap(), body: String): HttpResponse =
        HttpResponse(405, """{"error":{"message":"PATCH not supported by transport"}}""")
}

class UrlConnectionTransport(
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 45_000,
    private val maxResponseBytes: Int = 2 * 1024 * 1024,
    private val userAgent: String = DEFAULT_USER_AGENT
) : HttpTransport {
    override suspend fun get(url: String, headers: Map<String, String>): HttpResponse =
        executeRequest(method = "GET", url = url, headers = headers, body = null)

    override suspend fun postJson(url: String, headers: Map<String, String>, body: String): HttpResponse =
        executeRequest(method = "POST", url = url, headers = headers, body = body)

    override suspend fun putJson(url: String, headers: Map<String, String>, body: String): HttpResponse =
        executeRequest(method = "PUT", url = url, headers = headers, body = body)

    override suspend fun patchJson(url: String, headers: Map<String, String>, body: String): HttpResponse =
        executeRequest(method = "PATCH", url = url, headers = headers, body = body)

    private suspend fun executeRequest(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: String?
    ): HttpResponse = withContext(Dispatchers.IO) {
        val conn = (URL(url).openConnection() as HttpURLConnection)
        try {
            // HttpURLConnection rejects "PATCH" on older JDKs; tunnel cleanly via X-HTTP-Method-Override if needed.
            if (method == "PATCH") {
                try {
                    conn.requestMethod = "PATCH"
                } catch (_: Exception) {
                    conn.requestMethod = "POST"
                    conn.setRequestProperty("X-HTTP-Method-Override", "PATCH")
                }
            } else {
                conn.requestMethod = method
            }
            conn.connectTimeout = connectTimeoutMs
            conn.readTimeout = readTimeoutMs
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("User-Agent", userAgent)
            conn.setRequestProperty("Accept", "application/json")
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            }
            headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            if (body != null) {
                conn.outputStream.use { os ->
                    os.write(body.toByteArray(Charsets.UTF_8))
                }
            }
            readResponse(conn)
        } catch (e: Exception) {
            HttpResponse(0, """{"error":{"message":"${escapeJson(e.message ?: "Network error")}"}}""")
        } finally {
            conn.disconnect()
        }
    }

    private fun readResponse(conn: HttpURLConnection): HttpResponse {
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = if (stream != null) {
            stream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                while (total < maxResponseBytes) {
                    val read = input.read(buf, 0, minOf(buf.size, maxResponseBytes - total))
                    if (read <= 0) break
                    out.write(buf, 0, read)
                    total += read
                }
                out.toString(Charsets.UTF_8.name())
            }
        } else {
            ""
        }
        val respHeaders = buildMap {
            conn.headerFields?.forEach { (k, values) ->
                if (k != null && !values.isNullOrEmpty()) {
                    put(k.lowercase(), values.last())
                }
            }
        }
        return HttpResponse(code, text, respHeaders)
    }

    private fun escapeJson(value: String): String =
        value.replace("\\", "\\\\").replace("\"", "'").replace("\n", " ")

    companion object {
        const val DEFAULT_USER_AGENT = "ROSE-OS-Android/10.0"
    }
}

data class AiCompletionResult(
    val success: Boolean,
    val text: String,
    val providerId: String? = null,
    val model: String? = null,
    val error: String? = null,
    val httpCode: Int = 0,
    val latencyMs: Long = 0L,
    val fallbackUsed: Boolean = false,
    val primaryModel: String? = null,
    val fallbackReason: String? = null,
    val actualModel: String? = null,
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val totalTokens: Int = 0,
    val retryAfterSeconds: Long = 0L
)

data class AutoConnectResult(
    val success: Boolean,
    val provider: AiProviderConfig,
    val availableModels: List<String>,
    val message: String,
    val latencyMs: Long = 0L
)

object AiSanitizer {
    fun cleanApiKey(raw: String): String {
        var cleaned = raw.trim()
            .replace("\r", "")
            .replace("\n", "")
            .replace("\t", "")
            .trim('"', '\'', '`')
            .trim()
        if (cleaned.startsWith("Bearer ", ignoreCase = true)) {
            cleaned = cleaned.substring(7).trim()
        }
        return cleaned.replace(Regex("\\s+"), "")
    }

    fun cleanModelId(raw: String): String =
        raw.trim().removePrefix("models/").trim()

    fun cleanBaseUrl(raw: String): String =
        raw.trim()
            .trimEnd('/')
            .removeSuffix("/chat/completions")
            .removeSuffix("/models")
            .trimEnd('/')

    fun detectProviderId(rawKey: String): String {
        val key = cleanApiKey(rawKey)
        return when {
            key.startsWith("sk-or-") -> "openrouter-free"
            key.startsWith("AIza") -> "gemini-free"
            key.startsWith("gsk_") -> "groq-free"
            key.startsWith("nvapi-") -> "nvidia-free"
            else -> "custom-openai"
        }
    }

    fun extractErrorMessage(body: String): String {
        return try {
            val obj = JSONObject(body)
            when {
                obj.opt("error") is JSONObject -> obj.getJSONObject("error").optString("message", body.take(220))
                obj.opt("error") is String -> obj.optString("error")
                obj.has("message") -> obj.optString("message")
                else -> body.take(220)
            }
        } catch (_: Exception) {
            body.take(220)
        }.trim()
    }

    fun diagnoseHttpError(code: Int, rawBody: String): String {
        val serverMsg = extractErrorMessage(rawBody)
        val detail = if (serverMsg.isNotBlank()) " ($serverMsg)" else ""
        return when (code) {
            0 -> "Network/timeout error — check internet connection.$detail"
            400 -> "Bad request (400) — model or payload rejected.$detail"
            401 -> "Invalid or revoked API key (401) — verify you copied the full key.$detail"
            402 -> "Paid credits required (402) — tap Fetch Models to pick a free model.$detail"
            403 -> "Access denied (403) — check key permissions or region.$detail"
            404 -> "Model not found or retired (404) — tap Fetch Models to pick an active model.$detail"
            429 -> "Free-tier rate limit hit (429) — wait briefly or switch provider.$detail"
            500, 502, 503, 504 -> "Provider free server overloaded ($code) — retry or pick another model.$detail"
            else -> "HTTP $code error.$detail"
        }
    }
}

object FreeProviderPresets {
    fun defaults(): List<AiProviderConfig> = listOf(
        AiProviderConfig(
            id = "openrouter-free",
            displayName = "OpenRouter (Free Router)",
            type = AiProviderType.OPENAI_COMPATIBLE,
            baseUrl = "https://openrouter.ai/api/v1",
            model = "openrouter/free",
            apiKey = "",
            isFreeTier = true,
            priority = 1,
            fallbackModels = listOf(
                "openrouter/free",
                "google/gemma-4-31b-it:free",
                "google/gemma-4-26b-a4b-it:free",
                "nvidia/nemotron-3.5-lightning:free",
                "z-ai/glm-5.3:free"
            ),
            getKeyUrl = "https://openrouter.ai/keys"
        ),
        AiProviderConfig(
            id = "gemini-free",
            displayName = "Google Gemini (Free Tier)",
            type = AiProviderType.GEMINI_REST,
            baseUrl = "https://generativelanguage.googleapis.com/v1beta",
            model = "gemini-helium",
            apiKey = "",
            isFreeTier = true,
            priority = 2,
            fallbackModels = listOf(
                "gemini-helium",
                "gemini-3.8-flash",
                "gemini-3.5-flash-lite"
            ),
            getKeyUrl = "https://aistudio.google.com/apikey"
        ),
        AiProviderConfig(
            id = "groq-free",
            displayName = "Groq (Free Fast Tier)",
            type = AiProviderType.OPENAI_COMPATIBLE,
            baseUrl = "https://api.groq.com/openai/v1",
            model = "openai/gpt-oss-120b",
            apiKey = "",
            isFreeTier = true,
            priority = 3,
            fallbackModels = listOf(
                "openai/gpt-oss-120b",
                "openai/gpt-oss-20b",
                "qwen/qwen3.8-27b"
            ),
            getKeyUrl = "https://console.groq.com/keys"
        ),
        AiProviderConfig(
            id = "nvidia-free",
            displayName = "NVIDIA NIM (Free Endpoints)",
            type = AiProviderType.OPENAI_COMPATIBLE,
            baseUrl = "https://integrate.api.nvidia.com/v1",
            model = "nvidia/nemotron-3.5-bolt-e4b",
            apiKey = "",
            isFreeTier = true,
            priority = 4,
            fallbackModels = listOf(
                "nvidia/nemotron-3.5-bolt-e4b",
                "nvidia/nemotron-3-ultra-550b-a55b"
            ),
            getKeyUrl = "https://build.nvidia.com/settings/api-keys"
        ),
        AiProviderConfig(
            id = "custom-openai",
            displayName = "Custom Cloud API (OpenAI-Compatible)",
            type = AiProviderType.OPENAI_COMPATIBLE,
            baseUrl = "https://router.huggingface.co/v1",
            model = "meta-llama/Llama-3.3-70B-Instruct",
            apiKey = "",
            isFreeTier = true,
            priority = 5,
            fallbackModels = emptyList(),
            getKeyUrl = "https://huggingface.co/settings/tokens"
        )
    )
}

class AiRouter(
    private val configs: List<AiProviderConfig>,
    private val transport: HttpTransport = UrlConnectionTransport(),
    private val preferredProviderId: String? = null
) {
    suspend fun complete(
        messages: List<ChatMessage>,
        systemPrompt: String? = null,
        temperature: Float? = null,
        maxOutputTokens: Int? = null
    ): AiCompletionResult {
        val eligible = configs
            .map {
                it.copy(
                    apiKey = AiSanitizer.cleanApiKey(it.apiKey),
                    baseUrl = AiSanitizer.cleanBaseUrl(it.baseUrl),
                    model = AiSanitizer.cleanModelId(it.model)
                )
            }
            .filter { it.enabled && it.apiKey.isNotBlank() && isAllowedEndpointUrl(it.baseUrl) }
            .sortedWith(
                compareByDescending<AiProviderConfig> { it.id == preferredProviderId }
                    .thenBy { it.priority }
            )

        if (eligible.isEmpty()) {
            return AiCompletionResult(
                success = false,
                text = "No cloud AI provider is connected yet. Open Studio → AI Brain, paste any free API key (OpenRouter, Gemini, Groq, or NVIDIA), and tap Smart Connect.",
                error = "NO_PROVIDER_CONFIGURED"
            )
        }

        val primaryLabel = eligible.firstOrNull()?.let { "${it.id}:${it.model}" }
        val errors = mutableListOf<String>()
        var firstFailureReason: String? = null
        var lastHttpCode = 0
        var lastRetryAfterSeconds = 0L
        for ((pIdx, provider) in eligible.withIndex()) {
            val modelCandidates = (listOf(provider.model) + provider.fallbackModels)
                .map { AiSanitizer.cleanModelId(it) }
                .filter { it.isNotBlank() }
                .distinct()

            for ((mIdx, modelId) in modelCandidates.withIndex()) {
                val attempt = provider.copy(model = modelId)
                val response = when (attempt.type) {
                    AiProviderType.OPENAI_COMPATIBLE -> callOpenAiCompatible(attempt, messages, systemPrompt, temperature, maxOutputTokens)
                    AiProviderType.GEMINI_REST -> callGemini(attempt, messages, systemPrompt, temperature, maxOutputTokens)
                }
                if (response.success) {
                    val isFallback = pIdx > 0 || mIdx > 0
                    return response.copy(
                        fallbackUsed = isFallback,
                        primaryModel = primaryLabel,
                        fallbackReason = if (isFallback) firstFailureReason else null
                    )
                }
                lastHttpCode = response.httpCode
                if (response.retryAfterSeconds > lastRetryAfterSeconds) lastRetryAfterSeconds = response.retryAfterSeconds
                val errText = "${provider.displayName} [$modelId]: ${response.error}"
                if (firstFailureReason == null) firstFailureReason = response.error
                errors.add(errText)
                // Only try fallback models on model-specific/overload errors, not bad auth keys
                if (response.httpCode == 401 || response.httpCode == 403) break
            }
        }

        return AiCompletionResult(
            success = false,
            text = "Could not connect to any configured AI model.\n\n" + errors.joinToString("\n• ", prefix = "• "),
            error = "ALL_PROVIDERS_FAILED",
            httpCode = lastHttpCode,
            primaryModel = primaryLabel,
            fallbackReason = firstFailureReason,
            retryAfterSeconds = lastRetryAfterSeconds
        )
    }

    private fun isAllowedEndpointUrl(url: String): Boolean {
        val lower = url.trim().lowercase()
        if (lower.startsWith("https://")) return true
        return lower.startsWith("http://localhost") ||
            lower.startsWith("http://127.0.0.1") ||
            lower.startsWith("http://10.0.2.2")
    }

    suspend fun analyzeImage(
        prompt: String,
        base64Jpeg: String,
        mimeType: String = "image/jpeg"
    ): AiCompletionResult {
        val eligible = configs
            .map {
                it.copy(
                    apiKey = AiSanitizer.cleanApiKey(it.apiKey),
                    baseUrl = AiSanitizer.cleanBaseUrl(it.baseUrl),
                    model = AiSanitizer.cleanModelId(it.model)
                )
            }
            .filter { it.enabled && it.apiKey.isNotBlank() && isAllowedEndpointUrl(it.baseUrl) }
            .sortedWith(
                compareByDescending<AiProviderConfig> { it.id == preferredProviderId }
                    .thenByDescending { it.type == AiProviderType.GEMINI_REST }
                    .thenBy { it.priority }
            )

        if (eligible.isEmpty()) {
            return AiCompletionResult(
                success = false,
                text = "Connect a free Gemini, OpenRouter, or Groq key in Studio → AI Brain to analyze camera scenes.",
                error = "NO_PROVIDER_CONFIGURED"
            )
        }

        val visionHints = listOf("vision", "vl", "gemma-4", "qwen3.8", "gemini-helium", "gemini-3.8", "gemini-3.5", "llama-4", "pixtral", "4o")
        val errors = mutableListOf<String>()
        for (provider in eligible) {
            val allCandidates = (listOf(provider.model) + provider.fallbackModels)
                .map { AiSanitizer.cleanModelId(it) }
                .filter { it.isNotBlank() }
                .distinct()
            val ordered = allCandidates.sortedByDescending { id ->
                val lower = id.lowercase()
                when {
                    visionHints.any { lower.contains(it) } -> 2
                    provider.type == AiProviderType.GEMINI_REST -> 1
                    else -> 0
                }
            }
            var lastHttpCode = 0
            for (modelId in ordered) {
                val attempt = provider.copy(model = modelId)
                val res = when (attempt.type) {
                    AiProviderType.GEMINI_REST -> callGeminiVision(attempt, prompt, base64Jpeg, mimeType)
                    AiProviderType.OPENAI_COMPATIBLE -> callOpenAiVision(attempt, prompt, base64Jpeg, mimeType)
                }
                if (res.success) return res
                lastHttpCode = res.httpCode
                errors.add("${provider.displayName} [$modelId]: ${res.error}")
                if (res.httpCode == 401 || res.httpCode == 403) break
            }
            if (eligible.size == 1) {
                return AiCompletionResult(
                    success = false,
                    text = "Vision analysis failed across configured models.\n\n" + errors.joinToString("\n• ", prefix = "• "),
                    error = "VISION_FAILED",
                    httpCode = lastHttpCode
                )
            }
        }
        return AiCompletionResult(
            success = false,
            text = "Vision analysis failed across configured models.\n\n" + errors.joinToString("\n• ", prefix = "• "),
            error = "VISION_FAILED"
        )
    }

    private suspend fun callGeminiVision(
        provider: AiProviderConfig,
        prompt: String,
        base64Data: String,
        mimeType: String
    ): AiCompletionResult {
        val parts = JSONArray()
            .put(JSONObject().put("text", prompt))
            .put(
                JSONObject().put(
                    "inlineData",
                    JSONObject().put("mimeType", mimeType).put("data", base64Data)
                )
            )
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
        val cleanModel = AiSanitizer.cleanModelId(provider.model)
        val url = "${provider.baseUrl.trimEnd('/')}/models/$cleanModel:generateContent"
        val headers = mapOf(
            "User-Agent" to UrlConnectionTransport.DEFAULT_USER_AGENT,
            "Accept" to "application/json",
            "x-goog-api-key" to provider.apiKey
        )
        val start = System.currentTimeMillis()
        val res = transport.postJson(url, headers, body.toString())
        val latency = System.currentTimeMillis() - start
        if (res.code !in 200..299) {
            return AiCompletionResult(false, "", provider.id, cleanModel, AiSanitizer.diagnoseHttpError(res.code, res.body), res.code, latency)
        }
        return try {
            val candidates = JSONObject(res.body).optJSONArray("candidates")
                ?: return AiCompletionResult(false, "", provider.id, cleanModel, "No vision candidates returned.", res.code, latency)
            val replyParts = candidates.getJSONObject(0).getJSONObject("content").getJSONArray("parts")
            val text = buildList {
                for (i in 0 until replyParts.length()) {
                    val p = replyParts.optJSONObject(i) ?: continue
                    if (p.optBoolean("thought", false)) continue
                    val t = p.optString("text")
                    if (t.isNotBlank()) add(t)
                }
            }.joinToString("\n").trim()
            if (text.isBlank()) AiCompletionResult(false, "", provider.id, cleanModel, "Gemini vision returned empty text.", res.code, latency)
            else AiCompletionResult(true, text, provider.id, cleanModel, httpCode = res.code, latencyMs = latency)
        } catch (e: Exception) {
            AiCompletionResult(false, "", provider.id, cleanModel, "Unexpected Gemini vision JSON: ${e.message}", res.code, latency)
        }
    }

    private suspend fun callOpenAiVision(
        provider: AiProviderConfig,
        prompt: String,
        base64Data: String,
        mimeType: String
    ): AiCompletionResult {
        val contentArr = JSONArray()
            .put(JSONObject().put("type", "text").put("text", prompt))
            .put(
                JSONObject()
                    .put("type", "image_url")
                    .put("image_url", JSONObject().put("url", "data:$mimeType;base64,$base64Data"))
            )
        val payload = JSONObject()
            .put("model", provider.model)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", contentArr)))
            .put("temperature", 0.4)
            .toString()
        val headers = mutableMapOf(
            "User-Agent" to UrlConnectionTransport.DEFAULT_USER_AGENT,
            "Accept" to "application/json",
            "Authorization" to "Bearer ${provider.apiKey}"
        )
        if (provider.baseUrl.contains("openrouter.ai")) {
            headers["HTTP-Referer"] = "https://github.com/aszone8511/ROSE-"
            headers["X-Title"] = "ROSE OS"
        }
        val url = provider.baseUrl.trimEnd('/') + "/chat/completions"
        val start = System.currentTimeMillis()
        val res = transport.postJson(url, headers, payload)
        val latency = System.currentTimeMillis() - start
        if (res.code !in 200..299) {
            return AiCompletionResult(false, "", provider.id, provider.model, AiSanitizer.diagnoseHttpError(res.code, res.body), res.code, latency)
        }
        return try {
            val msgObj = JSONObject(res.body).getJSONArray("choices").getJSONObject(0).getJSONObject("message")
            val text = msgObj.optString("content").ifBlank { msgObj.optString("reasoning_content") }.trim()
            if (text.isBlank()) AiCompletionResult(false, "", provider.id, provider.model, "Vision model returned blank reply.", res.code, latency)
            else AiCompletionResult(true, text, provider.id, provider.model, httpCode = res.code, latencyMs = latency)
        } catch (e: Exception) {
            AiCompletionResult(false, "", provider.id, provider.model, "Unexpected vision JSON: ${e.message}", res.code, latency)
        }
    }

    suspend fun fetchAvailableModels(provider: AiProviderConfig): Result<List<String>> {
        val cleanKey = AiSanitizer.cleanApiKey(provider.apiKey)
        val cleanUrl = AiSanitizer.cleanBaseUrl(provider.baseUrl)
        val headers = mutableMapOf<String, String>()
        val url = when (provider.type) {
            AiProviderType.GEMINI_REST -> {
                if (cleanKey.isBlank()) return Result.failure(IllegalArgumentException("Enter your Gemini API key first."))
                headers["x-goog-api-key"] = cleanKey
                "$cleanUrl/models"
            }
            AiProviderType.OPENAI_COMPATIBLE -> {
                if (cleanKey.isNotBlank()) headers["Authorization"] = "Bearer $cleanKey"
                "$cleanUrl/models"
            }
        }

        val res = transport.get(url, headers)
        if (res.code !in 200..299) {
            return Result.failure(IllegalStateException(AiSanitizer.diagnoseHttpError(res.code, res.body)))
        }

        return try {
            val root = JSONObject(res.body)
            val parsed = when (provider.type) {
                AiProviderType.GEMINI_REST -> {
                    val arr = root.optJSONArray("models") ?: JSONArray()
                    buildList {
                        for (i in 0 until arr.length()) {
                            val obj = arr.getJSONObject(i)
                            val methods = obj.optJSONArray("supportedGenerationMethods")
                            val supportsGen = methods == null || (0 until methods.length()).any {
                                methods.optString(it) == "generateContent"
                            }
                            if (supportsGen) {
                                val name = AiSanitizer.cleanModelId(obj.optString("name"))
                                if (name.isNotBlank() && !name.contains("embedding") && !name.contains("imagen")) {
                                    add(name)
                                }
                            }
                        }
                    }
                }
                AiProviderType.OPENAI_COMPATIBLE -> {
                    val arr = root.optJSONArray("data") ?: JSONArray()
                    val isOpenRouter = cleanUrl.contains("openrouter.ai")
                    buildList {
                        for (i in 0 until arr.length()) {
                            val obj = arr.getJSONObject(i)
                            val id = obj.optString("id").trim()
                            if (id.isBlank()) continue
                            if (isOpenRouter) {
                                val pricing = obj.optJSONObject("pricing")
                                val promptPrice = pricing?.optString("prompt")?.toDoubleOrNull()
                                val compPrice = pricing?.optString("completion")?.toDoubleOrNull()
                                val isFree = id == "openrouter/free" ||
                                    id.endsWith(":free") ||
                                    (promptPrice == 0.0 && compPrice == 0.0)
                                if (isFree && !id.contains("lyria")) add(id)
                            } else {
                                if (!id.contains("whisper") && !id.contains("guard") && !id.contains("tts")) add(id)
                            }
                        }
                    }.let { list ->
                        if (isOpenRouter) list.sortedBy { if (it == "openrouter/free") 0 else 1 }
                        else list
                    }
                }
            }
            if (parsed.isEmpty()) {
                Result.failure(IllegalStateException("Provider returned no compatible chat models."))
            } else {
                Result.success(parsed.distinct().take(40))
            }
        } catch (e: Exception) {
            Result.failure(IllegalStateException("Could not parse model list: ${e.message}"))
        }
    }

    suspend fun testProvider(provider: AiProviderConfig): AiCompletionResult {
        val clean = provider.copy(
            apiKey = AiSanitizer.cleanApiKey(provider.apiKey),
            baseUrl = AiSanitizer.cleanBaseUrl(provider.baseUrl),
            model = AiSanitizer.cleanModelId(provider.model)
        )
        if (clean.apiKey.isBlank()) {
            return AiCompletionResult(false, "API key is empty. Paste a key first.", clean.id, clean.model, "EMPTY_KEY")
        }
        val res = when (clean.type) {
            AiProviderType.OPENAI_COMPATIBLE -> callOpenAiCompatible(
                clean,
                listOf(ChatMessage("user", "Reply with exactly PONG")),
                systemPrompt = "You are a connectivity test. Output only PONG."
            )
            AiProviderType.GEMINI_REST -> callGemini(
                clean,
                listOf(ChatMessage("user", "Reply with exactly PONG")),
                systemPrompt = "You are a connectivity test. Output only PONG."
            )
        }
        return if (res.success) {
            res.copy(text = "Connected in ${res.latencyMs}ms · ${clean.model} · \"${res.text.take(40)}\"")
        } else {
            res.copy(text = res.error ?: "Connection failed")
        }
    }

    suspend fun autoConnect(rawKey: String, customBaseUrl: String? = null): AutoConnectResult {
        val key = AiSanitizer.cleanApiKey(rawKey)
        if (key.isBlank()) {
            val fallback = FreeProviderPresets.defaults().first()
            return AutoConnectResult(false, fallback, emptyList(), "Paste a valid API key first.")
        }
        val detectedId = if (!customBaseUrl.isNullOrBlank()) "custom-openai" else AiSanitizer.detectProviderId(key)
        val basePreset = FreeProviderPresets.defaults().firstOrNull { it.id == detectedId }
            ?: FreeProviderPresets.defaults().last()
        val cfg = basePreset.copy(
            apiKey = key,
            baseUrl = AiSanitizer.cleanBaseUrl(customBaseUrl?.takeIf { it.isNotBlank() } ?: basePreset.baseUrl)
        )

        val modelsRes = fetchAvailableModels(cfg)
        val models = modelsRes.getOrElse { cfg.fallbackModels.ifEmpty { listOf(cfg.model) } }
        val candidates = (models.take(3) + cfg.model).distinct()

        var lastError = ""
        for (modelId in candidates) {
            val attempt = cfg.copy(model = modelId)
            val test = testProvider(attempt)
            if (test.success) {
                return AutoConnectResult(
                    success = true,
                    provider = attempt,
                    availableModels = models,
                    message = "Auto-connected ${attempt.displayName} (${attempt.model}) in ${test.latencyMs}ms!",
                    latencyMs = test.latencyMs
                )
            }
            lastError = test.text
            if (test.httpCode == 401 || test.httpCode == 403) break
        }

        val errNote = modelsRes.exceptionOrNull()?.message?.let { "$it | " }.orEmpty()
        return AutoConnectResult(
            success = false,
            provider = cfg.copy(model = models.firstOrNull() ?: cfg.model),
            availableModels = models,
            message = "Detected ${cfg.displayName}, but connection failed: $errNote$lastError"
        )
    }

    private suspend fun callOpenAiCompatible(
        provider: AiProviderConfig,
        messages: List<ChatMessage>,
        systemPrompt: String?,
        temperature: Float? = null,
        maxOutputTokens: Int? = null,
        omitTemperature: Boolean = false
    ): AiCompletionResult {
        val msgArray = JSONArray()
        if (!systemPrompt.isNullOrBlank()) {
            msgArray.put(JSONObject().put("role", "system").put("content", systemPrompt))
        }
        messages.forEach { msg ->
            msgArray.put(JSONObject().put("role", msg.role).put("content", msg.content))
        }
        val payloadObj = JSONObject()
            .put("model", provider.model)
            .put("messages", msgArray)
        if (!omitTemperature) {
            payloadObj.put("temperature", (temperature ?: 0.5f).toDouble())
        }
        if (maxOutputTokens != null && maxOutputTokens > 0) {
            payloadObj.put("max_tokens", maxOutputTokens)
        }
        val payload = payloadObj.toString()

        val headers = mutableMapOf(
            "User-Agent" to UrlConnectionTransport.DEFAULT_USER_AGENT,
            "Accept" to "application/json",
            "Authorization" to "Bearer ${provider.apiKey}"
        )
        if (provider.baseUrl.contains("openrouter.ai")) {
            headers["HTTP-Referer"] = "https://github.com/aszone8511/ROSE-"
            headers["X-Title"] = "ROSE OS"
        }

        val url = provider.baseUrl.trimEnd('/') + "/chat/completions"
        val start = System.currentTimeMillis()
        val res = transport.postJson(url, headers, payload)
        val latency = System.currentTimeMillis() - start

        if (res.code == 400 && !omitTemperature && res.body.contains("temperature", ignoreCase = true)) {
            return callOpenAiCompatible(provider, messages, systemPrompt, temperature, maxOutputTokens, omitTemperature = true)
        }

        if (res.code !in 200..299) {
            return AiCompletionResult(
                success = false,
                text = "",
                providerId = provider.id,
                model = provider.model,
                error = AiSanitizer.diagnoseHttpError(res.code, res.body),
                httpCode = res.code,
                latencyMs = latency,
                retryAfterSeconds = if (res.code == 429) parseRetryAfterSeconds(res.header("retry-after")) else 0L
            )
        }
        return try {
            val json = JSONObject(res.body)
            if (json.has("error")) {
                val msg = AiSanitizer.extractErrorMessage(res.body)
                return AiCompletionResult(false, "", provider.id, provider.model, "Provider error: $msg", res.code, latency)
            }
            val actualModel = json.optString("model").takeIf { it.isNotBlank() } ?: provider.model
            val usage = json.optJSONObject("usage")
            val promptTokens = usage?.optInt("prompt_tokens", 0) ?: 0
            val completionTokens = usage?.optInt("completion_tokens", 0) ?: 0
            val totalTokens = usage?.optInt("total_tokens", promptTokens + completionTokens) ?: (promptTokens + completionTokens)
            val msgObj = json.getJSONArray("choices").getJSONObject(0).getJSONObject("message")
            val contentAny = msgObj.opt("content")
            val parsedText = when {
                contentAny is String && contentAny.isNotBlank() && contentAny != "null" -> contentAny
                contentAny is JSONArray -> (0 until contentAny.length())
                    .mapNotNull { contentAny.optJSONObject(it)?.optString("text") }
                    .joinToString("\n")
                else -> msgObj.optString("reasoning_content")
                    .ifBlank { msgObj.optString("reasoning") }
            }.trim()

            if (parsedText.isBlank()) {
                AiCompletionResult(false, "", provider.id, provider.model, "Model returned an empty message.", res.code, latency, actualModel = actualModel)
            } else {
                AiCompletionResult(
                    success = true,
                    text = parsedText,
                    providerId = provider.id,
                    model = provider.model,
                    httpCode = res.code,
                    latencyMs = latency,
                    actualModel = actualModel,
                    promptTokens = promptTokens,
                    completionTokens = completionTokens,
                    totalTokens = totalTokens
                )
            }
        } catch (e: Exception) {
            AiCompletionResult(false, "", provider.id, provider.model, "Unexpected JSON reply: ${e.message}", res.code, latency)
        }
    }

    private fun parseRetryAfterSeconds(raw: String?): Long {
        if (raw.isNullOrBlank()) return 0L
        return raw.trim().toLongOrNull()?.coerceIn(1L, 86_400L) ?: 0L
    }

    private suspend fun callGemini(
        provider: AiProviderConfig,
        messages: List<ChatMessage>,
        systemPrompt: String?,
        temperature: Float? = null,
        maxOutputTokens: Int? = null
    ): AiCompletionResult {
        // Normalize message sequence so consecutive same-role messages are merged and sequence starts with "user"
        val normalized = mutableListOf<Pair<String, String>>()
        for (msg in messages) {
            val role = if (msg.role == "assistant" || msg.role == "model") "model" else "user"
            val text = msg.content
            if (text.isBlank()) continue
            if (normalized.isNotEmpty() && normalized.last().first == role) {
                val prev = normalized.removeAt(normalized.lastIndex)
                normalized.add(role to "${prev.second}\n\n$text")
            } else {
                normalized.add(role to text)
            }
        }
        if (normalized.isEmpty()) normalized.add("user" to "Hello")
        if (normalized.first().first == "model") {
            normalized.add(0, "user" to "(Continuing conversation)")
        }

        val contents = JSONArray()
        normalized.forEach { (role, text) ->
            contents.put(
                JSONObject()
                    .put("role", role)
                    .put("parts", JSONArray().put(JSONObject().put("text", text)))
            )
        }
        val body = JSONObject().put("contents", contents)
        if (!systemPrompt.isNullOrBlank()) {
            body.put(
                "systemInstruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt)))
            )
        }
        if (temperature != null || (maxOutputTokens != null && maxOutputTokens > 0)) {
            val genCfg = JSONObject()
            if (temperature != null) genCfg.put("temperature", temperature.toDouble())
            if (maxOutputTokens != null && maxOutputTokens > 0) genCfg.put("maxOutputTokens", maxOutputTokens)
            body.put("generationConfig", genCfg)
        }

        val cleanModel = AiSanitizer.cleanModelId(provider.model)
        val url = "${provider.baseUrl.trimEnd('/')}/models/$cleanModel:generateContent"
        val headers = mapOf(
            "User-Agent" to UrlConnectionTransport.DEFAULT_USER_AGENT,
            "Accept" to "application/json",
            "x-goog-api-key" to provider.apiKey
        )
        val start = System.currentTimeMillis()
        val res = transport.postJson(url, headers, body.toString())
        val latency = System.currentTimeMillis() - start

        if (res.code !in 200..299) {
            return AiCompletionResult(
                success = false,
                text = "",
                providerId = provider.id,
                model = cleanModel,
                error = AiSanitizer.diagnoseHttpError(res.code, res.body),
                httpCode = res.code,
                latencyMs = latency,
                retryAfterSeconds = if (res.code == 429) parseRetryAfterSeconds(res.header("retry-after")) else 0L
            )
        }
        return try {
            val json = JSONObject(res.body)
            val usage = json.optJSONObject("usageMetadata")
            val promptTokens = usage?.optInt("promptTokenCount", 0) ?: 0
            val completionTokens = usage?.optInt("candidatesTokenCount", 0) ?: 0
            val totalTokens = usage?.optInt("totalTokenCount", promptTokens + completionTokens) ?: (promptTokens + completionTokens)
            val actualModel = json.optString("modelVersion").takeIf { it.isNotBlank() } ?: cleanModel
            val candidates = json.optJSONArray("candidates")
                ?: return AiCompletionResult(false, "", provider.id, cleanModel, "Gemini returned no candidates (possibly safety-blocked).", res.code, latency)
            val parts = candidates.getJSONObject(0).getJSONObject("content").getJSONArray("parts")
            val textParts = mutableListOf<String>()
            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i) ?: continue
                if (part.optBoolean("thought", false)) continue
                val t = part.optString("text")
                if (t.isNotBlank()) textParts.add(t)
            }
            val finalReply = textParts.joinToString("\n").trim()
            if (finalReply.isBlank()) {
                AiCompletionResult(false, "", provider.id, cleanModel, "Gemini returned blank text.", res.code, latency, actualModel = actualModel)
            } else {
                AiCompletionResult(
                    success = true,
                    text = finalReply,
                    providerId = provider.id,
                    model = cleanModel,
                    httpCode = res.code,
                    latencyMs = latency,
                    actualModel = actualModel,
                    promptTokens = promptTokens,
                    completionTokens = completionTokens,
                    totalTokens = totalTokens
                )
            }
        } catch (e: Exception) {
            AiCompletionResult(false, "", provider.id, cleanModel, "Unexpected Gemini reply: ${e.message}", res.code, latency)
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

    fun replaceAll(newLessons: List<LessonEntry>) {
        synchronized(lock) {
            entries.clear()
            entries.addAll(newLessons.sortedByDescending { it.createdAtMs })
        }
    }

    fun buildPromptHints(limit: Int = 5): String {
        val top = synchronized(lock) { entries.take(limit) }
        if (top.isEmpty()) return ""
        return "Lessons from previous operations:\n" +
            top.joinToString("\n") { "- When '${it.context}', avoid '${it.problem}' -> try: ${it.improvement}" }
    }
}

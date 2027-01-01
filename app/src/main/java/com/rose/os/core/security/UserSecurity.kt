package com.rose.os.core.security

import kotlin.math.sqrt

enum class AccessLevel(val label: String) {
    OWNER("Owner"),
    TRUSTED_GUEST("Trusted Guest"),
    LIMITED_GUEST("Limited Guest"),
    UNAUTHORIZED("Unauthorized")
}

enum class RoseCapability(val label: String, val sensitive: Boolean = false) {
    LOCK_INFO("View lock screen status"),
    CHAT("Conversational AI"),
    WEB_RESEARCH("Web & repo research"),
    OPEN_APPS("Launch installed apps"),
    SCREEN_CONTROL("Read & control screen", sensitive = true),
    CAMERA_VISION("Camera analysis", sensitive = true),
    SYSTEM_FILES("Files, clipboard & settings", sensitive = true),
    INSTALL_EXTERNAL_TOOL("Install repos/skills/MCPs", sensitive = true),
    SELF_EDIT_CODE("Modify ROSE source code", sensitive = true),
    SECURITY_SETTINGS("Manage users & security", sensitive = true)
}

data class UserProfile(
    val id: String,
    val displayName: String,
    val role: AccessLevel,
    val grantedCapabilities: Set<RoseCapability> = emptySet(),
    val voiceSignature: List<Float> = emptyList(),
    val communicationStyle: String = "Clear, helpful, natural"
)

class PermissionPolicy {
    fun isAllowed(user: UserProfile, capability: RoseCapability): Boolean {
        return when (user.role) {
            AccessLevel.OWNER -> true
            AccessLevel.TRUSTED_GUEST -> capability in user.grantedCapabilities
            AccessLevel.LIMITED_GUEST -> capability in user.grantedCapabilities && !capability.sensitive
            AccessLevel.UNAUTHORIZED -> capability == RoseCapability.LOCK_INFO
        }
    }

    fun requiresStrongAuth(capability: RoseCapability): Boolean {
        return capability == RoseCapability.SELF_EDIT_CODE ||
            capability == RoseCapability.INSTALL_EXTERNAL_TOOL ||
            capability == RoseCapability.SECURITY_SETTINGS
    }

    fun isKnownTool(toolName: String): Boolean = capabilityForToolOrNull(toolName) != null

    fun capabilityForToolOrNull(toolName: String): RoseCapability? = when (toolName.trim().lowercase()) {
        "open_app", "browser_open" -> RoseCapability.OPEN_APPS
        "read_screen", "tap_element", "scroll_screen", "scroll_back", "type_text",
        "press_back", "press_home", "swipe_screen" -> RoseCapability.SCREEN_CONTROL
        "file_write", "file_read", "file_list", "file_mkdir", "file_move", "downloads_search",
        "preview_html", "share_content", "notifications_read", "clipboard_read", "clipboard_write",
        "remember_fact", "recall_memory", "learned_apps", "media_control", "volume_set", "brightness_set",
        "audit_integrations" -> RoseCapability.SYSTEM_FILES
        "file_delete" -> RoseCapability.SELF_EDIT_CODE
        "github_search", "web_fetch", "mcp_call" -> RoseCapability.WEB_RESEARCH
        "create_skill" -> RoseCapability.INSTALL_EXTERNAL_TOOL
        "termux_run" -> RoseCapability.SELF_EDIT_CODE
        "camera_vision", "screen_screenshot" -> RoseCapability.CAMERA_VISION
        "device_status", "time_date", "calculate", "help", "proactive_brief" -> RoseCapability.CHAT
        else -> null
    }

    /** Fails closed to SECURITY_SETTINGS for any unknown/future tool name. */
    fun capabilityForTool(toolName: String): RoseCapability =
        capabilityForToolOrNull(toolName) ?: RoseCapability.SECURITY_SETTINGS

    fun stylePromptFor(user: UserProfile): String {
        return when (user.role) {
            AccessLevel.OWNER ->
                "Speaking to owner ${user.displayName}. Style: ${user.communicationStyle}. Full authorized capabilities available (sensitive actions still require confirmation/biometric verification)."
            AccessLevel.TRUSTED_GUEST ->
                "Speaking to authorized guest ${user.displayName}. Style: ${user.communicationStyle}. Only use explicitly granted capabilities: ${user.grantedCapabilities.joinToString { it.name }}."
            AccessLevel.LIMITED_GUEST ->
                "Speaking to limited guest ${user.displayName}. Keep responses friendly and restricted to non-sensitive tasks only."
            AccessLevel.UNAUTHORIZED ->
                "Speaker is unrecognized. Restrict access to protected features and private data. Politely ask the owner to unlock."
        }
    }
}

data class SpeakerMatch(
    val profile: UserProfile,
    val confidence: Float
)

object SpeakerMatcher {
    /**
     * Compares an extracted acoustic feature vector against enrolled voice profiles via cosine similarity.
     * Note: real high-security operations must combine voice matching with Android BiometricPrompt.
     */
    fun identify(
        sampleVector: FloatArray,
        profiles: List<UserProfile>,
        threshold: Float = 0.90f
    ): SpeakerMatch? {
        if (sampleVector.isEmpty()) return null
        var best: SpeakerMatch? = null
        for (profile in profiles) {
            if (profile.voiceSignature.size != sampleVector.size || profile.voiceSignature.isEmpty()) continue
            val score = cosineSimilarity(sampleVector, profile.voiceSignature.toFloatArray())
            if (score >= threshold && (best == null || score > best.confidence)) {
                best = SpeakerMatch(profile = profile, confidence = score)
            }
        }
        return best
    }

    fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size || a.isEmpty()) return 0f
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in a.indices) {
            dot += a[i] * b[i]
            normA += a[i] * a[i]
            normB += b[i] * b[i]
        }
        val denom = sqrt(normA) * sqrt(normB)
        return if (denom == 0.0) 0f else (dot / denom).toFloat()
    }
}

data class ResponseDecision(
    val shouldRespond: Boolean,
    val reason: String,
    val addressedAgent: String? = null,
    val commandText: String = "",
    val isStopCommand: Boolean = false
)

class SelectiveResponseGate(
    private val wakeWord: String = "rose"
) {
    private val agentNames = listOf(wakeWord.lowercase(), "jarvis", "friday", "ultron").distinct()
    private val stopWords = setOf("stop", "cancel", "abort", "quiet", "shut up", "pause", "nevermind", "never mind")

    // Anchor wake phrase at start of utterance (or after sentence break) to avoid mid-sentence false triggers
    // such as "I bought a rose today" or "the exam is on Friday".
    private val wakePrefixRegex = Regex(
        "(?i)^(?:(?:hey|ok|okay|hi|yo)[,\\s]+)?(${agentNames.joinToString("|") { Regex.escape(it) }})\\b[,:\\s-]*(.*)$"
    )

    fun shouldRespond(transcript: String, ambientActive: Boolean): ResponseDecision {
        val rawTrimmed = transcript.trim()
        val clean = rawTrimmed.lowercase()
        if (clean.isBlank()) {
            return ResponseDecision(false, "Empty audio transcript")
        }
        val match = wakePrefixRegex.find(rawTrimmed)
        if (match != null) {
            val addressed = match.groupValues[1].lowercase()
            val cmd = match.groupValues[2].trim()
            val isStop = cmd.lowercase().trimEnd('.', '!', '?') in stopWords
            return ResponseDecision(
                shouldRespond = true,
                reason = "Directly addressed $addressed",
                addressedAgent = addressed,
                commandText = cmd,
                isStopCommand = isStop
            )
        }
        if (ambientActive) {
            val isStop = clean.trimEnd('.', '!', '?') in stopWords
            return ResponseDecision(
                shouldRespond = true,
                reason = "Active conversation window",
                addressedAgent = wakeWord.lowercase(),
                commandText = rawTrimmed,
                isStopCommand = isStop
            )
        }
        return ResponseDecision(false, "Background speech not addressed to ROSE")
    }
}


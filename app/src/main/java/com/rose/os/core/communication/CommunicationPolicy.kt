package com.rose.os.core.communication

import com.rose.os.core.orchestrator.UltronAuditResult

/**
 * Redacts API keys, bearer tokens, and secret-like strings before logging,
 * persisting to memory, broadcasting across agents, or sending to LLMs.
 */
object SecretScrubber {
    private val secretPatterns = listOf(
        Regex("sk-or-[A-Za-z0-9_-]{8,}"),
        Regex("sk-[A-Za-z0-9_-]{16,}"),
        Regex("AIza[0-9A-Za-z_-]{16,}"),
        Regex("gsk_[A-Za-z0-9_-]{12,}"),
        Regex("nvapi-[A-Za-z0-9_-]{12,}"),
        Regex("ghp_[A-Za-z0-9]{16,}"),
        Regex("github_pat_[A-Za-z0-9_]{16,}"),
        Regex("(?i)(bearer\\s+)[A-Za-z0-9._~+/=-]{12,}")
    )

    private val memorySecretHint = Regex(
        "(?i)\\b(api[_\\s-]?key|password|passcode|otp|secret[_\\s-]?key|private[_\\s-]?key|access[_\\s-]?token|pin\\s+is)\\b"
    )

    fun redact(input: String): String {
        var out = input
        for (pattern in secretPatterns) {
            out = pattern.replace(out) { m ->
                if (m.groupValues.size > 1 && m.groupValues[1].isNotBlank()) {
                    "${m.groupValues[1]}[REDACTED]"
                } else {
                    "[REDACTED_SECRET]"
                }
            }
        }
        return out
    }

    fun containsSecret(input: String): Boolean =
        secretPatterns.any { it.containsMatchIn(input) }

    fun looksLikeCredentialMemory(input: String): Boolean =
        containsSecret(input) || (memorySecretHint.containsMatchIn(input) && input.length >= 12)
}

/**
 * Central communication policy enforcing that ROSE is the single user-facing
 * voice and personality. Specialist agents communicate internally only.
 */
object RoseResponseComposer {

    private val internalPrefixRegex = Regex(
        "(?im)^\\s*(ULTRON\\s+(Approved|Blocked/Rework|Denied|Verified)[^\\n]*|JARVIS\\s+online[^\\n]*|FRIDAY\\s+online[^\\n]*)\\s*$"
    )
    private val codeFenceRegex = Regex("```[\\s\\S]*?```")

    fun composeToolReply(
        toolName: String,
        outputSummary: String,
        audit: UltronAuditResult,
        errorCode: String? = null
    ): String {
        val cleanSummary = stripInternalJargon(outputSummary).trim()
        return if (audit.approved) {
            when (toolName) {
                "file_write" -> "Done — $cleanSummary Verified on disk."
                "file_move" -> "Done — $cleanSummary Confirmed at the new location."
                "file_mkdir" -> "Done — $cleanSummary"
                "file_delete" -> "Done — $cleanSummary"
                "preview_html" -> "Opening your live preview now."
                "media_control", "volume_set", "brightness_set" -> "Done — $cleanSummary"
                else -> if (cleanSummary.isNotBlank()) cleanSummary else "Done. Everything is verified."
            }
        } else {
            val nextHint = when (errorCode) {
                "MISSING_PERMISSION" -> "Turn on the required permission in Studio → Phone and try again."
                "APP_NOT_FOUND" -> "Double-check the app name or make sure it's installed."
                "FLAG_SECURE" -> "This app blocks screen reading for privacy."
                "UNSUPPORTED_TOOL", "TOOL_NOT_FOUND" -> "I don't have that tool available yet."
                else -> "Let me know if you'd like me to try another approach."
            }
            if (cleanSummary.isNotBlank()) {
                "I couldn't confirm that worked: $cleanSummary $nextHint"
            } else {
                "I couldn't complete that step. $nextHint"
            }
        }
    }

    fun composeUserReply(rawText: String): String =
        stripInternalJargon(SecretScrubber.redact(rawText)).trim()

    /**
     * Converts visual Markdown/code replies into concise natural speech for TTS.
     * Never reads raw internal audit tags, code blocks, or walls of Markdown.
     */
    fun composeSpeechText(rawText: String, maxChars: Int = 260): String {
        val hadCode = codeFenceRegex.containsMatchIn(rawText)
        var clean = stripInternalJargon(rawText)
        clean = codeFenceRegex.replace(clean, if (hadCode) " Code is saved in the workspace. " else " ")
        clean = clean
            .replace(Regex("!\\[[^\\]]*]\\([^)]*\\)"), "")
            .replace(Regex("\\[([^\\]]+)]\\([^)]*\\)"), "$1")
            .replace(Regex("(?m)^#{1,6}\\s+"), "")
            .replace(Regex("(?m)^\\s*[-*•]\\s+"), "")
            .replace(Regex("[*_`~>|]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (clean.length <= maxChars) return clean
        val cut = clean.lastIndexOf('.', startIndex = maxChars)
        return if (cut > 60) clean.substring(0, cut + 1).trim()
        else clean.take(maxChars).substringBeforeLast(' ').trim() + "."
    }

    fun stripInternalJargon(text: String): String =
        text.replace(internalPrefixRegex, "")
            .replace(Regex("(?i)\\bULTRON\\s+(Approved|Blocked/Rework|Denied|Verified)\\s*:?\\s*"), "")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()

    fun wakeAcknowledgement(isGuest: Boolean): String =
        if (isGuest) "Listening in guest mode." else "I'm listening."
}

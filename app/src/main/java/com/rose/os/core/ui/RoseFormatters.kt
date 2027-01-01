package com.rose.os.core.ui

/**
 * Pure Kotlin formatting and lightweight Markdown block parsing utilities shared across
 * Compose screens and unit tests (zero Android framework dependencies).
 */
object RoseFormatters {
    fun formatBytes(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe < 1024L -> "$safe B"
            safe < 1024L * 1024L -> "%.1f KB".format(safe / 1024.0)
            else -> "%.2f MB".format(safe / (1024.0 * 1024.0))
        }
    }

    fun formatElapsedSeconds(elapsedMs: Long): String {
        val totalSec = (elapsedMs / 1000L).coerceAtLeast(0L)
        val mins = totalSec / 60L
        val secs = totalSec % 60L
        return if (mins > 0L) "%dm %02ds".format(mins, secs) else "${secs}s"
    }

    fun formatRelativeTime(timestampMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        val deltaSec = ((nowMs - timestampMs) / 1000L).coerceAtLeast(0L)
        return when {
            deltaSec < 10L -> "just now"
            deltaSec < 60L -> "${deltaSec}s ago"
            deltaSec < 3600L -> "${deltaSec / 60L}m ago"
            deltaSec < 86_400L -> "${deltaSec / 3600L}h ago"
            else -> "${deltaSec / 86_400L}d ago"
        }
    }
}

sealed interface MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock
    data class Paragraph(val text: String) : MarkdownBlock
    data class Bullet(val marker: String, val text: String) : MarkdownBlock
    data class CodeBlock(val language: String, val code: String) : MarkdownBlock
}

sealed interface InlineSegment {
    data class Plain(val text: String) : InlineSegment
    data class Bold(val text: String) : InlineSegment
    data class Italic(val text: String) : InlineSegment
    data class Code(val text: String) : InlineSegment
}

object RoseMarkdownParser {
    private val headingRegex = Regex("^(#{1,3})\\s+(.+)$")
    private val bulletRegex = Regex("^([-*•]|\\d+\\.)\\s+(.+)$")
    private val inlineTokenRegex = Regex("(`[^`]+`|\\*\\*[^*]+\\*\\*|\\*[^*\\n]+\\*)")

    fun parseBlocks(raw: String): List<MarkdownBlock> {
        if (raw.isBlank()) return emptyList()
        val lines = raw.replace("\r\n", "\n").lines()
        val blocks = mutableListOf<MarkdownBlock>()
        var i = 0
        val paragraphBuf = mutableListOf<String>()

        fun flushParagraph() {
            if (paragraphBuf.isNotEmpty()) {
                blocks.add(MarkdownBlock.Paragraph(paragraphBuf.joinToString("\n")))
                paragraphBuf.clear()
            }
        }

        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()

            if (trimmed.startsWith("```")) {
                flushParagraph()
                val lang = trimmed.removePrefix("```").trim()
                val codeLines = mutableListOf<String>()
                i++
                while (i < lines.size && !lines[i].trim().startsWith("```")) {
                    codeLines.add(lines[i])
                    i++
                }
                blocks.add(MarkdownBlock.CodeBlock(lang, codeLines.joinToString("\n")))
                i++
                continue
            }

            if (trimmed.isEmpty()) {
                flushParagraph()
                i++
                continue
            }

            val headingMatch = headingRegex.matchEntire(trimmed)
            if (headingMatch != null) {
                flushParagraph()
                blocks.add(
                    MarkdownBlock.Heading(
                        level = headingMatch.groupValues[1].length,
                        text = headingMatch.groupValues[2].trim()
                    )
                )
                i++
                continue
            }

            val bulletMatch = bulletRegex.matchEntire(trimmed)
            if (bulletMatch != null) {
                flushParagraph()
                val rawMarker = bulletMatch.groupValues[1]
                val displayMarker = if (rawMarker.first().isDigit()) rawMarker else "•"
                blocks.add(MarkdownBlock.Bullet(displayMarker, bulletMatch.groupValues[2].trim()))
                i++
                continue
            }

            paragraphBuf.add(line)
            i++
        }
        flushParagraph()
        return blocks
    }

    fun parseInline(text: String): List<InlineSegment> {
        if (text.isEmpty()) return emptyList()
        val out = mutableListOf<InlineSegment>()
        var cursor = 0
        for (match in inlineTokenRegex.findAll(text)) {
            if (match.range.first > cursor) {
                out.add(InlineSegment.Plain(text.substring(cursor, match.range.first)))
            }
            val token = match.value
            when {
                token.startsWith("`") && token.endsWith("`") && token.length >= 2 ->
                    out.add(InlineSegment.Code(token.substring(1, token.length - 1)))
                token.startsWith("**") && token.endsWith("**") && token.length >= 4 ->
                    out.add(InlineSegment.Bold(token.substring(2, token.length - 2)))
                token.startsWith("*") && token.endsWith("*") && token.length >= 2 ->
                    out.add(InlineSegment.Italic(token.substring(1, token.length - 1)))
                else -> out.add(InlineSegment.Plain(token))
            }
            cursor = match.range.last + 1
        }
        if (cursor < text.length) {
            out.add(InlineSegment.Plain(text.substring(cursor)))
        }
        return out
    }
}

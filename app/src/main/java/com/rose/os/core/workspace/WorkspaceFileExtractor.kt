package com.rose.os.core.workspace

data class ExtractedWorkspaceFile(
    val relativePath: String,
    val content: String,
    val mimeType: String
)

object WorkspaceFileExtractor {

    private val allowedExts = setOf("html", "htm", "css", "js", "svg", "json", "md", "txt", "py", "kt", "sh")

    fun sanitizeRelativePath(raw: String): String? {
        val cleaned = raw.trim().replace('\\', '/')
        if (cleaned.isBlank() || cleaned.startsWith("/") || cleaned.contains('\u0000')) return null
        val segments = cleaned.split('/').filter { it.isNotBlank() }
        if (segments.isEmpty()) return null
        if (segments.any { it == "." || it == ".." || it.contains(":") }) return null
        return segments.joinToString("/")
    }

    fun mimeTypeFor(path: String): String = when (path.substringAfterLast('.', "").lowercase()) {
        "html", "htm" -> "text/html"
        "css" -> "text/css"
        "js" -> "application/javascript"
        "svg" -> "image/svg+xml"
        "json" -> "application/json"
        "md" -> "text/markdown"
        else -> "text/plain"
    }

    /**
     * Extracts markdown code blocks into real workspace files when an AI writes web/code output.
     * Supports optional filename hints like ```html title=index.html or a preceding **index.html** line.
     */
    fun extractFromMarkdown(text: String, userPrompt: String = ""): List<ExtractedWorkspaceFile> {
        val fenceRegex = Regex("```([a-zA-Z0-9_+-]*)([^\\n]*)\\n([\\s\\S]*?)```")
        val matches = fenceRegex.findAll(text).toList()
        if (matches.isEmpty()) return emptyList()

        val wantsWebOrFile = Regex(
            "(?i)\\b(landing\\s*page|website|web\\s*page|html|css|portfolio|homepage|app\\s*ui|dashboard|create\\s+file|save\\s+file|build\\s+a\\s+page)\\b"
        ).containsMatchIn(userPrompt)

        val result = mutableListOf<ExtractedWorkspaceFile>()
        var htmlCount = 0
        var cssCount = 0
        var jsCount = 0

        for (m in matches) {
            val lang = m.groupValues[1].lowercase().trim()
            val meta = m.groupValues[2].trim()
            val body = m.groupValues[3]
            if (lang == "json" && body.contains("\"action\"")) continue
            if (body.isBlank()) continue

            val hasHtmlDoc = body.contains("<html", true) || body.contains("<!doctype", true) || body.contains("<body", true)
            if (!wantsWebOrFile && lang !in setOf("html", "htm", "css", "js", "javascript", "svg") && !hasHtmlDoc) {
                continue
            }

            val explicitPath = extractFilenameHint(meta)
            val ext = when (lang) {
                "html", "htm" -> "html"
                "css" -> "css"
                "js", "javascript" -> "js"
                "svg" -> "svg"
                "python", "py" -> "py"
                "kotlin", "kt" -> "kt"
                "bash", "sh" -> "sh"
                "markdown", "md" -> "md"
                "json" -> "json"
                else -> if (hasHtmlDoc) "html" else continue
            }
            if (ext !in allowedExts) continue

            val defaultName = when (ext) {
                "html" -> if (htmlCount++ == 0) "index.html" else "page_$htmlCount.html"
                "css" -> if (cssCount++ == 0) "style.css" else "style_$cssCount.css"
                "js" -> if (jsCount++ == 0) "script.js" else "script_$jsCount.js"
                else -> "output_${result.size + 1}.$ext"
            }

            val rawName = explicitPath ?: defaultName
            val safePath = sanitizeRelativePath(rawName) ?: defaultName
            if (result.none { it.relativePath == safePath }) {
                result.add(ExtractedWorkspaceFile(safePath, body, mimeTypeFor(safePath)))
            }
        }
        return result
    }

    /**
     * Inlines matching sibling CSS & JS files into an HTML document so WebView previews work seamlessly
     * without requiring local file:// access.
     */
    fun buildPreviewHtml(html: String, siblings: List<ExtractedWorkspaceFile>): String {
        var out = html
        val cssFiles = siblings.filter { it.relativePath.endsWith(".css", true) }
        val jsFiles = siblings.filter { it.relativePath.endsWith(".js", true) }

        cssFiles.forEach { css ->
            val fileName = Regex.escape(css.relativePath.substringAfterLast('/'))
            val linkRegex = Regex(
                """<link[^>]*href\s*=\s*["'](?:\./)?(?:[^"']*/)?$fileName["'][^>]*>""",
                RegexOption.IGNORE_CASE
            )
            val styleTag = "<style>\n${css.content}\n</style>"
            out = if (linkRegex.containsMatchIn(out)) {
                out.replace(linkRegex) { styleTag }
            } else if (out.contains("</head>", true)) {
                out.replaceFirst(Regex("</head>", RegexOption.IGNORE_CASE), "$styleTag\n</head>")
            } else {
                "$styleTag\n$out"
            }
        }

        jsFiles.forEach { js ->
            val fileName = Regex.escape(js.relativePath.substringAfterLast('/'))
            val scriptRegex = Regex(
                """<script[^>]*src\s*=\s*["'](?:\./)?(?:[^"']*/)?$fileName["'][^>]*>\s*</script>""",
                RegexOption.IGNORE_CASE
            )
            val scriptTag = "<script>\n${js.content}\n</script>"
            out = if (scriptRegex.containsMatchIn(out)) {
                out.replace(scriptRegex) { scriptTag }
            } else if (out.contains("</body>", true)) {
                out.replaceFirst(Regex("</body>", RegexOption.IGNORE_CASE), "$scriptTag\n</body>")
            } else {
                "$out\n$scriptTag"
            }
        }

        if (!out.contains("<meta name=\"viewport\"", true) && out.contains("<head>", true)) {
            out = out.replaceFirst(
                Regex("<head>", RegexOption.IGNORE_CASE),
                "<head>\n<meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">"
            )
        }
        return out
    }

    private fun extractFilenameHint(meta: String): String? {
        if (meta.isBlank()) return null
        val kv = Regex("(?:file|filename|path|title)\\s*=\\s*[\"']?([a-zA-Z0-9_./-]+)[\"']?", RegexOption.IGNORE_CASE)
            .find(meta)?.groupValues?.getOrNull(1)
        if (!kv.isNullOrBlank()) return kv
        val bare = Regex("^([a-zA-Z0-9_/-]+\\.[a-zA-Z0-9]+)$").find(meta)?.groupValues?.getOrNull(1)
        return bare
    }
}

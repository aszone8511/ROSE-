package com.rose.os.core.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceFileExtractorTest {

    @Test
    fun extractsHtmlCssJsAndBuildsSelfContainedPreview() {
        val reply = """
            Here is your landing page!
            ```html
            <!DOCTYPE html>
            <html><head><link rel="stylesheet" href="style.css"></head>
            <body><h1>ROSE OS</h1><script src="script.js"></script></body></html>
            ```
            ```css
            body { background: #020408; color: #38bdf8; }
            ```
            ```js
            console.log("loaded");
            ```
        """.trimIndent()

        val files = WorkspaceFileExtractor.extractFromMarkdown(reply, "Create a landing page")
        assertTrue(files.any { it.relativePath.endsWith("index.html") })
        assertTrue(files.any { it.relativePath.endsWith("style.css") })
        assertTrue(files.any { it.relativePath.endsWith("script.js") })

        val bundled = WorkspaceFileExtractor.buildPreviewHtml(
            html = files.first { it.relativePath.endsWith(".html") }.content,
            siblings = files
        )
        assertTrue(bundled.contains("<style>"))
        assertTrue(bundled.contains("#020408"))
        assertTrue(bundled.contains("console.log(\"loaded\");"))
    }

    @Test
    fun blocksPathTraversalAndLeadingSlash() {
        assertNull(WorkspaceFileExtractor.sanitizeRelativePath("../etc/passwd"))
        assertNull(WorkspaceFileExtractor.sanitizeRelativePath("/data/secret.txt"))
        assertNull(WorkspaceFileExtractor.sanitizeRelativePath("a/../../b.html"))
        assertEquals("landing/index.html", WorkspaceFileExtractor.sanitizeRelativePath("landing\\index.html"))
    }
}

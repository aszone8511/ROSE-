package com.rose.os.core.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NovaFormattersAndMarkdownTest {

    @Test
    fun formatBytesHandlesZeroKbAndMb() {
        assertEquals("0 B", RoseFormatters.formatBytes(-5))
        assertEquals("512 B", RoseFormatters.formatBytes(512))
        assertEquals("2.0 KB", RoseFormatters.formatBytes(2048))
        assertEquals("2.50 MB", RoseFormatters.formatBytes(2_621_440))
    }

    @Test
    fun formatElapsedSecondsHandlesSecondsAndMinutes() {
        assertEquals("0s", RoseFormatters.formatElapsedSeconds(-100))
        assertEquals("9s", RoseFormatters.formatElapsedSeconds(9_200))
        assertEquals("1m 15s", RoseFormatters.formatElapsedSeconds(75_000))
    }

    @Test
    fun formatRelativeTimeBucketsAccurately() {
        val now = 1_000_000_000L
        assertEquals("just now", RoseFormatters.formatRelativeTime(now - 5_000L, now))
        assertEquals("25s ago", RoseFormatters.formatRelativeTime(now - 25_000L, now))
        assertEquals("4m ago", RoseFormatters.formatRelativeTime(now - 240_000L, now))
        assertEquals("3h ago", RoseFormatters.formatRelativeTime(now - 10_800_000L, now))
        assertEquals("2d ago", RoseFormatters.formatRelativeTime(now - 172_800_000L, now))
    }

    @Test
    fun parseMarkdownBlocksSeparatesHeadingsBulletsAndCodeBlocks() {
        val md = """
            # ROSE Brief
            Here is **bold** guidance.
            - Check `Accessibility`
            2. Run Termux
            ```kotlin
            val ok = true
            ```
        """.trimIndent()

        val blocks = RoseMarkdownParser.parseBlocks(md)
        assertEquals(5, blocks.size)
        assertEquals(MarkdownBlock.Heading(1, "ROSE Brief"), blocks[0])
        assertEquals(MarkdownBlock.Paragraph("Here is **bold** guidance."), blocks[1])
        assertEquals(MarkdownBlock.Bullet("•", "Check `Accessibility`"), blocks[2])
        assertEquals(MarkdownBlock.Bullet("2.", "Run Termux"), blocks[3])
        assertEquals(MarkdownBlock.CodeBlock("kotlin", "val ok = true"), blocks[4])
    }

    @Test
    fun parseInlineTokenizesBoldItalicAndInlineCode() {
        val segs = RoseMarkdownParser.parseInline("Use **Smart Connect**, *fast*, and `rose-backup.json` now.")
        assertTrue(segs.contains(InlineSegment.Bold("Smart Connect")))
        assertTrue(segs.contains(InlineSegment.Italic("fast")))
        assertTrue(segs.contains(InlineSegment.Code("rose-backup.json")))
        assertEquals(InlineSegment.Plain(" now."), segs.last())
    }
}

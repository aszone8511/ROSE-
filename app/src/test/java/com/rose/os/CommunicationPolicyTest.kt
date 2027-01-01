package com.rose.os

import com.rose.os.core.communication.RoseResponseComposer
import com.rose.os.core.communication.SecretScrubber
import com.rose.os.core.orchestrator.UltronAuditResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CommunicationPolicyTest {

    @Test
    fun secretScrubber_redactsCommonProviderKeysAndBearerTokens() {
        val raw = "Key is sk-or-v1234567890 and AIzaSyA1B2C3D4E5F6G7H8I9 and gsk_abcdefghijklm and Bearer secretToken123456"
        val cleaned = SecretScrubber.redact(raw)
        assertFalse(cleaned.contains("sk-or-v1234567890"))
        assertFalse(cleaned.contains("AIzaSyA1B2C3D4E5F6G7H8I9"))
        assertFalse(cleaned.contains("gsk_abcdefghijklm"))
        assertFalse(cleaned.contains("secretToken123456"))
        assertTrue(SecretScrubber.containsSecret(raw))
        assertFalse(SecretScrubber.containsSecret(cleaned))
    }

    @Test
    fun secretScrubber_blocksCredentialMemories() {
        assertTrue(SecretScrubber.looksLikeCredentialMemory("My password is hunter2"))
        assertTrue(SecretScrubber.looksLikeCredentialMemory("Use api key sk-or-123456789"))
        assertFalse(SecretScrubber.looksLikeCredentialMemory("Raza likes minimal dark blue UI"))
    }

    @Test
    fun responseComposer_stripsInternalAgentChatter() {
        val raw = "ULTRON Approved: 2 verified evidence item(s).\nJARVIS online\nDone saving your notes."
        val cleaned = RoseResponseComposer.composeUserReply(raw)
        assertFalse(cleaned.contains("ULTRON Approved"))
        assertFalse(cleaned.contains("JARVIS online"))
        assertTrue(cleaned.contains("Done saving your notes."))
    }

    @Test
    fun responseComposer_formatsConciseSpeechWithoutCodeBlocks() {
        val raw = "Here is your page:\n```html\n<html><body><h1>Hi</h1></body></html>\n```\n**Enjoy**!"
        val speech = RoseResponseComposer.composeSpeechText(raw)
        assertFalse(speech.contains("<html>"))
        assertFalse(speech.contains("**"))
        assertTrue(speech.contains("workspace"))
    }

    @Test
    fun responseComposer_composeToolReply_usesSingleVoice() {
        val okAudit = UltronAuditResult(true, 0.95f, emptyList(), "ULTRON Approved: 1 item.")
        val reply = RoseResponseComposer.composeToolReply("file_write", "Saved notes.md", okAudit)
        assertTrue(reply.contains("Verified on disk"))
        assertFalse(reply.contains("ULTRON"))
    }

    @Test
    fun wakeAcknowledgement_isRoseOnly() {
        assertEquals("I'm listening.", RoseResponseComposer.wakeAcknowledgement(false))
        assertEquals("Listening in guest mode.", RoseResponseComposer.wakeAcknowledgement(true))
    }
}

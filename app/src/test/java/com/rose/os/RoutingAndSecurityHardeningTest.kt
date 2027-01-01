package com.rose.os

import com.rose.os.core.ai.HttpResponse
import com.rose.os.core.ai.HttpTransport
import com.rose.os.core.extensions.ExternalUrlGuard
import com.rose.os.core.extensions.GitHubRepoClient
import com.rose.os.core.orchestrator.SafeMathEvaluator
import com.rose.os.core.security.PermissionPolicy
import com.rose.os.core.security.RoseCapability
import com.rose.os.core.security.SelectiveResponseGate
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutingAndSecurityHardeningTest {

    @Test
    fun permissionPolicy_failsClosedForUnknownTools() {
        val policy = PermissionPolicy()
        assertFalse(policy.isKnownTool("totally_unknown_tool"))
        assertEquals(RoseCapability.SECURITY_SETTINGS, policy.capabilityForTool("totally_unknown_tool"))
        assertTrue(policy.isKnownTool("file_move"))
        assertEquals(RoseCapability.SYSTEM_FILES, policy.capabilityForTool("file_move"))
    }

    @Test
    fun selectiveResponseGate_ignoresMidSentenceWakeWords() {
        val gate = SelectiveResponseGate("rose")
        assertFalse(gate.shouldRespond("I bought a rose yesterday", ambientActive = false).shouldRespond)
        assertFalse(gate.shouldRespond("Let us meet on Friday morning", ambientActive = false).shouldRespond)
        assertTrue(gate.shouldRespond("Hey Rose, open YouTube", ambientActive = false).shouldRespond)
        assertTrue(gate.shouldRespond("Friday open WhatsApp", ambientActive = false).shouldRespond)
    }

    @Test
    fun safeMathEvaluator_rejectsDates() {
        assertNull(SafeMathEvaluator.evaluate("2027-01-01"))
        assertNull(SafeMathEvaluator.evaluate("01/01/2027"))
        assertEquals(1200.0, SafeMathEvaluator.evaluate("25 * 48")!!, 0.001)
    }

    @Test
    fun externalUrlGuard_blocksHttpAndPrivateMetadataHosts() {
        assertTrue(ExternalUrlGuard.validateHttpsUrl("http://example.com").isFailure)
        assertTrue(ExternalUrlGuard.validateHttpsUrl("https://169.254.169.254/latest").isFailure)
        assertTrue(ExternalUrlGuard.validateHttpsUrl("https://10.0.0.5/api").isFailure)
        assertTrue(ExternalUrlGuard.validateHttpsUrl("https://api.github.com/search").isSuccess)
    }

    @Test
    fun githubRepoClient_rejectsInvalidFullNames() = runTest {
        var called = false
        val transport = object : HttpTransport {
            override suspend fun get(url: String, headers: Map<String, String>): HttpResponse {
                called = true
                return HttpResponse(200, "ok")
            }
            override suspend fun postJson(url: String, headers: Map<String, String>, jsonBody: String) = HttpResponse(200, "{}")
        }
        val client = GitHubRepoClient(transport)
        assertEquals("", client.fetchReadme("../evil/path"))
        assertFalse(called)
    }
}

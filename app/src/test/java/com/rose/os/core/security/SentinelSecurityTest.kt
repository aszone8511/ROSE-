package com.rose.os.core.security

import com.rose.os.core.ai.AiRouter
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SentinelSecurityTest {

    @Test
    fun aiRouterNoProviderMessagePointsToStudioTabNotOldMoreTab() = runTest {
        val res = AiRouter(emptyList()).complete(emptyList())
        assertFalse(res.success)
        assertTrue(res.text.contains("Studio"))
        assertFalse(res.text.contains("More → AI Brain"))
    }

    @Test
    fun limitedGuestProfileCreatedForLockScreenEnforcesSensitiveBlocks() {
        val policy = PermissionPolicy()
        val guest = UserProfile(
            id = "guest-session",
            displayName = "Guest",
            role = AccessLevel.LIMITED_GUEST,
            grantedCapabilities = setOf(RoseCapability.CHAT, RoseCapability.LOCK_INFO)
        )
        assertTrue(policy.isAllowed(guest, RoseCapability.CHAT))
        assertFalse(policy.isAllowed(guest, RoseCapability.SCREEN_CONTROL))
        assertFalse(policy.isAllowed(guest, RoseCapability.CAMERA_VISION))
        assertFalse(policy.isAllowed(guest, RoseCapability.SYSTEM_FILES))
        assertFalse(policy.isAllowed(guest, RoseCapability.SELF_EDIT_CODE))
        assertFalse(policy.isAllowed(guest, RoseCapability.INSTALL_EXTERNAL_TOOL))
        assertFalse(policy.isAllowed(guest, RoseCapability.SECURITY_SETTINGS))
    }
}

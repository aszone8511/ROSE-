package com.rose.os.core.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PermissionPolicyTest {

    @Test
    fun ownerHasFullAccessWhileGuestAndUnauthorizedAreScoped() {
        val owner = UserProfile(
            id = "owner-raza",
            displayName = "Raza",
            role = AccessLevel.OWNER,
            communicationStyle = "Warm, sharp, futuristic partner"
        )
        val friend = UserProfile(
            id = "guest-ali",
            displayName = "Ali",
            role = AccessLevel.TRUSTED_GUEST,
            grantedCapabilities = setOf(RoseCapability.CHAT, RoseCapability.OPEN_APPS, RoseCapability.WEB_RESEARCH),
            communicationStyle = "Friendly and helpful, concise"
        )
        val unknown = UserProfile(
            id = "unknown",
            displayName = "Unrecognized Speaker",
            role = AccessLevel.UNAUTHORIZED,
            communicationStyle = "Polite and guarded"
        )

        val policy = PermissionPolicy()

        assertTrue(policy.isAllowed(owner, RoseCapability.SELF_EDIT_CODE))
        assertTrue(policy.isAllowed(owner, RoseCapability.SECURITY_SETTINGS))
        assertTrue(policy.isAllowed(friend, RoseCapability.OPEN_APPS))
        assertFalse(policy.isAllowed(friend, RoseCapability.SELF_EDIT_CODE))
        assertFalse(policy.isAllowed(friend, RoseCapability.SYSTEM_FILES))
        assertFalse(policy.isAllowed(unknown, RoseCapability.OPEN_APPS))
        assertTrue(policy.isAllowed(unknown, RoseCapability.LOCK_INFO))
    }

    @Test
    fun sensitiveCapabilitiesRequireAdditionalAuthEvenForOwnerVoice() {
        val policy = PermissionPolicy()
        assertTrue(policy.requiresStrongAuth(RoseCapability.SELF_EDIT_CODE))
        assertTrue(policy.requiresStrongAuth(RoseCapability.INSTALL_EXTERNAL_TOOL))
        assertTrue(policy.requiresStrongAuth(RoseCapability.SECURITY_SETTINGS))
        assertFalse(policy.requiresStrongAuth(RoseCapability.CHAT))
    }

    @Test
    fun speakerProfileMatcherDistinguishesEnrolledVoiceFromDifferentVector() {
        val ownerVec = floatArrayOf(0.82f, 0.44f, 0.31f, 0.12f, 0.55f, 0.22f, 0.71f, 0.18f)
        val similarVec = floatArrayOf(0.80f, 0.45f, 0.30f, 0.13f, 0.54f, 0.21f, 0.70f, 0.19f)
        val strangerVec = floatArrayOf(0.11f, 0.92f, 0.05f, 0.78f, 0.14f, 0.88f, 0.09f, 0.67f)

        val profiles = listOf(
            UserProfile(
                id = "owner-raza",
                displayName = "Raza",
                role = AccessLevel.OWNER,
                voiceSignature = ownerVec.toList()
            )
        )

        val matched = SpeakerMatcher.identify(similarVec, profiles, threshold = 0.92f)
        assertEquals("owner-raza", matched?.profile?.id)
        assertTrue((matched?.confidence ?: 0f) >= 0.92f)

        val rejected = SpeakerMatcher.identify(strangerVec, profiles, threshold = 0.92f)
        assertEquals(null, rejected)
    }

    @Test
    fun selectiveResponseIgnoresUnaddressedAmbientChatter() {
        val gate = SelectiveResponseGate(wakeWord = "rose")
        assertTrue(gate.shouldRespond("Hey Rose, open YouTube", ambientActive = false).shouldRespond)
        assertTrue(gate.shouldRespond("JARVIS plan my study schedule", ambientActive = false).shouldRespond)
        assertTrue(gate.shouldRespond("FRIDAY launch Termux", ambientActive = false).shouldRespond)
        assertTrue(gate.shouldRespond("ULTRON audit integrations", ambientActive = false).shouldRespond)
        assertFalse(gate.shouldRespond("Pass me the water bottle bro", ambientActive = false).shouldRespond)
        assertTrue(gate.shouldRespond("And make it louder", ambientActive = true).shouldRespond)
    }
}

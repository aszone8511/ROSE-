package com.rose.os

import com.rose.os.platform.accessibility.AccessibilityPrivacyGuard
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessibilityPrivacyGuardTest {

    @Test
    fun blocksSensitiveFinanceAndPasswordApps() {
        assertTrue(AccessibilityPrivacyGuard.isSensitivePackage("com.google.android.apps.nbu.paisa.user"))
        assertTrue(AccessibilityPrivacyGuard.isSensitivePackage("com.phonepe.app"))
        assertTrue(AccessibilityPrivacyGuard.isSensitivePackage("net.one97.paytm"))
        assertTrue(AccessibilityPrivacyGuard.isSensitivePackage("com.x8bit.bitwarden"))
        assertTrue(AccessibilityPrivacyGuard.isSensitivePackage("com.example.mybank"))
        assertFalse(AccessibilityPrivacyGuard.isSensitivePackage("com.android.chrome"))
    }

    @Test
    fun respectsCustomUserBlocklist() {
        val custom = setOf("com.private.journal")
        assertTrue(AccessibilityPrivacyGuard.isSensitivePackage("com.private.journal", custom))
        assertFalse(AccessibilityPrivacyGuard.isSensitivePackage("com.example.notes", custom))
    }
}

package com.rose.os.core.storage

import com.rose.os.core.ai.LessonEntry
import com.rose.os.core.extensions.ExtensionEntry
import com.rose.os.core.extensions.ExtensionKind
import com.rose.os.core.extensions.ExtensionStatus
import com.rose.os.core.security.AccessLevel
import com.rose.os.core.security.RoseCapability
import com.rose.os.core.security.UserProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RoseBackupCodecTest {

    @Test
    fun roundtripsMemoriesAppsLessonsUsersAndExtensionsWithoutSecrets() {
        val snapshot = RoseBackupBundle(
            exportedAtMs = 1_700_000_000_000L,
            memories = listOf(BackupMemory("user", "Exam on Friday", 100L)),
            learnedApps = listOf(BackupLearnedApp("com.whatsapp", "WhatsApp", listOf("Chats", "Search"), 5, 200L)),
            lessons = listOf(LessonEntry("l1", "open x", "APP_NOT_FOUND", "Try fuzzy match", 300L)),
            users = listOf(
                UserProfile("owner-raza", "Raza", AccessLevel.OWNER),
                UserProfile(
                    "guest-ali",
                    "Ali",
                    AccessLevel.TRUSTED_GUEST,
                    grantedCapabilities = setOf(RoseCapability.CHAT, RoseCapability.OPEN_APPS),
                    communicationStyle = "Friendly"
                )
            ),
            extensions = listOf(
                ExtensionEntry(
                    id = "skill-notes",
                    name = "study-notes",
                    kind = ExtensionKind.SKILL,
                    sourceUrl = "local://skills/study-notes/SKILL.md",
                    departmentIds = setOf("memory_admin"),
                    version = "1.0.0",
                    status = ExtensionStatus.ACTIVE,
                    license = "Apache-2.0",
                    isFreeOpenSource = true,
                    description = "Organizes lecture notes"
                )
            )
        )

        val json = RoseBackupCodec.encode(snapshot)
        assertTrue(Regex("\"schemaVersion\"\\s*:\\s*2").containsMatchIn(json))
        assertTrue(Regex("\"includesSecrets\"\\s*:\\s*false").containsMatchIn(json))
        assertFalse(json.contains("api_key", ignoreCase = true))
        assertFalse(json.contains("sk-or-", ignoreCase = true))

        val decoded = RoseBackupCodec.decode(json).getOrThrow()
        assertEquals(1, decoded.memories.size)
        assertEquals("Exam on Friday", decoded.memories[0].content)
        assertEquals("WhatsApp", decoded.learnedApps[0].appLabel)
        assertEquals(5, decoded.learnedApps[0].visitCount)
        assertEquals("l1", decoded.lessons[0].id)
        assertEquals(2, decoded.users.size)
        assertTrue(RoseCapability.OPEN_APPS in decoded.users[1].grantedCapabilities)
        assertEquals("study-notes", decoded.extensions[0].name)
        assertEquals(ExtensionStatus.ACTIVE, decoded.extensions[0].status)
    }

    @Test
    fun rejectsCorruptOrUnsupportedSchemaBackupsCleanly() {
        assertTrue(RoseBackupCodec.decode("not json").isFailure)
        assertTrue(RoseBackupCodec.decode("""{"schemaVersion":99,"memories":[]}""").isFailure)
    }

    @Test
    fun sanitizesGuestIdAndStripsPunctuation() {
        assertEquals("guest-ali-khan", RoseBackupCodec.sanitizeGuestId("  Ali Khan!@#  "))
        assertEquals("guest-user", RoseBackupCodec.sanitizeGuestId("!!!"))
        assertEquals("guest-dev-2", RoseBackupCodec.sanitizeGuestId("Dev_2"))
    }
}

package com.rose.os.core.proactive

import org.junit.Assert.assertTrue
import org.junit.Test

class ProactiveBriefEngineTest {

    @Test
    fun generatesRankedSuggestionsForLowBatteryStorageMissingKeyAndNotifications() {
        val ctx = ProactiveContext(
            hourOfDay = 8,
            ownerName = "Raza",
            batteryPercent = 14,
            freeStorageGb = 1.8,
            readyAiProviders = 0,
            unreadNotificationCount = 5,
            learnedAppsCount = 4,
            topMemoryHint = "Physics exam Friday"
        )
        val suggestions = ProactiveBriefEngine.buildSuggestions(ctx)
        assertTrue(suggestions.isNotEmpty())
        assertTrue(suggestions.any { it.title.contains("Battery", ignoreCase = true) })
        assertTrue(suggestions.any { it.title.contains("Storage", ignoreCase = true) })
        assertTrue(suggestions.any { it.title.contains("Connect", ignoreCase = true) || it.title.contains("AI", ignoreCase = true) })
        assertTrue(suggestions.any { it.title.contains("Notification", ignoreCase = true) })
        assertTrue(suggestions.first().priority >= suggestions.last().priority)
    }

    @Test
    fun includesTimeOfDayAndMemoryRoutineWhenHealthy() {
        val ctx = ProactiveContext(
            hourOfDay = 21,
            ownerName = "Raza",
            batteryPercent = 88,
            freeStorageGb = 32.0,
            readyAiProviders = 2,
            unreadNotificationCount = 0,
            learnedAppsCount = 6,
            topMemoryHint = "Finish Termux backup"
        )
        val suggestions = ProactiveBriefEngine.buildSuggestions(ctx)
        assertTrue(suggestions.any { it.detail.contains("Finish Termux backup") })
        assertTrue(ProactiveBriefEngine.greeting(21, "Raza").contains("evening", ignoreCase = true))
    }
}

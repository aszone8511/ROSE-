package com.rose.os.core.proactive

data class ProactiveContext(
    val hourOfDay: Int,
    val ownerName: String,
    val batteryPercent: Int,
    val freeStorageGb: Double,
    val readyAiProviders: Int,
    val unreadNotificationCount: Int,
    val learnedAppsCount: Int,
    val topMemoryHint: String? = null
)

data class ProactiveSuggestion(
    val id: String,
    val title: String,
    val detail: String,
    val actionPrompt: String,
    val priority: Int
)

object ProactiveBriefEngine {

    fun greeting(hourOfDay: Int, ownerName: String): String {
        val salutation = when (hourOfDay) {
            in 5..11 -> "Good morning"
            in 12..16 -> "Good afternoon"
            in 17..21 -> "Good evening"
            else -> "Late-night mode"
        }
        return "$salutation, $ownerName"
    }

    fun buildSuggestions(ctx: ProactiveContext): List<ProactiveSuggestion> {
        val items = mutableListOf<ProactiveSuggestion>()

        if (ctx.readyAiProviders <= 0) {
            items.add(
                ProactiveSuggestion(
                    id = "connect-ai",
                    title = "Connect Free AI Key",
                    detail = "Add an OpenRouter, Gemini, Groq, or NVIDIA key to unlock full planning & live HTML building.",
                    actionPrompt = "OPEN_AI_SETUP",
                    priority = 100
                )
            )
        }

        if (ctx.batteryPercent in 0..20) {
            items.add(
                ProactiveSuggestion(
                    id = "low-battery",
                    title = "Low Battery (${ctx.batteryPercent}%)",
                    detail = "Plug in soon or keep continuous wake-word paused to extend power.",
                    actionPrompt = "status",
                    priority = 95
                )
            )
        }

        if (ctx.freeStorageGb in 0.0..3.0) {
            items.add(
                ProactiveSuggestion(
                    id = "low-storage",
                    title = "Low Storage (${"%.1f".format(ctx.freeStorageGb)} GB)",
                    detail = "Storage is getting tight — check Termux caches or unused files.",
                    actionPrompt = "status",
                    priority = 88
                )
            )
        }

        if (ctx.unreadNotificationCount > 0) {
            items.add(
                ProactiveSuggestion(
                    id = "notif-digest",
                    title = "${ctx.unreadNotificationCount} Notifications Ready",
                    detail = "Ask FRIDAY to read or summarize your recent phone alerts.",
                    actionPrompt = "Read my notifications",
                    priority = 76
                )
            )
        }

        if (!ctx.topMemoryHint.isNullOrBlank()) {
            items.add(
                ProactiveSuggestion(
                    id = "memory-routine",
                    title = greeting(ctx.hourOfDay, ctx.ownerName),
                    detail = "Saved focus: ${ctx.topMemoryHint}",
                    actionPrompt = "what do you remember",
                    priority = 62
                )
            )
        }

        if (items.isEmpty()) {
            items.add(
                ProactiveSuggestion(
                    id = "ready",
                    title = greeting(ctx.hourOfDay, ctx.ownerName),
                    detail = "All systems nominal · ${ctx.learnedAppsCount} app map(s) learned. Say 'Hey Jarvis' anytime.",
                    actionPrompt = "status",
                    priority = 40
                )
            )
        }

        return items.sortedByDescending { it.priority }
    }
}

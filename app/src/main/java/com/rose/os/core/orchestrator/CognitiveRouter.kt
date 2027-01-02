package com.rose.os.core.orchestrator

import com.rose.os.core.agents.CoreAgentId
import com.rose.os.core.memory.EpisodeRepository
import com.rose.os.core.memory.RouteMode
import com.rose.os.core.memory.TaskClass
import com.rose.os.core.skills.SkillMatch
import com.rose.os.core.skills.SkillRepository

enum class CognitiveDepth {
    SYS1_TOOL,
    SYS1_SKILL,
    SYS2_SIMPLE,
    SYS2_STP_DAG,
    SYS2_CRITIQUE_REVISE
}

data class CognitiveRoute(
    val depth: CognitiveDepth,
    val routeMode: RouteMode,
    val taskClass: TaskClass,
    val predictedConf: Float,
    val skillMatch: SkillMatch? = null,
    val complexityScore: Int = 0,
    val maxLlmCalls: Int = 1,
    val reason: String
)

/**
 * Dual-process zero-token router implementing:
 * 1. Explicit regex fast-path tools (preserves instant v9 tool execution)
 * 2. CompiledSkill System-1 cache hits (0 LLM tokens)
 * 3. preferredCore override when caller explicitly asks for FRIDAY/JARVIS/ULTRON
 * 4. Complexity-scored System-2 routing: SIMPLE vs STP_DAG vs CRITIQUE_REVISE.
 */
class CognitiveRouter(
    private val skillRepo: SkillRepository? = null,
    private val episodeRepo: EpisodeRepository? = null,
    private val minSkillConfidence: Float = 0.72f
) {
    fun route(
        prompt: String,
        rawDecision: RoutingDecision,
        preferredCore: CoreAgentId? = null,
        isGuestLocked: Boolean = false
    ): CognitiveRoute {
        val taskClass = classifyTaskClass(prompt, rawDecision)

        // 1. Explicit fast-path tool always stays System-1 deterministic tool
        if (rawDecision.suggestedTool != null) {
            val baseConf = calibratedConfidence("tool:${rawDecision.suggestedTool}", 0.88f)
            return CognitiveRoute(
                depth = CognitiveDepth.SYS1_TOOL,
                routeMode = RouteMode.SYS1_TOOL,
                taskClass = TaskClass.FAST_TOOL,
                predictedConf = baseConf,
                complexityScore = 0,
                maxLlmCalls = 0,
                reason = "Explicit fast-path tool: ${rawDecision.suggestedTool}"
            )
        }

        // 2. CompiledSkill System-1 match (disabled in Guest mode)
        if (!isGuestLocked && skillRepo != null) {
            val bestSkillMatch = skillRepo.listSkills(enabledOnly = true, limit = 100)
                .mapNotNull { it.matchIntent(prompt) }
                .filter { it.confidence >= minSkillConfidence }
                .maxByOrNull { it.confidence }
            if (bestSkillMatch != null) {
                return CognitiveRoute(
                    depth = CognitiveDepth.SYS1_SKILL,
                    routeMode = RouteMode.SYS1_SKILL,
                    taskClass = TaskClass.AUTOMATION,
                    predictedConf = bestSkillMatch.confidence,
                    skillMatch = bestSkillMatch,
                    complexityScore = 0,
                    maxLlmCalls = 0,
                    reason = "Compiled skill hit: ${bestSkillMatch.skill.name} (${"%.0f".format(bestSkillMatch.confidence * 100)}%)"
                )
            }
        }

        // 3. Zero-token complexity scoring for System-2
        val lower = prompt.trim().lowercase()
        val words = lower.split(Regex("\\s+")).filter { it.isNotBlank() }
        var score = 0
        if (words.size >= 10) score += 2
        if (words.size >= 18) score += 2
        if (lower.contains(" and ") || lower.contains(" then ") || lower.contains(" after that ")) score += 3
        if (Regex("\\b(compare|analyze|research|evaluate|organize|architect|strategy|roadmap|audit|debug)\\b").containsMatchIn(lower)) score += 2
        if (Regex("\\b(save|write|create|export|document|folder|move|file)\\b").containsMatchIn(lower)) score += 2
        if (Regex("\\b(verify|double check|check if|make sure|critique|prove)\\b").containsMatchIn(lower)) score += 2
        val isHtmlBuild = lower.contains("html") || lower.contains("landing page") || lower.contains("website")

        val effectiveCore = preferredCore ?: rawDecision.handler
        val depth = when {
            isHtmlBuild -> CognitiveDepth.SYS2_SIMPLE
            score >= 7 && effectiveCore != CoreAgentId.FRIDAY -> CognitiveDepth.SYS2_CRITIQUE_REVISE
            score >= 4 && effectiveCore != CoreAgentId.FRIDAY -> CognitiveDepth.SYS2_STP_DAG
            else -> CognitiveDepth.SYS2_SIMPLE
        }
        val routeMode = when (depth) {
            CognitiveDepth.SYS2_STP_DAG, CognitiveDepth.SYS2_CRITIQUE_REVISE -> RouteMode.SYS2_DAG
            else -> RouteMode.SYS2_SIMPLE
        }
        val maxCalls = when (depth) {
            CognitiveDepth.SYS2_CRITIQUE_REVISE -> 8
            CognitiveDepth.SYS2_STP_DAG -> 6
            else -> 4
        }
        val conf = calibratedConfidence("route:${taskClass.id}", if (depth == CognitiveDepth.SYS2_SIMPLE) 0.78f else 0.68f)

        return CognitiveRoute(
            depth = depth,
            routeMode = routeMode,
            taskClass = taskClass,
            predictedConf = conf,
            complexityScore = score,
            maxLlmCalls = maxCalls,
            reason = when (depth) {
                CognitiveDepth.SYS2_CRITIQUE_REVISE -> "High-complexity goal (score=$score) -> STP DAG + Critique"
                CognitiveDepth.SYS2_STP_DAG -> "Multi-step goal (score=$score) -> STP parallel DAG"
                else -> "Focused reasoning turn (score=$score)"
            }
        )
    }

    fun classifyTaskClass(prompt: String, decision: RoutingDecision): TaskClass {
        if (decision.suggestedTool != null) return TaskClass.FAST_TOOL
        val lower = prompt.lowercase()
        return when {
            decision.department.id == "research" || lower.contains("research") || lower.contains("compare") -> TaskClass.RESEARCH
            decision.department.id == "engineering" || lower.contains("code") || lower.contains("html") || lower.contains("debug") -> TaskClass.CODER
            decision.department.id == "finance_legal" || lower.contains("security") || lower.contains("privacy") -> TaskClass.SECURITY
            decision.department.id == "memory_admin" || lower.contains("document") || lower.contains("folder") -> TaskClass.MEMORY_DOCS
            decision.handler == CoreAgentId.ULTRON || lower.contains("verify") -> TaskClass.VERIFIER
            decision.handler == CoreAgentId.JARVIS -> TaskClass.PLANNER
            decision.department.id == "automation" -> TaskClass.AUTOMATION
            else -> TaskClass.GENERAL_CHAT
        }
    }

    private fun calibratedConfidence(key: String, defaultPrior: Float): Float {
        val stats = episodeRepo?.getReliability(key) ?: return defaultPrior
        if (stats.sampleCount < 3) return defaultPrior
        return stats.meanReliability.toFloat().coerceIn(0.15f, 0.98f)
    }
}

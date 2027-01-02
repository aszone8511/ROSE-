package com.rose.os.core.memory

import com.rose.os.core.communication.SecretScrubber
import kotlin.math.pow

enum class TaskClass(val id: String, val label: String) {
    FAST_TOOL("fast_tool", "Fast Tool"),
    PLANNER("planner", "Planning"),
    RESEARCH("researcher", "Research"),
    CODER("coder", "Coding"),
    AUTOMATION("automation", "Automation"),
    VISION("vision", "Vision"),
    MEMORY_DOCS("memory_docs", "Docs & Memory"),
    SECURITY("security", "Security"),
    VERIFIER("verifier", "Verification"),
    GENERAL_CHAT("general_chat", "General Chat");

    companion object {
        fun fromAgentId(agentId: String?): TaskClass = when (agentId?.lowercase()?.trim()) {
            "planner", "jarvis" -> PLANNER
            "researcher" -> RESEARCH
            "coder" -> CODER
            "automation", "friday" -> AUTOMATION
            "vision" -> VISION
            "memory_docs" -> MEMORY_DOCS
            "security" -> SECURITY
            "verifier", "ultron" -> VERIFIER
            else -> GENERAL_CHAT
        }
    }
}

enum class RouteMode {
    SYS1_SKILL,
    SYS1_TOOL,
    SYS2_SIMPLE,
    SYS2_DAG
}

enum class ErrorClass {
    NONE,
    PERMISSION_MISSING,
    UI_DRIFT,
    DESTRUCTIVE_BLOCKED,
    TOOL_BUG,
    MODEL_ERROR,
    RATE_LIMITED,
    BUDGET_CAP,
    USER_ABORT,
    VERIFICATION_FAIL
}

data class EpisodeRecord(
    val episodeId: String,
    val taskId: String,
    val goalText: String,
    val taskClass: TaskClass,
    val routeMode: RouteMode,
    val skillId: String? = null,
    val promptVariantId: String? = null,
    val agentModelMapJson: String = "{}",
    val outcomeStatus: String,
    val errorClass: ErrorClass = ErrorClass.NONE,
    val errorDetail: String = "",
    val verifierChecksJson: String = "[]",
    val repairedFromSys1: Boolean = false,
    val predictedConf: Float = 0.5f,
    val verifiedScore: Float = 0f,
    val tokensEst: Int = 0,
    val latencyMs: Long = 0L,
    val isGuest: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis()
) {
    /** Always redact secrets before persisting any episode to storage. */
    fun sanitized(): EpisodeRecord = copy(
        goalText = SecretScrubber.redact(goalText).take(400),
        errorDetail = SecretScrubber.redact(errorDetail).take(300)
    )
}

data class ToolReliabilityStats(
    val key: String,
    val sampleCount: Int,
    val alpha: Double,
    val beta: Double,
    val avgLatencyMs: Double,
    val avgTokensEst: Double,
    val lastUpdatedMs: Long = System.currentTimeMillis()
) {
    val meanReliability: Double get() = alpha / (alpha + beta)
}

data class EvolutionScorecard(
    val totalEpisodes: Int,
    val sys1HitRate: Double,
    val verifiedPassRate: Double,
    val brierScore: Double?,
    val avgLatencyMs: Double,
    val estimatedTokensSaved: Long,
    val topErrorClass: ErrorClass?
)

interface EpisodeRepository {
    fun recordEpisode(episode: EpisodeRecord)
    fun listEpisodes(limit: Int = 200, includeGuest: Boolean = false): List<EpisodeRecord>
    fun deleteGuestEpisodes(): Int
    fun getReliability(key: String): ToolReliabilityStats?
    fun updateReliability(key: String, success: Boolean, latencyMs: Long, tokensEst: Int)
    fun listReliability(limit: Int = 200): List<ToolReliabilityStats>
}

class InMemoryEpisodeRepository : EpisodeRepository {
    private val lock = Any()
    private val episodes = ArrayDeque<EpisodeRecord>()
    private val stats = linkedMapOf<String, ToolReliabilityStats>()

    override fun recordEpisode(episode: EpisodeRecord) {
        val safe = episode.sanitized()
        synchronized(lock) {
            episodes.addFirst(safe)
            while (episodes.size > 1000) episodes.removeLast()
        }
    }

    override fun listEpisodes(limit: Int, includeGuest: Boolean): List<EpisodeRecord> = synchronized(lock) {
        episodes.asSequence()
            .filter { includeGuest || !it.isGuest }
            .take(limit)
            .toList()
    }

    override fun deleteGuestEpisodes(): Int = synchronized(lock) {
        val before = episodes.size
        episodes.removeAll { it.isGuest }
        before - episodes.size
    }

    override fun getReliability(key: String): ToolReliabilityStats? = synchronized(lock) { stats[key] }

    override fun updateReliability(key: String, success: Boolean, latencyMs: Long, tokensEst: Int) {
        synchronized(lock) {
            val prev = stats[key] ?: ToolReliabilityStats(key, 0, alpha = 1.0, beta = 1.0, avgLatencyMs = 0.0, avgTokensEst = 0.0)
            val nextN = prev.sampleCount + 1
            val nextLat = ((prev.avgLatencyMs * prev.sampleCount) + latencyMs.coerceAtLeast(0L)) / nextN
            val nextTok = ((prev.avgTokensEst * prev.sampleCount) + tokensEst.coerceAtLeast(0)) / nextN
            stats[key] = prev.copy(
                sampleCount = nextN,
                alpha = prev.alpha + if (success) 1.0 else 0.0,
                beta = prev.beta + if (success) 0.0 else 1.0,
                avgLatencyMs = nextLat,
                avgTokensEst = nextTok,
                lastUpdatedMs = System.currentTimeMillis()
            )
        }
    }

    override fun listReliability(limit: Int): List<ToolReliabilityStats> =
        synchronized(lock) { stats.values.sortedByDescending { it.sampleCount }.take(limit) }
}

object BrierCalibrationCalculator {
    /**
     * Lower is better (0.0 = perfectly calibrated, 0.25 = uninformative coin-flip prior at 0.5).
     */
    fun compute(episodes: List<EpisodeRecord>): Double? {
        if (episodes.isEmpty()) return null
        val sumSq = episodes.sumOf { ep ->
            val p = ep.predictedConf.coerceIn(0f, 1f).toDouble()
            val y = ep.verifiedScore.coerceIn(0f, 1f).toDouble()
            (p - y).pow(2)
        }
        return sumSq / episodes.size
    }

    fun scorecard(episodes: List<EpisodeRecord>, avgSys2TokensBaseline: Int = 900): EvolutionScorecard {
        val ownerOnly = episodes.filter { !it.isGuest }
        if (ownerOnly.isEmpty()) {
            return EvolutionScorecard(0, 0.0, 0.0, null, 0.0, 0L, null)
        }
        val sys1Count = ownerOnly.count { it.routeMode == RouteMode.SYS1_SKILL || it.routeMode == RouteMode.SYS1_TOOL }
        val passCount = ownerOnly.count { it.verifiedScore >= 0.8f }
        val avgLat = ownerOnly.map { it.latencyMs }.average()
        val tokensSaved = ownerOnly
            .filter { (it.routeMode == RouteMode.SYS1_SKILL || it.routeMode == RouteMode.SYS1_TOOL) && it.tokensEst == 0 }
            .size.toLong() * avgSys2TokensBaseline
        val topErr = ownerOnly
            .map { it.errorClass }
            .filter { it != ErrorClass.NONE }
            .groupingBy { it }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key
        return EvolutionScorecard(
            totalEpisodes = ownerOnly.size,
            sys1HitRate = sys1Count.toDouble() / ownerOnly.size,
            verifiedPassRate = passCount.toDouble() / ownerOnly.size,
            brierScore = compute(ownerOnly),
            avgLatencyMs = avgLat,
            estimatedTokensSaved = tokensSaved,
            topErrorClass = topErr
        )
    }
}

package com.rose.os.core.ai

import com.rose.os.core.memory.EpisodeRepository
import com.rose.os.core.memory.TaskClass
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Conservative UCB1 bandit ranker for fallback model candidates.
 *
 * Invariants:
 * - Never overrides the user's explicit primary target (index 0 stays index 0).
 * - Requires at least [minSamplesToRank] observations on a candidate before reordering
 *   fallbacks, eliminating cold-start thrashing.
 * - Factors in both verified success rate and normalized latency penalty.
 */
class BanditModelRouter(
    private val episodeRepo: EpisodeRepository,
    private val minSamplesToRank: Int = 5,
    private val explorationWeight: Double = 0.25
) {
    fun statsKey(accountId: String, modelId: String, taskClass: TaskClass): String =
        "model:$accountId:$modelId:${taskClass.id}"

    fun recordOutcome(
        accountId: String,
        modelId: String,
        taskClass: TaskClass,
        success: Boolean,
        latencyMs: Long,
        tokensEst: Int
    ) {
        episodeRepo.updateReliability(
            key = statsKey(accountId, modelId, taskClass),
            success = success,
            latencyMs = latencyMs,
            tokensEst = tokensEst
        )
    }

    fun rankFallbacks(
        taskClass: TaskClass,
        candidates: List<Pair<ProviderAccount, String>>
    ): List<Pair<ProviderAccount, String>> {
        if (candidates.size <= 2) return candidates
        val primary = candidates.first()
        val fallbacks = candidates.drop(1)

        val stats = fallbacks.map { (acct, modelId) ->
            episodeRepo.getReliability(statsKey(acct.accountId, modelId, taskClass))
        }
        val totalSamples = stats.sumOf { it?.sampleCount ?: 0 }
        // Wait until at least one fallback has enough verified observations
        if (stats.none { (it?.sampleCount ?: 0) >= minSamplesToRank }) {
            return candidates
        }

        val ranked = fallbacks.zip(stats).sortedByDescending { (_, s) ->
            if (s == null || s.sampleCount < minSamplesToRank) {
                // Keep under-sampled candidates slightly below proven high performers, above broken ones
                0.5
            } else {
                val exploit = s.meanReliability
                val explore = explorationWeight * sqrt(ln((totalSamples + 2).toDouble()) / s.sampleCount.toDouble())
                val latencyPenalty = (s.avgLatencyMs / 60_000.0).coerceIn(0.0, 0.25)
                exploit + explore - latencyPenalty
            }
        }.map { it.first }

        return listOf(primary) + ranked
    }
}

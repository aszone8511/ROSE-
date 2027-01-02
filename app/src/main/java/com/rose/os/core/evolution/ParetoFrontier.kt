package com.rose.os.core.evolution

/**
 * Multi-objective Pareto frontier over GEPA prompt candidates:
 * - Maximize `passRate`
 * - Minimize `avgTokens`
 * - Minimize `avgLatencyMs`
 * - Minimize `promptChars` (prevents unbounded prompt bloat)
 */
object ParetoFrontier {

    /** Returns true if [a] is at least as good as [b] on every objective and strictly better on ≥1. */
    fun dominates(a: EvalRun, b: EvalRun): Boolean {
        val notWorse = a.passRate >= b.passRate &&
            a.avgTokens <= b.avgTokens &&
            a.avgLatencyMs <= b.avgLatencyMs &&
            a.promptChars <= b.promptChars
        val strictlyBetter = a.passRate > b.passRate ||
            a.avgTokens < b.avgTokens ||
            a.avgLatencyMs < b.avgLatencyMs ||
            a.promptChars < b.promptChars
        return notWorse && strictlyBetter
    }

    /** Extracts the non-dominated Pareto-optimal subset from [runs]. */
    fun selectFrontier(runs: List<EvalRun>): List<EvalRun> {
        return runs.filter { cand ->
            runs.none { other -> other.runId != cand.runId && dominates(other, cand) }
        }
    }

    /**
     * Strict gate for autonomous Tier-2 promotion:
     * candidate must never regress passRate, and must show meaningful improvement
     * in passRate (+>= 0.05) OR efficiency (tokens/promptChars reduced >= 10% with equal passRate).
     */
    fun strictlyBetterForAutoPromote(candidate: EvalRun, baseline: EvalRun): Boolean {
        if (candidate.passRate < baseline.passRate) return false
        if (candidate.passRate >= baseline.passRate + 0.05) return true
        val tokenGain = baseline.avgTokens > 0.0 && candidate.avgTokens <= baseline.avgTokens * 0.90
        val charGain = baseline.promptChars > 0 && candidate.promptChars <= (baseline.promptChars * 0.90).toInt()
        return candidate.passRate == baseline.passRate && (tokenGain || charGain)
    }
}

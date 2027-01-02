package com.rose.os.core.evolution

import com.rose.os.core.ai.ModelRegistry
import com.rose.os.core.memory.EpisodeRepository
import com.rose.os.core.memory.ErrorClass
import com.rose.os.core.skills.SkillRepository
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger

interface DreamBudgetStore {
    fun getBudgetDate(): String
    fun getAttemptsToday(): Int
    fun saveBudget(dateIso: String, attempts: Int)
}

class InMemoryDreamBudgetStore : DreamBudgetStore {
    @Volatile private var date = ""
    @Volatile private var count = 0
    override fun getBudgetDate() = date
    override fun getAttemptsToday() = count
    override fun saveBudget(dateIso: String, attempts: Int) {
        date = dateIso
        count = attempts
    }
}

data class DreamConfig(
    val dailyHttpAttemptCap: Int = 12,
    val minBatteryPercent: Int = 40,
    val requireCharging: Boolean = true
)

data class DreamRunSummary(
    val ran: Boolean,
    val skipReason: String? = null,
    val insightsRecorded: Int = 0,
    val rolledBackVariants: List<String> = emptyList(),
    val gepaOutcome: GepaOutcome? = null,
    val httpAttemptsConsumed: Int = 0,
    val attemptsUsedToday: Int = 0
)

/**
 * Budgeted idle self-improvement Dream Cycle:
 * - Never runs while Guest-locked, below battery floor, unplugged (when required), or during 429 cooldowns.
 * - Strictly caps ALL HTTP attempts (incl. retries & fallbacks) at `dailyHttpAttemptCap` (default 12/day).
 * - Step 1 (0 LLM tokens): failure clustering + HyperAgent-lite opportunity mining into `dream_insights`.
 * - Step 2 (0 LLM tokens): automatic regression rollback of degraded Tier-2 `prompt_variants`.
 * - Step 3 (budgeted LLM): runs one GEPA-lite reflective cycle on the top non-security failing class.
 */
class DreamCycleEngine(
    private val episodeRepo: EpisodeRepository,
    private val evolutionRepo: EvolutionRepository,
    private val gepaEvolver: GepaPromptEvolver,
    private val modelRegistry: ModelRegistry,
    private val budgetStore: DreamBudgetStore,
    private val skillRepo: SkillRepository? = null,
    private val configProvider: () -> DreamConfig = { DreamConfig() },
    private val todayProvider: () -> String = { LocalDate.now().toString() },
    private val nowMsProvider: () -> Long = { System.currentTimeMillis() }
) {
    suspend fun runOnce(
        isGuestLocked: Boolean,
        batteryPercent: Int,
        isCharging: Boolean,
        bypassPowerGate: Boolean = false,
        defaultModels: Map<String, String> = emptyMap()
    ): DreamRunSummary {
        val cfg = configProvider()
        val today = todayProvider()
        val storedDate = budgetStore.getBudgetDate()
        var usedToday = if (storedDate == today) budgetStore.getAttemptsToday() else 0
        if (storedDate != today) {
            budgetStore.saveBudget(today, 0)
        }

        if (isGuestLocked) {
            return DreamRunSummary(false, "Paused while Guest Mode is active.", attemptsUsedToday = usedToday)
        }
        if (!bypassPowerGate && cfg.requireCharging && !isCharging) {
            return DreamRunSummary(false, "Waiting for charger before running Dream Cycle.", attemptsUsedToday = usedToday)
        }
        if (!bypassPowerGate && batteryPercent in 0 until cfg.minBatteryPercent) {
            return DreamRunSummary(false, "Battery $batteryPercent% below ${cfg.minBatteryPercent}% Dream floor.", attemptsUsedToday = usedToday)
        }

        val ownerEpisodes = episodeRepo.listEpisodes(limit = 200, includeGuest = false)
        var insightsAdded = 0

        // Step 1 (0 LLM tokens): cluster recurring failures & detect repeated manual workflow opportunities
        val failureClusters = ownerEpisodes
            .filter { it.verifiedScore < 0.8f && it.errorClass != ErrorClass.NONE }
            .groupBy { it.taskClass to it.errorClass }
            .filter { it.value.size >= 2 }

        for ((key, eps) in failureClusters.entries.take(3)) {
            val (taskClass, errClass) = key
            val insight = DreamInsight(
                insightId = "ins_fc_${taskClass.id}_${errClass.name.lowercase()}",
                kind = InsightKind.FAILURE_CLUSTER,
                hypothesis = "Repeated ${errClass.name} in ${taskClass.label} (${eps.size} episodes). Consider tighter prompt or fallback routing.",
                evidenceCount = eps.size,
                createdAtMs = nowMsProvider()
            )
            evolutionRepo.upsertDreamInsight(insight)
            insightsAdded++
        }

        val repeatedGoals = ownerEpisodes
            .filter { it.verifiedScore >= 0.8f && it.skillId == null }
            .groupBy { it.goalText.trim().lowercase().take(60) }
            .filter { it.key.length >= 8 && it.value.size >= 2 }

        for ((normGoal, eps) in repeatedGoals.entries.take(2)) {
            val insight = DreamInsight(
                insightId = "ins_op_${normGoal.hashCode().toUInt()}",
                kind = InsightKind.OPPORTUNITY,
                hypothesis = "Goal '$normGoal' succeeded ${eps.size} times via System-2; candidate for Tier-1 zero-token skill compilation.",
                evidenceCount = eps.size,
                createdAtMs = nowMsProvider()
            )
            evolutionRepo.upsertDreamInsight(insight)
            insightsAdded++
        }

        // Step 2 (0 LLM tokens): auto-rollback any regressed Tier-2 prompt variant
        val rolledBack = gepaEvolver.checkAndRollbackRegressions(ownerEpisodes)

        // Step 3 (budgeted LLM): run GEPA-lite if budget remains and at least 1 account isn't cooling down
        if (usedToday >= cfg.dailyHttpAttemptCap) {
            return DreamRunSummary(
                ran = true,
                skipReason = "Daily HTTP-attempt cap (${cfg.dailyHttpAttemptCap}) reached; local insights & rollback check completed.",
                insightsRecorded = insightsAdded,
                rolledBackVariants = rolledBack,
                httpAttemptsConsumed = 0,
                attemptsUsedToday = usedToday
            )
        }

        val nowMs = nowMsProvider()
        val hasWarmAccount = modelRegistry.listAccounts().any { acct ->
            acct.enabled && acct.hasApiKey && ((modelRegistry.accountCooldownProvider?.invoke(acct.accountId) ?: 0L) <= nowMs)
        }
        if (!hasWarmAccount) {
            return DreamRunSummary(
                ran = true,
                skipReason = "No enabled API account outside 429 cooldown; skipped LLM evolution.",
                insightsRecorded = insightsAdded,
                rolledBackVariants = rolledBack,
                httpAttemptsConsumed = 0,
                attemptsUsedToday = usedToday
            )
        }

        val targetCluster = failureClusters.entries
            .filter { it.key.first.id !in setOf("security", "verifier", "fast_tool") }
            .maxByOrNull { it.value.size }
            ?: return DreamRunSummary(
                ran = true,
                skipReason = "No eligible non-security failure clusters to evolve yet.",
                insightsRecorded = insightsAdded,
                rolledBackVariants = rolledBack,
                httpAttemptsConsumed = 0,
                attemptsUsedToday = usedToday
            )

        val consumed = AtomicInteger(0)
        val lock = Any()
        val budgetCounter: () -> Boolean = {
            synchronized(lock) {
                if (usedToday >= cfg.dailyHttpAttemptCap) {
                    false
                } else {
                    usedToday++
                    consumed.incrementAndGet()
                    budgetStore.saveBudget(today, usedToday)
                    true
                }
            }
        }

        val agentId = when (targetCluster.key.first.id) {
            "planner" -> "planner"
            "researcher" -> "researcher"
            "coder" -> "coder"
            "memory_docs" -> "memory_docs"
            else -> "automation"
        }
        val gepaOut = gepaEvolver.evolveAgentPrompt(
            agentId = agentId,
            failureEpisodes = targetCluster.value,
            attemptBudgetCounter = budgetCounter,
            defaultModels = defaultModels
        )

        return DreamRunSummary(
            ran = true,
            insightsRecorded = insightsAdded,
            rolledBackVariants = rolledBack,
            gepaOutcome = gepaOut,
            httpAttemptsConsumed = consumed.get(),
            attemptsUsedToday = usedToday
        )
    }
}

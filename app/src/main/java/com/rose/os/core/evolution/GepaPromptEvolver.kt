package com.rose.os.core.evolution

import com.rose.os.core.ai.ChatMessage
import com.rose.os.core.ai.ModelRegistry
import com.rose.os.core.memory.EpisodeRecord
import org.json.JSONObject

data class GepaOutcome(
    val evolved: Boolean,
    val promoted: Boolean,
    val judgeMode: JudgeMode,
    val variant: PromptVariant? = null,
    val evalRun: EvalRun? = null,
    val message: String
)

/**
 * GEPA-lite Reflective Prompt Evolution (ICLR 2026 Oral pattern) over frozen model weights:
 * 1. Reflects on real non-guest failure trajectories to propose a tighter, improved prompt.
 * 2. Checks the 0-call deterministic suite FIRST before spending live API attempts.
 * 3. Evaluates candidate vs baseline on the stratified live micro-eval under a hard HTTP-attempt cap.
 * 4. Marks judgeMode = CROSS_MODEL only when ≥2 distinct response model families are observed,
 *    otherwise PROVISIONAL_SINGLE_KEY.
 * 5. Auto-promotes strictly dominating non-security Tier-2 winners with snapshot & 1-tap rollback.
 */
class GepaPromptEvolver(
    private val modelRegistry: ModelRegistry,
    private val evolutionRepo: EvolutionRepository,
    private val onPersistAgentConfig: (com.rose.os.core.ai.AgentModelConfig) -> Unit = {},
    private val autoPromoteEnabled: () -> Boolean = { true }
) {
    private val protectedAgents = setOf("security", "verifier")

    suspend fun evolveAgentPrompt(
        agentId: String,
        failureEpisodes: List<EpisodeRecord>,
        attemptBudgetCounter: () -> Boolean,
        defaultModels: Map<String, String> = emptyMap()
    ): GepaOutcome {
        val normAgent = agentId.trim().lowercase()
        val cfg = modelRegistry.getAgentConfig(normAgent)
        val basePrompt = cfg.systemInstructions.ifBlank { defaultBasePromptFor(normAgent) }
        val failures = failureEpisodes.filter { !it.isGuest && it.verifiedScore < 0.8f }.take(6)
        if (failures.isEmpty()) {
            return GepaOutcome(false, false, JudgeMode.DETERMINISTIC, message = "No non-guest failure episodes to reflect on for $normAgent.")
        }

        // Step 1: Deterministic baseline check (0 LLM tokens)
        val detBase = DryRunSandboxEvalSuite.runDeterministicSuite("base_$normAgent", normAgent, basePrompt.length)
        evolutionRepo.upsertEvalRun(detBase)

        // Step 2: Propose improved prompt via reflection (counts against hard HTTP-attempt budget)
        if (!attemptBudgetCounter()) {
            return GepaOutcome(false, false, JudgeMode.DETERMINISTIC, message = "Daily HTTP-attempt budget reached before reflection.")
        }
        val failureSummary = failures.joinToString("\n") {
            "- [${it.errorClass.name}] goal=\"${it.goalText.take(80)}\" detail=\"${it.errorDetail.take(100)}\""
        }
        val reflectPrompt = """
            You are improving the system instructions for the ROSE OS specialist agent '$normAgent'.
            Keep the instructions concise (under 650 chars), honest (never claim unexecuted actions), and directly fix the failure patterns below.
            Return ONLY the new system instruction text, no quotes or markdown fences.
        """.trimIndent()
        val reflectRes = modelRegistry.completeForAgent(
            agentId = "planner",
            messages = listOf(ChatMessage("user", "Current instructions:\n$basePrompt\n\nRecent failures:\n$failureSummary")),
            systemPrompt = reflectPrompt,
            taskId = "gepa-reflect-$normAgent",
            attemptBudgetCounter = attemptBudgetCounter,
            defaultModelByAccount = defaultModels
        )
        if (!reflectRes.success || reflectRes.text.trim().length < 20) {
            return GepaOutcome(
                false,
                false,
                JudgeMode.DETERMINISTIC,
                message = "Reflection skipped: ${reflectRes.error ?: "empty candidate"}"
            )
        }
        val candidateText = reflectRes.text.trim().removeSurrounding("```").trim().take(900)
        val snapshotJson = JSONObject()
            .put("systemInstructions", cfg.systemInstructions)
            .put("temperature", cfg.temperature?.toDouble() ?: JSONObject.NULL)
            .put("maxOutputTokens", cfg.maxOutputTokens ?: JSONObject.NULL)
            .toString()

        val variantId = "pv_${normAgent}_${System.nanoTime().toString().takeLast(8)}"
        var variant = PromptVariant(
            variantId = variantId,
            parentId = evolutionRepo.listPromptVariants(normAgent, 10)
                .firstOrNull { it.status == VariantStatus.PROMOTED }?.variantId,
            agentId = normAgent,
            instructions = candidateText,
            temperature = cfg.temperature,
            maxTokens = cfg.maxOutputTokens,
            baseConfigSnapshotJson = snapshotJson,
            status = VariantStatus.CANDIDATE
        )

        // Step 3: 0-call deterministic gate on candidate
        val detCand = DryRunSandboxEvalSuite.runDeterministicSuite(variantId, normAgent, candidateText.length)
        evolutionRepo.upsertEvalRun(detCand)
        if (detCand.passRate < detBase.passRate) {
            variant = variant.copy(status = VariantStatus.ARCHIVED, evalRunId = detCand.runId)
            evolutionRepo.upsertPromptVariant(variant)
            return GepaOutcome(true, false, JudgeMode.DETERMINISTIC, variant, detCand, "Candidate failed deterministic gate and was archived.")
        }

        // Step 4: Budgeted live micro-eval on baseline vs candidate
        val liveCases = DryRunSandboxEvalSuite.frozenLiveMicroCases().take(2)
        val baseLive = DryRunSandboxEvalSuite.runLiveMicroEval(
            variantId = "base_$normAgent",
            agentId = normAgent,
            candidateInstructions = basePrompt,
            modelRegistry = modelRegistry,
            cases = liveCases,
            attemptBudgetCounter = attemptBudgetCounter,
            defaultModels = defaultModels
        )
        evolutionRepo.upsertEvalRun(baseLive)

        val candLive = DryRunSandboxEvalSuite.runLiveMicroEval(
            variantId = variantId,
            agentId = normAgent,
            candidateInstructions = candidateText,
            modelRegistry = modelRegistry,
            cases = liveCases,
            attemptBudgetCounter = attemptBudgetCounter,
            defaultModels = defaultModels
        )
        evolutionRepo.upsertEvalRun(candLive)

        val existingRuns = evolutionRepo.listEvalRuns(normAgent, 20).filter { it.evalTier == EvalTier.LIVE_MICRO }
        val frontierIds = ParetoFrontier.selectFrontier(existingRuns + baseLive + candLive).map { it.runId }.toSet()
        val onFrontier = candLive.runId in frontierIds
        val beatsBase = ParetoFrontier.strictlyBetterForAutoPromote(candLive, baseLive)

        val canAutoPromote = autoPromoteEnabled() &&
            normAgent !in protectedAgents &&
            beatsBase &&
            candLive.passRate >= 0.5 &&
            onFrontier

        if (canAutoPromote) {
            val now = System.currentTimeMillis()
            variant = variant.copy(
                paretoActive = true,
                status = VariantStatus.PROMOTED,
                evalRunId = candLive.runId,
                promotedAtMs = now
            )
            evolutionRepo.upsertPromptVariant(variant)
            val updatedCfg = cfg.copy(systemInstructions = candidateText)
            modelRegistry.setAgentConfig(updatedCfg)
            onPersistAgentConfig(updatedCfg)
            evolutionRepo.upsertProposal(
                EvolutionProposal(
                    proposalId = "prop_t2_${variantId}",
                    tier = 2,
                    title = "Promoted prompt variant for $normAgent",
                    rationale = "Judge: ${candLive.judgeMode.name}. Pass ${pct(baseLive.passRate)} -> ${pct(candLive.passRate)}, chars ${baseLive.promptChars} -> ${candLive.promptChars}.",
                    targetRef = variantId,
                    scoreDeltaJson = JSONObject()
                        .put("basePass", baseLive.passRate)
                        .put("candPass", candLive.passRate)
                        .put("baseChars", baseLive.promptChars)
                        .put("candChars", candLive.promptChars)
                        .put("judgeMode", candLive.judgeMode.name)
                        .toString(),
                    status = ProposalStatus.AUTO_APPLIED
                )
            )
            return GepaOutcome(
                evolved = true,
                promoted = true,
                judgeMode = candLive.judgeMode,
                variant = variant,
                evalRun = candLive,
                message = "Promoted $normAgent variant (${candLive.judgeMode.name}): ${pct(baseLive.passRate)} → ${pct(candLive.passRate)}."
            )
        }

        variant = variant.copy(paretoActive = onFrontier, status = VariantStatus.CANDIDATE, evalRunId = candLive.runId)
        evolutionRepo.upsertPromptVariant(variant)
        return GepaOutcome(
            evolved = true,
            promoted = false,
            judgeMode = candLive.judgeMode,
            variant = variant,
            evalRun = candLive,
            message = if (normAgent in protectedAgents) {
                "Security/verifier variant kept as CANDIDATE pending manual approval."
            } else {
                "Candidate saved on Pareto archive (pass ${pct(candLive.passRate)} vs base ${pct(baseLive.passRate)}, ${candLive.judgeMode.name})."
            }
        )
    }

    /** Restores exact pre-promotion AgentModelConfig snapshot for 1-tap or automatic rollback. */
    fun rollbackVariant(variantId: String): Boolean {
        val variant = evolutionRepo.getPromptVariant(variantId) ?: return false
        val snapshot = runCatching { JSONObject(variant.baseConfigSnapshotJson) }.getOrNull() ?: return false
        val cur = modelRegistry.getAgentConfig(variant.agentId)
        val restored = cur.copy(
            systemInstructions = snapshot.optString("systemInstructions", cur.systemInstructions),
            temperature = if (snapshot.isNull("temperature")) null else snapshot.optDouble("temperature").toFloat(),
            maxOutputTokens = if (snapshot.isNull("maxOutputTokens")) null else snapshot.optInt("maxOutputTokens")
        )
        modelRegistry.setAgentConfig(restored)
        onPersistAgentConfig(restored)
        evolutionRepo.upsertPromptVariant(variant.copy(status = VariantStatus.ROLLED_BACK, paretoActive = false))
        evolutionRepo.getProposal("prop_t2_$variantId")?.let { p ->
            evolutionRepo.upsertProposal(p.copy(status = ProposalStatus.ROLLED_BACK))
        }
        return true
    }

    /** Automatically rolls back any promoted variant whose post-promotion pass rate dropped ≥ 15% over ≥ 5 Owner runs. */
    fun checkAndRollbackRegressions(ownerEpisodes: List<EpisodeRecord>, baselinePassRate: Double = 0.80): List<String> {
        val rolledBack = mutableListOf<String>()
        val promoted = evolutionRepo.listPromptVariants(limit = 50).filter { it.status == VariantStatus.PROMOTED }
        for (variant in promoted) {
            val since = variant.promotedAtMs ?: continue
            val samples = ownerEpisodes.filter {
                !it.isGuest && it.promptVariantId == variant.variantId && it.createdAtMs >= since
            }
            if (samples.size >= 5) {
                val livePass = samples.count { it.verifiedScore >= 0.8f }.toDouble() / samples.size
                if (livePass <= baselinePassRate - 0.15) {
                    if (rollbackVariant(variant.variantId)) {
                        rolledBack.add(variant.variantId)
                        evolutionRepo.upsertDreamInsight(
                            DreamInsight(
                                insightId = "ins_rb_${variant.variantId}",
                                kind = InsightKind.META_RULE,
                                hypothesis = "Auto-rolled back ${variant.agentId} variant (${pct(livePass)} live pass over ${samples.size} runs).",
                                evidenceCount = samples.size
                            )
                        )
                    }
                }
            }
        }
        return rolledBack
    }

    private fun pct(v: Double): String = "${(v * 100).toInt()}%"

    private fun defaultBasePromptFor(agentId: String): String =
        "You are the $agentId specialist in ROSE OS. Respond concisely, accurately, and never claim unexecuted device actions."
}

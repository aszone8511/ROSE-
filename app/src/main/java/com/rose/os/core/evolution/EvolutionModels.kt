package com.rose.os.core.evolution

import com.rose.os.core.communication.SecretScrubber
import java.util.concurrent.ConcurrentHashMap

enum class VariantStatus { CANDIDATE, PROMOTED, ARCHIVED, ROLLED_BACK }

enum class InsightKind { FAILURE_CLUSTER, OPPORTUNITY, META_RULE }

enum class ProposalStatus { PENDING, AUTO_APPLIED, APPROVED, REJECTED, ROLLED_BACK }

data class PromptVariant(
    val variantId: String,
    val parentId: String? = null,
    val agentId: String,
    val instructions: String,
    val temperature: Float? = null,
    val maxTokens: Int? = null,
    val fallbackTargetsJson: String = "[]",
    val contextPolicyJson: String = "{}",
    val timeoutPolicyJson: String = "{}",
    val baseConfigSnapshotJson: String = "{}",
    val paretoActive: Boolean = false,
    val status: VariantStatus = VariantStatus.CANDIDATE,
    val evalRunId: String? = null,
    val promotedAtMs: Long? = null,
    val createdAtMs: Long = System.currentTimeMillis()
)

data class DreamInsight(
    val insightId: String,
    val kind: InsightKind,
    val hypothesis: String,
    val evidenceCount: Int = 1,
    val status: String = "OPEN",
    val createdAtMs: Long = System.currentTimeMillis()
) {
    fun sanitized(): DreamInsight = copy(hypothesis = SecretScrubber.redact(hypothesis).take(400))
}

data class EvolutionProposal(
    val proposalId: String,
    val tier: Int,
    val title: String,
    val rationale: String,
    val targetRef: String = "",
    val branchName: String? = null,
    val prNumber: Int? = null,
    val prUrl: String? = null,
    val headSha: String? = null,
    val ciStatus: String = "NONE",
    val diffSummary: String = "",
    val scoreDeltaJson: String = "{}",
    val status: ProposalStatus = ProposalStatus.PENDING,
    val createdAtMs: Long = System.currentTimeMillis()
) {
    fun sanitized(): EvolutionProposal = copy(
        title = SecretScrubber.redact(title).take(120),
        rationale = SecretScrubber.redact(rationale).take(500),
        diffSummary = SecretScrubber.redact(diffSummary).take(2000)
    )
}

interface EvolutionRepository {
    fun upsertEvalCase(evalCase: EvalCase)
    fun listEvalCases(limit: Int = 200): List<EvalCase>
    fun upsertEvalRun(run: EvalRun)
    fun listEvalRuns(agentId: String? = null, limit: Int = 100): List<EvalRun>
    fun upsertPromptVariant(variant: PromptVariant)
    fun getPromptVariant(variantId: String): PromptVariant?
    fun listPromptVariants(agentId: String? = null, limit: Int = 100): List<PromptVariant>
    fun upsertDreamInsight(insight: DreamInsight)
    fun listDreamInsights(limit: Int = 100): List<DreamInsight>
    fun upsertProposal(proposal: EvolutionProposal)
    fun getProposal(proposalId: String): EvolutionProposal?
    fun listProposals(limit: Int = 100): List<EvolutionProposal>
}

class InMemoryEvolutionRepository : EvolutionRepository {
    private val cases = ConcurrentHashMap<String, EvalCase>()
    private val runs = ConcurrentHashMap<String, EvalRun>()
    private val variants = ConcurrentHashMap<String, PromptVariant>()
    private val insights = ConcurrentHashMap<String, DreamInsight>()
    private val proposals = ConcurrentHashMap<String, EvolutionProposal>()

    override fun upsertEvalCase(evalCase: EvalCase) { cases[evalCase.caseId] = evalCase }
    override fun listEvalCases(limit: Int) = cases.values.sortedByDescending { it.createdAtMs }.take(limit)

    override fun upsertEvalRun(run: EvalRun) { runs[run.runId] = run }
    override fun listEvalRuns(agentId: String?, limit: Int) =
        runs.values.filter { agentId == null || it.agentId == agentId }.sortedByDescending { it.createdAtMs }.take(limit)

    override fun upsertPromptVariant(variant: PromptVariant) { variants[variant.variantId] = variant }
    override fun getPromptVariant(variantId: String) = variants[variantId]
    override fun listPromptVariants(agentId: String?, limit: Int) =
        variants.values.filter { agentId == null || it.agentId == agentId }.sortedByDescending { it.createdAtMs }.take(limit)

    override fun upsertDreamInsight(insight: DreamInsight) { insights[insight.insightId] = insight.sanitized() }
    override fun listDreamInsights(limit: Int) = insights.values.sortedByDescending { it.createdAtMs }.take(limit)

    override fun upsertProposal(proposal: EvolutionProposal) { proposals[proposal.proposalId] = proposal.sanitized() }
    override fun getProposal(proposalId: String) = proposals[proposalId]
    override fun listProposals(limit: Int) = proposals.values.sortedByDescending { it.createdAtMs }.take(limit)
}

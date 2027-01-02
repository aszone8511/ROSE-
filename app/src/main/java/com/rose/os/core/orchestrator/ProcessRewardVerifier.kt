package com.rose.os.core.orchestrator

import com.rose.os.core.ai.ChatMessage
import com.rose.os.core.ai.ModelRegistry
import com.rose.os.core.memory.ErrorClass

enum class CriterionKind {
    NO_ERROR,
    CLAIMED_SUCCESS,
    EVIDENCE_PRESENT,
    FILE_EXISTS_ON_DISK,
    FILE_MOVED_VERIFIED,
    APP_FOREGROUND_VERIFIED,
    SETTING_VALUE_READBACK,
    SOURCES_GROUNDED,
    NON_EMPTY_OUTPUT
}

data class VerificationCriterion(
    val id: String,
    val description: String,
    val kind: CriterionKind,
    val passed: Boolean = false,
    val detail: String = ""
)

data class ProcessVerificationResult(
    val approved: Boolean,
    val score: Float,
    val criteria: List<VerificationCriterion>,
    val passedCount: Int,
    val failedCriteria: List<VerificationCriterion>,
    val errorClass: ErrorClass,
    val usedLlmJudge: Boolean = false,
    val summary: String
)

/**
 * GUI-PRA-lite Criterion-Driven Active Verifier.
 * Synthesizes explicit verification criteria deterministically (0 LLM tokens by default)
 * and checks real evidence against storage/foreground/readback rather than trusting tool claims.
 * Optional budgeted LLM judge can run only for deep critique tasks when caller approves budget.
 */
class ProcessRewardVerifier(
    private val evidenceVerifier: IndependentEvidenceVerifier = object : IndependentEvidenceVerifier {},
    private val modelRegistry: ModelRegistry? = null
) {
    fun synthesizeCriteria(
        node: TaskNode,
        resolvedArgs: Map<String, String>
    ): List<VerificationCriterion> {
        val list = mutableListOf(
            VerificationCriterion("c_err", "No tool or permission error returned", CriterionKind.NO_ERROR),
            VerificationCriterion("c_claim", "Tool reported completion", CriterionKind.CLAIMED_SUCCESS),
            VerificationCriterion("c_ev", "At least one verification evidence item present", CriterionKind.EVIDENCE_PRESENT),
            VerificationCriterion("c_out", "Output summary is non-empty", CriterionKind.NON_EMPTY_OUTPUT)
        )
        when (node.verifierKind) {
            VerifierKind.FILE_EXISTS -> list.add(
                VerificationCriterion(
                    "c_file",
                    "File '${resolvedArgs["path"].orEmpty()}' confirmed on disk",
                    CriterionKind.FILE_EXISTS_ON_DISK
                )
            )
            VerifierKind.FILE_LOCATION -> list.add(
                VerificationCriterion(
                    "c_move",
                    "File moved to '${resolvedArgs["dest"].orEmpty()}' and removed from source",
                    CriterionKind.FILE_MOVED_VERIFIED
                )
            )
            VerifierKind.APP_FOREGROUND -> list.add(
                VerificationCriterion(
                    "c_fg",
                    "Target app '${resolvedArgs["app_query"].orEmpty()}' is foregrounded",
                    CriterionKind.APP_FOREGROUND_VERIFIED
                )
            )
            VerifierKind.SETTING_VALUE -> list.add(
                VerificationCriterion(
                    "c_setting",
                    "Setting '${resolvedArgs["stream"].orEmpty().ifBlank { node.toolName.orEmpty() }}' read back",
                    CriterionKind.SETTING_VALUE_READBACK
                )
            )
            VerifierKind.SOURCES_PRESENT -> list.add(
                VerificationCriterion(
                    "c_src",
                    "Grounded source links or repository metadata present",
                    CriterionKind.SOURCES_GROUNDED
                )
            )
            VerifierKind.NONE -> Unit
        }
        return list
    }

    fun verifyOutcome(
        node: TaskNode,
        resolvedArgs: Map<String, String>,
        outcome: ExecutionOutcome,
        beliefState: GlobalBeliefState? = null
    ): ProcessVerificationResult {
        val baseCriteria = synthesizeCriteria(node, resolvedArgs)
        val evaluated = baseCriteria.map { c ->
            when (c.kind) {
                CriterionKind.NO_ERROR -> {
                    val ok = outcome.error.isNullOrBlank()
                    c.copy(passed = ok, detail = outcome.error ?: "clean")
                }
                CriterionKind.CLAIMED_SUCCESS -> {
                    c.copy(passed = outcome.claimedSuccess, detail = if (outcome.claimedSuccess) "true" else "false")
                }
                CriterionKind.EVIDENCE_PRESENT -> {
                    val ok = outcome.evidence.isNotEmpty()
                    c.copy(passed = ok, detail = "${outcome.evidence.size} evidence item(s)")
                }
                CriterionKind.NON_EMPTY_OUTPUT -> {
                    val ok = outcome.outputSummary.isNotBlank()
                    c.copy(passed = ok, detail = "${outcome.outputSummary.length} chars")
                }
                CriterionKind.FILE_EXISTS_ON_DISK -> {
                    val p = resolvedArgs["path"].orEmpty()
                    val ev = if (p.isNotBlank()) evidenceVerifier.verifyFileExists(p) else null
                    val ok = ev != null || outcome.evidence.any { it.kind == "disk_verified_exists" || it.kind == "disk_exists" }
                    if (ok && p.isNotBlank()) beliefState?.put("file:$p", "exists", "verifier", 0.98f)
                    c.copy(passed = ok, detail = ev?.detail ?: if (ok) p else "missing_on_disk")
                }
                CriterionKind.FILE_MOVED_VERIFIED -> {
                    val src = resolvedArgs["source"].orEmpty()
                    val dst = resolvedArgs["dest"].orEmpty()
                    val evs = if (src.isNotBlank() && dst.isNotBlank()) evidenceVerifier.verifyFileMoved(src, dst) else emptyList()
                    val hasLegacyMove = evs.any { it.kind == "disk_moved" } || outcome.evidence.any { it.kind == "disk_moved" }
                    val hasDst = evs.any { it.kind == "disk_dest_exists" } || outcome.evidence.any { it.kind == "disk_dest_exists" }
                    val removedSrc = evs.any { it.kind == "disk_source_removed" } || outcome.evidence.any { it.kind == "disk_source_removed" }
                    val ok = hasLegacyMove || (hasDst && removedSrc)
                    if (ok) {
                        beliefState?.observeAndCheckContradiction("file:$src", "moved", "verifier", 0.98f)
                        beliefState?.put("file:$dst", "exists", "verifier", 0.98f)
                    }
                    c.copy(passed = ok, detail = if (hasLegacyMove) "moved" else "dest=$hasDst,srcRemoved=$removedSrc")
                }
                CriterionKind.APP_FOREGROUND_VERIFIED -> {
                    val q = resolvedArgs["app_query"].orEmpty()
                    val ev = if (q.isNotBlank()) evidenceVerifier.verifyAppForeground(q) else null
                    val ok = (ev != null && ev.kind == "foreground_verified") ||
                        outcome.evidence.any { it.kind == "foreground_verified" }
                    if (ev != null) beliefState?.observeAndCheckContradiction("foreground_app", ev.detail, "verifier", 0.95f)
                    c.copy(passed = ok, detail = ev?.detail ?: "not_confirmed")
                }
                CriterionKind.SETTING_VALUE_READBACK -> {
                    val s = resolvedArgs["stream"].orEmpty().ifBlank { node.toolName.orEmpty() }
                    val level = resolvedArgs["level"].orEmpty()
                    val ev = evidenceVerifier.verifySettingValue(s, level)
                    val ok = ev != null || outcome.evidence.any { it.kind.endsWith("_readback") }
                    if (ev != null) beliefState?.put("setting:$s", ev.detail, "verifier", 0.95f)
                    c.copy(passed = ok, detail = ev?.detail ?: "no_readback")
                }
                CriterionKind.SOURCES_GROUNDED -> {
                    val ok = outcome.outputSummary.contains("http", ignoreCase = true) ||
                        outcome.outputSummary.contains("★") ||
                        outcome.evidence.any { it.kind == "sources_grounded" }
                    c.copy(passed = ok, detail = if (ok) "sources_found" else "no_sources")
                }
            }
        }

        val passed = evaluated.count { it.passed }
        val failed = evaluated.filter { !it.passed }
        val score = if (evaluated.isEmpty()) 0f else passed.toFloat() / evaluated.size.toFloat()
        val approved = failed.isEmpty()
        val errClass = if (approved) ErrorClass.NONE else classifyError(outcome.error, outcome.outputSummary)
        return ProcessVerificationResult(
            approved = approved,
            score = score,
            criteria = evaluated,
            passedCount = passed,
            failedCriteria = failed,
            errorClass = errClass,
            usedLlmJudge = false,
            summary = if (approved) {
                "Verified $passed/${evaluated.size} criteria."
            } else {
                "Failed ${failed.size}/${evaluated.size} criteria: ${failed.joinToString("; ") { "${it.description} (${it.detail})" }}"
            }
        )
    }

    /** Optional budgeted LLM critique used only for high-complexity SYS2_CRITIQUE_REVISE final outputs. */
    suspend fun critiqueFinalTextIfBudgeted(
        taskId: String,
        goal: String,
        draftAnswer: String,
        allowLlmBudget: () -> Boolean,
        defaultModels: Map<String, String> = emptyMap()
    ): Pair<Boolean, String> {
        val reg = modelRegistry ?: return true to draftAnswer
        if (draftAnswer.length < 40 || !allowLlmBudget()) return true to draftAnswer
        val judgePrompt = """
            Check whether the assistant answer fully satisfies the user's goal without claiming unverified device actions.
            Reply with a single line starting with PASS: or REVISE: followed by one short reason.
        """.trimIndent()
        val res = reg.completeForAgent(
            agentId = "verifier",
            messages = listOf(ChatMessage("user", "Goal: $goal\n\nAnswer:\n${draftAnswer.take(1800)}")),
            systemPrompt = judgePrompt,
            taskId = taskId,
            defaultModelByAccount = defaultModels
        )
        if (!res.success) return true to draftAnswer
        val verdict = res.text.trim()
        return if (verdict.startsWith("REVISE", ignoreCase = true)) {
            false to verdict.substringAfter(':').trim()
        } else {
            true to draftAnswer
        }
    }

    companion object {
        fun classifyError(errorCode: String?, detail: String = ""): ErrorClass {
            val e = errorCode.orEmpty().uppercase()
            val d = detail.lowercase()
            return when {
                e.contains("PERMISSION") || e == "MISSING_PERMISSION" || e == "AWAITING_AUTH" -> ErrorClass.PERMISSION_MISSING
                e.contains("RATE") || e.contains("429") || d.contains("rate limit") -> ErrorClass.RATE_LIMITED
                e.contains("BUDGET") -> ErrorClass.BUDGET_CAP
                e.contains("ABORT") || e.contains("CANCEL") -> ErrorClass.USER_ABORT
                e.contains("DRIFT") || e == "ELEMENT_NOT_FOUND" || e == "NO_WINDOW" || e == "NO_FOCUS" -> ErrorClass.UI_DRIFT
                e.contains("SENSITIVE") || e.contains("DESTRUCTIVE") || e.contains("FLAG_SECURE") -> ErrorClass.DESTRUCTIVE_BLOCKED
                e.contains("MODEL") || e.contains("PROVIDER") || e.contains("ALL_PROVIDERS") -> ErrorClass.MODEL_ERROR
                e.isBlank() -> ErrorClass.VERIFICATION_FAIL
                else -> ErrorClass.TOOL_BUG
            }
        }
    }
}

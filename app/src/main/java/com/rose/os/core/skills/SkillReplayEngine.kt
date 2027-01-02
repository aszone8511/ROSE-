package com.rose.os.core.skills

import com.rose.os.core.security.AccessLevel
import com.rose.os.core.security.PermissionPolicy
import com.rose.os.core.security.RoseCapability
import com.rose.os.core.security.SensitiveActionGuard
import com.rose.os.core.security.UserProfile
import com.rose.os.core.world.StructuralFingerprinter
import com.rose.os.core.world.UiScreenState
import com.rose.os.core.world.UiTraceStep
import com.rose.os.core.world.UiWorldGraph

interface SkillScreenDriver {
    fun isConnected(): Boolean
    fun foregroundPackage(): String
    fun captureState(): UiScreenState?
    fun launchApp(packageName: String): Boolean
    fun countMatches(selector: String): Int
    fun click(selector: String): Boolean
    fun typeText(text: String): Boolean
    fun scroll(forward: Boolean): Boolean
    fun swipe(direction: String): Boolean
    fun pressBack(): Boolean
    suspend fun delayMs(ms: Long)
}

enum class ReplayStatus {
    SUCCEEDED,
    ABORTED_PERMISSION,
    ABORTED_GUEST,
    ABORTED_SENSITIVE,
    ABORTED_DRIFT,
    ABORTED_TIMEOUT
}

data class ReplayOutcome(
    val status: ReplayStatus,
    val skillId: String,
    val executedSteps: Int,
    val totalSteps: Int,
    val failedAtStep: Int? = null,
    val reason: String,
    val fallbackToSystem2: Boolean = false,
    val requiresBiometric: Boolean = false,
    val latencyMs: Long = 0L
)

/**
 * Zero-token System-1 replay engine guarded at every edge by:
 * 1. PermissionPolicy (Guest / capability denial)
 * 2. Biometric gate for any skill containing a sensitive step
 * 3. Foreground package drift verification
 * 4. Unified SensitiveActionGuard (destructive labels, ambiguous matches, unlabeled buttons)
 * 5. Per-step settle timeout (300–2500 ms) with immediate fallback to System-2 on UI drift.
 */
class SkillReplayEngine(
    private val driver: SkillScreenDriver,
    private val skillRepo: SkillRepository,
    private val worldGraph: UiWorldGraph,
    private val permissionPolicy: PermissionPolicy = PermissionPolicy(),
    private val customBlockedPackagesProvider: () -> Set<String> = { emptySet() },
    private val nowMs: () -> Long = { System.currentTimeMillis() }
) {
    suspend fun replay(
        skill: CompiledSkill,
        slotBindings: Map<String, String>,
        speaker: UserProfile,
        isGuestLocked: Boolean,
        biometricApproved: Boolean = false
    ): ReplayOutcome {
        val started = nowMs()
        if (isGuestLocked || speaker.role != AccessLevel.OWNER && !permissionPolicy.isAllowed(speaker, RoseCapability.SCREEN_CONTROL)) {
            val status = if (isGuestLocked) ReplayStatus.ABORTED_GUEST else ReplayStatus.ABORTED_PERMISSION
            return ReplayOutcome(
                status = status,
                skillId = skill.skillId,
                executedSteps = 0,
                totalSteps = skill.steps.size,
                reason = "Skill replay blocked: SCREEN_CONTROL is not permitted for ${speaker.displayName}.",
                fallbackToSystem2 = false,
                latencyMs = nowMs() - started
            )
        }
        if (skill.packageName.isNotBlank() && !permissionPolicy.isAllowed(speaker, RoseCapability.OPEN_APPS)) {
            return ReplayOutcome(
                status = ReplayStatus.ABORTED_PERMISSION,
                skillId = skill.skillId,
                executedSteps = 0,
                totalSteps = skill.steps.size,
                reason = "Skill replay blocked: OPEN_APPS is not permitted.",
                fallbackToSystem2 = false,
                latencyMs = nowMs() - started
            )
        }
        if (skill.steps.any { it.isSensitive } && !biometricApproved) {
            return ReplayOutcome(
                status = ReplayStatus.ABORTED_SENSITIVE,
                skillId = skill.skillId,
                executedSteps = 0,
                totalSteps = skill.steps.size,
                failedAtStep = skill.steps.indexOfFirst { it.isSensitive },
                reason = "This workflow touches a sensitive action and requires Biometric confirmation.",
                fallbackToSystem2 = false,
                requiresBiometric = true,
                latencyMs = nowMs() - started
            )
        }
        if (!driver.isConnected()) {
            return ReplayOutcome(
                status = ReplayStatus.ABORTED_DRIFT,
                skillId = skill.skillId,
                executedSteps = 0,
                totalSteps = skill.steps.size,
                reason = "Accessibility service is disconnected.",
                fallbackToSystem2 = true,
                latencyMs = nowMs() - started
            )
        }

        if (skill.packageName.isNotBlank() &&
            !driver.foregroundPackage().equals(skill.packageName, ignoreCase = true)
        ) {
            if (!driver.launchApp(skill.packageName)) {
                skillRepo.updateSkillOutcome(skill.skillId, false)
                return ReplayOutcome(
                    status = ReplayStatus.ABORTED_DRIFT,
                    skillId = skill.skillId,
                    executedSteps = 0,
                    totalSteps = skill.steps.size,
                    failedAtStep = 0,
                    reason = "Could not launch ${skill.packageName}.",
                    fallbackToSystem2 = true,
                    latencyMs = nowMs() - started
                )
            }
            driver.delayMs(500L)
        }

        var executed = 0
        for ((idx, step) in skill.steps.withIndex()) {
            val stepStart = nowMs()
            val fgPkg = driver.foregroundPackage()
            val resolvedSelector = skill.resolveTemplate(step.targetSelector, slotBindings)
            val resolvedArg = skill.resolveTemplate(step.argTemplate, slotBindings)
            val action = step.actionKind.trim().uppercase()

            val matchCount = if (action == "CLICK" || action == "TAP_ELEMENT") {
                driver.countMatches(resolvedSelector)
            } else 1

            val guard = SensitiveActionGuard.evaluateAction(
                packageName = fgPkg,
                actionKind = action,
                targetLabel = resolvedSelector,
                elementCount = matchCount,
                expectedPackage = skill.packageName.takeIf { it.isNotBlank() },
                customBlockedPackages = customBlockedPackagesProvider(),
                allowDestructive = biometricApproved && step.isSensitive
            )
            if (!guard.allowed) {
                val isDrift = guard.riskTag == "PACKAGE_DRIFT" || guard.riskTag == "MISSING_TARGET"
                if (isDrift) skillRepo.updateSkillOutcome(skill.skillId, false)
                return ReplayOutcome(
                    status = if (isDrift) ReplayStatus.ABORTED_DRIFT else ReplayStatus.ABORTED_SENSITIVE,
                    skillId = skill.skillId,
                    executedSteps = executed,
                    totalSteps = skill.steps.size,
                    failedAtStep = idx,
                    reason = guard.reason ?: "Blocked by SensitiveActionGuard.",
                    fallbackToSystem2 = isDrift,
                    requiresBiometric = guard.riskTag?.startsWith("DESTRUCTIVE_LABEL") == true,
                    latencyMs = nowMs() - started
                )
            }

            val before = driver.captureState()
            if (before != null && step.expectedFromNode.isNotBlank()) {
                val actualHash = StructuralFingerprinter.fingerprint(before).nodeHash
                if (actualHash != step.expectedFromNode) {
                    skillRepo.updateSkillOutcome(skill.skillId, false)
                    return ReplayOutcome(
                        status = ReplayStatus.ABORTED_DRIFT,
                        skillId = skill.skillId,
                        executedSteps = executed,
                        totalSteps = skill.steps.size,
                        failedAtStep = idx,
                        reason = "UI layout changed at step ${idx + 1}; falling back to System-2 reasoning.",
                        fallbackToSystem2 = true,
                        latencyMs = nowMs() - started
                    )
                }
            }

            val ok = when (action) {
                "CLICK", "TAP_ELEMENT" -> driver.click(resolvedSelector)
                "TYPE_TEXT" -> driver.typeText(resolvedArg)
                "SCROLL_FORWARD", "SCROLL_SCREEN" -> driver.scroll(true)
                "SCROLL_BACK", "SCROLL_BACKWARD" -> driver.scroll(false)
                "SWIPE" -> driver.swipe(resolvedArg.ifBlank { "up" })
                "PRESS_BACK" -> driver.pressBack()
                "LAUNCH_APP" -> driver.launchApp(resolvedArg.ifBlank { skill.packageName })
                else -> false
            }

            if (!ok) {
                skillRepo.updateSkillOutcome(skill.skillId, false)
                if (before != null) {
                    worldGraph.recordTransition(
                        UiTraceStep(before, action, resolvedSelector, resolvedArg, before, false, nowMs() - stepStart)
                    )
                }
                return ReplayOutcome(
                    status = ReplayStatus.ABORTED_DRIFT,
                    skillId = skill.skillId,
                    executedSteps = executed,
                    totalSteps = skill.steps.size,
                    failedAtStep = idx,
                    reason = "Action '$action' failed at step ${idx + 1}.",
                    fallbackToSystem2 = true,
                    latencyMs = nowMs() - started
                )
            }

            // Bounded settle wait until expected target node appears (300–2500ms)
            val settleLimit = step.settleTimeoutMs.coerceIn(300L, 2500L)
            val pollStep = 250L
            var waited = 0L
            var after: UiScreenState? = null
            var settled = step.expectedToNode.isBlank()
            while (waited < settleLimit) {
                driver.delayMs(pollStep)
                waited += pollStep
                after = driver.captureState()
                if (step.expectedToNode.isBlank() || after == null) {
                    settled = after != null
                    break
                }
                val afterHash = StructuralFingerprinter.fingerprint(after).nodeHash
                if (afterHash == step.expectedToNode) {
                    settled = true
                    break
                }
            }

            if (before != null && after != null) {
                worldGraph.recordTransition(
                    UiTraceStep(before, action, resolvedSelector, resolvedArg, after, settled, nowMs() - stepStart)
                )
            }
            if (!settled && step.expectedToNode.isNotBlank()) {
                skillRepo.updateSkillOutcome(skill.skillId, false)
                return ReplayOutcome(
                    status = ReplayStatus.ABORTED_TIMEOUT,
                    skillId = skill.skillId,
                    executedSteps = executed,
                    totalSteps = skill.steps.size,
                    failedAtStep = idx,
                    reason = "Screen did not settle into expected state after step ${idx + 1}.",
                    fallbackToSystem2 = true,
                    latencyMs = nowMs() - started
                )
            }
            executed++
        }

        skillRepo.updateSkillOutcome(skill.skillId, true)
        return ReplayOutcome(
            status = ReplayStatus.SUCCEEDED,
            skillId = skill.skillId,
            executedSteps = executed,
            totalSteps = skill.steps.size,
            reason = "Completed compiled skill '${skill.name}' with 0 LLM tokens.",
            fallbackToSystem2 = false,
            latencyMs = nowMs() - started
        )
    }
}

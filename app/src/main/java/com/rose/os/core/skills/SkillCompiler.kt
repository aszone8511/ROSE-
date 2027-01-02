package com.rose.os.core.skills

import com.rose.os.core.communication.SecretScrubber
import com.rose.os.core.security.SensitiveActionGuard
import com.rose.os.core.world.StructuralFingerprinter
import com.rose.os.core.world.UiTraceStep

data class RecordedEpisodeTrace(
    val episodeId: String,
    val packageName: String,
    val goalText: String,
    val steps: List<UiTraceStep>,
    val verifiedSuccess: Boolean,
    val isGuest: Boolean = false
)

/**
 * Compiles repeatable multi-step zero-token macros from ≥2 verified non-guest traces
 * whose action skeletons match. Performs deterministic slot extraction across differing
 * `goalText` spans and `type_text` / varying click leaf labels.
 */
class SkillCompiler(
    private val customBlockedPackagesProvider: () -> Set<String> = { emptySet() }
) {
    fun compileFromTraces(traces: List<RecordedEpisodeTrace>, minTraces: Int = 2): CompiledSkill? {
        val eligible = traces.filter {
            it.verifiedSuccess &&
                !it.isGuest &&
                it.steps.isNotEmpty() &&
                it.packageName.isNotBlank() &&
                !SensitiveActionGuard.isSensitivePackage(it.packageName, customBlockedPackagesProvider()) &&
                !SensitiveActionGuard.looksLikeSensitiveText(it.goalText) &&
                it.steps.none { s -> SensitiveActionGuard.looksLikeSensitiveText(s.valueArg) }
        }
        if (eligible.size < minTraces) return null

        val ref = eligible.first()
        val samePackage = eligible.filter { it.packageName.equals(ref.packageName, ignoreCase = true) }
        if (samePackage.size < minTraces) return null

        val matchingSkeleton = samePackage.filter { cand ->
            cand.steps.size == ref.steps.size &&
                cand.steps.indices.all { idx ->
                    val a = ref.steps[idx]
                    val b = cand.steps[idx]
                    a.actionKind.equals(b.actionKind, ignoreCase = true) &&
                        (a.actionKind.equals("TYPE_TEXT", ignoreCase = true) ||
                            a.targetSelector.equals(b.targetSelector, ignoreCase = true) ||
                            sameStructuralSlot(a, b))
                }
        }
        if (matchingSkeleton.size < minTraces) return null

        val (intentPattern, intentSlots) = extractIntentPattern(matchingSkeleton.map { it.goalText })
        val stepSlots = mutableListOf<SkillSlot>()
        val compiledSteps = matchingSkeleton.first().steps.mapIndexed { idx, firstStep ->
            val values = matchingSkeleton.map { it.steps[idx].valueArg.trim() }
            val targets = matchingSkeleton.map { it.steps[idx].targetSelector.trim() }
            val fromHash = StructuralFingerprinter.fingerprint(firstStep.fromScreen).nodeHash
            val toHash = StructuralFingerprinter.fingerprint(firstStep.toScreen).nodeHash

            val action = firstStep.actionKind.trim().uppercase()
            var targetSelector = firstStep.targetSelector.trim()
            var argTemplate = firstStep.valueArg.trim()

            // Parameterize differing typed arguments across verified runs
            if (action == "TYPE_TEXT" && values.distinct().size > 1) {
                val matchedSlot = findMatchingIntentSlot(values, intentSlots)
                if (matchedSlot != null) {
                    argTemplate = "{$matchedSlot}"
                } else {
                    val slotName = "arg_$idx"
                    argTemplate = "{$slotName}"
                    stepSlots.add(SkillSlot(slotName, "Text input for step ${idx + 1}", SecretScrubber.redact(firstStep.valueArg)))
                }
            } else if (action != "TYPE_TEXT" && targets.distinct().size > 1) {
                val matchedSlot = findMatchingIntentSlot(targets, intentSlots)
                if (matchedSlot != null) {
                    targetSelector = "{$matchedSlot}"
                } else {
                    // Unaligned dynamic target selectors cannot safely generalize
                    return null
                }
            }

            val isSensitive = SensitiveActionGuard.isSensitiveLabel(targetSelector) ||
                SensitiveActionGuard.isSensitiveLabel(firstStep.targetSelector)

            SkillStep(
                stepIndex = idx,
                actionKind = action,
                targetSelector = targetSelector,
                argTemplate = argTemplate,
                expectedFromNode = fromHash,
                expectedToNode = toHash,
                settleTimeoutMs = firstStep.latencyMs.coerceIn(300L, 2500L),
                isSensitive = isSensitive
            )
        }

        val allSlots = (intentSlots.map { it.first } + stepSlots).distinctBy { it.name }
        val skillKey = "${ref.packageName}|$intentPattern|${compiledSteps.joinToString(",") { "${it.actionKind}:${it.targetSelector}" }}"
        val skillId = "skill_${StructuralFingerprinter.sha256Hex(skillKey).take(12)}"
        val friendlyName = intentPattern
            .replace(Regex("\\{[^}]+\\}"), "...")
            .trim()
            .replaceFirstChar { it.uppercase() }
            .take(42)

        return CompiledSkill(
            skillId = skillId,
            name = friendlyName.ifBlank { "Workflow in ${ref.packageName.substringAfterLast('.')}" },
            intentPattern = intentPattern,
            packageName = ref.packageName,
            slots = allSlots,
            steps = compiledSteps,
            preconditions = listOf("pkg:${ref.packageName}", "accessibility_connected"),
            postconditions = listOf("node:${compiledSteps.last().expectedToNode}"),
            originEpisodeIds = matchingSkeleton.map { it.episodeId }.distinct().take(6),
            successCount = matchingSkeleton.size,
            failCount = 0,
            enabled = true,
            version = 1
        )
    }

    private fun sameStructuralSlot(a: UiTraceStep, b: UiTraceStep): Boolean {
        val aFrom = StructuralFingerprinter.fingerprint(a.fromScreen).nodeHash
        val bFrom = StructuralFingerprinter.fingerprint(b.fromScreen).nodeHash
        return aFrom == bFrom && a.actionKind.equals("CLICK", ignoreCase = true)
    }

    private fun extractIntentPattern(goals: List<String>): Pair<String, List<Pair<SkillSlot, List<String>>>> {
        val tokenized = goals.map { g -> g.trim().split(Regex("\\s+")).filter { it.isNotBlank() } }
        val first = tokenized.first()
        if (tokenized.all { it.map(String::lowercase) == first.map(String::lowercase) }) {
            return first.joinToString(" ") to emptyList()
        }

        // Common token prefix and suffix capture variable middle slot deterministically
        var prefixLen = 0
        val minLen = tokenized.minOf { it.size }
        while (prefixLen < minLen && tokenized.all { it[prefixLen].equals(first[prefixLen], ignoreCase = true) }) {
            prefixLen++
        }
        var suffixLen = 0
        while (suffixLen < (minLen - prefixLen) &&
            tokenized.all { it[it.size - 1 - suffixLen].equals(first[first.size - 1 - suffixLen], ignoreCase = true) }
        ) {
            suffixLen++
        }

        val middleValues = tokenized.map { tokens ->
            tokens.subList(prefixLen, (tokens.size - suffixLen).coerceAtLeast(prefixLen)).joinToString(" ")
        }
        if (prefixLen == 0 && suffixLen == 0) {
            return first.joinToString(" ") to emptyList()
        }
        if (middleValues.any { it.isBlank() }) {
            return first.joinToString(" ") to emptyList()
        }

        val slotName = if (goals.any { it.contains("search", true) || it.contains("find", true) || it.contains("play", true) }) {
            "query"
        } else {
            "slot_0"
        }
        val prefix = first.take(prefixLen).joinToString(" ")
        val suffix = first.takeLast(suffixLen).joinToString(" ")
        val pattern = listOf(prefix, "{$slotName}", suffix).filter { it.isNotBlank() }.joinToString(" ")
        val slot = SkillSlot(name = slotName, hint = "Variable phrase", exampleValue = middleValues.first())
        return pattern to listOf(slot to middleValues)
    }

    private fun findMatchingIntentSlot(
        stepValues: List<String>,
        intentSlots: List<Pair<SkillSlot, List<String>>>
    ): String? {
        for ((slot, slotVals) in intentSlots) {
            if (slotVals.size == stepValues.size &&
                slotVals.indices.all { slotVals[it].equals(stepValues[it], ignoreCase = true) }
            ) {
                return slot.name
            }
        }
        return null
    }
}

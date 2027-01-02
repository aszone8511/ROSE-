package com.rose.os.core.skills

import java.util.concurrent.ConcurrentHashMap

data class SkillSlot(
    val name: String,
    val hint: String = "",
    val exampleValue: String = ""
)

data class SkillStep(
    val stepIndex: Int,
    val actionKind: String,
    val targetSelector: String,
    val argTemplate: String = "",
    val expectedFromNode: String = "",
    val expectedToNode: String = "",
    val settleTimeoutMs: Long = 900L,
    val isSensitive: Boolean = false
)

data class SkillMatch(
    val skill: CompiledSkill,
    val slotBindings: Map<String, String>,
    val confidence: Float
)

data class CompiledSkill(
    val skillId: String,
    val name: String,
    val intentPattern: String,
    val packageName: String = "",
    val slots: List<SkillSlot> = emptyList(),
    val steps: List<SkillStep> = emptyList(),
    val preconditions: List<String> = emptyList(),
    val postconditions: List<String> = emptyList(),
    val originEpisodeIds: List<String> = emptyList(),
    val successCount: Int = 0,
    val failCount: Int = 0,
    val enabled: Boolean = true,
    val version: Int = 1,
    val createdAtMs: Long = System.currentTimeMillis()
) {
    val reliability: Float
        get() = ((successCount + 1.0f) / (successCount + failCount + 2.0f)).coerceIn(0f, 1f)

    fun matchIntent(userPrompt: String): SkillMatch? {
        if (!enabled || intentPattern.isBlank() || steps.isEmpty()) return null
        val cleaned = userPrompt.trim().replace(Regex("\\s+"), " ")
        if (cleaned.isBlank()) return null

        val slotOrder = mutableListOf<String>()
        val escapedParts = StringBuilder("^")
        val placeholderRegex = Regex("\\{([a-zA-Z0-9_]+)\\}")
        var cursor = 0
        for (match in placeholderRegex.findAll(intentPattern.trim())) {
            val literal = intentPattern.trim().substring(cursor, match.range.first)
            escapedParts.append(Regex.escape(literal))
            slotOrder.add(match.groupValues[1])
            escapedParts.append("(.+?)")
            cursor = match.range.last + 1
        }
        escapedParts.append(Regex.escape(intentPattern.trim().substring(cursor)))
        escapedParts.append("[.!?]*$")

        val rx = runCatching { Regex(escapedParts.toString(), RegexOption.IGNORE_CASE) }.getOrNull() ?: return null
        val m = rx.matchEntire(cleaned) ?: return null

        val bindings = linkedMapOf<String, String>()
        slotOrder.forEachIndexed { idx, slotName ->
            val v = m.groupValues.getOrNull(idx + 1)?.trim().orEmpty()
            if (v.isBlank()) return null
            bindings[slotName] = v
        }
        val baseConf = if (slotOrder.isEmpty()) 0.94f else 0.88f
        val conf = (baseConf * (0.5f + 0.5f * reliability)).coerceIn(0f, 1f)
        return SkillMatch(skill = this, slotBindings = bindings, confidence = conf)
    }

    fun resolveTemplate(template: String, bindings: Map<String, String>): String {
        var out = template
        for ((k, v) in bindings) {
            out = out.replace("{$k}", v)
        }
        return out
    }
}

interface SkillRepository {
    fun upsertSkill(skill: CompiledSkill)
    fun getSkill(skillId: String): CompiledSkill?
    fun listSkills(enabledOnly: Boolean = false, limit: Int = 150): List<CompiledSkill>
    fun deleteSkill(skillId: String): Boolean
    fun updateSkillOutcome(skillId: String, succeeded: Boolean)
}

class InMemorySkillRepository : SkillRepository {
    private val map = ConcurrentHashMap<String, CompiledSkill>()

    override fun upsertSkill(skill: CompiledSkill) {
        map[skill.skillId] = skill
    }

    override fun getSkill(skillId: String): CompiledSkill? = map[skillId]

    override fun listSkills(enabledOnly: Boolean, limit: Int): List<CompiledSkill> =
        map.values
            .filter { !enabledOnly || it.enabled }
            .sortedByDescending { it.createdAtMs }
            .take(limit)

    override fun deleteSkill(skillId: String): Boolean = map.remove(skillId) != null

    override fun updateSkillOutcome(skillId: String, succeeded: Boolean) {
        val cur = map[skillId] ?: return
        map[skillId] = cur.copy(
            successCount = cur.successCount + if (succeeded) 1 else 0,
            failCount = cur.failCount + if (succeeded) 0 else 1
        )
    }
}

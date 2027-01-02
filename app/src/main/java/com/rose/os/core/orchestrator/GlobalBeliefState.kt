package com.rose.os.core.orchestrator

data class BeliefFact(
    val key: String,
    val value: String,
    val source: String,
    val confidence: Float = 0.85f,
    val updatedAtMs: Long = System.currentTimeMillis(),
    val invalidated: Boolean = false
)

/**
 * Thread-safe AgentProg-lite Global Belief State preventing context collapse on multi-step runs.
 * Tracks verified facts and invalidates prior beliefs when contradicting observations arrive.
 */
class GlobalBeliefState {
    private val lock = Any()
    private val facts = linkedMapOf<String, BeliefFact>()

    fun put(key: String, value: String, source: String, confidence: Float = 0.9f, nowMs: Long = System.currentTimeMillis()) {
        val normKey = key.trim().lowercase()
        if (normKey.isBlank()) return
        synchronized(lock) {
            facts[normKey] = BeliefFact(
                key = normKey,
                value = value.take(600),
                source = source,
                confidence = confidence.coerceIn(0f, 1f),
                updatedAtMs = nowMs,
                invalidated = false
            )
        }
    }

    /** Records an observation; returns true if it contradicted and invalidated an existing belief. */
    fun observeAndCheckContradiction(
        key: String,
        observedValue: String,
        source: String,
        confidence: Float = 0.95f,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val normKey = key.trim().lowercase()
        if (normKey.isBlank()) return false
        synchronized(lock) {
            val prev = facts[normKey]
            val contradicted = prev != null && !prev.invalidated && !prev.value.equals(observedValue, ignoreCase = true)
            facts[normKey] = BeliefFact(
                key = normKey,
                value = observedValue.take(600),
                source = source,
                confidence = confidence.coerceIn(0f, 1f),
                updatedAtMs = nowMs,
                invalidated = false
            )
            return contradicted
        }
    }

    fun invalidate(key: String) {
        val normKey = key.trim().lowercase()
        synchronized(lock) {
            facts[normKey]?.let { facts[normKey] = it.copy(invalidated = true, confidence = 0f) }
        }
    }

    fun get(key: String): BeliefFact? = synchronized(lock) {
        facts[key.trim().lowercase()]?.takeIf { !it.invalidated }
    }

    fun snapshotActive(): Map<String, String> = synchronized(lock) {
        facts.values
            .filter { !it.invalidated }
            .associate { it.key to it.value }
    }

    fun toPromptContext(maxChars: Int = 800): String {
        val active = synchronized(lock) { facts.values.filter { !it.invalidated } }
        if (active.isEmpty()) return ""
        return buildString {
            append("[BELIEF STATE]:\n")
            for (fact in active) {
                val line = "- ${fact.key}=${fact.value} (${fact.source}, conf=${"%.2f".format(fact.confidence)})\n"
                if (length + line.length > maxChars) break
                append(line)
            }
        }.trimEnd()
    }
}

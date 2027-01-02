package com.rose.os.core.orchestrator

import java.util.concurrent.ConcurrentHashMap

/**
 * Safe, bounded AgentProg-lite Semantic Task Program state.
 * Stores typed runtime variables, evaluates safe branch conditions (no reflection / eval),
 * and caps loops at maxIterations (default 5) to prevent runaway retries.
 */
class SemanticTaskProgram(
    val goal: String,
    val maxLoopIterations: Int = 5
) {
    private val vars = ConcurrentHashMap<String, Any>()
    private val loopCounters = ConcurrentHashMap<String, Int>()
    val beliefState = GlobalBeliefState()

    fun setString(key: String, value: String) {
        vars[normalize(key)] = value
    }

    fun setInt(key: String, value: Int) {
        vars[normalize(key)] = value
    }

    fun setBool(key: String, value: Boolean) {
        vars[normalize(key)] = value
    }

    fun getString(key: String): String? = vars[normalize(key)]?.toString()
    fun getInt(key: String): Int? = (vars[normalize(key)] as? Number)?.toInt() ?: getString(key)?.toIntOrNull()
    fun getBool(key: String): Boolean? = (vars[normalize(key)] as? Boolean) ?: getString(key)?.toBooleanStrictOrNull()

    fun snapshotStrings(): Map<String, String> = vars.entries.associate { it.key to it.value.toString() }

    /** Advances a bounded loop counter; returns false once maxIterations is reached. */
    fun tryNextIteration(loopId: String, cap: Int = maxLoopIterations): Boolean {
        val safeCap = cap.coerceIn(1, 5)
        while (true) {
            val cur = loopCounters[loopId] ?: 0
            if (cur >= safeCap) return false
            if (cur == 0) {
                if (loopCounters.putIfAbsent(loopId, 1) == null) return true
            } else if (loopCounters.replace(loopId, cur, cur + 1)) {
                return true
            }
        }
    }

    fun iterationCount(loopId: String): Int = loopCounters[loopId] ?: 0

    /**
     * Evaluates safe deterministic branch predicates:
     * - `!empty:<key>` / `empty:<key>`
     * - `<key> == <literal>` / `<key> != <literal>`
     * - `<key> contains <substring>`
     * - `<key> > <int>` / `<key> < <int>`
     * - `<boolKey>`
     */
    fun evaluateCondition(expr: String?): Boolean {
        val raw = expr?.trim().orEmpty()
        if (raw.isBlank()) return true

        return when {
            raw.startsWith("!empty:", ignoreCase = true) -> {
                val k = raw.substringAfter(':').trim()
                !resolve(k).isNullOrBlank()
            }
            raw.startsWith("empty:", ignoreCase = true) -> {
                val k = raw.substringAfter(':').trim()
                resolve(k).isNullOrBlank()
            }
            raw.contains("==") -> {
                val (k, expected) = raw.split("==", limit = 2).map { it.trim() }
                resolve(k)?.equals(expected.trim('"', '\''), ignoreCase = true) == true
            }
            raw.contains("!=") -> {
                val (k, expected) = raw.split("!=", limit = 2).map { it.trim() }
                resolve(k)?.equals(expected.trim('"', '\''), ignoreCase = true) != true
            }
            raw.contains(" contains ", ignoreCase = true) -> {
                val parts = raw.split(Regex("(?i)\\s+contains\\s+"), limit = 2)
                if (parts.size != 2) false
                else resolve(parts[0].trim())?.contains(parts[1].trim().trim('"', '\''), ignoreCase = true) == true
            }
            raw.contains(">") -> {
                val (k, numStr) = raw.split(">", limit = 2).map { it.trim() }
                val actual = resolve(k)?.toDoubleOrNull()
                val target = numStr.toDoubleOrNull()
                actual != null && target != null && actual > target
            }
            raw.contains("<") -> {
                val (k, numStr) = raw.split("<", limit = 2).map { it.trim() }
                val actual = resolve(k)?.toDoubleOrNull()
                val target = numStr.toDoubleOrNull()
                actual != null && target != null && actual < target
            }
            raw.startsWith("!") -> {
                val k = raw.removePrefix("!").trim()
                resolve(k)?.equals("true", ignoreCase = true) != true
            }
            else -> {
                val v = resolve(raw)
                v != null && (v.equals("true", ignoreCase = true) || v.isNotBlank()) && !v.equals("false", ignoreCase = true)
            }
        }
    }

    private fun resolve(key: String): String? {
        val norm = normalize(key)
        return vars[norm]?.toString() ?: beliefState.get(norm)?.value
    }

    private fun normalize(key: String): String = key.trim().lowercase().removePrefix("belief:")
}

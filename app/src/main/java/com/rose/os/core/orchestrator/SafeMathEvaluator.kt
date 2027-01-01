package com.rose.os.core.orchestrator

/**
 * Safe recursive-descent arithmetic evaluator (supports +, -, *, /, decimals, parentheses, unary minus).
 * Never uses dynamic code execution or eval.
 */
object SafeMathEvaluator {
    private val dateLikeRegex = Regex("^\\s*\\d{1,4}[-/]\\d{1,2}[-/]\\d{1,4}\\s*$")

    fun evaluate(raw: String): Double? {
        if (dateLikeRegex.matches(raw)) return null
        val cleaned = raw
            .replace("×", "*")
            .replace("÷", "/")
            .replace(Regex("(?i)what\\s+is|calculate|compute|solve|equals|\\?"), "")
            .trim()
        if (cleaned.isBlank() || !cleaned.any { it.isDigit() }) return null
        if (!cleaned.any { it in "+-*/()" }) return null
        val parser = Parser(cleaned)
        return try {
            val result = parser.parseExpression()
            if (!parser.atEnd() || result.isNaN() || result.isInfinite()) null else result
        } catch (_: Exception) {
            null
        }
    }

    private class Parser(private val src: String) {
        private var pos = 0

        fun atEnd(): Boolean {
            skipSpaces()
            return pos >= src.length
        }

        fun parseExpression(): Double {
            var value = parseTerm()
            while (true) {
                skipSpaces()
                when {
                    eat('+') -> value += parseTerm()
                    eat('-') -> value -= parseTerm()
                    else -> return value
                }
            }
        }

        private fun parseTerm(): Double {
            var value = parseFactor()
            while (true) {
                skipSpaces()
                when {
                    eat('*') -> value *= parseFactor()
                    eat('/') -> {
                        val divisor = parseFactor()
                        if (divisor == 0.0) throw ArithmeticException("Division by zero")
                        value /= divisor
                    }
                    else -> return value
                }
            }
        }

        private fun parseFactor(): Double {
            skipSpaces()
            if (eat('+')) return parseFactor()
            if (eat('-')) return -parseFactor()
            if (eat('(')) {
                val value = parseExpression()
                if (!eat(')')) throw IllegalArgumentException("Missing ')'")
                return value
            }
            val start = pos
            while (pos < src.length && (src[pos].isDigit() || src[pos] == '.')) pos++
            if (start == pos) throw IllegalArgumentException("Unexpected char at $pos")
            return src.substring(start, pos).toDouble()
        }

        private fun eat(target: Char): Boolean {
            skipSpaces()
            if (pos < src.length && src[pos] == target) {
                pos++
                return true
            }
            return false
        }

        private fun skipSpaces() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }
    }
}

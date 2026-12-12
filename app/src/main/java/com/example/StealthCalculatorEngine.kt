package com.example

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * Exact decimal expression evaluator for the Stealth Calculator facade.
 * Eliminates IEEE-754 floating-point drift (e.g. 0.1 + 0.2 == "0.3").
 */
object StealthCalculatorEngine {

    private val MC = MathContext(16, RoundingMode.HALF_UP)
    private val DIV_SCALE = 16
    private val HUNDRED = BigDecimal("100")
    private val MAX_ABS = BigDecimal("1E18")

    private sealed class Token {
        data class Num(val raw: String) : Token()
        data class Op(val ch: Char) : Token()
    }

    fun evaluate(rawExpr: String): String {
        val cleaned = normalizeExpression(rawExpr)
        if (cleaned.isEmpty() || cleaned.length > 160) return "Err"
        val tokens = tokenize(cleaned) ?: return "Err"
        if (tokens.isEmpty()) return "Err"

        return try {
            val parser = Parser(tokens)
            val result = parser.parseExpression()
            if (!parser.isAtEnd()) return "Err"
            if (result.abs() > MAX_ABS) return "Err"
            formatResult(result)
        } catch (_: Throwable) {
            "Err"
        }
    }

    fun normalizeExpression(rawExpr: String): String {
        return rawExpr
            .replace('×', '*')
            .replace('÷', '/')
            .replace('−', '-')
            .replace(',', '.')
            .replace(Regex("""\s+"""), "")
    }

    private fun tokenize(expr: String): List<Token>? {
        val out = mutableListOf<Token>()
        var i = 0
        while (i < expr.length) {
            val ch = expr[i]
            when {
                ch.isDigit() || ch == '.' -> {
                    val start = i
                    var dots = if (ch == '.') 1 else 0
                    i++
                    while (i < expr.length) {
                        val c = expr[i]
                        if (c.isDigit()) {
                            i++
                        } else if (c == '.') {
                            dots++
                            if (dots > 1) return null
                            i++
                        } else {
                            break
                        }
                    }
                    var numStr = expr.substring(start, i)
                    if (numStr == ".") return null
                    if (numStr.startsWith(".")) numStr = "0$numStr"
                    if (numStr.endsWith(".")) numStr = "${numStr}0"
                    out.add(Token.Num(numStr))
                }
                ch in charArrayOf('+', '-', '*', '/', '%', '(', ')') -> {
                    out.add(Token.Op(ch))
                    i++
                }
                else -> return null
            }
        }
        return out
    }

    private class Parser(private val tokens: List<Token>) {
        private var pos = 0

        fun isAtEnd(): Boolean = pos >= tokens.size

        private fun peek(): Token? = tokens.getOrNull(pos)

        private fun matchOp(vararg ops: Char): Char? {
            val tok = peek() as? Token.Op ?: return null
            return if (tok.ch in ops) {
                pos++
                tok.ch
            } else {
                null
            }
        }

        fun parseExpression(): BigDecimal {
            var left = parseTerm()
            while (true) {
                val op = matchOp('+', '-') ?: break
                val right = parseTerm()
                left = if (op == '+') left.add(right, MC) else left.subtract(right, MC)
            }
            return left
        }

        private fun parseTerm(): BigDecimal {
            var left = parseFactor()
            while (true) {
                val op = matchOp('*', '/') ?: break
                val right = parseFactor()
                left = if (op == '*') {
                    left.multiply(right, MC)
                } else {
                    if (right.compareTo(BigDecimal.ZERO) == 0) {
                        throw ArithmeticException("Division by zero")
                    }
                    left.divide(right, DIV_SCALE, RoundingMode.HALF_UP)
                }
            }
            return left
        }

        private fun parseFactor(): BigDecimal {
            val sign = matchOp('+', '-')
            if (sign != null) {
                val inner = parseFactor()
                return if (sign == '-') inner.negate(MC) else inner
            }

            var value = if (matchOp('(') != null) {
                val exprVal = parseExpression()
                if (matchOp(')') == null) throw IllegalArgumentException("Unclosed parenthesis")
                exprVal
            } else {
                val numTok = peek() as? Token.Num
                    ?: throw IllegalArgumentException("Expected number")
                pos++
                BigDecimal(numTok.raw)
            }

            while (matchOp('%') != null) {
                value = value.divide(HUNDRED, DIV_SCALE, RoundingMode.HALF_UP)
            }
            return value
        }
    }

    private fun formatResult(bd: BigDecimal): String {
        if (bd.compareTo(BigDecimal.ZERO) == 0) return "0"
        val stripped = bd.stripTrailingZeros()
        val plain = if (stripped.scale() <= 0) {
            stripped.setScale(0, RoundingMode.UNNECESSARY).toPlainString()
        } else {
            stripped.toPlainString()
        }
        return if (plain.length > 22) {
            val rounded = bd.round(MathContext(12, RoundingMode.HALF_UP)).stripTrailingZeros()
            if (rounded.compareTo(BigDecimal.ZERO) == 0) "0" else rounded.toPlainString()
        } else {
            plain
        }
    }
}

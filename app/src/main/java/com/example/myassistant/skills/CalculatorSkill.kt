package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance
import java.math.BigDecimal
import java.math.MathContext

internal class CalculatorSkill : Skill {
    override val id = "calculator"

    override fun match(utterance: Utterance): Match? {
        val expression = utterance.raw.trim().lowercase().trimEnd('?', '!', '=')
            .replace(leadIn, "").trim()
            .replace('×', '*').replace('÷', '/').replace('−', '-')
            .replace(multiply, "*").replace(divide, "/")
            .replace(plus, "+").replace(minus, "-")
            .replace(numberWord) { names.indexOf(it.value).toString() }
        if (expression.length !in 1..96 || !mathOnly.matches(expression) || expression.none(Char::isDigit)) return null
        if (splitNumber.containsMatchIn(expression)) return null
        return Match(1f, mapOf("expression" to expression))
    }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        val answer = try {
            Arithmetic(match.slots.getValue("expression")).value().stripTrailingZeros().toPlainString()
        } catch (_: ArithmeticException) {
            return AssistantResponse("You can't divide by zero.")
        } catch (_: IllegalArgumentException) {
            return AssistantResponse("I couldn't read that calculation. Try an expression like 2 + 3 × 4.")
        }
        return AssistantResponse("The answer is $answer.")
    }

    private companion object {
        val leadIn = Regex("""^(?:what is|what's|calculate|compute|how much is)\s+""")
        val mathOnly = Regex("""[0-9.\s()+*/-]+""")
        val splitNumber = Regex("""[0-9.]\s+[0-9.]""")
        val multiply = Regex("""\b(?:multiplied by|times)\b""")
        val divide = Regex("""\bdivided by\b""")
        val plus = Regex("""\bplus\b""")
        val minus = Regex("""\bminus\b""")
        val names = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten")
        val numberWord = Regex("\\b(?:${names.joinToString("|")})\\b")
    }
}

private class Arithmetic(input: String) {
    private val tokens = input.filterNot(Char::isWhitespace)
    private var next = 0
    private val precision = MathContext.DECIMAL128

    fun value(): BigDecimal = sum().also { require(next == tokens.length) }

    private fun sum(): BigDecimal {
        var result = product()
        while (true) {
            result = when {
                take('+') -> result.add(product(), precision)
                take('-') -> result.subtract(product(), precision)
                else -> return result
            }
        }
    }

    private fun product(): BigDecimal {
        var result = atom()
        while (true) {
            result = when {
                take('*') -> result.multiply(atom(), precision)
                take('/') -> result.divide(atom(), precision)
                else -> return result
            }
        }
    }

    private fun atom(): BigDecimal = when {
        take('+') -> atom()
        take('-') -> atom().negate(precision)
        take('(') -> sum().also { require(take(')')) }
        else -> {
            val start = next
            while (tokens.getOrNull(next)?.let { it.isDigit() || it == '.' } == true) next++
            tokens.substring(start, next).toBigDecimal(precision)
        }
    }

    private fun take(token: Char): Boolean {
        if (tokens.getOrNull(next) != token) return false
        next++
        return true
    }
}

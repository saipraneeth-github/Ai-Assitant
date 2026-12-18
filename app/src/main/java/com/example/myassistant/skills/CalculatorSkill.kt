package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.LlmEngine
import com.example.myassistant.core.LlmException
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.math.BigDecimal
import java.math.MathContext
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs

internal class CalculatorSkill(
    private val llm: LlmEngine? = null,
    policies: ToolPolicyStore? = null,
) : Skill {
    override val id = "calculator"

    private val extraction = LocalToolRegistry(
        LocalTool(
            name = "calculate",
            description = "Extract one arithmetic expression.",
            slots = mapOf("expression" to false),
            decode = { json ->
                json.getString("expression").trim().takeIf {
                    isExpression(it) && binaryOperator.containsMatchIn(it)
                }
            },
            handler = { _, _, _, expression -> calculate(expression) },
        ),
        policies = policies,
    )

    override fun match(utterance: Utterance): Match? {
        IndianScale.answer(utterance.raw)?.let { return Match(1f, mapOf("scale" to it)) }
        val question = utterance.raw.lowercase().replace('’', '\'').trim()
            .trimEnd('?', '!', '=', '.').trim().replace(leadIn, "")
        val body = question.replace(calculationVerb, "").trim()
        if (body == question && phoneOrDate.matches(body)) return null
        val normalized = normalizeGroupedNumbers(body)
            ?: return if (body != question || (body.any(Char::isDigit) &&
                (body.any { it in "+-*/^%" } || spokenOperator.containsMatchIn(body)))
            ) Match(1f, mapOf("invalidGrouping" to "true")) else null
        val arithmetic = normalized
            .replace('×', '*').replace('·', '*').replace('÷', '/').replace('−', '-')
            .replace(letterMultiply, "*")
            .replace(multiply, "*").replace(divide, "/").replace(power, "^")
            .replace(plus, "+").replace(minus, "-")
            .replace(numberWord) { names.indexOf(it.value).toString() }
            .replace(percentOf, "($1/100)*")
        val expression = when {
            question.startsWith("multiply ") -> arithmetic.replace(by, "*")
            question.startsWith("divide ") -> arithmetic.replace(by, "/")
            else -> arithmetic
        }.trim()
        if (mathInput.matches(expression) && expression.any(Char::isDigit) &&
            (expression.any { it in "+-*/^()%" } || body != question)
        ) {
            return Match(1f, mapOf("expression" to expression))
        }
        val needsExtraction = calculationVerb.containsMatchIn(question) ||
            (amount.containsMatchIn(question) &&
                (arithmeticCue.containsMatchIn(question) || spokenOperator.containsMatchIn(question)))
        return if (needsExtraction) Match(1f) else null
    }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        match.slots["scale"]?.let { return AssistantResponse(it) }
        if ("invalidGrouping" in match.slots) return unreadable()
        match.slots["expression"]?.let { return calculate(it) }
        val model = llm ?: return unreadable()
        if (utterance.raw.length > 400) return unreadable()
        val input = JSONObject().put("current", utterance.raw)
        val output = try {
            withTimeoutOrNull(12_000) {
                model.generate("$extractionPrompt\n$input", maxTokens = 128)
            }
        } catch (_: LlmException) {
            null
        } ?: return unreadable()
        return extraction.dispatch(output, ctx, utterance, utterance.raw) ?: unreadable()
    }

    private fun calculate(expression: String): AssistantResponse {
        if (!isExpression(expression)) return unreadable()
        val value = try {
            Arithmetic(expression).value().stripTrailingZeros()
        } catch (_: DivisionByZero) {
            return AssistantResponse("You can't divide by zero.")
        } catch (_: ArithmeticException) {
            return unreadable()
        } catch (_: IllegalArgumentException) {
            return unreadable()
        }
        val answer = NumberFormat.getNumberInstance(Locale.US).apply {
            maximumFractionDigits = MAX_RESULT_DIGITS
        }.format(value)
        val spoken = expression.map { symbol ->
            when (symbol) {
                '+' -> " plus "
                '-' -> " minus "
                '*' -> " times "
                '/' -> " divided by "
                '^' -> " to the power of "
                '(' -> " open parenthesis "
                ')' -> " close parenthesis "
                else -> symbol.toString()
            }
        }.joinToString("").replace(whitespace, " ").trim()
        return AssistantResponse("$spoken is $answer.", display = "$expression = $answer")
    }

    private fun unreadable() =
        AssistantResponse("I couldn't read that calculation. Try an expression like 2 + 3 × 4.")

    private companion object {
        val leadIn = Regex("""^(?:please\s+)?(?:(?:what is|what's|how much is|can you)\s+)?""")
        val calculationVerb = Regex("""^(?:calculate|compute|solve|multiply|divide)\b\s*""")
        val mathInput = Regex("""[0-9.\s()+*/^-]+""")
        val supported = Regex("""[0-9.\s()+*/^-]+""")
        val binaryOperator = Regex("""[\d.)]\s*[+*/^-]""")
        val splitNumber = Regex("""[0-9.]\s+[0-9.]""")
        val whitespace = Regex("""\s+""")
        val phoneOrDate = Regex(
            """\+\d{7,15}|(?:\+\d{1,3}[- ]?)?(?:\d{3}[- ])?\d{3}[- ]\d{4}|\d{4}-\d{1,2}-\d{1,2}|\d{1,2}[-/.]\d{1,2}[-/.]\d{2,4}""",
        )
        val letterMultiply = Regex("""(?<=\d)\s*x\s*(?=\d)""")
        val multiply = Regex("""\b(?:multiplied by|times|into)\b""")
        val divide = Regex("""\b(?:divided by|over)\b""")
        val power = Regex("""\b(?:to the power of|raised to)\b""")
        val by = Regex("""\bby\b""")
        val plus = Regex("""\bplus\b""")
        val minus = Regex("""\bminus\b""")
        val names = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten")
        val basicNumbers = names.joinToString("|")
        val numberWord = Regex("""\b(?:$basicNumbers)\b""")
        val numberNames = "$basicNumbers|eleven|twelve|thirteen|fourteen|fifteen|sixteen|seventeen|eighteen|nineteen|" +
            "twenty|thirty|forty|fifty|sixty|seventy|eighty|ninety|hundred|thousand|million"
        val operand = """(?:\d+|\b(?:$numberNames)\b)"""
        val amount = Regex(operand)
        val spokenOperator = Regex("""$operand\s+(?:times|into|plus|minus|over)\s+$operand""")
        val percentOf = Regex("""(\d+(?:\.\d+)?)\s*(?:%|percent)\s*of\s*""")
        val arithmeticCue = Regex(
            """\b(?:how many times does|divided by|multiplied by|to the power of|raised to|squared|cubed|square root|percent of)\b|[×÷]|%\s*of""",
        )
        val extractionPrompt = """
            Extract arithmetic from the current request. Return only one flat JSON object.
            Your only tool is calculate, with one string field named expression.
            Copy the operands and operations faithfully. Use digits, decimal points, and + - * / ^ ( ).
            Never compute the result yourself or answer in prose.
            If the expression is ambiguous or unsupported, return {"intent":"none"}.
            Example: multiply 24 into 15 into 16 → {"intent":"calculate","expression":"24*15*16"}
        """.trimIndent()

        fun isExpression(text: String): Boolean =
            text.length in 1..200 && supported.matches(text) && !splitNumber.containsMatchIn(text) &&
                text.any(Char::isDigit)
    }
}

private const val MAX_RESULT_DIGITS = 1024

private class DivisionByZero : ArithmeticException()

private class Arithmetic(input: String) {
    private val tokens = input.filterNot(Char::isWhitespace)
    private var next = 0
    private val precision = MathContext.DECIMAL128

    fun value(): BigDecimal = sum().also { require(next == tokens.length) }

    private fun sum(): BigDecimal {
        var result = product()
        while (true) {
            result = when {
                take('+') -> bounded(result.add(product()))
                take('-') -> bounded(result.subtract(product()))
                else -> return result
            }
        }
    }

    private fun product(): BigDecimal {
        var result = unary()
        while (true) {
            result = when {
                take('*') -> bounded(result.multiply(unary()))
                take('/') -> divide(result, unary())
                else -> return result
            }
        }
    }

    private fun unary(): BigDecimal = when {
        take('+') -> unary()
        take('-') -> unary().negate()
        else -> power()
    }

    private fun power(): BigDecimal {
        val base = atom()
        if (!take('^')) return base
        val exponent = unary().intValueExact()
        require(exponent in -1000..1000)
        val compact = base.stripTrailingZeros()
        val magnitude = abs(exponent)
        require(maxOf(compact.precision(), abs(compact.scale())) * magnitude <= MAX_RESULT_DIGITS)
        val result = bounded(compact.pow(magnitude))
        return if (exponent < 0) divide(BigDecimal.ONE, result) else result
    }

    private fun divide(numerator: BigDecimal, denominator: BigDecimal): BigDecimal {
        if (denominator.signum() == 0) throw DivisionByZero()
        val result = try {
            numerator.divide(denominator)
        } catch (_: ArithmeticException) {
            numerator.divide(denominator, precision)
        }
        return bounded(result)
    }

    private fun bounded(value: BigDecimal): BigDecimal {
        require(value.precision() <= MAX_RESULT_DIGITS && abs(value.scale()) <= MAX_RESULT_DIGITS)
        return value
    }

    private fun atom(): BigDecimal {
        if (take('(')) return sum().also { require(take(')')) }
        val start = next
        while (tokens.getOrNull(next)?.let { it.isDigit() || it == '.' } == true) next++
        return tokens.substring(start, next).toBigDecimal()
    }

    private fun take(token: Char): Boolean {
        if (tokens.getOrNull(next) != token) return false
        next++
        return true
    }
}

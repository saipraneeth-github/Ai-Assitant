package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance
import java.util.Locale
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Offline unit converter.
 * Handles temperature, distance/length, weight/mass, and volume.
 */
internal class UnitConvertSkill : Skill {
    override val id = "unit_convert"

    override fun match(utterance: Utterance): Match? {
        val text = utterance.raw.trim().trimEnd('?', '!').trimEnd().lowercase(Locale.ROOT)
        val explicit = if (text.startsWith("convert ")) Match(0.9f) else null
        val m = pattern.matchEntire(normalizeGroupedNumbers(text) ?: return explicit) ?: return explicit
        val value = m.groupValues[1].replace('−', '-').toDoubleOrNull()?.takeIf(Double::isFinite)
            ?: return Match(0.9f)
        val from = canonicalUnit(m.groupValues[2]) ?: return explicit
        val to = canonicalUnit(m.groupValues[3]) ?: return explicit
        return Match(1.0f, mapOf("value" to value.toString(), "from" to from, "to" to to))
    }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        val value = match.slots["value"]?.toDouble()
            ?: return AssistantResponse("Try a conversion like convert 5 kilometers to miles.")
        val from = match.slots.getValue("from")
        val to = match.slots.getValue("to")
        val result = convert(value, from, to)?.takeIf(Double::isFinite)
            ?: return AssistantResponse("I can't convert that value from $from to $to.")
        val reply = "${formatNumber(value)} $from is ${formatNumber(result)} $to."
        return AssistantResponse(reply)
    }

    private fun convert(v: Double, from: String, to: String): Double? {
        if (from == to) return v
        if (from in temperature && to in temperature) {
            val celsius = when (from) {
                "fahrenheit" -> (v - 32.0) * (5.0 / 9.0)
                "kelvin" -> v - 273.15
                else -> v
            }
            return when (to) {
                "fahrenheit" -> celsius * 1.8 + 32.0
                "kelvin" -> celsius + 273.15
                else -> celsius
            }
        }

        // Linear families
        val lengthMeters = mapOf(
            "meters" to 1.0, "kilometers" to 1000.0, "centimeters" to 0.01,
            "millimeters" to 0.001, "miles" to 1609.344, "feet" to 0.3048, "inches" to 0.0254,
        )
        if (from in lengthMeters && to in lengthMeters) return v * lengthMeters.getValue(from) / lengthMeters.getValue(to)

        val massGrams = mapOf(
            "grams" to 1.0, "kilograms" to 1000.0, "pounds" to 453.59237, "ounces" to 28.349523125,
        )
        if (from in massGrams && to in massGrams) return v * massGrams.getValue(from) / massGrams.getValue(to)

        val volumeLiters = mapOf(
            "liters" to 1.0, "milliliters" to 0.001, "US gallons" to 3.785411784, "US cups" to 0.2365882365,
        )
        if (from in volumeLiters && to in volumeLiters) return v * volumeLiters.getValue(from) / volumeLiters.getValue(to)

        return null
    }

    private fun canonicalUnit(raw: String): String? = when (raw.lowercase(Locale.ROOT).trim()) {
        "c", "celsius", "centigrade", "degrees c", "degree c", "degrees celsius", "°c" -> "celsius"
        "f", "fahrenheit", "degrees f", "degree f", "degrees fahrenheit", "°f" -> "fahrenheit"
        "k", "kelvin" -> "kelvin"
        "m", "meter", "meters", "metre", "metres" -> "meters"
        "km", "kilometer", "kilometers", "kilometre", "kilometres" -> "kilometers"
        "cm", "centimeter", "centimeters" -> "centimeters"
        "mm", "millimeter", "millimeters" -> "millimeters"
        "mi", "mile", "miles" -> "miles"
        "ft", "foot", "feet" -> "feet"
        "in", "inch", "inches" -> "inches"
        "g", "gram", "grams" -> "grams"
        "kg", "kilo", "kilos", "kilogram", "kilograms" -> "kilograms"
        "lb", "lbs", "pound", "pounds" -> "pounds"
        "oz", "ounce", "ounces" -> "ounces"
        "l", "liter", "liters", "litre", "litres" -> "liters"
        "ml", "milliliter", "milliliters" -> "milliliters"
        "gal", "gallon", "gallons", "us gallon", "us gallons" -> "US gallons"
        "cup", "cups", "us cup", "us cups" -> "US cups"
        else -> null
    }

    private fun formatNumber(v: Double): String {
        val decimal = BigDecimal.valueOf(v).stripTrailingZeros()
        if (v != 0.0 && (kotlin.math.abs(v) < 0.01 || kotlin.math.abs(v) >= 1e12)) return decimal.round(java.math.MathContext(4)).toString()
        return decimal.setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
    }

    private companion object {
        val temperature = setOf("celsius", "fahrenheit", "kelvin")
        val pattern = Regex(
            """^(?:convert\s+|what(?:'s| is)\s+)?([+−-]?(?:\d+(?:\.\d+)?|\.\d+))\s*([a-z° ]+?)\s+(?:to|in|into)\s+([a-z° ]+)$""",
        )
    }
}

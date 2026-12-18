package com.example.myassistant.skills

import java.math.BigDecimal
import java.text.NumberFormat
import java.util.Locale

/** Exact scale arithmetic. Never attempt currency exchange or infer a rate. */
internal object IndianScale {
    private val units = mapOf("rupee" to 0, "lakh" to 5, "crore" to 7, "million" to 6, "billion" to 9)
    private val names = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten")
    private val amount = """(\d{1,12}(?:\.\d{1,6})?|${names.joinToString("|")}|a) (lakhs?|crores?|millions?|billions?)"""
    private val target = """(rupees?|lakhs?|crores?|millions?|billions?)"""
    private val howMany = Regex("""(?:and )?how many (?:$target )?(?:are there |are |is |there )?(?:in |make |get )?$amount(?: rupees?)?""")
    private val convert = Regex("""(?:what is |what's |convert |how much is )$amount(?: rupees?)?(?: (?:in|to) $target)?(?: answer in digits)?""")

    fun answer(text: String): String? {
        val question = text.trim().trimEnd('.', '?', '!').lowercase().replace(',', ' ').replace(Regex("""\s+"""), " ")
        val match = howMany.matchEntire(question)
        val (quantity, source, destination) = if (match != null) {
            val (targetUnit, count, from) = match.destructured
            Triple(count, from, targetUnit)
        } else {
            val (count, from, targetUnit) = convert.matchEntire(question)?.destructured ?: return null
            Triple(count, from, targetUnit)
        }
        val count = quantity.toBigDecimalOrNull() ?: BigDecimal(if (quantity == "a") 1 else names.indexOf(quantity))
        val unit = source.removeSuffix("s")
        val requested = destination.removeSuffix("s")
        val digits = units.getValue(unit) - (units[requested] ?: 0)
        val result = count.scaleByPowerOfTen(digits).stripTrailingZeros()
        val formatted = NumberFormat.getNumberInstance(Locale.US).apply { maximumFractionDigits = 15 }.format(result)
        val label = when (requested) {
            "rupee" -> if (result.compareTo(BigDecimal.ONE) == 0) "rupee" else "rupees"
            "" -> if ("rupee" in question) "rupees" else ""
            else -> requested
        }
        val extra = if (unit == "crore" && requested in listOf("", "rupee")) {
            ", or " + count.movePointRight(2).stripTrailingZeros().toPlainString() + " lakh"
        } else ""
        return "${count.stripTrailingZeros().toPlainString()} $unit equals $formatted${if (label.isEmpty()) "" else " $label"}$extra."
    }
}

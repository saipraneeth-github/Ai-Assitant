package com.example.myassistant.skills

private val numericRun = Regex("""[\d,.]+""")
private val validGrouped = Regex("""(?:\d{1,3}(?:,\d{3})+|\d{1,2}(?:,\d{2})+,\d{3})(?:\.\d+)?""")

/** Validate the entire integer grouping, not a matching suffix of an invalid group. */
internal fun normalizeGroupedNumbers(input: String): String? {
    if (',' !in input) return input
    val tokens = numericRun.findAll(input)
    if (tokens.any { ',' in it.value && !validGrouped.matches(it.value) }) return null
    return input.replace(",", "")
}

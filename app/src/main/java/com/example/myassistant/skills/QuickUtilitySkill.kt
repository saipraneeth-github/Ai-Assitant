package com.example.myassistant.skills

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.SystemClock
import com.example.myassistant.core.AnswerOrigin
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance
import java.text.DecimalFormat
import java.time.LocalDate
import java.time.Month
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.random.Random

/**
 * Zero-LLM deterministic on-device utilities (<1 ms, 0 MB AI RAM):
 * - Stopwatch (start, lap, status, stop/reset)
 * - World clock for major cities
 * - Date countdown ("how many days until Dec 25")
 * - Quick bill split, GST, and discount calculator
 * - Coin flip, dice roll, and random number picker
 * - Local parking spot memory ("I parked at B2 pillar 14" / "where did I park?")
 * - Quick clipboard read / clear
 */
internal class QuickUtilitySkill(private val currentDate: () -> LocalDate = { LocalDate.now() }, private val isFocused: suspend () -> Boolean = { true }) : Skill {
    override val id = "quick_utility"

    @Volatile
    private var stopwatchStartMs: Long = 0L

    @Volatile
    private var stopwatchLaps: MutableList<Long> = mutableListOf()

    override fun match(utterance: Utterance): Match? {
        val t = utterance.text.trim().trimEnd('?', '!', '.').trim()
        return when {
            startStopwatch.matches(t) -> Match(0.95f, mapOf("op" to "sw_start"))
            lapStopwatch.matches(t) -> Match(0.95f, mapOf("op" to "sw_lap"))
            statusStopwatch.matches(t) -> Match(0.95f, mapOf("op" to "sw_status"))
            stopStopwatch.matches(t) -> Match(0.95f, mapOf("op" to "sw_stop"))
            flipCoin.matches(t) -> Match(0.95f, mapOf("op" to "coin"))
            rollDice.matches(t) -> Match(0.95f, mapOf("op" to "dice"))
            randomBetween.matchEntire(t) != null -> {
                val m = randomBetween.matchEntire(t) ?: return null
                Match(0.95f, mapOf("op" to "rand", "a" to m.groupValues[1], "b" to m.groupValues[2]))
            }
            saveParking.matchEntire(utterance.raw.trim().trimEnd('.')) != null -> {
                val m = saveParking.matchEntire(utterance.raw.trim().trimEnd('.')) ?: return null
                val spot = m.groupValues[1].trim()
                if (spot.isEmpty()) null else Match(0.95f, mapOf("op" to "park_save", "spot" to spot))
            }
            recallParking.matches(t) -> Match(0.95f, mapOf("op" to "park_get"))
            readClipboard.matches(t) -> Match(0.95f, mapOf("op" to "clip_read"))
            clearClipboard.matches(t) -> Match(0.95f, mapOf("op" to "clip_clear"))
            worldClock.matchEntire(t) != null -> {
                val m = worldClock.matchEntire(t) ?: return null
                val city = m.groupValues[1].trim()
                if (cityZones.containsKey(city.lowercase(Locale.ROOT))) {
                    Match(0.95f, mapOf("op" to "world_clock", "city" to city))
                } else null
            }
            daysUntil.matchEntire(t) != null -> {
                val m = daysUntil.matchEntire(t) ?: return null
                Match(0.95f, mapOf("op" to "days_until", "month" to m.groupValues[1], "day" to m.groupValues[2], "year" to m.groupValues[3]))
            }
            splitBill.matchEntire(t) != null -> {
                val m = splitBill.matchEntire(t) ?: return null
                Match(0.95f, mapOf("op" to "split", "amount" to m.groupValues[1], "people" to m.groupValues[2]))
            }
            gstCalc.matchEntire(t) != null -> {
                val m = gstCalc.matchEntire(t) ?: return null
                Match(0.95f, mapOf("op" to "gst", "pct" to m.groupValues[1], "amount" to m.groupValues[2]))
            }
            discountCalc.matchEntire(t) != null -> {
                val m = discountCalc.matchEntire(t) ?: return null
                Match(0.95f, mapOf("op" to "discount", "pct" to m.groupValues[1], "amount" to m.groupValues[2]))
            }
            else -> null
        }
    }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        val op = match.slots.getValue("op")
        val text = when (op) {
            "sw_start" -> {
                stopwatchStartMs = SystemClock.elapsedRealtime()
                stopwatchLaps = mutableListOf()
                "Stopwatch started."
            }
            "sw_lap" -> {
                val start = stopwatchStartMs
                if (start == 0L) "No stopwatch is running. Say 'start stopwatch' first."
                else {
                    val elapsed = SystemClock.elapsedRealtime() - start
                    stopwatchLaps.add(elapsed)
                    "Lap ${stopwatchLaps.size}: ${formatElapsed(elapsed)}."
                }
            }
            "sw_status" -> {
                val start = stopwatchStartMs
                if (start == 0L) "Stopwatch is not running."
                else "Stopwatch is at ${formatElapsed(SystemClock.elapsedRealtime() - start)}."
            }
            "sw_stop" -> {
                val start = stopwatchStartMs
                if (start == 0L) "Stopwatch is already stopped."
                else {
                    val elapsed = SystemClock.elapsedRealtime() - start
                    stopwatchStartMs = 0L
                    stopwatchLaps = mutableListOf()
                    "Stopwatch stopped at ${formatElapsed(elapsed)}."
                }
            }
            "coin" -> if (Random.nextBoolean()) "Heads." else "Tails."
            "dice" -> "You rolled a ${Random.nextInt(1, 7)}."
            "rand" -> {
                val a = match.slots["a"]?.toIntOrNull()
                val b = match.slots["b"]?.toIntOrNull()
                if (a == null || b == null) "Give me two valid numbers."
                else {
                    val lo = minOf(a, b)
                    val hi = maxOf(a, b)
                    "Picked ${Random.nextLong(lo.toLong(), hi.toLong() + 1L)}."
                }
            }
            "park_save" -> {
                val spot = match.slots.getValue("spot")
                ctx.appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putString(KEY_PARKING, spot).apply()
                "Saved your parking spot: $spot."
            }
            "park_get" -> {
                val spot = ctx.appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getString(KEY_PARKING, null).orEmpty()
                if (spot.isBlank()) "I don't have a saved parking spot yet. Say 'I parked at B2 pillar 14' to save one."
                else "You parked at $spot."
            }
            "clip_read" -> if (utterance.origin != com.example.myassistant.core.InputOrigin.DIRECT_USER || !isFocused()) {
                "Return to the assistant to read your clipboard."
            } else {
                readClipboardText(ctx.appContext)
            }
            "clip_clear" -> if (utterance.origin != com.example.myassistant.core.InputOrigin.DIRECT_USER || !isFocused()) {
                "Return to the assistant to clear your clipboard."
            } else {
                clearClipboardText(ctx.appContext)
            }
            "world_clock" -> formatWorldClock(match.slots.getValue("city"))
            "days_until" -> formatDaysUntil(
                match.slots.getValue("month"),
                match.slots.getValue("day"),
                match.slots["year"].orEmpty(),
            )
            "split" -> formatSplit(match.slots.getValue("amount"), match.slots.getValue("people"))
            "gst" -> formatGst(match.slots.getValue("pct"), match.slots.getValue("amount"))
            "discount" -> formatDiscount(match.slots.getValue("pct"), match.slots.getValue("amount"))
            else -> "Done."
        }
        return AssistantResponse(text, origin = AnswerOrigin.LOCAL, sessionOnly = op == "clip_read")
    }

    private fun readClipboardText(context: Context): String {
        val cm = context.getSystemService(ClipboardManager::class.java) ?: return "Clipboard is unavailable."
        val clip = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()
        return if (clip.isNullOrBlank()) "Your clipboard is empty." else "Clipboard: ${clip.take(300)}"
    }

    private fun clearClipboardText(context: Context): String {
        val cm = context.getSystemService(ClipboardManager::class.java) ?: return "Clipboard is unavailable."
        cm.setPrimaryClip(ClipData.newPlainText("", ""))
        return "Clipboard cleared."
    }

    private fun formatWorldClock(city: String): String {
        val zoneId = cityZones[city.lowercase(Locale.ROOT)] ?: return "I don't have the time zone for $city."
        val now = ZonedDateTime.now(ZoneId.of(zoneId))
        val formatted = now.format(DateTimeFormatter.ofPattern("h:mm a, EEEE"))
        val label = city.replaceFirstChar { it.titlecase(Locale.ROOT) }
        return "It's $formatted in $label."
    }

    private fun formatDaysUntil(monthRaw: String, dayRaw: String, yearRaw: String): String {
        val month = parseMonth(monthRaw) ?: return "I couldn't read that month."
        val day = dayRaw.toIntOrNull() ?: return "I couldn't read that day."
        val today = currentDate()
        // MonthDay.atYear silently changes February 29 to February 28 in non-leap years.
        val monthDay = runCatching { java.time.MonthDay.of(month, day) }.getOrNull()
            ?: return "That doesn't look like a valid date."
        val target = if (yearRaw.isNotBlank()) {
            val year = yearRaw.toIntOrNull()?.takeIf { it > 0 && monthDay.isValidYear(it) }
                ?: return "That doesn't look like a valid date."
            monthDay.atYear(year)
        } else {
            var year = today.year
            while (!monthDay.isValidYear(year) || monthDay.atYear(year).isBefore(today)) year++
            monthDay.atYear(year)
        }
        val days = ChronoUnit.DAYS.between(today, target)
        return when {
            days == 0L -> "That's today."
            days == 1L -> "1 day until $target."
            days > 1L -> "$days days until $target."
            else -> "$target was ${-days} days ago."
        }
    }

    private fun formatSplit(amountRaw: String, peopleRaw: String): String {
        val amount = amountRaw.replace(",", "").toDoubleOrNull() ?: return "I couldn't read that amount."
        val people = peopleRaw.toIntOrNull()?.takeIf { it > 0 } ?: return "Split count must be at least 1."
        val each = amount / people
        return "${fmt.format(amount)} split by $people is ${fmt.format(each)} each."
    }

    private fun formatGst(pctRaw: String, amountRaw: String): String {
        val pct = pctRaw.toDoubleOrNull() ?: return "I couldn't read that percentage."
        val amount = amountRaw.replace(",", "").toDoubleOrNull() ?: return "I couldn't read that amount."
        val tax = amount * pct / 100.0
        val total = amount + tax
        return "${fmt.format(pct)}% GST on ${fmt.format(amount)} is ${fmt.format(tax)}, making the total ${fmt.format(total)}."
    }

    private fun formatDiscount(pctRaw: String, amountRaw: String): String {
        val pct = pctRaw.toDoubleOrNull() ?: return "I couldn't read that percentage."
        val amount = amountRaw.replace(",", "").toDoubleOrNull() ?: return "I couldn't read that amount."
        val off = amount * pct / 100.0
        val finalPrice = amount - off
        return "${fmt.format(pct)}% off ${fmt.format(amount)} saves ${fmt.format(off)}. Final price is ${fmt.format(finalPrice)}."
    }

    private fun formatElapsed(ms: Long): String {
        val totalSec = ms / 1000L
        val mins = totalSec / 60L
        val secs = totalSec % 60L
        val tenths = (ms % 1000L) / 100L
        return if (mins > 0) "${mins}m ${secs}.${tenths}s" else "${secs}.${tenths}s"
    }

    private fun parseMonth(raw: String): Month? = when (raw.lowercase(Locale.ROOT).take(3)) {
        "jan" -> Month.JANUARY
        "feb" -> Month.FEBRUARY
        "mar" -> Month.MARCH
        "apr" -> Month.APRIL
        "may" -> Month.MAY
        "jun" -> Month.JUNE
        "jul" -> Month.JULY
        "aug" -> Month.AUGUST
        "sep" -> Month.SEPTEMBER
        "oct" -> Month.OCTOBER
        "nov" -> Month.NOVEMBER
        "dec" -> Month.DECEMBER
        else -> null
    }

    private companion object {
        const val PREFS = "quick_utility"
        const val KEY_PARKING = "parking_spot"
        private val fmtThreadLocal = ThreadLocal.withInitial { DecimalFormat("#,##0.##") }
        val fmt: DecimalFormat get() = fmtThreadLocal.get() ?: DecimalFormat("#,##0.##")

        val startStopwatch = Regex("""^(?:start|begin)\s+(?:a\s+|the\s+)?stopwatch$""", RegexOption.IGNORE_CASE)
        val lapStopwatch = Regex("""^(?:lap|stopwatch\s+lap|mark\s+lap)$""", RegexOption.IGNORE_CASE)
        val statusStopwatch = Regex("""^(?:stopwatch\s+status|check\s+stopwatch|how\s+long\s+on\s+(?:the\s+)?stopwatch)$""", RegexOption.IGNORE_CASE)
        val stopStopwatch = Regex("""^(?:stop|reset|clear)\s+(?:the\s+)?stopwatch$""", RegexOption.IGNORE_CASE)
        val flipCoin = Regex("""^(?:flip|toss)\s+(?:a\s+)?coin$""", RegexOption.IGNORE_CASE)
        val rollDice = Regex("""^roll\s+(?:a\s+)?(?:dice|die)$""", RegexOption.IGNORE_CASE)
        val randomBetween = Regex("""^(?:pick|choose|give me)\s+(?:a\s+)?(?:random\s+)?number\s+between\s+(-?\d+)\s+and\s+(-?\d+)$""", RegexOption.IGNORE_CASE)
        val saveParking = Regex("""^(?:i\s+parked\s+(?:at|on|in|near)\s+|save\s+(?:my\s+)?parking(?:\s+spot)?\s+(?:as|at)\s+|remember\s+(?:my\s+)?parking(?:\s+spot)?\s+)(.+)$""", RegexOption.IGNORE_CASE)
        val recallParking = Regex("""^(?:where\s+did\s+i\s+park|what(?:'s| is)\s+my\s+parking(?:\s+spot)?|find\s+my\s+car|my\s+parking(?:\s+spot)?)$""", RegexOption.IGNORE_CASE)
        val readClipboard = Regex("""^(?:read|show)\s+(?:my\s+)?clipboard$|^what(?:'s| is)\s+(?:on|in)\s+(?:my\s+)?clipboard$""", RegexOption.IGNORE_CASE)
        val clearClipboard = Regex("""^(?:clear|empty)\s+(?:my\s+)?clipboard$""", RegexOption.IGNORE_CASE)
        val worldClock = Regex("""^(?:what(?:'s| is)\s+the\s+time|what\s+time\s+is\s+it|current\s+time)\s+in\s+([a-z ]+)$""", RegexOption.IGNORE_CASE)
        val daysUntil = Regex("""^(?:(?:how\s+many|number\s+of)\s+)?days\s+(?:(?:are\s+)?(?:left|remaining)\s+|are\s+there\s+)?(?:until|till|to)\s+(?:the\s+)?([a-z]+)\s+(\d{1,2})(?:st|nd|rd|th)?(?:[,\s]+(\d{4}))?$""", RegexOption.IGNORE_CASE)
        val splitBill = Regex("""^split\s+([\d,]+(?:\.\d+)?)\s+(?:by|among|between)\s+(\d+)(?:\s+people)?$""", RegexOption.IGNORE_CASE)
        val gstCalc = Regex("""^(\d+(?:\.\d+)?)\s*(?:%|percent)\s+gst\s+on\s+([\d,]+(?:\.\d+)?)$""", RegexOption.IGNORE_CASE)
        val discountCalc = Regex("""^(\d+(?:\.\d+)?)\s*(?:%|percent)\s+(?:discount|off)\s+(?:on\s+)?([\d,]+(?:\.\d+)?)$""", RegexOption.IGNORE_CASE)

        val cityZones = mapOf(
            "london" to "Europe/London",
            "new york" to "America/New_York",
            "nyc" to "America/New_York",
            "tokyo" to "Asia/Tokyo",
            "dubai" to "Asia/Dubai",
            "singapore" to "Asia/Singapore",
            "sydney" to "Australia/Sydney",
            "paris" to "Europe/Paris",
            "berlin" to "Europe/Berlin",
            "san francisco" to "America/Los_Angeles",
            "los angeles" to "America/Los_Angeles",
            "seattle" to "America/Los_Angeles",
            "chicago" to "America/Chicago",
            "toronto" to "America/Toronto",
            "india" to "Asia/Kolkata",
            "hyderabad" to "Asia/Kolkata",
            "bangalore" to "Asia/Kolkata",
            "mumbai" to "Asia/Kolkata",
            "delhi" to "Asia/Kolkata",
        )
    }
}

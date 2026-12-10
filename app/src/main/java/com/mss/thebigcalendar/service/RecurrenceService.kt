package com.mss.thebigcalendar.service

import com.mss.thebigcalendar.data.model.Activity
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters

/**
 * Strict parser and builder for synthetic recurring instance IDs.
 * Synthetic IDs always end with `_yyyy-MM-dd` or `_yyyy-MM-dd_HH:mm`, avoiding false
 * positives on regular or Google Calendar IDs that naturally contain underscores.
 */
object RecurrenceIdParser {
    private val INSTANCE_ID_REGEX = Regex("^(.+)_(\\d{4}-\\d{2}-\\d{2})(?:_(\\d{2}:\\d{2}))?$")
    private val TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    data class ParsedInstanceId(
        val baseId: String,
        val date: String,
        val time: String?
    )

    fun parse(activityId: String): ParsedInstanceId? {
        val match = INSTANCE_ID_REGEX.matchEntire(activityId) ?: return null
        return ParsedInstanceId(
            baseId = match.groupValues[1],
            date = match.groupValues[2],
            time = match.groupValues[3].takeIf { it.isNotEmpty() }
        )
    }

    fun isRecurringInstanceId(activityId: String): Boolean = INSTANCE_ID_REGEX.matches(activityId)

    fun extractBaseId(activityId: String): String = parse(activityId)?.baseId ?: activityId

    fun buildInstanceId(baseId: String, date: String, time: LocalTime? = null): String {
        return if (time != null) {
            "${baseId}_${date}_${time.format(TIME_FORMATTER)}"
        } else {
            "${baseId}_${date}"
        }
    }
}

/**
 * Service responsible for generating, normalizing, and querying recurring activity instances.
 */
class RecurrenceService {

    /**
     * Generates all recurring instances of [baseActivity] within [[startDate], [endDate]].
     */
    fun generateRecurringInstances(
        baseActivity: Activity,
        startDate: LocalDate,
        endDate: LocalDate
    ): List<Activity> {
        val rawRule = baseActivity.recurrenceRule ?: return listOf(baseActivity)
        val recurrenceRule = rawRule.trim().removePrefix("RRULE:")

        if (recurrenceRule.isEmpty() || recurrenceRule == "NONE") {
            return listOf(baseActivity)
        }

        val instances = mutableListOf<Activity>()
        val baseDate = try {
            LocalDate.parse(baseActivity.date)
        } catch (_: Exception) {
            return emptyList()
        }

        when (recurrenceRule) {
            "HOURLY" -> generateCustomHourlyInstancesWithCount(baseActivity, baseDate, startDate, endDate, 1, null, instances)
            "DAILY" -> generateDailyInstances(baseActivity, baseDate, startDate, endDate, instances)
            "WEEKLY" -> generateWeeklyInstances(baseActivity, baseDate, startDate, endDate, instances)
            "MONTHLY" -> generateMonthlyInstances(baseActivity, baseDate, startDate, endDate, instances)
            "YEARLY" -> generateYearlyInstances(baseActivity, baseDate, startDate, endDate, instances)
            else -> parseCustomRecurrenceRule(baseActivity, recurrenceRule, baseDate, startDate, endDate, instances)
        }

        return instances
    }

    private fun generateDailyInstances(
        baseActivity: Activity,
        baseDate: LocalDate,
        startDate: LocalDate,
        endDate: LocalDate,
        instances: MutableList<Activity>
    ) {
        var currentDate = baseDate.plusDays(1)
        while (!currentDate.isAfter(endDate)) {
            if (!currentDate.isBefore(startDate) && !baseActivity.excludedDates.contains(currentDate.toString())) {
                instances.add(createRecurringInstance(baseActivity, currentDate))
            }
            currentDate = currentDate.plusDays(1)
        }
    }

    private fun generateWeeklyInstances(
        baseActivity: Activity,
        baseDate: LocalDate,
        startDate: LocalDate,
        endDate: LocalDate,
        instances: MutableList<Activity>
    ) {
        var currentDate = baseDate.plusWeeks(1)
        while (!currentDate.isAfter(endDate)) {
            if (!currentDate.isBefore(startDate) && !baseActivity.excludedDates.contains(currentDate.toString())) {
                instances.add(createRecurringInstance(baseActivity, currentDate))
            }
            currentDate = currentDate.plusWeeks(1)
        }
    }

    private fun generateMonthlyInstances(
        baseActivity: Activity,
        baseDate: LocalDate,
        startDate: LocalDate,
        endDate: LocalDate,
        instances: MutableList<Activity>
    ) {
        var monthsOffset = 1L
        while (true) {
            val monthAnchor = baseDate.plusMonths(monthsOffset)
            val targetDay = minOf(baseDate.dayOfMonth, monthAnchor.lengthOfMonth())
            val adjustedDate = monthAnchor.withDayOfMonth(targetDay)
            if (adjustedDate.isAfter(endDate)) break

            if (!adjustedDate.isBefore(startDate) && !baseActivity.excludedDates.contains(adjustedDate.toString())) {
                instances.add(createRecurringInstance(baseActivity, adjustedDate))
            }
            monthsOffset++
        }
    }

    private fun generateYearlyInstances(
        baseActivity: Activity,
        baseDate: LocalDate,
        startDate: LocalDate,
        endDate: LocalDate,
        instances: MutableList<Activity>
    ) {
        var yearsOffset = 1L
        while (true) {
            val yearAnchor = baseDate.plusYears(yearsOffset)
            val targetDay = minOf(baseDate.dayOfMonth, yearAnchor.lengthOfMonth())
            val adjustedDate = yearAnchor.withDayOfMonth(targetDay)
            if (adjustedDate.isAfter(endDate)) break

            if (!adjustedDate.isBefore(startDate) && !baseActivity.excludedDates.contains(adjustedDate.toString())) {
                instances.add(createRecurringInstance(baseActivity, adjustedDate))
            }
            yearsOffset++
        }
    }

    /**
     * Parses custom RFC 5545 / app recurrence rules such as `FREQ=DAILY;INTERVAL=2;UNTIL=2026-12-31`.
     */
    private fun parseCustomRecurrenceRule(
        baseActivity: Activity,
        rule: String,
        baseDate: LocalDate,
        startDate: LocalDate,
        endDate: LocalDate,
        instances: MutableList<Activity>
    ) {
        try {
            val cleanRule = rule.trim().removePrefix("RRULE:")
            val parts = cleanRule.split(";")
            val freq = parts.find { it.startsWith("FREQ=", ignoreCase = true) }?.substringAfter("=")?.uppercase() ?: "DAILY"
            val interval = parts.find { it.startsWith("INTERVAL=", ignoreCase = true) }?.substringAfter("=")?.toIntOrNull()?.coerceAtLeast(1) ?: 1
            val until = parts.find { it.startsWith("UNTIL=", ignoreCase = true) }?.substringAfter("=")?.let {
                try {
                    when {
                        it.contains("/") -> LocalDate.parse(it, DateTimeFormatter.ofPattern("dd/MM/yyyy"))
                        it.length >= 8 && !it.contains("-") -> LocalDate.parse(it.substring(0, 8), DateTimeFormatter.BASIC_ISO_DATE)
                        else -> LocalDate.parse(it)
                    }
                } catch (_: Exception) {
                    null
                }
            }
            val count = parts.find { it.startsWith("COUNT=", ignoreCase = true) }?.substringAfter("=")?.toIntOrNull()
            val byDay = parts.find { it.startsWith("BYDAY=", ignoreCase = true) }?.substringAfter("=")?.uppercase()

            val actualEndDate = if (until != null && until.isBefore(endDate)) until else endDate

            when (freq) {
                "HOURLY" -> generateCustomHourlyInstancesWithCount(baseActivity, baseDate, startDate, actualEndDate, interval, count, instances)
                "DAILY" -> generateCustomDailyInstancesWithCount(baseActivity, baseDate, startDate, actualEndDate, interval, count, instances)
                "WEEKLY" -> generateCustomWeeklyInstancesWithCount(baseActivity, baseDate, startDate, actualEndDate, interval, count, byDay, instances)
                "MONTHLY" -> generateCustomMonthlyInstancesWithCount(baseActivity, baseDate, startDate, actualEndDate, interval, count, instances)
                "YEARLY" -> generateCustomYearlyInstancesWithCount(baseActivity, baseDate, startDate, actualEndDate, interval, count, instances)
            }
        } catch (_: Exception) {
        }
    }

    private fun generateCustomHourlyInstancesWithCount(
        baseActivity: Activity,
        baseDate: LocalDate,
        startDate: LocalDate,
        endDate: LocalDate,
        interval: Int,
        count: Int?,
        instances: MutableList<Activity>
    ) {
        val step = interval.coerceAtLeast(1)
        val baseTime = baseActivity.startTime ?: LocalTime.of(0, 0)
        var currentDateTime = baseDate.atTime(baseTime).plusHours(step.toLong())
        var occurrenceCount = 1

        while (!currentDateTime.toLocalDate().isAfter(endDate) && (count == null || occurrenceCount < count)) {
            val currentDate = currentDateTime.toLocalDate()
            val currentTime = currentDateTime.toLocalTime()
            occurrenceCount++

            val instanceId = RecurrenceIdParser.buildInstanceId(baseActivity.id, currentDate.toString(), currentTime)
            val isExcluded = baseActivity.excludedInstances.contains(instanceId)

            if (!currentDate.isBefore(startDate) && !isExcluded) {
                instances.add(createRecurringInstanceWithTime(baseActivity, currentDate, currentTime))
            }

            currentDateTime = currentDateTime.plusHours(step.toLong())
        }
    }

    private fun generateCustomDailyInstancesWithCount(
        baseActivity: Activity,
        baseDate: LocalDate,
        startDate: LocalDate,
        endDate: LocalDate,
        interval: Int,
        count: Int?,
        instances: MutableList<Activity>
    ) {
        val step = interval.coerceAtLeast(1)
        var currentDate = baseDate.plusDays(step.toLong())
        var occurrenceCount = 1

        while (!currentDate.isAfter(endDate) && (count == null || occurrenceCount < count)) {
            occurrenceCount++

            if (!currentDate.isBefore(startDate) && !baseActivity.excludedDates.contains(currentDate.toString())) {
                instances.add(createRecurringInstance(baseActivity, currentDate))
            }
            currentDate = currentDate.plusDays(step.toLong())
        }
    }

    private fun generateCustomWeeklyInstancesWithCount(
        baseActivity: Activity,
        baseDate: LocalDate,
        startDate: LocalDate,
        endDate: LocalDate,
        interval: Int,
        count: Int?,
        byDay: String?,
        instances: MutableList<Activity>
    ) {
        val step = interval.coerceAtLeast(1)

        if (byDay.isNullOrEmpty()) {
            var currentDate = baseDate.plusWeeks(step.toLong())
            var occurrenceCount = 1

            while (!currentDate.isAfter(endDate) && (count == null || occurrenceCount < count)) {
                occurrenceCount++
                if (!currentDate.isBefore(startDate) && !baseActivity.excludedDates.contains(currentDate.toString())) {
                    instances.add(createRecurringInstance(baseActivity, currentDate))
                }
                currentDate = currentDate.plusWeeks(step.toLong())
            }
            return
        }

        val targetDays = byDay.split(",").mapNotNull { day ->
            when (day.trim()) {
                "SU" -> DayOfWeek.SUNDAY
                "MO" -> DayOfWeek.MONDAY
                "TU" -> DayOfWeek.TUESDAY
                "WE" -> DayOfWeek.WEDNESDAY
                "TH" -> DayOfWeek.THURSDAY
                "FR" -> DayOfWeek.FRIDAY
                "SA" -> DayOfWeek.SATURDAY
                else -> null
            }
        }.distinct().sortedBy { if (it == DayOfWeek.SUNDAY) 0 else it.value }

        if (targetDays.isEmpty()) return

        var occurrenceCount = 1
        // Align to Sunday of baseDate's week so BYDAY stays strictly inside each interval week
        var currentWeekStart = baseDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY))

        while (!currentWeekStart.isAfter(endDate) && (count == null || occurrenceCount < count)) {
            for (dayOfWeek in targetDays) {
                val targetDate = currentWeekStart.with(TemporalAdjusters.nextOrSame(dayOfWeek))

                if (targetDate.isAfter(baseDate) && !targetDate.isAfter(endDate) && (count == null || occurrenceCount < count)) {
                    occurrenceCount++

                    if (!targetDate.isBefore(startDate) && !baseActivity.excludedDates.contains(targetDate.toString())) {
                        instances.add(createRecurringInstance(baseActivity, targetDate))
                    }
                }
            }

            currentWeekStart = currentWeekStart.plusWeeks(step.toLong())
        }
    }

    private fun generateCustomMonthlyInstancesWithCount(
        baseActivity: Activity,
        baseDate: LocalDate,
        startDate: LocalDate,
        endDate: LocalDate,
        interval: Int,
        count: Int?,
        instances: MutableList<Activity>
    ) {
        val step = interval.coerceAtLeast(1)
        var monthsOffset = step.toLong()
        var occurrenceCount = 1

        while (count == null || occurrenceCount < count) {
            val monthAnchor = baseDate.plusMonths(monthsOffset)
            val targetDay = minOf(baseDate.dayOfMonth, monthAnchor.lengthOfMonth())
            val adjustedDate = monthAnchor.withDayOfMonth(targetDay)
            if (adjustedDate.isAfter(endDate)) break

            occurrenceCount++
            if (!adjustedDate.isBefore(startDate) && !baseActivity.excludedDates.contains(adjustedDate.toString())) {
                instances.add(createRecurringInstance(baseActivity, adjustedDate))
            }
            monthsOffset += step.toLong()
        }
    }

    private fun generateCustomYearlyInstancesWithCount(
        baseActivity: Activity,
        baseDate: LocalDate,
        startDate: LocalDate,
        endDate: LocalDate,
        interval: Int,
        count: Int?,
        instances: MutableList<Activity>
    ) {
        val step = interval.coerceAtLeast(1)
        var yearsOffset = step.toLong()
        var occurrenceCount = 1

        while (count == null || occurrenceCount < count) {
            val yearAnchor = baseDate.plusYears(yearsOffset)
            val targetDay = minOf(baseDate.dayOfMonth, yearAnchor.lengthOfMonth())
            val adjustedDate = yearAnchor.withDayOfMonth(targetDay)
            if (adjustedDate.isAfter(endDate)) break

            occurrenceCount++
            if (!adjustedDate.isBefore(startDate) && !baseActivity.excludedDates.contains(adjustedDate.toString())) {
                instances.add(createRecurringInstance(baseActivity, adjustedDate))
            }
            yearsOffset += step.toLong()
        }
    }

    private fun createRecurringInstance(baseActivity: Activity, date: LocalDate): Activity {
        return baseActivity.copy(
            id = RecurrenceIdParser.buildInstanceId(baseActivity.id, date.toString()),
            date = date.toString()
        )
    }

    private fun createRecurringInstanceWithTime(baseActivity: Activity, date: LocalDate, time: LocalTime): Activity {
        return baseActivity.copy(
            id = RecurrenceIdParser.buildInstanceId(baseActivity.id, date.toString(), time),
            title = baseActivity.title,
            date = date.toString(),
            startTime = time
        )
    }

    fun convertRepetitionOptionToRule(option: String): String {
        return when (option) {
            "NONE" -> ""
            "DAILY" -> "DAILY"
            "WEEKLY" -> "WEEKLY"
            "MONTHLY" -> "MONTHLY"
            "YEARLY" -> "YEARLY"
            else -> ""
        }
    }

    fun isRecurring(activity: Activity): Boolean {
        val rule = activity.recurrenceRule ?: return false
        return rule.isNotEmpty() && rule != "NONE" && rule != "CUSTOM"
    }

    /**
     * Converts an internal recurrence rule into an RFC 5545 RRULE string suitable for Google Calendar API.
     */
    fun toGoogleRRule(rule: String?): String? {
        if (rule.isNullOrBlank() || rule == "NONE" || rule == "CUSTOM") return null
        val trimmed = rule.trim()
        if (trimmed.startsWith("RRULE:", ignoreCase = true)) {
            return trimmed
        }
        val normalized = normalizeRecurrenceRule(trimmed) ?: return null
        return when (normalized) {
            "DAILY" -> "RRULE:FREQ=DAILY"
            "WEEKLY" -> "RRULE:FREQ=WEEKLY"
            "MONTHLY" -> "RRULE:FREQ=MONTHLY"
            "YEARLY" -> "RRULE:FREQ=YEARLY"
            else -> {
                val rfcParts = normalized.split(";").mapNotNull { part ->
                    when {
                        part.startsWith("UNTIL=", ignoreCase = true) -> {
                            val rawDate = part.substringAfter("=")
                            val compactDate = rawDate.replace("-", "")
                            if (compactDate.length == 8) "UNTIL=$compactDate" else null
                        }
                        else -> part
                    }
                }
                "RRULE:${rfcParts.joinToString(";")}"
            }
        }
    }

    /**
     * Returns the next valid, non-excluded occurrence strictly after [fromDate].
     */
    fun getNextOccurrence(activity: Activity, fromDate: LocalDate): LocalDate? {
        val rawRule = activity.recurrenceRule ?: return null
        if (!isRecurring(activity)) return null
        val rule = rawRule.trim().removePrefix("RRULE:")

        val futureEndDate = fromDate.plusYears(5)
        val instances = generateRecurringInstances(activity, fromDate.plusDays(1), futureEndDate)
        return instances
            .mapNotNull {
                try {
                    LocalDate.parse(it.date)
                } catch (_: Exception) {
                    null
                }
            }
            .firstOrNull { date ->
                date.isAfter(fromDate) &&
                    if (rule.startsWith("FREQ=HOURLY", ignoreCase = true) || rule == "HOURLY") {
                        true
                    } else {
                        !activity.excludedDates.contains(date.toString())
                    }
            }
    }

    /**
     * Returns all occurrence dates of [activity] within [[startDate], [endDate]].
     */
    fun getOccurrencesInPeriod(
        activity: Activity,
        startDate: LocalDate,
        endDate: LocalDate
    ): List<LocalDate> {
        val baseDate = try {
            LocalDate.parse(activity.date)
        } catch (_: Exception) {
            return emptyList()
        }

        if (!isRecurring(activity)) {
            return if (baseDate.isBefore(startDate) || baseDate.isAfter(endDate)) {
                emptyList()
            } else {
                listOf(baseDate)
            }
        }

        val occurrences = mutableListOf<LocalDate>()
        if (!baseDate.isBefore(startDate) && !baseDate.isAfter(endDate) && !activity.excludedDates.contains(baseDate.toString())) {
            occurrences.add(baseDate)
        }

        val instances = generateRecurringInstances(activity, startDate, endDate)
        val recurringDates = instances.mapNotNull {
            try {
                LocalDate.parse(it.date)
            } catch (_: Exception) {
                null
            }
        }
        return (occurrences + recurringDates).distinct().sorted()
    }

    /**
     * Normalizes recurrence rules (app shorthands, RFC 5545 RRULEs, or natural language)
     * into the internal representation supported by the app.
     */
    fun normalizeRecurrenceRule(rule: String?): String? {
        if (rule.isNullOrBlank()) return null
        val clean = rule.trim().removePrefix("RRULE:").trim()
        if (clean.equals("NONE", ignoreCase = true) || clean.equals("null", ignoreCase = true)) return null

        val upper = clean.uppercase()
        if (upper == "DAILY" || upper == "WEEKLY" || upper == "MONTHLY" || upper == "YEARLY") {
            return upper
        }
        if (upper == "HOURLY") {
            return "FREQ=HOURLY;INTERVAL=1"
        }

        if (upper.contains("FREQ=")) {
            val parts = clean.split(";").map { it.trim() }
            val freqPart = parts.find { it.startsWith("FREQ=", ignoreCase = true) }?.substringAfter("=")?.uppercase() ?: "DAILY"
            val intervalPart = parts.find { it.startsWith("INTERVAL=", ignoreCase = true) }?.substringAfter("=")?.toIntOrNull()?.coerceAtLeast(1) ?: 1
            val byDayPart = parts.find { it.startsWith("BYDAY=", ignoreCase = true) }?.substringAfter("=")?.uppercase()
            val untilPart = parts.find { it.startsWith("UNTIL=", ignoreCase = true) }?.substringAfter("=")
            val countPart = parts.find { it.startsWith("COUNT=", ignoreCase = true) }?.substringAfter("=")?.toIntOrNull()

            val freq = when (freqPart) {
                "HOURLY" -> "HOURLY"
                "DAILY" -> "DAILY"
                "WEEKLY" -> "WEEKLY"
                "MONTHLY" -> "MONTHLY"
                "YEARLY" -> "YEARLY"
                else -> "DAILY"
            }

            if (intervalPart == 1 && byDayPart.isNullOrEmpty() && untilPart.isNullOrEmpty() && countPart == null) {
                return if (freq == "HOURLY") "FREQ=HOURLY;INTERVAL=1" else freq
            }

            val sb = StringBuilder("FREQ=$freq;INTERVAL=$intervalPart")
            if (!byDayPart.isNullOrEmpty()) {
                sb.append(";BYDAY=$byDayPart")
            }
            if (!untilPart.isNullOrEmpty()) {
                sb.append(";UNTIL=$untilPart")
            }
            if (countPart != null && countPart > 0) {
                sb.append(";COUNT=$countPart")
            }
            return sb.toString()
        }

        val hourMatch = Regex("""(?:a cada|every|de)\s*(\d+)\s*(?:horas?|hours?|h)""", RegexOption.IGNORE_CASE).find(clean)
            ?: Regex("""(\d+)\s*(?:horas?|hours?|h)""", RegexOption.IGNORE_CASE).find(clean)
        if (hourMatch != null) {
            val n = hourMatch.groupValues[1].toIntOrNull() ?: 1
            return "FREQ=HOURLY;INTERVAL=$n"
        }

        val dayMatch = Regex("""(?:a cada|every|de)\s*(\d+)\s*(?:dias?|days?|d)""", RegexOption.IGNORE_CASE).find(clean)
        if (dayMatch != null) {
            val n = dayMatch.groupValues[1].toIntOrNull() ?: 1
            return if (n <= 1) "DAILY" else "FREQ=DAILY;INTERVAL=$n"
        }

        val weekMatch = Regex("""(?:a cada|every|de)\s*(\d+)\s*(?:semanas?|weeks?|sem)""", RegexOption.IGNORE_CASE).find(clean)
        if (weekMatch != null) {
            val n = weekMatch.groupValues[1].toIntOrNull() ?: 1
            return if (n <= 1) "WEEKLY" else "FREQ=WEEKLY;INTERVAL=$n"
        }

        val monthMatch = Regex("""(?:a cada|every|de)\s*(\d+)\s*(?:meses?|months?|mês)""", RegexOption.IGNORE_CASE).find(clean)
        if (monthMatch != null) {
            val n = monthMatch.groupValues[1].toIntOrNull() ?: 1
            return if (n <= 1) "MONTHLY" else "FREQ=MONTHLY;INTERVAL=$n"
        }

        val yearMatch = Regex("""(?:a cada|every|de)\s*(\d+)\s*(?:anos?|years?|a)""", RegexOption.IGNORE_CASE).find(clean)
        if (yearMatch != null) {
            val n = yearMatch.groupValues[1].toIntOrNull() ?: 1
            return if (n <= 1) "YEARLY" else "FREQ=YEARLY;INTERVAL=$n"
        }

        if (Regex("""(?:hora em hora|de hora em hora)""", RegexOption.IGNORE_CASE).containsMatchIn(clean)) {
            return "FREQ=HOURLY;INTERVAL=1"
        }
        if (Regex("""(?:dia sim dia n[aã]o|dia sim, dia n[aã]o)""", RegexOption.IGNORE_CASE).containsMatchIn(clean)) {
            return "FREQ=DAILY;INTERVAL=2"
        }
        if (Regex("""(?:todo dia|todos os dias|diari[aá]ri?o|daily)""", RegexOption.IGNORE_CASE).containsMatchIn(clean)) {
            return "DAILY"
        }
        if (Regex("""(?:toda semana|todas as semanas|semanal|weekly)""", RegexOption.IGNORE_CASE).containsMatchIn(clean)) {
            return "WEEKLY"
        }
        if (Regex("""(?:todo m[eê]s|todos os meses|mensal|monthly)""", RegexOption.IGNORE_CASE).containsMatchIn(clean)) {
            return "MONTHLY"
        }
        if (Regex("""(?:todo ano|todos os anos|anual|yearly|annual)""", RegexOption.IGNORE_CASE).containsMatchIn(clean)) {
            return "YEARLY"
        }

        return null
    }

    /**
     * Formats a recurrence rule into a human-readable description.
     */
    fun formatRecurrenceRuleForDisplay(rule: String?): String {
        if (rule.isNullOrBlank() || rule == "NONE") return ""
        val clean = rule.trim().removePrefix("RRULE:")
        return when (clean) {
            "DAILY" -> "Repete todos os dias"
            "WEEKLY" -> "Repete toda semana"
            "MONTHLY" -> "Repete todo mês"
            "YEARLY" -> "Repete todo ano"
            else -> {
                if (clean.startsWith("FREQ=")) {
                    val parts = clean.split(";")
                    val freq = parts.find { it.startsWith("FREQ=") }?.substringAfter("=") ?: "DAILY"
                    val interval = parts.find { it.startsWith("INTERVAL=") }?.substringAfter("=")?.toIntOrNull() ?: 1
                    val until = parts.find { it.startsWith("UNTIL=") }?.substringAfter("=")
                    val count = parts.find { it.startsWith("COUNT=") }?.substringAfter("=")?.toIntOrNull()

                    val baseText = when (freq) {
                        "HOURLY" -> if (interval == 1) "Repete a cada hora" else "Repete a cada $interval horas"
                        "DAILY" -> if (interval == 1) "Repete todos os dias" else "Repete a cada $interval dias"
                        "WEEKLY" -> if (interval == 1) "Repete toda semana" else "Repete a cada $interval semanas"
                        "MONTHLY" -> if (interval == 1) "Repete todo mês" else "Repete a cada $interval meses"
                        "YEARLY" -> if (interval == 1) "Repete todo ano" else "Repete a cada $interval anos"
                        else -> "Repete a cada $interval dias"
                    }

                    val suffix = when {
                        !until.isNullOrEmpty() -> " (até $until)"
                        count != null && count > 0 -> " ($count vezes)"
                        else -> ""
                    }

                    "$baseText$suffix"
                } else {
                    clean
                }
            }
        }
    }
}

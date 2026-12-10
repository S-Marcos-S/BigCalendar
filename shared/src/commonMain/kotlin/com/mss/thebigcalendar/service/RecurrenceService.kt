package com.mss.thebigcalendar.service

import com.mss.thebigcalendar.data.model.Activity
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters

/**
 * Multiplatform recurrence engine shared across targets.
 */
class RecurrenceService {

    /**
     * Generates all recurring instances of [baseActivity] within [[startDate], [endDate]].
     * Does not include the base occurrence itself (handled separately by calendar views).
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
        val baseDate = LocalDate.parse(baseActivity.date)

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
                    if (it.contains("/")) LocalDate.parse(it, DateTimeFormatter.ofPattern("dd/MM/yyyy"))
                    else if (it.length >= 8 && !it.contains("-")) LocalDate.parse(it.substring(0, 8), DateTimeFormatter.BASIC_ISO_DATE)
                    else LocalDate.parse(it)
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

            val timeString = currentTime.format(DateTimeFormatter.ofPattern("HH:mm"))
            val instanceId = "${baseActivity.id}_${currentDate}_${timeString}"
            if (!currentDate.isBefore(startDate) && !baseActivity.excludedInstances.contains(instanceId)) {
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
        // Align to Sunday of the baseDate's week so BYDAY stays within the proper interval week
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

    private fun createRecurringInstanceWithTime(baseActivity: Activity, date: LocalDate, time: LocalTime): Activity {
        val timeString = time.format(DateTimeFormatter.ofPattern("HH:mm"))
        return baseActivity.copy(
            id = "${baseActivity.id}_${date}_${timeString}",
            date = date.toString(),
            startTime = time
        )
    }

    private fun createRecurringInstance(baseActivity: Activity, date: LocalDate): Activity {
        return baseActivity.copy(
            id = "${baseActivity.id}_${date}",
            date = date.toString()
        )
    }

    private fun parseIntervalFromRule(rule: String): Int {
        return try {
            val intervalMatch = Regex("INTERVAL=(\\d+)").find(rule)
            intervalMatch?.groupValues?.get(1)?.toInt()?.coerceAtLeast(1) ?: 1
        } catch (_: Exception) {
            1
        }
    }

    fun isRecurring(activity: Activity): Boolean {
        val rule = activity.recurrenceRule ?: return false
        return rule.isNotEmpty() && rule != "NONE"
    }
}

package com.mss.thebigcalendar.data.model

import androidx.compose.ui.graphics.toArgb
import java.time.LocalDate
import java.time.Year
import java.util.UUID

internal const val JSON_IMPORTED_LOCATION_PREFIX = "JSON_IMPORTED_"

/**
 * Schedule item parsed from an imported JSON calendar file.
 */
data class JsonSchedule(
    val name: String,
    val date: String, // MM-dd format (e.g., "01-20")
    val summary: String? = null,
    val wikipediaLink: String? = null
)

/**
 * Root wrapper structure for JSON schedule payloads.
 */
data class JsonScheduleData(
    val title: String,
    val color: String,
    val schedules: List<JsonSchedule>
)

/**
 * Converts a [JsonSchedule] into a local-only [Activity] tagged with [JSON_IMPORTED_LOCATION_PREFIX].
 */
fun JsonSchedule.toActivity(
    year: Int,
    calendarTitle: String,
    calendarColor: androidx.compose.ui.graphics.Color
): Activity {
    val dateParts = date.split("-")
    val month = dateParts[0].toInt()
    val day = dateParts[1].toInt()
    // Ensure leap-day entries (02-29) always parse cleanly even in non-leap import years.
    val effectiveYear = if (month == 2 && day == 29 && !Year.isLeap(year.toLong())) 2024 else year
    val scheduleDate = LocalDate.of(effectiveYear, month, day)

    return Activity(
        id = UUID.randomUUID().toString(),
        title = name,
        description = summary ?: "",
        date = scheduleDate.toString(),
        startTime = null,
        endTime = null,
        isAllDay = true,
        categoryColor = String.format("#%08X", calendarColor.toArgb()),
        activityType = ActivityType.EVENT,
        recurrenceRule = null,
        notificationSettings = NotificationSettings(),
        isCompleted = false,
        visibility = VisibilityLevel.MEDIUM,
        showInCalendar = true,
        isFromGoogle = false,
        excludedDates = emptyList(),
        // Mark as imported JSON item so sync layers keep it exclusively in Big Calendar.
        location = "${JSON_IMPORTED_LOCATION_PREFIX}${calendarTitle}",
        wikipediaLink = wikipediaLink
    )
}

internal fun parseCategoryColorArgb(colorHex: String?): Int? {
    if (colorHex.isNullOrBlank()) return null
    val hex = colorHex.trim().removePrefix("#")
    val parsed = hex.toLongOrNull(16) ?: return null
    return when (hex.length) {
        6 -> (0xFF000000L or parsed).toInt()
        8 -> parsed.toInt()
        else -> null
    }
}

/**
 * Returns true if [activity] is an imported JSON item belonging to [calendar].
 * Prefers exact title-tag matching and only falls back to color matching for legacy untagged entries
 * or when no other registered calendar claims the activity's title tag.
 */
internal fun belongsToJsonCalendar(
    activity: Activity,
    calendar: JsonCalendar,
    allCalendars: List<JsonCalendar>
): Boolean {
    val location = activity.location ?: return false
    if (!location.startsWith(JSON_IMPORTED_LOCATION_PREFIX)) return false

    val expectedLocation = "$JSON_IMPORTED_LOCATION_PREFIX${calendar.title}"
    if (location == expectedLocation) return true

    val hasDistinctTitleTag = location.length > JSON_IMPORTED_LOCATION_PREFIX.length
    if (hasDistinctTitleTag && allCalendars.any { other ->
            other.id != calendar.id && location == "$JSON_IMPORTED_LOCATION_PREFIX${other.title}"
        }
    ) {
        return false
    }

    val calendarArgb = calendar.color.toArgb()
    val activityArgb = parseCategoryColorArgb(activity.categoryColor)
    if (activityArgb != null) {
        return activityArgb == calendarArgb
    }

    val calendarColorString = String.format("#%08X", calendarArgb)
    return activity.categoryColor.equals(calendarColorString, ignoreCase = true)
}

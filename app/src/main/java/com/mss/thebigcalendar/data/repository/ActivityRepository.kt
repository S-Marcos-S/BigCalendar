package com.mss.thebigcalendar.data.repository

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.dataStore
import com.mss.thebigcalendar.data.model.Activity
import com.mss.thebigcalendar.data.model.ActivityType
import com.mss.thebigcalendar.data.model.NotificationSettings
import com.mss.thebigcalendar.data.model.NotificationType
import com.mss.thebigcalendar.data.model.VisibilityLevel
import com.mss.thebigcalendar.data.model.proto.Activities
import com.mss.thebigcalendar.data.model.proto.ActivityProto
import com.mss.thebigcalendar.data.model.proto.ActivityTypeProto
import com.mss.thebigcalendar.data.model.proto.NotificationSettingsProto
import com.mss.thebigcalendar.service.RecurrenceService
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth

private val Context.activitiesDataStore: DataStore<Activities> by dataStore(
    fileName = "activities.pb",
    serializer = ActivitySerializer
)

class ActivityRepository(private val context: Context) {

    private val recurrenceService = RecurrenceService()

    val activities: Flow<List<Activity>> = context.activitiesDataStore.data
        .map { activitiesProto ->
            activitiesProto.activitiesList.map { proto ->
                proto.toActivity()
            }
        }

    /**
     * Loads activities relevant for [yearMonth], including birthdays, imported JSON items,
     * and recurring activities with occurrences in that month.
     */
    fun getActivitiesForMonth(yearMonth: YearMonth): Flow<List<Activity>> {
        return context.activitiesDataStore.data
            .map { activitiesProto ->
                val allActivities = activitiesProto.activitiesList.map { proto ->
                    proto.toActivity()
                }

                allActivities.filter { activity ->
                    try {
                        val activityDate = LocalDate.parse(activity.date)
                        val isInMonth = activityDate.year == yearMonth.year &&
                            activityDate.month == yearMonth.month

                        val isSpecialOrJsonInMonth = if (activity.activityType == ActivityType.BIRTHDAY ||
                            activity.location?.startsWith("JSON_IMPORTED_") == true
                        ) {
                            activityDate.month == yearMonth.month
                        } else {
                            isInMonth
                        }

                        val hasRecurringInstances = if (recurrenceService.isRecurring(activity)) {
                            hasRecurringInstancesInMonth(activity, yearMonth)
                        } else {
                            false
                        }

                        isSpecialOrJsonInMonth || hasRecurringInstances
                    } catch (e: Exception) {
                        Log.e("ActivityRepository", "Error processing activity: ${activity.title}", e)
                        false
                    }
                }
            }
    }

    /**
     * Checks whether a recurring [activity] has at least one occurrence inside [yearMonth].
     */
    private fun hasRecurringInstancesInMonth(activity: Activity, yearMonth: YearMonth): Boolean {
        return try {
            val startDate = LocalDate.parse(activity.date)
            val monthStart = yearMonth.atDay(1)
            val monthEnd = yearMonth.atEndOfMonth()

            if (startDate.isAfter(monthEnd)) {
                return false
            }

            val cleanRule = activity.recurrenceRule?.trim()?.removePrefix("RRULE:") ?: return false

            when {
                cleanRule == "HOURLY" || cleanRule.startsWith("FREQ=HOURLY", ignoreCase = true) -> {
                    recurrenceService.generateRecurringInstances(activity, monthStart, monthEnd).isNotEmpty()
                }
                cleanRule == "DAILY" || cleanRule.startsWith("FREQ=DAILY", ignoreCase = true) -> {
                    recurrenceService.generateRecurringInstances(activity, monthStart, monthEnd).isNotEmpty()
                }
                cleanRule == "WEEKLY" || cleanRule.startsWith("FREQ=WEEKLY", ignoreCase = true) -> {
                    recurrenceService.generateRecurringInstances(activity, monthStart, monthEnd).isNotEmpty()
                }
                cleanRule == "MONTHLY" -> {
                    val targetDay = minOf(startDate.dayOfMonth, yearMonth.lengthOfMonth())
                    val occurrenceDateThisMonth = yearMonth.atDay(targetDay)
                    !occurrenceDateThisMonth.isBefore(startDate) && !occurrenceDateThisMonth.isAfter(monthEnd)
                }
                cleanRule == "YEARLY" -> {
                    startDate.month == yearMonth.month
                }
                cleanRule.contains("FREQ=", ignoreCase = true) -> {
                    recurrenceService.generateRecurringInstances(activity, monthStart, monthEnd).isNotEmpty()
                }
                else -> false
            }
        } catch (e: Exception) {
            Log.e("ActivityRepository", "Error checking recurring activity: ${activity.title}", e)
            false
        }
    }

    /**
     * Loads activities falling within [[startDate], [endDate]].
     * Handles birthdays across arbitrary year ranges and leap-day (Feb 29) birthdays safely.
     */
    fun getActivitiesForPeriod(startDate: LocalDate, endDate: LocalDate): Flow<List<Activity>> {
        return context.activitiesDataStore.data
            .map { activitiesProto ->
                activitiesProto.activitiesList.map { proto ->
                    proto.toActivity()
                }.filter { activity ->
                    try {
                        val activityDate = LocalDate.parse(activity.date)
                        val isInPeriod = !activityDate.isBefore(startDate) && !activityDate.isAfter(endDate)

                        if (activity.activityType == ActivityType.BIRTHDAY) {
                            (startDate.year..endDate.year).any { year ->
                                val monthLength = activityDate.month.length(java.time.Year.isLeap(year.toLong()))
                                val day = minOf(activityDate.dayOfMonth, monthLength)
                                val birthdayInYear = LocalDate.of(year, activityDate.month, day)
                                !birthdayInYear.isBefore(startDate) && !birthdayInYear.isAfter(endDate)
                            }
                        } else {
                            isInPeriod
                        }
                    } catch (_: Exception) {
                        false
                    }
                }
            }
    }

    suspend fun saveActivity(activity: Activity) {
        context.activitiesDataStore.updateData { currentActivities ->
            val existingIndex = currentActivities.activitiesList.indexOfFirst { it.id == activity.id }
            val proto = activity.toProto()
            val newActivities = currentActivities.toBuilder()
            if (existingIndex != -1) {
                newActivities.setActivities(existingIndex, proto)
            } else {
                newActivities.addActivities(proto)
            }
            newActivities.build()
        }
    }

    suspend fun saveAllActivities(activities: List<Activity>) {
        context.activitiesDataStore.updateData { currentActivities ->
            val newActivities = currentActivities.toBuilder()
            activities.forEach { activity ->
                val existingIndex = newActivities.activitiesList.indexOfFirst { it.id == activity.id }
                val proto = activity.toProto()
                if (existingIndex != -1) {
                    newActivities.setActivities(existingIndex, proto)
                } else {
                    newActivities.addActivities(proto)
                }
            }
            newActivities.build()
        }
    }

    suspend fun deleteActivity(activityId: String) {
        context.activitiesDataStore.updateData { currentActivities ->
            val newActivities = currentActivities.toBuilder()
            val indexToDelete = currentActivities.activitiesList.indexOfFirst { it.id == activityId }
            if (indexToDelete != -1) {
                newActivities.removeActivities(indexToDelete)
            }
            newActivities.build()
        }
    }

    suspend fun deleteAllActivitiesFromGoogle() {
        context.activitiesDataStore.updateData { currentActivities ->
            val newActivities = currentActivities.toBuilder()
            val activitiesToKeep = currentActivities.activitiesList.filter { !it.isFromGoogle }
            newActivities.clearActivities()
            newActivities.addAllActivities(activitiesToKeep)
            newActivities.build()
        }
    }

    suspend fun clearAllActivities() {
        context.activitiesDataStore.updateData { currentActivities ->
            currentActivities.toBuilder().clearActivities().build()
        }
    }

    /**
     * Atomically replaces all stored activities in a single DataStore transaction.
     */
    suspend fun replaceAllActivities(activities: List<Activity>) {
        context.activitiesDataStore.updateData { currentActivities ->
            val builder = currentActivities.toBuilder().clearActivities()
            activities.forEach { activity ->
                builder.addActivities(activity.toProto())
            }
            builder.build()
        }
    }

    /**
     * Removes imported JSON activities belonging to [calendarTitle] and [calendarColor].
     */
    suspend fun deleteJsonActivitiesByCalendar(calendarTitle: String, calendarColor: String) {
        context.activitiesDataStore.updateData { currentActivities ->
            val newActivities = currentActivities.toBuilder()
            val expectedLocation = "JSON_IMPORTED_$calendarTitle"
            val activitiesToKeep = currentActivities.activitiesList.filter { activity ->
                val isJsonImported = activity.location?.startsWith("JSON_IMPORTED_") == true
                val matchesTitle = activity.location == expectedLocation
                val matchesLegacyColorOnly = activity.location == "JSON_IMPORTED_" && activity.categoryColor == calendarColor
                !isJsonImported || (!matchesTitle && !matchesLegacyColorOnly)
            }
            newActivities.clearActivities()
            newActivities.addAllActivities(activitiesToKeep)
            newActivities.build()
        }
    }

    // --- Mappers ---

    private fun Activity.toProto(): ActivityProto {
        return ActivityProto.newBuilder()
            .setId(this.id)
            .setTitle(this.title)
            .setDescription(this.description ?: "")
            .setDate(this.date)
            .setStartTime(this.startTime?.toString() ?: "")
            .setEndTime(this.endTime?.toString() ?: "")
            .setIsAllDay(this.isAllDay)
            .setLocation(this.location ?: "")
            .setCategoryColor(this.categoryColor)
            .setActivityType(this.activityType.toProto())
            .setRecurrenceRule(this.recurrenceRule ?: "")
            .setIsCompleted(this.isCompleted)
            .setIsFromGoogle(this.isFromGoogle)
            .setVisibility(this.visibility.name)
            .setShowInCalendar(this.showInCalendar)
            .setNotificationSettings(this.notificationSettings.toProto())
            .addAllExcludedDates(this.excludedDates)
            .addAllExcludedInstances(this.excludedInstances)
            .setWikipediaLink(this.wikipediaLink ?: "")
            .setRollover(this.rollover)
            .setLastModified(this.lastModified)
            .build()
    }

    private fun ActivityProto.toActivity(): Activity {
        val parsedStartTime = this.startTime.takeIf { it.isNotEmpty() }?.let {
            try {
                LocalTime.parse(it)
            } catch (_: Exception) {
                null
            }
        }
        val parsedEndTime = this.endTime.takeIf { it.isNotEmpty() }?.let {
            try {
                LocalTime.parse(it)
            } catch (_: Exception) {
                null
            }
        }
        return Activity(
            id = this.id,
            title = this.title,
            description = this.description.takeIf { it.isNotEmpty() },
            date = this.date,
            startTime = parsedStartTime,
            endTime = parsedEndTime,
            isAllDay = this.isAllDay,
            location = this.location.takeIf { it.isNotEmpty() },
            categoryColor = this.categoryColor,
            activityType = this.activityType.toActivityType(),
            recurrenceRule = this.recurrenceRule.takeIf { it.isNotEmpty() },
            notificationSettings = this.notificationSettings.toNotificationSettings(),
            isCompleted = this.isCompleted,
            isFromGoogle = this.isFromGoogle,
            visibility = try {
                VisibilityLevel.valueOf(this.visibility)
            } catch (_: Exception) {
                VisibilityLevel.LOW
            },
            showInCalendar = this.showInCalendar,
            excludedDates = this.excludedDatesList.toList(),
            excludedInstances = this.excludedInstancesList.toList(),
            wikipediaLink = this.wikipediaLink.takeIf { it.isNotEmpty() },
            rollover = this.rollover,
            lastModified = this.lastModified
        )
    }

    private fun ActivityType.toProto(): ActivityTypeProto {
        return when (this) {
            ActivityType.EVENT -> ActivityTypeProto.EVENT
            ActivityType.TASK -> ActivityTypeProto.TASK
            ActivityType.BIRTHDAY -> ActivityTypeProto.BIRTHDAY
            ActivityType.NOTE -> ActivityTypeProto.NOTE
            ActivityType.COMMEMORATIVE -> ActivityTypeProto.EVENT
        }
    }

    private fun ActivityTypeProto.toActivityType(): ActivityType {
        return when (this) {
            ActivityTypeProto.EVENT -> ActivityType.EVENT
            ActivityTypeProto.TASK -> ActivityType.TASK
            ActivityTypeProto.NOTE -> ActivityType.NOTE
            ActivityTypeProto.BIRTHDAY -> ActivityType.BIRTHDAY
            else -> ActivityType.EVENT
        }
    }

    private fun NotificationSettings.toProto(): NotificationSettingsProto {
        return NotificationSettingsProto.newBuilder()
            .setIsEnabled(this.isEnabled)
            .setNotificationTime(this.notificationTime?.toString() ?: "")
            .setNotificationType(this.notificationType.name)
            .setCustomMinutesBefore(this.customMinutesBefore ?: 0)
            .build()
    }

    private fun NotificationSettingsProto.toNotificationSettings(): NotificationSettings {
        val notificationType = try {
            NotificationType.valueOf(this.notificationType)
        } catch (_: Exception) {
            NotificationType.FIFTEEN_MINUTES_BEFORE
        }

        val notificationTime = this.notificationTime.takeIf { it.isNotEmpty() }?.let {
            try {
                LocalTime.parse(it)
            } catch (_: Exception) {
                null
            }
        }

        return NotificationSettings(
            isEnabled = this.isEnabled,
            notificationTime = notificationTime,
            notificationType = notificationType,
            customMinutesBefore = if (this.customMinutesBefore > 0) this.customMinutesBefore else null
        )
    }
}

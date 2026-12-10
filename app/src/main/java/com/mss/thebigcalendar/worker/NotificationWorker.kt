package com.mss.thebigcalendar.worker

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.mss.thebigcalendar.data.model.Activity
import com.mss.thebigcalendar.data.model.NotificationType
import com.mss.thebigcalendar.data.repository.ActivityRepository
import com.mss.thebigcalendar.service.NotificationService
import com.mss.thebigcalendar.service.RecurrenceIdParser
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * Backup worker for pending notifications when AlarmManager delivery is delayed.
 */
class NotificationWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    companion object {
        private const val TAG = "NotificationWorker"
        const val WORK_NAME = "notification_worker"
        private val notificationLock = Any()
    }

    override suspend fun doWork(): Result {
        return try {
            Log.d(TAG, "NotificationWorker running")

            val activityRepository = ActivityRepository(applicationContext)
            val notificationService = NotificationService(applicationContext)

            val activities = activityRepository.activities.first()
            val currentTime = System.currentTimeMillis()
            var notificationsSent = 0

            activities.forEach { activity ->
                if (activity.notificationSettings.isEnabled &&
                    activity.notificationSettings.notificationType != NotificationType.NONE
                ) {
                    val isCurrentOccurrenceExcluded = if (!activity.recurrenceRule.isNullOrEmpty() && activity.recurrenceRule != "NONE") {
                        if (activity.recurrenceRule.removePrefix("RRULE:").startsWith("FREQ=HOURLY", ignoreCase = true)) {
                            val instanceId = RecurrenceIdParser.buildInstanceId(
                                activity.id,
                                activity.date,
                                activity.startTime ?: LocalTime.of(0, 0)
                            )
                            activity.excludedInstances.contains(instanceId)
                        } else {
                            activity.excludedDates.contains(activity.date)
                        }
                    } else {
                        false
                    }

                    if (isCurrentOccurrenceExcluded) {
                        return@forEach
                    }

                    val triggerTime = getTriggerTimeWithNotificationType(activity)
                    val tolerance = calculateToleranceForNotification(activity)
                    val timeDiff = currentTime - triggerTime

                    if (timeDiff in 0..tolerance) {
                        val activityIdForNotification = if (RecurrenceIdParser.isRecurringInstanceId(activity.id)) {
                            activity.id
                        } else {
                            RecurrenceIdParser.buildInstanceId(activity.id, activity.date)
                        }

                        synchronized(notificationLock) {
                            val baseId = RecurrenceIdParser.extractBaseId(activity.id)
                            val wasSnoozed = wasActivityRecentlySnoozed(activityIdForNotification) ||
                                wasActivityRecentlySnoozed(baseId) ||
                                wasActivityRecentlySnoozed(activity.id)

                            if (!wasSnoozed && !hasNotificationBeenSentRecently(activityIdForNotification)) {
                                notificationService.showNotification(activity)
                                notificationsSent++
                            }
                        }
                    }
                }
            }

            Log.d(TAG, "NotificationWorker finished. Sent: $notificationsSent")
            Result.success()
        } catch (e: Exception) {
            Log.e(TAG, "Error in NotificationWorker", e)
            Result.retry()
        }
    }

    private fun getTriggerTimeWithNotificationType(activity: Activity): Long {
        val activityDate = LocalDate.parse(activity.date)
        val explicitTime = activity.notificationSettings.notificationTime
        if (explicitTime != null) {
            return LocalDateTime.of(activityDate, explicitTime)
                .atZone(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli()
        }

        val startTime = activity.startTime ?: LocalTime.of(0, 0)
        val activityDateTime = LocalDateTime.of(activityDate, startTime)

        val notificationDateTime = when (activity.notificationSettings.notificationType) {
            NotificationType.NONE,
            NotificationType.BEFORE_ACTIVITY -> activityDateTime
            NotificationType.CUSTOM -> {
                val customMinutes = activity.notificationSettings.customMinutesBefore ?: 15
                activityDateTime.minusMinutes(customMinutes.toLong())
            }
            else -> {
                val minutes = activity.notificationSettings.notificationType.minutesBefore ?: 15
                activityDateTime.minusMinutes(minutes.toLong())
            }
        }

        return notificationDateTime.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }

    private fun calculateToleranceForNotification(activity: Activity): Long {
        val notificationType = activity.notificationSettings.notificationType
        val minutesBefore = if (notificationType == NotificationType.CUSTOM) {
            activity.notificationSettings.customMinutesBefore ?: 15
        } else {
            notificationType.minutesBefore ?: 0
        }

        return when {
            minutesBefore >= 1440 -> 3600000L
            minutesBefore >= 120 -> 1800000L
            minutesBefore >= 30 -> 900000L
            minutesBefore >= 5 -> 600000L
            else -> 300000L
        }
    }

    private fun hasNotificationBeenSentRecently(activityId: String): Boolean {
        val prefs = applicationContext.getSharedPreferences("notification_tracking", Context.MODE_PRIVATE)
        val lastSentTime = prefs.getLong("notification_sent_$activityId", 0)
        return (System.currentTimeMillis() - lastSentTime) < 60000L
    }

    private fun wasActivityRecentlySnoozed(activityId: String): Boolean {
        val prefs = applicationContext.getSharedPreferences("notification_tracking", Context.MODE_PRIVATE)
        val snoozedTime = prefs.getLong("activity_snoozed_$activityId", 0)
        return (System.currentTimeMillis() - snoozedTime) < 300000L
    }
}

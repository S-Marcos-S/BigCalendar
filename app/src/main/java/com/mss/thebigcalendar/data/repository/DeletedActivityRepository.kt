package com.mss.thebigcalendar.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.dataStore
import com.mss.thebigcalendar.data.model.Activity
import com.mss.thebigcalendar.data.model.ActivityType
import com.mss.thebigcalendar.data.model.DeletedActivity
import com.mss.thebigcalendar.data.model.NotificationSettings
import com.mss.thebigcalendar.data.model.NotificationType
import com.mss.thebigcalendar.data.model.VisibilityLevel
import com.mss.thebigcalendar.data.model.proto.DeletedActivitySerializer
import com.mss.thebigcalendar.data.model.proto.TrashActivities
import com.mss.thebigcalendar.data.model.proto.TrashActivityDataProto
import com.mss.thebigcalendar.data.model.proto.TrashActivityProto
import com.mss.thebigcalendar.data.model.proto.TrashActivityTypeProto
import com.mss.thebigcalendar.data.model.proto.TrashNotificationSettingsProto
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.UUID

private val Context.deletedActivitiesDataStore: DataStore<TrashActivities> by dataStore(
    fileName = "deleted_activities.pb",
    serializer = DeletedActivitySerializer
)

class DeletedActivityRepository(private val context: Context) {

    val deletedActivities: Flow<List<DeletedActivity>> = context.deletedActivitiesDataStore.data
        .map { trashActivitiesProto ->
            trashActivitiesProto.trashActivitiesList.map { proto ->
                proto.toDeletedActivity()
            }
        }

    suspend fun addDeletedActivity(activity: Activity, deletedBy: String = "Usuário") {
        val deletedActivity = DeletedActivity(
            id = UUID.randomUUID().toString(),
            originalActivity = activity,
            deletedAt = LocalDateTime.now(),
            deletedBy = deletedBy
        )
        addDeletedActivityEntry(deletedActivity)
    }

    suspend fun addDeletedActivityEntry(deletedActivity: DeletedActivity) {
        context.deletedActivitiesDataStore.updateData { currentTrashActivities ->
            val proto = deletedActivity.toProto()
            val newTrashActivities = currentTrashActivities.toBuilder()
            val existingIndex = currentTrashActivities.trashActivitiesList.indexOfFirst {
                it.id == deletedActivity.id || it.originalActivity.id == deletedActivity.originalActivity.id
            }
            if (existingIndex != -1) {
                newTrashActivities.setTrashActivities(existingIndex, proto)
            } else {
                newTrashActivities.addTrashActivities(proto)
            }
            newTrashActivities.build()
        }
    }

    suspend fun restoreActivity(deletedActivityId: String): Activity? {
        val deletedActivity = context.deletedActivitiesDataStore.data.map {
            it.trashActivitiesList.find { proto -> proto.id == deletedActivityId }
        }.firstOrNull()?.toDeletedActivity()

        if (deletedActivity != null) {
            removeDeletedActivity(deletedActivityId)
            return deletedActivity.originalActivity
        }
        return null
    }

    suspend fun removeDeletedActivity(deletedActivityId: String) {
        context.deletedActivitiesDataStore.updateData { currentTrashActivities ->
            val newTrashActivities = currentTrashActivities.toBuilder()
            val indexToRemove = currentTrashActivities.trashActivitiesList.indexOfFirst {
                it.id == deletedActivityId || it.originalActivity.id == deletedActivityId
            }
            if (indexToRemove != -1) {
                newTrashActivities.removeTrashActivities(indexToRemove)
            }
            newTrashActivities.build()
        }
    }

    suspend fun clearAllDeletedActivities() {
        context.deletedActivitiesDataStore.updateData {
            TrashActivities.newBuilder().build()
        }
    }

    suspend fun saveAllDeletedActivities(deletedActivities: List<DeletedActivity>) {
        context.deletedActivitiesDataStore.updateData { currentTrashActivities ->
            val newTrashActivities = currentTrashActivities.toBuilder()
            deletedActivities.forEach { deletedActivity ->
                newTrashActivities.addTrashActivities(deletedActivity.toProto())
            }
            newTrashActivities.build()
        }
    }

    /**
     * Atomically replaces all deleted activities in a single DataStore transaction.
     */
    suspend fun replaceAllDeletedActivities(deletedActivities: List<DeletedActivity>) {
        context.deletedActivitiesDataStore.updateData { currentTrashActivities ->
            val builder = currentTrashActivities.toBuilder().clearTrashActivities()
            deletedActivities.forEach { deletedActivity ->
                builder.addTrashActivities(deletedActivity.toProto())
            }
            builder.build()
        }
    }

    // --- Mappers ---

    private fun DeletedActivity.toProto(): TrashActivityProto {
        return TrashActivityProto.newBuilder()
            .setId(this.id)
            .setOriginalActivity(this.originalActivity.toProto())
            .setDeletedAt(this.deletedAt.toString())
            .setDeletedBy(this.deletedBy)
            .build()
    }

    private fun TrashActivityProto.toDeletedActivity(): DeletedActivity {
        val parsedDeletedAt = try {
            LocalDateTime.parse(this.deletedAt)
        } catch (_: Exception) {
            LocalDateTime.now()
        }
        return DeletedActivity(
            id = this.id,
            originalActivity = this.originalActivity.toActivity(),
            deletedAt = parsedDeletedAt,
            deletedBy = this.deletedBy
        )
    }

    private fun Activity.toProto(): TrashActivityDataProto {
        return TrashActivityDataProto.newBuilder()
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
            .setShowInCalendar(this.showInCalendar)
            .setLastModified(this.lastModified)
            .setIsFromGoogle(this.isFromGoogle)
            .setVisibility(this.visibility.name)
            .setNotificationSettings(this.notificationSettings.toTrashProto())
            .addAllExcludedDates(this.excludedDates)
            .addAllExcludedInstances(this.excludedInstances)
            .setWikipediaLink(this.wikipediaLink ?: "")
            .setRollover(this.rollover)
            .build()
    }

    private fun TrashActivityDataProto.toActivity(): Activity {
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
        val parsedVisibility = try {
            if (this.visibility.isNotEmpty()) VisibilityLevel.valueOf(this.visibility) else VisibilityLevel.LOW
        } catch (_: Exception) {
            VisibilityLevel.LOW
        }
        val parsedNotificationSettings = if (this.hasNotificationSettings()) {
            this.notificationSettings.toNotificationSettings()
        } else {
            NotificationSettings()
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
            notificationSettings = parsedNotificationSettings,
            isCompleted = this.isCompleted,
            visibility = parsedVisibility,
            showInCalendar = this.showInCalendar,
            isFromGoogle = this.isFromGoogle,
            excludedDates = this.excludedDatesList.toList(),
            excludedInstances = this.excludedInstancesList.toList(),
            wikipediaLink = this.wikipediaLink.takeIf { it.isNotEmpty() },
            rollover = this.rollover,
            lastModified = this.lastModified
        )
    }

    private fun NotificationSettings.toTrashProto(): TrashNotificationSettingsProto {
        return TrashNotificationSettingsProto.newBuilder()
            .setIsEnabled(this.isEnabled)
            .setNotificationTime(this.notificationTime?.toString() ?: "")
            .setNotificationType(this.notificationType.name)
            .setCustomMinutesBefore(this.customMinutesBefore ?: 0)
            .build()
    }

    private fun TrashNotificationSettingsProto.toNotificationSettings(): NotificationSettings {
        val type = try {
            if (this.notificationType.isNotEmpty()) NotificationType.valueOf(this.notificationType) else NotificationType.BEFORE_ACTIVITY
        } catch (_: Exception) {
            NotificationType.BEFORE_ACTIVITY
        }
        val time = this.notificationTime.takeIf { it.isNotEmpty() }?.let {
            try {
                LocalTime.parse(it)
            } catch (_: Exception) {
                null
            }
        }
        return NotificationSettings(
            isEnabled = this.isEnabled,
            notificationTime = time,
            notificationType = type,
            customMinutesBefore = if (this.customMinutesBefore > 0) this.customMinutesBefore else null
        )
    }

    private fun ActivityType.toProto(): TrashActivityTypeProto {
        return when (this) {
            ActivityType.EVENT -> TrashActivityTypeProto.TRASH_EVENT
            ActivityType.TASK -> TrashActivityTypeProto.TRASH_TASK
            ActivityType.BIRTHDAY -> TrashActivityTypeProto.TRASH_BIRTHDAY
            ActivityType.NOTE -> TrashActivityTypeProto.TRASH_NOTE
            ActivityType.COMMEMORATIVE -> TrashActivityTypeProto.TRASH_EVENT
        }
    }

    private fun TrashActivityTypeProto.toActivityType(): ActivityType {
        return when (this) {
            TrashActivityTypeProto.TRASH_EVENT -> ActivityType.EVENT
            TrashActivityTypeProto.TRASH_TASK -> ActivityType.TASK
            TrashActivityTypeProto.TRASH_NOTE -> ActivityType.NOTE
            TrashActivityTypeProto.TRASH_BIRTHDAY -> ActivityType.BIRTHDAY
            else -> ActivityType.EVENT
        }
    }
}

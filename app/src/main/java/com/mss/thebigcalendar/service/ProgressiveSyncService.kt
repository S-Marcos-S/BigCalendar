package com.mss.thebigcalendar.service

import android.content.Context
import android.util.Log
import com.google.android.gms.auth.api.signin.GoogleSignInAccount
import com.google.api.client.googleapis.json.GoogleJsonResponseException
import com.google.api.client.util.DateTime
import com.google.api.services.calendar.Calendar
import com.google.api.services.calendar.model.Event
import com.mss.thebigcalendar.R
import com.mss.thebigcalendar.data.model.Activity
import com.mss.thebigcalendar.data.model.ActivityType
import com.mss.thebigcalendar.data.model.SyncPhase
import com.mss.thebigcalendar.data.model.SyncProgress
import com.mss.thebigcalendar.data.repository.ActivityRepository
import com.mss.thebigcalendar.data.repository.CompletedActivityRepository
import com.mss.thebigcalendar.data.repository.DeletedActivityRepository
import com.mss.thebigcalendar.data.repository.SyncRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import kotlin.time.Duration.Companion.seconds

class ProgressiveSyncService(
    private val context: Context,
    private val googleCalendarService: GoogleCalendarService
) {

    private val syncRepository = SyncRepository(context)
    private val recurrenceService = RecurrenceService()

    companion object {
        private const val TAG = "ProgressiveSyncService"
        private const val DEFAULT_EVENT_COLOR = "#4285F4"
        private const val DEFAULT_BIRTHDAY_COLOR = "#FF69B4"
    }

    /**
     * Progressive two-phase sync with Google Calendar API:
     * Phase 1 syncs the immediate window (-1 to +2 months) and birthdays.
     * Phase 2 syncs the remaining 12-month window in the background.
     */
    suspend fun syncProgressively(
        account: GoogleSignInAccount,
        forceFullSync: Boolean = false,
        onProgressUpdate: (SyncProgress) -> Unit
    ): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val quickSyncResult = performQuickSync(account, forceFullSync, onProgressUpdate)
            if (quickSyncResult.isFailure) {
                return@withContext Result.failure(
                    quickSyncResult.exceptionOrNull()
                        ?: Exception(context.getString(R.string.quick_sync_failed))
                )
            }

            val backgroundSyncResult = performBackgroundSync(account, forceFullSync, onProgressUpdate)
            if (backgroundSyncResult.isFailure) {
                Log.w(TAG, "Background sync failed while quick sync succeeded", backgroundSyncResult.exceptionOrNull())
            }

            val totalEvents = (quickSyncResult.getOrNull() ?: 0) + (backgroundSyncResult.getOrNull() ?: 0)
            syncRepository.updateLastSyncTime(System.currentTimeMillis())

            Result.success(totalEvents)
        } catch (e: Exception) {
            Log.e(TAG, "Error during progressive sync", e)
            Result.failure(e)
        }
    }

    private suspend fun performQuickSync(
        account: GoogleSignInAccount,
        forceFullSync: Boolean,
        onProgressUpdate: (SyncProgress) -> Unit
    ): Result<Int> = withContext(Dispatchers.IO) {
        try {
            onProgressUpdate(
                SyncProgress(
                    currentStep = context.getString(R.string.sync_step_quick),
                    progress = 10,
                    totalEvents = 0,
                    processedEvents = 0,
                    currentPhase = SyncPhase.QUICK_SYNC
                )
            )

            val calendarService = googleCalendarService.getCalendarService(account)
            val now = LocalDate.now()
            val startDate = now.minusMonths(1)
            val endDate = now.plusMonths(2)

            val events = withTimeout(30.seconds) {
                fetchEventsForPeriod(calendarService, startDate, endDate, useIncrementalSync = !forceFullSync)
            }

            val birthdayEvents = withTimeout(15.seconds) {
                fetchBirthdayEvents(calendarService)
            }

            val allEvents = events + birthdayEvents
            val cancelledEventIds = allEvents.filter { it.status == "cancelled" }.mapNotNull { it.id }
            val activeEvents = allEvents.filter { it.status != "cancelled" }

            onProgressUpdate(
                SyncProgress(
                    currentStep = context.getString(R.string.sync_step_processing),
                    progress = 30,
                    totalEvents = activeEvents.size,
                    processedEvents = 0,
                    currentPhase = SyncPhase.QUICK_SYNC
                )
            )

            val repository = ActivityRepository(context)
            val deletedRepository = DeletedActivityRepository(context)
            val completedRepository = CompletedActivityRepository(context)

            val existingActivitiesById = repository.activities.first().associateBy { it.id }
            val deletedIds = deletedRepository.deletedActivities.first().map { it.originalActivity.id }.toSet()
            val completedIds = completedRepository.completedActivities.first().map { it.id }.toSet()

            val activities = convertEventsToActivities(
                events = activeEvents,
                existingActivitiesById = existingActivitiesById,
                deletedIds = deletedIds,
                completedIds = completedIds
            )

            onProgressUpdate(
                SyncProgress(
                    currentStep = context.getString(R.string.sync_step_saving),
                    progress = 50,
                    totalEvents = activities.size,
                    processedEvents = 0,
                    currentPhase = SyncPhase.QUICK_SYNC
                )
            )

            if (activities.isNotEmpty()) {
                repository.saveAllActivities(activities)
            }

            cancelledEventIds.forEach { id ->
                repository.deleteActivity(id)
            }

            if (forceFullSync) {
                val localGoogleActivities = repository.getActivitiesForPeriod(startDate, endDate).first()
                    .filter { it.isFromGoogle && it.activityType != ActivityType.BIRTHDAY }
                val fetchedIds = activeEvents.mapNotNull { it.id }.toSet()
                localGoogleActivities.forEach { localActivity ->
                    if (!fetchedIds.contains(localActivity.id)) {
                        repository.deleteActivity(localActivity.id)
                    }
                }

                val localGoogleBirthdays = repository.activities.first()
                    .filter { it.isFromGoogle && it.activityType == ActivityType.BIRTHDAY }
                val fetchedBirthdayIds = birthdayEvents.filter { it.status != "cancelled" }.mapNotNull { it.id }.toSet()
                localGoogleBirthdays.forEach { localBirthday ->
                    if (!fetchedBirthdayIds.contains(localBirthday.id) && !fetchedIds.contains(localBirthday.id)) {
                        repository.deleteActivity(localBirthday.id)
                    }
                }
            }

            onProgressUpdate(
                SyncProgress(
                    currentStep = context.getString(R.string.sync_step_quick_done),
                    progress = 70,
                    totalEvents = activities.size,
                    processedEvents = activities.size,
                    currentPhase = SyncPhase.QUICK_SYNC
                )
            )

            Result.success(activities.size)
        } catch (e: Exception) {
            Log.e(TAG, "Error during quick sync", e)
            Result.failure(e)
        }
    }

    private suspend fun performBackgroundSync(
        account: GoogleSignInAccount,
        forceFullSync: Boolean,
        onProgressUpdate: (SyncProgress) -> Unit
    ): Result<Int> = withContext(Dispatchers.IO) {
        try {
            onProgressUpdate(
                SyncProgress(
                    currentStep = context.getString(R.string.sync_step_background),
                    progress = 75,
                    totalEvents = 0,
                    processedEvents = 0,
                    currentPhase = SyncPhase.BACKGROUND_SYNC
                )
            )

            val calendarService = googleCalendarService.getCalendarService(account)
            val now = LocalDate.now()

            val futureStartDate = now.plusMonths(2)
            val futureEndDate = now.plusMonths(12)
            val pastStartDate = now.minusMonths(12)
            val pastEndDate = now.minusMonths(1)

            val futureEvents = withTimeout(45.seconds) {
                fetchEventsForPeriod(calendarService, futureStartDate, futureEndDate, useIncrementalSync = !forceFullSync)
            }

            val pastEvents = withTimeout(45.seconds) {
                fetchEventsForPeriod(calendarService, pastStartDate, pastEndDate, useIncrementalSync = !forceFullSync)
            }

            val allEvents = futureEvents + pastEvents
            val cancelledEventIds = allEvents.filter { it.status == "cancelled" }.mapNotNull { it.id }
            val activeEvents = allEvents.filter { it.status != "cancelled" }

            onProgressUpdate(
                SyncProgress(
                    currentStep = context.getString(R.string.sync_step_processing_remaining),
                    progress = 80,
                    totalEvents = activeEvents.size,
                    processedEvents = 0,
                    currentPhase = SyncPhase.BACKGROUND_SYNC
                )
            )

            val repository = ActivityRepository(context)
            val deletedRepository = DeletedActivityRepository(context)
            val completedRepository = CompletedActivityRepository(context)

            val existingActivitiesById = repository.activities.first().associateBy { it.id }
            val deletedIds = deletedRepository.deletedActivities.first().map { it.originalActivity.id }.toSet()
            val completedIds = completedRepository.completedActivities.first().map { it.id }.toSet()

            val activities = convertEventsToActivities(
                events = activeEvents,
                existingActivitiesById = existingActivitiesById,
                deletedIds = deletedIds,
                completedIds = completedIds
            )

            onProgressUpdate(
                SyncProgress(
                    currentStep = context.getString(R.string.sync_step_saving_remaining),
                    progress = 85,
                    totalEvents = activities.size,
                    processedEvents = 0,
                    currentPhase = SyncPhase.BACKGROUND_SYNC
                )
            )

            if (activities.isNotEmpty()) {
                repository.saveAllActivities(activities)
            }

            cancelledEventIds.forEach { id ->
                repository.deleteActivity(id)
            }

            if (forceFullSync) {
                val fetchedIds = activeEvents.mapNotNull { it.id }.toSet()

                val localFuture = repository.getActivitiesForPeriod(futureStartDate, futureEndDate).first()
                    .filter { it.isFromGoogle && it.activityType != ActivityType.BIRTHDAY }
                localFuture.forEach { localActivity ->
                    if (!fetchedIds.contains(localActivity.id)) {
                        repository.deleteActivity(localActivity.id)
                    }
                }

                val localPast = repository.getActivitiesForPeriod(pastStartDate, pastEndDate).first()
                    .filter { it.isFromGoogle && it.activityType != ActivityType.BIRTHDAY }
                localPast.forEach { localActivity ->
                    if (!fetchedIds.contains(localActivity.id)) {
                        repository.deleteActivity(localActivity.id)
                    }
                }
            }

            onProgressUpdate(
                SyncProgress(
                    currentStep = context.getString(R.string.sync_step_completed),
                    progress = 100,
                    totalEvents = activities.size,
                    processedEvents = activities.size,
                    currentPhase = SyncPhase.BACKGROUND_SYNC
                )
            )

            Result.success(activities.size)
        } catch (e: Exception) {
            Log.e(TAG, "Error during background sync", e)
            Result.failure(e)
        }
    }

    /**
     * Fetches events for a date range with pagination and incremental sync.
     * Falls back to full sync if the API returns HTTP 410 Gone for stale updatedMin.
     */
    private suspend fun fetchEventsForPeriod(
        calendarService: Calendar,
        startDate: LocalDate,
        endDate: LocalDate,
        useIncrementalSync: Boolean = false
    ): List<Event> = withContext(Dispatchers.IO) {
        val lastSyncTime = if (useIncrementalSync) syncRepository.getLastSyncTime() else 0L
        try {
            executeEventListQuery(calendarService, startDate, endDate, lastSyncTime)
        } catch (e: GoogleJsonResponseException) {
            if (e.statusCode == 410 && lastSyncTime > 0L) {
                Log.w(TAG, "Incremental updatedMin expired (410 Gone); falling back to full period sync")
                executeEventListQuery(calendarService, startDate, endDate, lastSyncTime = 0L)
            } else {
                Log.e(TAG, "Google Calendar API error (${e.statusCode}) fetching period", e)
                throw e
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching events for period", e)
            throw e
        }
    }

    private suspend fun executeEventListQuery(
        calendarService: Calendar,
        startDate: LocalDate,
        endDate: LocalDate,
        lastSyncTime: Long
    ): List<Event> {
        val startTime = startDate.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val endTime = endDate.atTime(23, 59, 59).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

        val allEvents = mutableListOf<Event>()
        var pageToken: String? = null
        var pageCount = 0

        do {
            pageCount++

            val events = withTimeout(15.seconds) {
                val request = calendarService.events()
                    .list("primary")
                    .setTimeMin(DateTime(startTime))
                    .setTimeMax(DateTime(endTime))
                    .setMaxResults(2500)
                    .setPageToken(pageToken)

                if (lastSyncTime > 0L) {
                    request.setUpdatedMin(DateTime(lastSyncTime))
                    request.setShowDeleted(true)
                }

                request.execute()
            }

            allEvents.addAll(events.items ?: emptyList())
            pageToken = events.nextPageToken

            if (pageCount > 10) {
                Log.w(TAG, "Pagination limit reached (10 pages); stopping fetch")
                break
            }
        } while (pageToken != null)

        return allEvents
    }

    /**
     * Converts Google Calendar events to local [Activity] models while preserving local-only metadata
     * and ignoring items already deleted or completed locally.
     */
    private fun convertEventsToActivities(
        events: List<Event>,
        existingActivitiesById: Map<String, Activity>,
        deletedIds: Set<String>,
        completedIds: Set<String>
    ): List<Activity> {
        val now = System.currentTimeMillis()
        val untitledFallback = context.getString(R.string.untitled_event)

        return events.mapNotNull { event ->
            try {
                val eventId = event.id ?: UUID.randomUUID().toString()
                if (eventId in deletedIds || eventId in completedIds) {
                    return@mapNotNull null
                }

                val start = event.start?.dateTime?.value ?: event.start?.date?.value ?: return@mapNotNull null
                val end = event.end?.dateTime?.value ?: event.end?.date?.value

                val isAllDay = event.start?.dateTime == null
                val startDate = if (isAllDay) {
                    Instant.ofEpochMilli(start).atZone(ZoneOffset.UTC).toLocalDate()
                } else {
                    Instant.ofEpochMilli(start).atZone(ZoneId.systemDefault()).toLocalDate()
                }

                val startTime = if (!isAllDay) {
                    Instant.ofEpochMilli(start).atZone(ZoneId.systemDefault()).toLocalTime()
                } else {
                    null
                }

                val endTime = if (end != null && event.end?.dateTime != null) {
                    Instant.ofEpochMilli(end).atZone(ZoneId.systemDefault()).toLocalTime()
                } else {
                    null
                }

                val existing = existingActivitiesById[eventId]
                val isBirthday = detectBirthdayEvent(event)
                val normalizedRule = recurrenceService.normalizeRecurrenceRule(event.recurrence?.firstOrNull())

                Activity(
                    id = eventId,
                    title = event.summary ?: untitledFallback,
                    description = event.description,
                    date = startDate.toString(),
                    startTime = startTime,
                    endTime = endTime,
                    isAllDay = isAllDay,
                    location = event.location,
                    categoryColor = existing?.categoryColor ?: if (isBirthday) DEFAULT_BIRTHDAY_COLOR else DEFAULT_EVENT_COLOR,
                    activityType = existing?.activityType ?: if (isBirthday) ActivityType.BIRTHDAY else ActivityType.EVENT,
                    recurrenceRule = normalizedRule,
                    notificationSettings = existing?.notificationSettings ?: com.mss.thebigcalendar.data.model.NotificationSettings(),
                    isCompleted = existing?.isCompleted ?: false,
                    visibility = existing?.visibility ?: com.mss.thebigcalendar.data.model.VisibilityLevel.LOW,
                    showInCalendar = existing?.showInCalendar ?: true,
                    isFromGoogle = true,
                    excludedDates = existing?.excludedDates ?: emptyList(),
                    excludedInstances = existing?.excludedInstances ?: emptyList(),
                    wikipediaLink = existing?.wikipediaLink,
                    rollover = existing?.rollover ?: false,
                    lastModified = maxOf(existing?.lastModified ?: 0L, now)
                )
            } catch (e: Exception) {
                Log.e(TAG, "Error converting Google event: ${event.summary}", e)
                null
            }
        }
    }

    /**
     * Discovers and fetches birthday/contacts calendars from the user's CalendarList.
     */
    private suspend fun fetchBirthdayEvents(calendarService: Calendar): List<Event> = withContext(Dispatchers.IO) {
        val birthdayEvents = mutableListOf<Event>()
        val targetCalendarIds = mutableSetOf("addressbook#contacts@group.v.calendar.google.com")

        try {
            val calendarList = calendarService.calendarList().list().execute()
            calendarList.items?.forEach { entry ->
                val id = entry.id ?: return@forEach
                val summary = entry.summary ?: ""
                if (id.contains("contacts", ignoreCase = true) ||
                    id.contains("birthday", ignoreCase = true) ||
                    summary.contains("birthday", ignoreCase = true) ||
                    summary.contains("anivers", ignoreCase = true)
                ) {
                    targetCalendarIds.add(id)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not list calendars for birthday discovery: ${e.message}")
        }

        for (calId in targetCalendarIds) {
            try {
                var pageToken: String? = null
                var pageCount = 0
                do {
                    pageCount++
                    val result = calendarService.events().list(calId)
                        .setMaxResults(2500)
                        .setPageToken(pageToken)
                        .execute()
                    result.items?.let { birthdayEvents.addAll(it) }
                    pageToken = result.nextPageToken
                } while (pageToken != null && pageCount < 5)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to fetch birthday calendar '$calId': ${e.message}")
            }
        }

        birthdayEvents
    }

    private fun detectBirthdayEvent(event: Event): Boolean {
        return event.start?.dateTime == null &&
            (event.summary?.contains("aniversário", ignoreCase = true) == true ||
                event.summary?.contains("birthday", ignoreCase = true) == true ||
                event.description?.contains("aniversário", ignoreCase = true) == true)
    }
}

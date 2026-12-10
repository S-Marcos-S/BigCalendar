package com.mss.thebigcalendar.service

import android.content.Context
import android.util.Log
import com.google.android.gms.auth.api.signin.GoogleSignInAccount
import com.google.api.client.googleapis.extensions.android.gms.auth.GoogleAccountCredential
import com.google.api.client.http.javanet.NetHttpTransport
import com.google.api.client.json.gson.GsonFactory
import com.google.api.client.util.DateTime
import com.google.api.services.calendar.Calendar
import com.google.api.services.calendar.CalendarScopes
import com.google.api.services.calendar.model.Event
import com.google.api.services.calendar.model.EventDateTime
import com.mss.thebigcalendar.data.model.Activity
import com.mss.thebigcalendar.data.model.ActivityType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

class GoogleCalendarService(private val context: Context) {

    companion object {
        private const val TAG = "GoogleCalendarService"
    }

    private val recurrenceService = RecurrenceService()

    fun getCalendarService(account: GoogleSignInAccount): Calendar {
        val credential = GoogleAccountCredential.usingOAuth2(
            context,
            listOf(CalendarScopes.CALENDAR, CalendarScopes.CALENDAR_EVENTS)
        )
        credential.selectedAccount = account.account

        return Calendar.Builder(
            NetHttpTransport(),
            GsonFactory.getDefaultInstance(),
            credential
        )
            .setApplicationName("TheBigCalendar")
            .build()
    }

    /**
     * Converts a local [Activity] into a Google Calendar API [Event], applying exclusive
     * all-day end dates and RFC-5545 RRULE formatting.
     */
    fun toGoogleCalendarEvent(activity: Activity, includeBirthdayRule: Boolean = true): Event {
        return Event().apply {
            summary = activity.title
            description = activity.description
            location = activity.location

            if (activity.isAllDay) {
                val exclusiveEndDate = LocalDate.parse(activity.date).plusDays(1).toString()
                start = EventDateTime().apply {
                    date = DateTime(activity.date)
                }
                end = EventDateTime().apply {
                    date = DateTime(exclusiveEndDate)
                }
            } else {
                val startDateTime = LocalDateTime.of(
                    LocalDate.parse(activity.date),
                    activity.startTime ?: LocalTime.of(9, 0)
                )
                val endDateTime = LocalDateTime.of(
                    LocalDate.parse(activity.date),
                    activity.endTime ?: (activity.startTime?.plusHours(1) ?: LocalTime.of(10, 0))
                )

                start = EventDateTime().apply {
                    dateTime = DateTime(startDateTime.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
                }
                end = EventDateTime().apply {
                    dateTime = DateTime(endDateTime.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
                }
            }

            if (includeBirthdayRule && activity.activityType == ActivityType.BIRTHDAY) {
                val rule = recurrenceService.toGoogleRRule(activity.recurrenceRule) ?: "RRULE:FREQ=YEARLY"
                recurrence = listOf(rule)
            } else {
                recurrenceService.toGoogleRRule(activity.recurrenceRule)?.let { rrule ->
                    recurrence = listOf(rrule)
                }
            }
        }
    }

    /**
     * Inserts [activity] into the user's primary Google Calendar and returns the created event ID.
     */
    suspend fun insertEvent(activity: Activity, account: GoogleSignInAccount): String? {
        return withContext(Dispatchers.IO) {
            try {
                val calendarService = getCalendarService(account)
                val googleEvent = toGoogleCalendarEvent(activity, includeBirthdayRule = true)
                val created = calendarService.events().insert("primary", googleEvent).execute()
                created?.id
            } catch (e: Exception) {
                Log.e(TAG, "Error inserting event into Google Calendar: ${activity.title}", e)
                null
            }
        }
    }
}
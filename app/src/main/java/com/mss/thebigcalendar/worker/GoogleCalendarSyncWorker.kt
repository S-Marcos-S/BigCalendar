package com.mss.thebigcalendar.worker

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.mss.thebigcalendar.crypto.DecryptionFailedException
import com.mss.thebigcalendar.crypto.DecryptionRequiredException
import com.mss.thebigcalendar.data.repository.ActivityRepository
import com.mss.thebigcalendar.data.repository.AlarmRepository
import com.mss.thebigcalendar.data.repository.CompletedActivityRepository
import com.mss.thebigcalendar.data.repository.DeletedActivityRepository
import com.mss.thebigcalendar.data.service.BackupService
import com.mss.thebigcalendar.service.GoogleCalendarService
import com.mss.thebigcalendar.service.ProgressiveSyncService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Periodic background worker responsible for syncing both Google Calendar events
 * and Google Drive cross-device sync data.
 */
class GoogleCalendarSyncWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    companion object {
        private const val TAG = "GoogleCalendarSyncWorker"
        const val WORK_NAME = "google_calendar_sync"
        private const val MAX_RETRY_ATTEMPTS = 3
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val account = GoogleSignIn.getLastSignedInAccount(applicationContext)
        if (account == null) {
            Log.d(TAG, "No signed-in Google account; skipping background sync")
            return@withContext Result.success()
        }

        var hasTransientFailure = false
        val backupService = BackupService(
            context = applicationContext,
            activityRepository = ActivityRepository(applicationContext),
            deletedActivityRepository = DeletedActivityRepository(applicationContext),
            completedActivityRepository = CompletedActivityRepository(applicationContext),
            alarmRepository = AlarmRepository(applicationContext)
        )

        try {
            backupService.pushPendingLauncherActivitiesToGoogle(account)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to push pending launcher events to Google Calendar", e)
            hasTransientFailure = true
        }

        try {
            val googleCalendarService = GoogleCalendarService(applicationContext)
            val progressiveSyncService = ProgressiveSyncService(applicationContext, googleCalendarService)
            val calendarResult = progressiveSyncService.syncProgressively(
                account = account,
                forceFullSync = false,
                onProgressUpdate = {}
            )
            if (calendarResult.isFailure) {
                Log.w(TAG, "Background Google Calendar sync failed", calendarResult.exceptionOrNull())
                hasTransientFailure = true
            }
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected error in background Google Calendar sync", e)
            hasTransientFailure = true
        }

        try {
            val driveResult = backupService.syncActivitiesWithCloud(account)
            if (driveResult.isFailure) {
                val err = driveResult.exceptionOrNull()
                if (err is DecryptionRequiredException || err is DecryptionFailedException) {
                    // User interaction is required to unlock encrypted cloud data; do not retry in background
                    Log.i(TAG, "Skipping cloud Drive sync until encryption password is provided")
                } else {
                    Log.w(TAG, "Background Drive sync failed", err)
                    hasTransientFailure = true
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected error in background Drive sync", e)
            hasTransientFailure = true
        }

        if (hasTransientFailure && runAttemptCount < MAX_RETRY_ATTEMPTS) {
            Result.retry()
        } else {
            Result.success()
        }
    }
}

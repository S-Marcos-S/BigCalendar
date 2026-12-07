package com.mss.thebigcalendar.data.service

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import android.util.Log
import com.mss.thebigcalendar.R
import com.mss.thebigcalendar.data.repository.ActivityRepository
import com.mss.thebigcalendar.data.repository.CompletedActivityRepository
import com.mss.thebigcalendar.data.repository.DeletedActivityRepository
import com.mss.thebigcalendar.widget.EventListWidgetProvider
import kotlinx.coroutines.runBlocking

/**
 * ContentProvider enabling direct two-way local JSON synchronization with Viagara Launcher
 * without requiring shared external storage permissions under Scoped Storage.
 */
class LauncherSyncProvider : ContentProvider() {

    companion object {
        private const val TAG = "LauncherSyncProvider"
        const val AUTHORITY = "com.mss.thebigcalendar.syncprovider"
        const val ACTION_INTERNAL_SYNC_REFRESH = "com.mss.thebigcalendar.INTERNAL_SYNC_REFRESH"
        const val METHOD_SYNC = "sync"
        const val KEY_SYNC_JSON = "sync_json"
        const val KEY_MERGED_JSON = "merged_json"
        const val KEY_SUCCESS = "success"
        const val KEY_ERROR = "error"
        private const val LAUNCHER_PACKAGE = "dev.viagaralauncher"
    }

    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int = 0

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        enforceAllowedCaller()
        if (method != METHOD_SYNC) {
            return null
        }

        val ctx = context?.applicationContext ?: return Bundle().apply {
            putBoolean(KEY_SUCCESS, false)
            putString(KEY_ERROR, "Application context unavailable")
        }

        val remoteJson = extras?.getString(KEY_SYNC_JSON)
        return try {
            runBlocking {
                val backupService = BackupService(
                    context = ctx,
                    activityRepository = ActivityRepository(ctx),
                    deletedActivityRepository = DeletedActivityRepository(ctx),
                    completedActivityRepository = CompletedActivityRepository(ctx)
                )
                val result = backupService.syncWithJsonPayload(remoteJson)
                if (result.isSuccess) {
                    val mergedJson = result.getOrThrow()
                    notifyWidgets(ctx)
                    try {
                        val refreshIntent = Intent(ACTION_INTERNAL_SYNC_REFRESH).apply {
                            setPackage(ctx.packageName)
                        }
                        ctx.sendBroadcast(refreshIntent)
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to notify internal UI refresh: ${e.message}")
                    }
                    Bundle().apply {
                        putBoolean(KEY_SUCCESS, true)
                        putString(KEY_MERGED_JSON, mergedJson)
                    }
                } else {
                    val errorMessage = result.exceptionOrNull()?.message ?: "Unknown sync error"
                    Log.e(TAG, "Sync failed: $errorMessage", result.exceptionOrNull())
                    Bundle().apply {
                        putBoolean(KEY_SUCCESS, false)
                        putString(KEY_ERROR, errorMessage)
                    }
                }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Unexpected provider call error: ${t.message}", t)
            Bundle().apply {
                putBoolean(KEY_SUCCESS, false)
                putString(KEY_ERROR, "${t::class.java.simpleName}: ${t.message}")
            }
        }
    }

    private fun enforceAllowedCaller() {
        val ctx = context ?: throw SecurityException("Missing provider context")
        val callingUid = Binder.getCallingUid()
        if (callingUid == Process.myUid()) {
            return
        }
        val launcherUid = runCatching {
            ctx.packageManager.getPackageUid(LAUNCHER_PACKAGE, 0)
        }.getOrNull()
        if (launcherUid != null && launcherUid == callingUid) {
            return
        }
        val callerPackages = runCatching {
            ctx.packageManager.getPackagesForUid(callingUid).orEmpty()
        }.getOrDefault(emptyArray())
        val isAllowed = callerPackages.any { pkg ->
            pkg == LAUNCHER_PACKAGE || pkg == ctx.packageName
        }
        if (!isAllowed) {
            throw SecurityException("Unauthorized caller UID: $callingUid")
        }
    }

    private fun notifyWidgets(ctx: android.content.Context) {
        try {
            val appWidgetManager = AppWidgetManager.getInstance(ctx)
            val componentName = ComponentName(ctx, EventListWidgetProvider::class.java)
            val appWidgetIds = appWidgetManager.getAppWidgetIds(componentName)
            if (appWidgetIds.isNotEmpty()) {
                val intent = Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE).apply {
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, appWidgetIds)
                    component = componentName
                }
                ctx.sendBroadcast(intent)
                appWidgetManager.notifyAppWidgetViewDataChanged(appWidgetIds, R.id.event_list_view)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error notifying widgets after provider sync: ${e.message}", e)
        }
    }
}

package com.mss.thebigcalendar.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Cleans up cached installer APK files after an in-place app update completes.
 */
class AppUpdateReplacedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            BigCalendarUpdateManager.cleanupDownloadedApk(context)
        }
    }
}

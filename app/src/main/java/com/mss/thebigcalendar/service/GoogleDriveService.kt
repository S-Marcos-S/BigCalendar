package com.mss.thebigcalendar.service

import android.content.Context
import android.util.Log
import com.google.android.gms.auth.api.signin.GoogleSignInAccount
import com.google.api.client.extensions.android.http.AndroidHttp
import com.google.api.client.googleapis.extensions.android.gms.auth.GoogleAccountCredential
import com.google.api.client.googleapis.json.GoogleJsonResponseException
import com.google.api.client.http.FileContent
import com.google.api.client.json.gson.GsonFactory
import com.google.api.services.drive.Drive
import com.google.api.services.drive.DriveScopes
import java.io.File

class GoogleDriveService(
    private val context: Context,
    private val account: GoogleSignInAccount
) {

    val drive: Drive by lazy {
        val credential = GoogleAccountCredential.usingOAuth2(
            context,
            listOf(DriveScopes.DRIVE_APPDATA)
        ).apply {
            selectedAccount = account.account
        }

        Drive.Builder(
            AndroidHttp.newCompatibleTransport(),
            GsonFactory.getDefaultInstance(),
            credential
        )
            .setApplicationName("The Big Calendar")
            .build()
    }

    companion object {
        private const val TAG = "GoogleDriveService"
        const val BACKUP_FOLDER = "appDataFolder"
    }

    fun uploadBackupFile(
        file: File,
        appProperties: Map<String, String>
    ): com.google.api.services.drive.model.File? {
        val fileMetadata = com.google.api.services.drive.model.File().apply {
            name = file.name
            parents = listOf(BACKUP_FOLDER)
            this.appProperties = appProperties
        }
        val mediaContent = FileContent("application/json", file)

        return drive.files().create(fileMetadata, mediaContent).execute()
    }

    fun getBackupFiles(): List<com.google.api.services.drive.model.File> {
        val files = drive.files().list()
            .setSpaces(BACKUP_FOLDER)
            .setFields("files(id, name, createdTime, appProperties)")
            .execute()
            .files ?: emptyList()
        Log.d(TAG, "Listed ${files.size} files in appDataFolder")
        return files
    }

    fun downloadBackupFile(fileId: String, destination: File) {
        Log.d(TAG, "Starting backup download. FileId: $fileId")
        try {
            val metadata = drive.files().get(fileId).execute()
            Log.d(TAG, "Metadata resolved: name=${metadata.name}, size=${metadata.size}")

            destination.outputStream().use { outputStream ->
                drive.files().get(fileId).executeMediaAndDownloadTo(outputStream)
            }
            Log.d(TAG, "File downloaded to: ${destination.absolutePath}")
        } catch (e: GoogleJsonResponseException) {
            Log.e(TAG, "Google API error (status ${e.statusCode}): ${e.message}")
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to download backup file: ${e.message}", e)
            throw e
        }
    }

    fun deleteBackupFile(fileId: String) {
        drive.files().delete(fileId).execute()
    }
}

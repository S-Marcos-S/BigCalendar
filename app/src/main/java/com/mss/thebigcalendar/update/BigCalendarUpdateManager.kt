package com.mss.thebigcalendar.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import com.mss.thebigcalendar.BuildConfig
import com.mss.thebigcalendar.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant

data class BigCalendarUpdateInfo(
    val hasUpdate: Boolean,
    val latestVersion: String,
    val currentVersion: String,
    val releaseNotes: String,
    val downloadUrl: String,
    val publishedAt: String,
    val isBeta: Boolean = false
)

sealed class BigCalendarDownloadState {
    data object Idle : BigCalendarDownloadState()
    data class Downloading(val progress: Int) : BigCalendarDownloadState()
    data class Downloaded(val filePath: String) : BigCalendarDownloadState()
    data object Installing : BigCalendarDownloadState()
    data class Error(val message: String) : BigCalendarDownloadState()
}

/**
 * Handles GitHub release update checks (stable and beta channels), changelog parsing,
 * APK download, and package installer launch for The Big Calendar.
 */
object BigCalendarUpdateManager {
    private const val TAG = "BigCalendarUpdateMgr"
    private const val GITHUB_RELEASES_API_URL =
        "https://api.github.com/repos/S-Marcos-S/BigCalendar/releases?per_page=10"
    private const val GITHUB_LATEST_RELEASE_URL =
        "https://api.github.com/repos/S-Marcos-S/BigCalendar/releases/tags/latest"
    private const val APK_FALLBACK_URL_PREFIX =
        "https://github.com/S-Marcos-S/BigCalendar/releases/download/"

    private const val PREFS_NAME = "bigcalendar_update_prefs"
    private const val PREF_LAST_CHECK = "last_update_check"
    private const val PREF_DOWNLOADED_APK_PATH = "downloaded_apk_path"
    private const val CHECK_INTERVAL_MS = 6L * 60L * 60L * 1000L

    private val _updateInfo = MutableStateFlow<BigCalendarUpdateInfo?>(null)
    val updateInfo: StateFlow<BigCalendarUpdateInfo?> = _updateInfo.asStateFlow()

    private val _stableUpdateInfo = MutableStateFlow<BigCalendarUpdateInfo?>(null)
    val stableUpdateInfo: StateFlow<BigCalendarUpdateInfo?> = _stableUpdateInfo.asStateFlow()

    private val _downloadState = MutableStateFlow<BigCalendarDownloadState>(BigCalendarDownloadState.Idle)
    val downloadState: StateFlow<BigCalendarDownloadState> = _downloadState.asStateFlow()

    suspend fun checkForUpdates(
        context: Context,
        isBetaTester: Boolean,
        force: Boolean = false
    ): BigCalendarUpdateInfo? {
        return withContext(Dispatchers.IO) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val lastCheck = prefs.getLong(PREF_LAST_CHECK, 0L)
                val now = System.currentTimeMillis()
                val currentCached = _updateInfo.value
                if (!force && currentCached != null && _stableUpdateInfo.value != null &&
                    (now - lastCheck) < CHECK_INTERVAL_MS
                ) {
                    return@withContext currentCached
                }

                val currentVersion = getAppVersionName(context)
                val currentSha = BuildConfig.GIT_SHA.trim()
                val currentIsBeta = BuildConfig.IS_BETA_BUILD
                val currentBuildTimeMs = BuildConfig.BUILD_TIME_MILLIS

                val (channelReleaseJson, stableReleaseJson) = fetchBestReleaseCandidates(
                    currentVersion = currentVersion,
                    isBetaTester = isBetaTester,
                    currentSha = currentSha,
                    currentIsBeta = currentIsBeta,
                    currentBuildTimeMs = currentBuildTimeMs
                )

                prefs.edit().putLong(PREF_LAST_CHECK, now).apply()

                val noUpdate = BigCalendarUpdateInfo(
                    hasUpdate = false,
                    latestVersion = currentVersion,
                    currentVersion = currentVersion,
                    releaseNotes = "",
                    downloadUrl = "",
                    publishedAt = "",
                    isBeta = false
                )

                val channelInfo = channelReleaseJson?.let {
                    parseReleaseObject(it, currentVersion, hasUpdate = true)
                } ?: noUpdate
                val stableInfo = stableReleaseJson?.let {
                    parseReleaseObject(it, currentVersion, hasUpdate = true)
                }?.takeIf { !it.isBeta } ?: noUpdate

                _updateInfo.value = channelInfo
                _stableUpdateInfo.value = stableInfo
                return@withContext channelInfo
            } catch (e: Exception) {
                Log.w(TAG, "Failed to check for updates: ${e.message}")
                null
            }
        }
    }

    private fun fetchBestReleaseCandidates(
        currentVersion: String,
        isBetaTester: Boolean,
        currentSha: String,
        currentIsBeta: Boolean,
        currentBuildTimeMs: Long
    ): Pair<JSONObject?, JSONObject?> {
        val releasesText = httpGet(GITHUB_RELEASES_API_URL)
        if (releasesText != null) {
            val array = runCatching { JSONArray(releasesText) }.getOrNull()
            if (array != null && array.length() > 0) {
                val stableBest = findBestUpdate(
                    releases = array,
                    currentVersion = currentVersion,
                    isBetaTester = false,
                    currentSha = currentSha,
                    currentIsBeta = currentIsBeta,
                    currentBuildTimeMs = currentBuildTimeMs
                )
                val channelBest = if (!isBetaTester) {
                    stableBest
                } else {
                    findBestUpdate(
                        releases = array,
                        currentVersion = currentVersion,
                        isBetaTester = true,
                        currentSha = currentSha,
                        currentIsBeta = currentIsBeta,
                        currentBuildTimeMs = currentBuildTimeMs
                    )
                }
                return channelBest to stableBest
            }
        }

        // Fallback to stable latest tag
        val latestText = httpGet(GITHUB_LATEST_RELEASE_URL) ?: return null to null
        val latestObj = runCatching { JSONObject(latestText) }.getOrNull() ?: return null to null
        val tagName = latestObj.optString("tag_name", "")
        val name = latestObj.optString("name", "")
        val body = latestObj.optString("body", "")
        val latestVersion = extractVersion(name, tagName)
        val isPrerelease = latestObj.optBoolean("prerelease", false) ||
            tagName.contains("beta", ignoreCase = true) ||
            name.contains("beta", ignoreCase = true)

        if (isPrerelease && !isBetaTester) return null to null

        val remoteSha = extractCommitShaFromBody(body)
        val publishedMs = parseIsoMillis(latestObj.optString("published_at", ""))
        val isNewerSameBeta = isBetaTester && isPrerelease && currentIsBeta &&
            isVersionEqual(latestVersion, currentVersion) &&
            hasNewerCommit(remoteSha, currentSha, publishedMs, currentBuildTimeMs)
        val isPromotionToStable = !isPrerelease && currentIsBeta && isVersionEqual(latestVersion, currentVersion)

        val shouldUpdate = isVersionGreater(latestVersion, currentVersion) || isPromotionToStable || isNewerSameBeta
        val candidate = if (shouldUpdate) latestObj else null
        val stableCandidate = if (candidate != null && !isPrerelease) candidate else null
        return candidate to stableCandidate
    }

    private fun findBestUpdate(
        releases: JSONArray,
        currentVersion: String,
        isBetaTester: Boolean,
        currentSha: String,
        currentIsBeta: Boolean,
        currentBuildTimeMs: Long
    ): JSONObject? {
        var bestCandidate: JSONObject? = null
        var bestVersion = "0.0.0"
        var bestIsBeta = true

        for (i in 0 until releases.length()) {
            val rel = releases.optJSONObject(i) ?: continue
            if (rel.optBoolean("draft", false)) continue

            val tagName = rel.optString("tag_name", "")
            val name = rel.optString("name", "")
            val body = rel.optString("body", "")
            val isBetaRelease = rel.optBoolean("prerelease", false) ||
                tagName.contains("beta", ignoreCase = true) ||
                name.contains("beta", ignoreCase = true)

            if (isBetaRelease && !isBetaTester) continue

            val v = extractVersion(name, tagName)
            val remoteSha = extractCommitShaFromBody(body)
            val publishedMs = parseIsoMillis(rel.optString("published_at", ""))

            val isGreater = isVersionGreater(v, currentVersion)
            val isPromotionToStable = !isBetaRelease && currentIsBeta && isVersionEqual(v, currentVersion)
            val isSameBetaWithNewerCommit = isBetaTester && isBetaRelease && currentIsBeta &&
                isVersionEqual(v, currentVersion) &&
                hasNewerCommit(remoteSha, currentSha, publishedMs, currentBuildTimeMs)

            if (isGreater || isPromotionToStable || isSameBetaWithNewerCommit) {
                val beatsBest = bestCandidate == null ||
                    isVersionGreater(v, bestVersion) ||
                    (isVersionEqual(v, bestVersion) && bestIsBeta && !isBetaRelease)

                if (beatsBest) {
                    bestCandidate = rel
                    bestVersion = v
                    bestIsBeta = isBetaRelease
                }
            }
        }
        return bestCandidate
    }

    private fun hasNewerCommit(
        remoteSha: String,
        currentSha: String,
        publishedMs: Long,
        currentBuildTimeMs: Long
    ): Boolean {
        if (remoteSha.isNotEmpty() && currentSha.isNotEmpty()) {
            return !remoteSha.equals(currentSha, ignoreCase = true) &&
                !remoteSha.startsWith(currentSha.take(7), ignoreCase = true) &&
                !currentSha.startsWith(remoteSha.take(7), ignoreCase = true)
        }
        return publishedMs > currentBuildTimeMs + 120_000L
    }

    private fun parseReleaseObject(
        json: JSONObject,
        currentVersion: String,
        hasUpdate: Boolean
    ): BigCalendarUpdateInfo {
        val tagName = json.optString("tag_name", "")
        val name = json.optString("name", "")
        val rawBody = json.optString("body", "")
        val publishedAt = json.optString("published_at", "")
        val isBeta = json.optBoolean("prerelease", false) ||
            tagName.contains("beta", ignoreCase = true) ||
            name.contains("beta", ignoreCase = true)
        val latestVersion = extractVersion(name, tagName)

        var apkUrl = ""
        val assets = json.optJSONArray("assets")
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val assetName = asset.optString("name", "")
                if (assetName.endsWith(".apk", ignoreCase = true) &&
                    (assetName.contains("Big_Calendar", ignoreCase = true) || apkUrl.isEmpty())
                ) {
                    apkUrl = asset.optString("browser_download_url", "")
                    if (assetName.contains("Big_Calendar", ignoreCase = true)) break
                }
            }
        }
        if (apkUrl.isEmpty() && tagName.isNotEmpty()) {
            apkUrl = "${APK_FALLBACK_URL_PREFIX}$tagName/Big_Calendar-release.apk"
        }

        return BigCalendarUpdateInfo(
            hasUpdate = hasUpdate,
            latestVersion = latestVersion,
            currentVersion = currentVersion,
            releaseNotes = cleanReleaseBody(rawBody),
            downloadUrl = apkUrl,
            publishedAt = publishedAt,
            isBeta = isBeta
        )
    }

    /**
     * Strips download footers, redundant top release headings, and Unicode emojis
     * so in-app changelogs remain minimalist and emoji-free.
     */
    internal fun cleanReleaseBody(rawBody: String): String {
        val cleanedLines = mutableListOf<String>()
        var inDownloadFooter = false
        for (rawLine in rawBody.lines()) {
            val trimmed = rawLine.trim()
            if (trimmed.equals("### Direct APK Download", ignoreCase = true)) {
                inDownloadFooter = true
                continue
            }
            if (inDownloadFooter) {
                if (trimmed.startsWith("- [Download Release APK]", ignoreCase = true) ||
                    trimmed.startsWith("Built automatically from commit", ignoreCase = true) ||
                    trimmed.isEmpty()
                ) {
                    continue
                }
                inDownloadFooter = false
            }
            if (trimmed.startsWith("Built automatically from commit", ignoreCase = true) ||
                trimmed.startsWith("**APK SHA256", ignoreCase = true)
            ) {
                continue
            }
            val withoutEmojis = stripEmojis(trimmed)
            if (withoutEmojis.isNotEmpty()) {
                cleanedLines.add(withoutEmojis)
            }
        }
        // Drop redundant top heading like "### Big Calendar v1.9.0" when details follow
        if (cleanedLines.size > 1 &&
            cleanedLines.first().startsWith("#") &&
            cleanedLines.first().contains("Big Calendar", ignoreCase = true)
        ) {
            cleanedLines.removeAt(0)
        }
        return cleanedLines.joinToString("\n").trim()
    }

    internal fun stripEmojis(input: String): String {
        if (input.isEmpty()) return input
        val sb = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            val cp = input.codePointAt(i)
            val charCount = Character.charCount(cp)
            val isEmoji = cp in 0x1F000..0x1FAFF ||
                cp in 0x2600..0x27BF ||
                cp in 0x231A..0x23FA ||
                cp in 0xFE00..0xFE0F ||
                cp == 0x200D ||
                cp == 0x20E3 ||
                cp in 0xE0020..0xE007F
            if (!isEmoji) {
                sb.appendCodePoint(cp)
            }
            i += charCount
        }
        return sb.toString().replace(Regex("\\s{2,}"), " ").trim()
    }

    private fun openHttpsConnection(
        urlString: String,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
        acceptHeader: String? = null
    ): HttpURLConnection {
        var currentUrl = urlString
        var redirects = 0
        while (redirects < 6) {
            val url = URL(currentUrl)
            if (!url.protocol.equals("https", ignoreCase = true)) {
                throw SecurityException("Only HTTPS connections are allowed: ${url.protocol}")
            }
            val connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                setRequestProperty("User-Agent", "TheBigCalendar-Android")
                if (!acceptHeader.isNullOrBlank()) {
                    setRequestProperty("Accept", acceptHeader)
                }
            }
            val code = connection.responseCode
            if (code in 300..399) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                if (!location.isNullOrBlank()) {
                    currentUrl = URL(url, location).toString()
                    redirects++
                    continue
                }
            }
            return connection
        }
        throw IllegalStateException("Too many redirects")
    }

    private fun httpGet(urlString: String): String? {
        var connection: HttpURLConnection? = null
        return try {
            connection = openHttpsConnection(
                urlString = urlString,
                connectTimeoutMs = 10_000,
                readTimeoutMs = 10_000,
                acceptHeader = "application/vnd.github.v3+json"
            )
            if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                connection.inputStream.bufferedReader().use { it.readText() }
            } else {
                Log.w(TAG, "GitHub API returned HTTP ${connection.responseCode} for $urlString")
                null
            }
        } catch (e: Exception) {
            Log.w(TAG, "HTTP GET failed for $urlString: ${e.message}")
            null
        } finally {
            connection?.disconnect()
        }
    }

    suspend fun downloadUpdate(context: Context, downloadUrl: String, versionName: String) {
        withContext(Dispatchers.IO) {
            var connection: HttpURLConnection? = null
            try {
                _downloadState.value = BigCalendarDownloadState.Downloading(0)

                val downloadDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                    ?: File(context.filesDir, "updates").apply { mkdirs() }
                if (!downloadDir.exists()) {
                    downloadDir.mkdirs()
                }

                // Clear previous downloaded APKs before writing a new one
                downloadDir.listFiles()?.forEach { oldFile ->
                    if (oldFile.name.endsWith(".apk", ignoreCase = true)) {
                        runCatching { oldFile.delete() }
                    }
                }

                val safeVersion = versionName.replace(Regex("[^A-Za-z0-9._-]"), "_")
                val targetFile = File(downloadDir, "BigCalendar-$safeVersion.apk")

                connection = openHttpsConnection(
                    urlString = downloadUrl,
                    connectTimeoutMs = 15_000,
                    readTimeoutMs = 30_000
                )

                if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                    _downloadState.value = BigCalendarDownloadState.Error(
                        context.getString(R.string.update_download_failed, "HTTP ${connection.responseCode}")
                    )
                    return@withContext
                }

                val totalBytes = connection.contentLengthLong
                var downloadedBytes = 0L
                val buffer = ByteArray(16 * 1024)

                connection.inputStream.use { input ->
                    FileOutputStream(targetFile).use { output ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloadedBytes += read
                            if (totalBytes > 0L) {
                                val pct = ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                _downloadState.value = BigCalendarDownloadState.Downloading(pct)
                            }
                        }
                        output.flush()
                    }
                }

                if (!targetFile.exists() || targetFile.length() < 100_000L) {
                    runCatching { targetFile.delete() }
                    _downloadState.value = BigCalendarDownloadState.Error(
                        context.getString(R.string.update_download_failed, "APK")
                    )
                    return@withContext
                }

                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putString(PREF_DOWNLOADED_APK_PATH, targetFile.absolutePath).apply()

                _downloadState.value = BigCalendarDownloadState.Downloaded(targetFile.absolutePath)
                withContext(Dispatchers.Main) {
                    installApk(context, targetFile)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error downloading APK: ${e.message}", e)
                _downloadState.value = BigCalendarDownloadState.Error(
                    e.message ?: context.getString(R.string.update_network_error)
                )
            } finally {
                connection?.disconnect()
            }
        }
    }

    fun installApk(context: Context, apkFile: File) {
        try {
            if (!apkFile.exists()) {
                _downloadState.value = BigCalendarDownloadState.Error(
                    context.getString(R.string.update_download_failed, "missing file")
                )
                return
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                !context.packageManager.canRequestPackageInstalls()
            ) {
                _downloadState.value = BigCalendarDownloadState.Error(
                    context.getString(R.string.update_permission_required)
                )
                val settingsIntent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(settingsIntent)
                return
            }

            _downloadState.value = BigCalendarDownloadState.Installing
            val contentUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start APK installer: ${e.message}", e)
            _downloadState.value = BigCalendarDownloadState.Error(
                e.message ?: context.getString(R.string.update_check_failed)
            )
        }
    }

    fun cleanupDownloadedApk(context: Context) {
        try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val savedPath = prefs.getString(PREF_DOWNLOADED_APK_PATH, null)
            if (!savedPath.isNullOrEmpty()) {
                runCatching { File(savedPath).delete() }
                prefs.edit().remove(PREF_DOWNLOADED_APK_PATH).apply()
            }
            context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)?.listFiles()?.forEach { file ->
                if (file.name.endsWith(".apk", ignoreCase = true)) {
                    runCatching { file.delete() }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Cleanup APK error: ${e.message}")
        }
    }

    fun resetDownloadState() {
        _downloadState.value = BigCalendarDownloadState.Idle
    }

    fun getAppVersionName(context: Context): String {
        return try {
            val pInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            pInfo.versionName ?: BuildConfig.VERSION_NAME
        } catch (_: Exception) {
            BuildConfig.VERSION_NAME
        }
    }

    private fun extractVersion(name: String, tagName: String): String {
        val regex = Regex("v?(\\d+\\.\\d+(?:\\.\\d+)?)")
        val tagMatch = regex.find(tagName)
        if (tagMatch != null) return tagMatch.groupValues[1]
        val nameMatch = regex.find(name)
        if (nameMatch != null) return nameMatch.groupValues[1]
        return "0.0.0"
    }

    private fun isVersionGreater(v1: String, v2: String): Boolean {
        val parts1 = v1.removePrefix("v").substringBefore("-").split(".").mapNotNull { it.toIntOrNull() }
        val parts2 = v2.removePrefix("v").substringBefore("-").split(".").mapNotNull { it.toIntOrNull() }
        val maxLen = maxOf(parts1.size, parts2.size)
        for (i in 0 until maxLen) {
            val p1 = parts1.getOrElse(i) { 0 }
            val p2 = parts2.getOrElse(i) { 0 }
            if (p1 > p2) return true
            if (p1 < p2) return false
        }
        return false
    }

    private fun isVersionEqual(v1: String, v2: String): Boolean {
        val parts1 = v1.removePrefix("v").substringBefore("-").split(".").mapNotNull { it.toIntOrNull() }
        val parts2 = v2.removePrefix("v").substringBefore("-").split(".").mapNotNull { it.toIntOrNull() }
        val maxLen = maxOf(parts1.size, parts2.size)
        for (i in 0 until maxLen) {
            val p1 = parts1.getOrElse(i) { 0 }
            val p2 = parts2.getOrElse(i) { 0 }
            if (p1 != p2) return false
        }
        return true
    }

    private fun extractCommitShaFromBody(body: String): String {
        val regex = Regex("Built automatically from commit [`']?([0-9a-fA-F]{7,40})[`']?")
        return regex.find(body)?.groupValues?.getOrNull(1)?.trim() ?: ""
    }

    private fun parseIsoMillis(iso: String): Long {
        if (iso.isBlank()) return 0L
        return runCatching { Instant.parse(iso).toEpochMilli() }.getOrDefault(0L)
    }
}

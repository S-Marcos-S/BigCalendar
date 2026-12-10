package com.mss.thebigcalendar.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.mss.thebigcalendar.crypto.SecretStorage
import com.mss.thebigcalendar.data.model.CalendarFilterOptions
import com.mss.thebigcalendar.data.model.Theme
import com.mss.thebigcalendar.data.model.AppIconMode
import com.mss.thebigcalendar.data.model.AnimationType
import com.mss.thebigcalendar.data.model.SidebarFilterVisibility
import com.mss.thebigcalendar.data.model.Language

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

// Extension property to create the DataStore instance
private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class SettingsRepository(private val context: Context) {

    private object PreferencesKeys {
        val THEME = stringPreferencesKey("theme")
        val APP_ICON_MODE = stringPreferencesKey("app_icon_mode")
        val WELCOME_NAME = stringPreferencesKey("welcome_name")
        val SHOW_HOLIDAYS = booleanPreferencesKey("show_holidays")
        val SHOW_EVENTS = booleanPreferencesKey("show_events")
        val SHOW_TASKS = booleanPreferencesKey("show_tasks")
        val SHOW_BIRTHDAYS = booleanPreferencesKey("show_birthdays")
        val SHOW_NOTES = booleanPreferencesKey("show_notes")
        val SHOW_COMMEMORATIVE = booleanPreferencesKey("show_commemorative")
        val SHOW_MOON_PHASES = booleanPreferencesKey("show_moon_phases")
        val SHOW_COMPLETED_ACTIVITIES = booleanPreferencesKey("show_completed_activities")
        val ANIMATION_TYPE = stringPreferencesKey("animation_type")
        val LANGUAGE = stringPreferencesKey("language")
        val CALENDAR_SCALE = stringPreferencesKey("calendar_scale")
        val HIDE_OTHER_MONTH_DAYS = booleanPreferencesKey("hide_other_month_days")
        val PURE_BLACK_THEME = booleanPreferencesKey("pure_black_theme")
        val GLASS_THEME = booleanPreferencesKey("glass_theme")
        val PRIMARY_COLOR = stringPreferencesKey("primary_color")
        val UNFIX_HEADERS_ON_SCROLL = booleanPreferencesKey("unfix_headers_on_scroll")
        
        // Sidebar filter visibility
        val SIDEBAR_SHOW_HOLIDAYS = booleanPreferencesKey("sidebar_show_holidays")
        val SIDEBAR_SHOW_EVENTS = booleanPreferencesKey("sidebar_show_events")
        val SIDEBAR_SHOW_TASKS = booleanPreferencesKey("sidebar_show_tasks")
        val SIDEBAR_SHOW_BIRTHDAYS = booleanPreferencesKey("sidebar_show_birthdays")
        val SIDEBAR_SHOW_NOTES = booleanPreferencesKey("sidebar_show_notes")
        val SIDEBAR_SHOW_COMPLETED_TASKS = booleanPreferencesKey("sidebar_show_completed_tasks")
        val SIDEBAR_SHOW_MOON_PHASES = booleanPreferencesKey("sidebar_show_moon_phases")
        val SIDEBAR_SHOW_COMMEMORATIVE = booleanPreferencesKey("sidebar_show_commemorative")

        // Auto Backup Settings
        val AUTO_BACKUP_ENABLED = booleanPreferencesKey("auto_backup_enabled")
        val AUTO_BACKUP_FREQUENCY = stringPreferencesKey("auto_backup_frequency")
        val AUTO_BACKUP_HOUR = stringPreferencesKey("auto_backup_hour")
        val AUTO_BACKUP_MINUTE = stringPreferencesKey("auto_backup_minute")
        val AUTO_BACKUP_TYPE = stringPreferencesKey("auto_backup_type")

        val CRASHLYTICS_ENABLED = booleanPreferencesKey("crashlytics_enabled")
        val HAS_SEEN_MAIN_ONBOARDING = booleanPreferencesKey("has_seen_main_onboarding")
        val BACKUP_DIRECTORY_URI = stringPreferencesKey("backup_directory_uri")
        val SYNCED_DEVICES_JSON = stringPreferencesKey("synced_devices_json")
        val IS_ENCRYPTION_ENABLED = booleanPreferencesKey("is_encryption_enabled")
        val ENCRYPTION_PASSWORD = stringPreferencesKey("encryption_password")
        val MAX_LOCAL_BACKUPS = intPreferencesKey("max_local_backups")
        val MAX_CLOUD_BACKUPS = intPreferencesKey("max_cloud_backups")
        val GEMINI_API_KEY = stringPreferencesKey("gemini_api_key")
        val GEMINI_VOICE_FEEDBACK = booleanPreferencesKey("gemini_voice_feedback")
        val GEMINI_MODEL = stringPreferencesKey("gemini_model")
        val IS_BETA_TESTER = booleanPreferencesKey("is_beta_tester")
        val IS_LAUNCHER_SYNC_ENABLED = booleanPreferencesKey("is_launcher_sync_enabled")
        val SYNC_LAUNCHER_TO_GOOGLE = booleanPreferencesKey("sync_launcher_to_google")
        val PENDING_LAUNCHER_GOOGLE_SYNC_IDS = stringSetPreferencesKey("pending_launcher_google_sync_ids")
        val DISMISSED_STABLE_UPDATE_VERSION = stringPreferencesKey("dismissed_stable_update_version")
    }

    val isEncryptionEnabled: Flow<Boolean> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.IS_ENCRYPTION_ENABLED] ?: false
        }

    val encryptionPassword: Flow<String> = context.dataStore.data
        .map { preferences ->
            val raw = preferences[PreferencesKeys.ENCRYPTION_PASSWORD] ?: ""
            SecretStorage.decrypt(raw)
        }

    suspend fun saveEncryptionSettings(enabled: Boolean, password: String) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.IS_ENCRYPTION_ENABLED] = enabled
            preferences[PreferencesKeys.ENCRYPTION_PASSWORD] = if (password.isEmpty()) {
                ""
            } else {
                SecretStorage.encrypt(password)
            }
        }
    }

    /**
     * Migrates any legacy plaintext secrets in DataStore to AndroidKeyStore-backed encryption.
     */
    suspend fun migrateLegacySecretsIfNeeded() {
        context.dataStore.edit { preferences ->
            val storedPassword = preferences[PreferencesKeys.ENCRYPTION_PASSWORD]
            if (!storedPassword.isNullOrEmpty() && !SecretStorage.isEncryptedValue(storedPassword)) {
                preferences[PreferencesKeys.ENCRYPTION_PASSWORD] = SecretStorage.encrypt(storedPassword)
            }
            val storedApiKey = preferences[PreferencesKeys.GEMINI_API_KEY]
            if (!storedApiKey.isNullOrEmpty() && !SecretStorage.isEncryptedValue(storedApiKey)) {
                preferences[PreferencesKeys.GEMINI_API_KEY] = SecretStorage.encrypt(storedApiKey.trim())
            }
        }
    }

    val syncedDevicesJson: Flow<String> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.SYNCED_DEVICES_JSON] ?: "[]"
        }

    suspend fun saveSyncedDevicesJson(jsonString: String) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.SYNCED_DEVICES_JSON] = jsonString
        }
    }

    val backupDirectoryUri: Flow<String?> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.BACKUP_DIRECTORY_URI]
        }

    suspend fun saveBackupDirectoryUri(uri: String) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.BACKUP_DIRECTORY_URI] = uri
        }
    }

    val maxLocalBackups: Flow<Int> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.MAX_LOCAL_BACKUPS] ?: 10
        }

    val maxCloudBackups: Flow<Int> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.MAX_CLOUD_BACKUPS] ?: 10
        }

    suspend fun saveMaxLocalBackups(max: Int) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.MAX_LOCAL_BACKUPS] = max
        }
    }

    suspend fun saveMaxCloudBackups(max: Int) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.MAX_CLOUD_BACKUPS] = max
        }
    }

    val hasSeenMainOnboarding: Flow<Boolean> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.HAS_SEEN_MAIN_ONBOARDING] ?: false
        }

    suspend fun setHasSeenMainOnboarding(seen: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.HAS_SEEN_MAIN_ONBOARDING] = seen
        }
    }

    val isCrashlyticsEnabled: Flow<Boolean> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.CRASHLYTICS_ENABLED] ?: false
        }

    suspend fun setCrashlyticsEnabled(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.CRASHLYTICS_ENABLED] = enabled
        }
    }

    val theme: Flow<Theme> = context.dataStore.data
        .map { preferences ->
            val themeName = preferences[PreferencesKeys.THEME] ?: Theme.SYSTEM.name
            try {
                Theme.valueOf(themeName)
            } catch (e: Exception) {
                Theme.SYSTEM
            }
        }

    val appIconMode: Flow<AppIconMode> = context.dataStore.data
        .map { preferences ->
            val iconModeName = preferences[PreferencesKeys.APP_ICON_MODE] ?: AppIconMode.DYNAMIC.name
            try {
                AppIconMode.valueOf(iconModeName)
            } catch (e: Exception) {
                AppIconMode.DYNAMIC
            }
        }

    val welcomeName: Flow<String> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.WELCOME_NAME] ?: ""
        }

    val showMoonPhases: Flow<Boolean> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.SHOW_MOON_PHASES] ?: false
        }

    val showCompletedActivities: Flow<Boolean> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.SHOW_COMPLETED_ACTIVITIES] ?: true
        }

    val animationType: Flow<AnimationType> = context.dataStore.data
        .map { preferences ->
            val animationName = preferences[PreferencesKeys.ANIMATION_TYPE] ?: AnimationType.SLIDE.name
            AnimationType.valueOf(animationName)
        }

    val language: Flow<Language> = context.dataStore.data
        .map { preferences ->
            val languageCode = preferences[PreferencesKeys.LANGUAGE] ?: Language.SYSTEM.code
            Language.fromCode(languageCode)
        }

    // Calendar scale (persisted as String to ensure compatibility)
    val calendarScale: Flow<Float> = context.dataStore.data
        .map { preferences ->
            val raw = preferences[PreferencesKeys.CALENDAR_SCALE]
            raw?.toFloatOrNull() ?: 1f
        }

    suspend fun setCalendarScale(scale: Float) {
        context.dataStore.edit { prefs ->
            prefs[PreferencesKeys.CALENDAR_SCALE] = scale.toString()
        }
    }

    val hideOtherMonthDays: Flow<Boolean> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.HIDE_OTHER_MONTH_DAYS] ?: false
        }

    suspend fun setHideOtherMonthDays(hide: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[PreferencesKeys.HIDE_OTHER_MONTH_DAYS] = hide
        }
    }

    val pureBlackTheme: Flow<Boolean> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.PURE_BLACK_THEME] ?: false
        }

    suspend fun setPureBlackTheme(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[PreferencesKeys.PURE_BLACK_THEME] = enabled
        }
    }

    val glassTheme: Flow<Boolean> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.GLASS_THEME] ?: false
        }

    suspend fun saveGlassTheme(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[PreferencesKeys.GLASS_THEME] = enabled
        }
    }

    val unfixHeadersOnScroll: Flow<Boolean> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.UNFIX_HEADERS_ON_SCROLL] ?: true
        }

    suspend fun setUnfixHeadersOnScroll(unfix: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[PreferencesKeys.UNFIX_HEADERS_ON_SCROLL] = unfix
        }
    }

    val primaryColor: Flow<String> = context.dataStore.data
        .map { preferences ->
            val savedColor = preferences[PreferencesKeys.PRIMARY_COLOR]
            when {
                savedColor == null -> "AUTO" // Primeira vez - usar automático
                else -> savedColor // Manter valor personalizado
            }
        }

    suspend fun setPrimaryColor(colorHex: String) {
        context.dataStore.edit { prefs ->
            prefs[PreferencesKeys.PRIMARY_COLOR] = colorHex
        }
    }

    val sidebarFilterVisibility: Flow<SidebarFilterVisibility> = context.dataStore.data
        .map { preferences ->
            SidebarFilterVisibility(
                showHolidays = preferences[PreferencesKeys.SIDEBAR_SHOW_HOLIDAYS] ?: true,
                showEvents = preferences[PreferencesKeys.SIDEBAR_SHOW_EVENTS] ?: true,
                showTasks = preferences[PreferencesKeys.SIDEBAR_SHOW_TASKS] ?: true,
                showBirthdays = preferences[PreferencesKeys.SIDEBAR_SHOW_BIRTHDAYS] ?: true,
                showNotes = preferences[PreferencesKeys.SIDEBAR_SHOW_NOTES] ?: true,
                showCompletedTasks = preferences[PreferencesKeys.SIDEBAR_SHOW_COMPLETED_TASKS] ?: true,
                showMoonPhases = preferences[PreferencesKeys.SIDEBAR_SHOW_MOON_PHASES] ?: true,
                showCommemorative = preferences[PreferencesKeys.SIDEBAR_SHOW_COMMEMORATIVE] ?: true
            )
        }

    val autoBackupSettings: Flow<AutoBackupSettings> = context.dataStore.data
        .map { preferences ->
            AutoBackupSettings(
                enabled = preferences[PreferencesKeys.AUTO_BACKUP_ENABLED] ?: false,
                frequency = BackupFrequency.valueOf(preferences[PreferencesKeys.AUTO_BACKUP_FREQUENCY] ?: BackupFrequency.DAILY.name),
                hour = preferences[PreferencesKeys.AUTO_BACKUP_HOUR]?.toIntOrNull() ?: 2,
                minute = preferences[PreferencesKeys.AUTO_BACKUP_MINUTE]?.toIntOrNull() ?: 0,
                backupType = BackupType.valueOf(preferences[PreferencesKeys.AUTO_BACKUP_TYPE] ?: BackupType.LOCAL.name)
            )
        }



            val filterOptions: Flow<CalendarFilterOptions> = context.dataStore.data
        .map { preferences ->
            CalendarFilterOptions(
                showHolidays = preferences[PreferencesKeys.SHOW_HOLIDAYS] ?: true,
                showEvents = preferences[PreferencesKeys.SHOW_EVENTS] ?: true,
                showTasks = preferences[PreferencesKeys.SHOW_TASKS] ?: true,
                showBirthdays = preferences[PreferencesKeys.SHOW_BIRTHDAYS] ?: true,
                showNotes = preferences[PreferencesKeys.SHOW_NOTES] ?: true,
                showCommemorative = preferences[PreferencesKeys.SHOW_COMMEMORATIVE] ?: true
            )
        }

    suspend fun saveTheme(theme: Theme) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.THEME] = theme.name
        }
    }

    suspend fun saveAppIconMode(mode: AppIconMode) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.APP_ICON_MODE] = mode.name
        }
    }

    suspend fun saveWelcomeName(name: String) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.WELCOME_NAME] = name
        }
    }

    suspend fun saveFilterOptions(filterOptions: CalendarFilterOptions) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.SHOW_HOLIDAYS] = filterOptions.showHolidays
            preferences[PreferencesKeys.SHOW_EVENTS] = filterOptions.showEvents
            preferences[PreferencesKeys.SHOW_TASKS] = filterOptions.showTasks
            preferences[PreferencesKeys.SHOW_BIRTHDAYS] = filterOptions.showBirthdays
            preferences[PreferencesKeys.SHOW_NOTES] = filterOptions.showNotes
            preferences[PreferencesKeys.SHOW_COMMEMORATIVE] = filterOptions.showCommemorative
        }
    }

    suspend fun saveShowMoonPhases(showMoonPhases: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.SHOW_MOON_PHASES] = showMoonPhases
        }
    }

    suspend fun saveShowCompletedActivities(showCompletedActivities: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.SHOW_COMPLETED_ACTIVITIES] = showCompletedActivities
        }
    }

    suspend fun saveAnimationType(animationType: AnimationType) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.ANIMATION_TYPE] = animationType.name
        }
    }

    suspend fun saveLanguage(language: Language) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.LANGUAGE] = language.code
        }
        // Also save to SharedPreferences for immediate reload in MainActivity
        val sharedPrefs = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
        sharedPrefs.edit().putString("selected_language", language.code).apply()
    }

            suspend fun saveSidebarFilterVisibility(visibility: SidebarFilterVisibility) {
            context.dataStore.edit { preferences ->
                preferences[PreferencesKeys.SIDEBAR_SHOW_HOLIDAYS] = visibility.showHolidays
                preferences[PreferencesKeys.SIDEBAR_SHOW_EVENTS] = visibility.showEvents
                preferences[PreferencesKeys.SIDEBAR_SHOW_TASKS] = visibility.showTasks
                preferences[PreferencesKeys.SIDEBAR_SHOW_BIRTHDAYS] = visibility.showBirthdays
                preferences[PreferencesKeys.SIDEBAR_SHOW_NOTES] = visibility.showNotes
                preferences[PreferencesKeys.SIDEBAR_SHOW_COMPLETED_TASKS] = visibility.showCompletedTasks
                preferences[PreferencesKeys.SIDEBAR_SHOW_MOON_PHASES] = visibility.showMoonPhases
                preferences[PreferencesKeys.SIDEBAR_SHOW_COMMEMORATIVE] = visibility.showCommemorative
            }
        }
    
        suspend fun saveAutoBackupSettings(settings: AutoBackupSettings) {
            context.dataStore.edit { preferences ->
                preferences[PreferencesKeys.AUTO_BACKUP_ENABLED] = settings.enabled
                preferences[PreferencesKeys.AUTO_BACKUP_FREQUENCY] = settings.frequency.name
                preferences[PreferencesKeys.AUTO_BACKUP_HOUR] = settings.hour.toString()
                preferences[PreferencesKeys.AUTO_BACKUP_MINUTE] = settings.minute.toString()
                preferences[PreferencesKeys.AUTO_BACKUP_TYPE] = settings.backupType.name
            }
        }

        val geminiApiKey: Flow<String> = context.dataStore.data
            .map { preferences ->
                val raw = preferences[PreferencesKeys.GEMINI_API_KEY] ?: ""
                SecretStorage.decrypt(raw)
            }

        suspend fun saveGeminiApiKey(apiKey: String) {
            val trimmed = apiKey.trim()
            context.dataStore.edit { preferences ->
                preferences[PreferencesKeys.GEMINI_API_KEY] = if (trimmed.isEmpty()) {
                    ""
                } else {
                    SecretStorage.encrypt(trimmed)
                }
            }
        }

        val geminiVoiceFeedback: Flow<Boolean> = context.dataStore.data
            .map { preferences ->
                preferences[PreferencesKeys.GEMINI_VOICE_FEEDBACK] ?: true
            }

        suspend fun saveGeminiVoiceFeedback(enabled: Boolean) {
            context.dataStore.edit { preferences ->
                preferences[PreferencesKeys.GEMINI_VOICE_FEEDBACK] = enabled
            }
        }

        val geminiModel: Flow<String> = context.dataStore.data
            .map { preferences ->
                preferences[PreferencesKeys.GEMINI_MODEL] ?: "gemini-3.6-flash"
            }

        suspend fun saveGeminiModel(model: String) {
            context.dataStore.edit { preferences ->
                preferences[PreferencesKeys.GEMINI_MODEL] = model.trim()
            }
        }

        val isBetaTester: Flow<Boolean> = context.dataStore.data
            .map { preferences ->
                preferences[PreferencesKeys.IS_BETA_TESTER] ?: com.mss.thebigcalendar.BuildConfig.IS_BETA_BUILD
            }

        suspend fun setBetaTester(enabled: Boolean) {
            context.dataStore.edit { preferences ->
                preferences[PreferencesKeys.IS_BETA_TESTER] = enabled
            }
        }

        val isLauncherSyncEnabled: Flow<Boolean> = context.dataStore.data
            .map { preferences ->
                preferences[PreferencesKeys.IS_LAUNCHER_SYNC_ENABLED] ?: true
            }

        suspend fun setLauncherSyncEnabled(enabled: Boolean) {
            context.dataStore.edit { preferences ->
                preferences[PreferencesKeys.IS_LAUNCHER_SYNC_ENABLED] = enabled
            }
        }

        val syncLauncherToGoogle: Flow<Boolean> = context.dataStore.data
            .map { preferences ->
                preferences[PreferencesKeys.SYNC_LAUNCHER_TO_GOOGLE] ?: false
            }

        suspend fun setSyncLauncherToGoogle(enabled: Boolean) {
            context.dataStore.edit { preferences ->
                preferences[PreferencesKeys.SYNC_LAUNCHER_TO_GOOGLE] = enabled
            }
        }

        val pendingLauncherGoogleSyncIds: Flow<Set<String>> = context.dataStore.data
            .map { preferences ->
                preferences[PreferencesKeys.PENDING_LAUNCHER_GOOGLE_SYNC_IDS] ?: emptySet()
            }

        suspend fun addPendingLauncherGoogleSyncIds(ids: Set<String>) {
            if (ids.isEmpty()) return
            context.dataStore.edit { preferences ->
                val current = preferences[PreferencesKeys.PENDING_LAUNCHER_GOOGLE_SYNC_IDS] ?: emptySet()
                preferences[PreferencesKeys.PENDING_LAUNCHER_GOOGLE_SYNC_IDS] = current + ids
            }
        }

        suspend fun removePendingLauncherGoogleSyncIds(ids: Set<String>) {
            if (ids.isEmpty()) return
            context.dataStore.edit { preferences ->
                val current = preferences[PreferencesKeys.PENDING_LAUNCHER_GOOGLE_SYNC_IDS] ?: emptySet()
                preferences[PreferencesKeys.PENDING_LAUNCHER_GOOGLE_SYNC_IDS] = current - ids
            }
        }

        val dismissedStableUpdateVersion: Flow<String> = context.dataStore.data
            .map { preferences ->
                preferences[PreferencesKeys.DISMISSED_STABLE_UPDATE_VERSION] ?: ""
            }

        suspend fun saveDismissedStableUpdateVersion(version: String) {
            context.dataStore.edit { preferences ->
                preferences[PreferencesKeys.DISMISSED_STABLE_UPDATE_VERSION] = version
            }
        }
    }

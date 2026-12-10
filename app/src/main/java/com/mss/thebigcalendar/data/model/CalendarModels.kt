package com.mss.thebigcalendar.data.model

import android.content.Intent
import androidx.compose.runtime.Immutable
import com.google.android.gms.auth.api.signin.GoogleSignInAccount
import com.mss.thebigcalendar.data.service.BackupInfo
//import com.google.android.gms.common.config.GservicesValue.value
//import com.google.android.gms.common.config.GservicesValue.value
import com.google.api.services.drive.model.File as DriveFile
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.util.Collections.emptyList


enum class ActivityType {
    EVENT,
    TASK,
    NOTE,
    BIRTHDAY,
    COMMEMORATIVE
}

enum class VisibilityLevel {
    LOW,    // Baixa
    MEDIUM, // Média
    HIGH    // Alta
}


data class Activity(
    val id: String,
    val title: String,
    val description: String?,
    val date: String, // "yyyy-MM-dd"
    val startTime: LocalTime?,
    val endTime: LocalTime?,
    val isAllDay: Boolean,
    val location: String?,
    val categoryColor: String,
    val activityType: ActivityType, // Importante para diferenciar tarefas
    val recurrenceRule: String?,
    val notificationSettings: NotificationSettings = NotificationSettings(),
    val isCompleted: Boolean = false,
    val visibility: VisibilityLevel = VisibilityLevel.LOW, // Nova opção de visibilidade
    val showInCalendar: Boolean = true, // Nova opção para mostrar no calendário
    val isFromGoogle: Boolean = false,
    val excludedDates: List<String> = emptyList(), // Datas de instâncias recorrentes excluídas
    val excludedInstances: List<String> = emptyList(), // Instâncias específicas excluídas (para HOURLY)
    val wikipediaLink: String? = null, // Link para mais informações (usado em agendamentos JSON)
    val rollover: Boolean = false,
    val lastModified: Long = 0L
)

// Representa cada célula individual na grade do calendário
@Immutable
data class CalendarDay(
    val date: LocalDate,
    val isCurrentMonth: Boolean,
    val isSelected: Boolean = false,
    val isToday: Boolean = false,
    val tasks: List<Activity> = emptyList(), // NOVO: Lista de tarefas para este dia
    val holiday: Holiday? = null,
    val jsonHolidays: List<JsonHoliday> = emptyList(), // Agendamentos JSON importados
    val isWeekend: Boolean = false,
    val isNationalHoliday: Boolean = false,
    val isJsonHolidayDay: Boolean = false
)

// Definição da classe de filtros
data class FilterOptions(
    val showHolidays: Boolean = false,
    val showSaintDays: Boolean = false,
    val showEvents: Boolean = false,
    val showTasks: Boolean = false,
    val showNotes: Boolean = false,
    val showBirthdays: Boolean = false
)


// Classe de estado principal da UI
data class CalendarUiState(
    val displayedYearMonth: YearMonth = YearMonth.now(),
    val selectedDate: LocalDate = LocalDate.now(),
    val viewMode: ViewMode = ViewMode.MONTHLY,
    val theme: Theme = Theme.LIGHT,
    val welcomeName: String = "",
    val activities: List<Activity> = emptyList(),
    val nationalHolidays: Map<LocalDate, Holiday> = emptyMap(),
    val commemorativeDates: Map<LocalDate, Holiday> = emptyMap(),
    val filterOptions: CalendarFilterOptions = CalendarFilterOptions(),
    val isSidebarOpen: Boolean = false,
    val activityToEdit: Activity? = null,
    val activityIdToDelete: String? = null,
    val activityIdWithDeleteButtonVisible: String? = null,
    val saintInfoToShow: Holiday? = null,
    val currentSettingsScreen: String? = null,
    val calendarDays: List<CalendarDay> = emptyList(),
    val tasksForSelectedDate: List<Activity> = emptyList(), // NOVO: Lista de tarefas para o dia selecionado
    val recentlyCompletedTaskId: String? = null, // ID da tarefa recém finalizada para animar descendo
    val birthdaysForSelectedDate: List<Activity> = emptyList(), // Lista de aniversários para o dia selecionado
    val notesForSelectedDate: List<Activity> = emptyList(), // Lista de notas para o dia selecionado
    val animationType: AnimationType = AnimationType.SLIDE, // Tipo de animação selecionado
    val language: Language = Language.SYSTEM, // Idioma selecionado
    val holidaysForSelectedDate: List<Holiday> = emptyList(),
    val commemorativeDatesForSelectedDate: List<Holiday> = emptyList(),
    val googleSignInAccount: GoogleSignInAccount? = null,
    val signInIntent: Intent? = null,
    val loginMessage: String? = null,
    val isLoggingIn: Boolean = false,
    val isSyncing: Boolean = false,
    val syncErrorMessage: String? = null,
    val syncProgress: SyncProgress? = null,
    val searchQuery: String = "",
    val searchResults: List<SearchResult> = emptyList(),
    val isSearchScreenOpen: Boolean = false,
    val isChartScreenOpen: Boolean = false,
    val isNotesScreenOpen: Boolean = false,
    val isAlarmsScreenOpen: Boolean = false,
    val isSettingsScreenOpen: Boolean = false,
    val isCompletedTasksScreenOpen: Boolean = false,
    val deletedActivities: List<DeletedActivity> = emptyList(),
    val isPrintCalendarScreenOpen: Boolean = false,
    val isTrashScreenOpen: Boolean = false,
    val isBackupScreenOpen: Boolean = false,
    val backupMessage: String? = null,
    val isBackupError: Boolean = false,
    val isRestoringBackup: Boolean = false,
    val localBackupUriBeingRestored: String? = null,
    val restoreProgress: Float = 0f,
    val needsBackupDirectorySelection: Boolean = false,
    val backupDirectoryUri: String? = null,
    val backupFiles: List<BackupInfo> = emptyList(),
    val isListingLocalBackups: Boolean = false,
    val appIconMode: AppIconMode = AppIconMode.DYNAMIC,
    val showCompletedActivities: Boolean = false,
    val completedActivities: List<Activity> = emptyList(),
    val trashSortOrder: String = "newest_first",
    val lastGoogleSyncTime: Long = 0L,
    val showMoonPhases: Boolean = false,
    val isCalendarLoaded: Boolean = false,
    val isJsonConfigScreenOpen: Boolean = false,
    val selectedJsonFileName: String? = null,
    val selectedJsonUri: android.net.Uri? = null,
    val jsonCalendars: List<com.mss.thebigcalendar.data.model.JsonCalendar> = emptyList(),
    val jsonCalendarActivitiesForSelectedDate: Map<String, List<Activity>> = emptyMap(),
    val jsonHolidays: Map<String, List<JsonHoliday>> = emptyMap(), // MM-dd -> List<JsonHoliday>
    val jsonHolidayInfoToShow: JsonHoliday? = null,
    val showBackgroundPermissionDialog: Boolean = false,
    val showDeleteJsonCalendarDialog: Boolean = false,
    val jsonCalendarToDelete: com.mss.thebigcalendar.data.model.JsonCalendar? = null,
    val languageChangedMessage: String? = null, // Mensagem sobre mudança de idioma
    val sidebarFilterVisibility: SidebarFilterVisibility = SidebarFilterVisibility(),
    val calendarScale: Float = 1f,
    val isCalendarVisualizationSettingsOpen: Boolean = false,
    val isSyncScreenOpen: Boolean = false,
    val hideOtherMonthDays: Boolean = false,
    val pureBlackTheme: Boolean = false,
    val isGlassTheme: Boolean = false,
    val primaryColor: String = "AUTO",
    val unfixHeadersOnScroll: Boolean = true,

    // Cloud Backup State
    val cloudBackupFiles: List<DriveFile> = emptyList(),
    val isListingCloudBackups: Boolean = false,
    val cloudBackupError: String? = null,
    val isBackingUp: Boolean = false,
    val isRestoring: Boolean = false,
    val restoreMessage: String? = null,
    val isRestoreError: Boolean = false,
    val autoBackupSettings: com.mss.thebigcalendar.data.repository.AutoBackupSettings = com.mss.thebigcalendar.data.repository.AutoBackupSettings(
        enabled = false,
        frequency = com.mss.thebigcalendar.data.repository.BackupFrequency.DAILY,
        hour = 2,
        minute = 0,
        backupType = com.mss.thebigcalendar.data.repository.BackupType.LOCAL
    ),
    val isCrashlyticsEnabled: Boolean = false,
    val hasSeenMainOnboarding: Boolean = false,
    val syncedDevices: List<SyncedDevice> = emptyList(),
    val isLauncherSyncEnabled: Boolean = true,
    val syncLauncherToGoogle: Boolean = false,
    val isLauncherInstalled: Boolean = false,
    val isSyncingLauncher: Boolean = false,
    val isEncryptionEnabled: Boolean = false,
    val encryptionPassword: String = "",
    val showDecryptionDialog: Boolean = false,
    val decryptionBackupUri: String? = null,
    val decryptionCloudFileId: String? = null,
    val decryptionCloudFileName: String? = null,
    val decryptionErrorMessage: String? = null,
    val duplicateGroups: List<List<Activity>> = emptyList(),
    val showDuplicateDialog: Boolean = false,
    val maxLocalBackups: Int = 10,
    val maxCloudBackups: Int = 10,
    val isGeminiAssistantOpen: Boolean = false,
    val isGeminiSettingsOpen: Boolean = false,
    val isGeminiProcessing: Boolean = false,
    val geminiApiKey: String = "",
    val geminiVoiceFeedback: Boolean = true,
    val geminiModel: String = "gemini-3.6-flash",
    val geminiLastPrompt: String = "",
    val geminiLastResult: GeminiCommandResult? = null,
    val geminiLastActivity: Activity? = null,
    val geminiPreviousActivity: Activity? = null,
    val geminiErrorMessage: String? = null,
    val geminiErrorDetails: String? = null,
    val canUndoGeminiAction: Boolean = false,

    // AI Print Assistant State
    val isAiPrintAssistantOpen: Boolean = false,
    val isAiPrintProcessing: Boolean = false,
    val aiPrintTemplates: List<CalendarAiTemplateSpec> = emptyList(),
    val activeAiPrintTemplate: CalendarAiTemplateSpec? = null,
    val aiPrintLastReplyMessage: String? = null,
    val aiPrintErrorMessage: String? = null,
    val aiPrintErrorDetails: String? = null,

    // App Update State
    val isBetaTester: Boolean = com.mss.thebigcalendar.BuildConfig.IS_BETA_BUILD,
    val showUpdateDialog: Boolean = false,
    val dismissedStableUpdateVersion: String = "",
    val isDismissedUpdateLoaded: Boolean = false
)

data class SyncedDevice(
    val platform: String,    // "windows", "linux", "wearos", "android"
    val deviceName: String,
    val lastSyncTime: Long
)

enum class Theme { LIGHT, DARK, SYSTEM, GLASS }
enum class AppIconMode { DYNAMIC, WHITE, BLACK }
enum class ViewMode { MONTHLY, YEARLY }
enum class HolidayType { NATIONAL, COMMEMORATIVE, JSON_IMPORT }
@Immutable
data class Holiday(val name: String, val date: String, val type: HolidayType, val summary: String? = null, val wikipediaLink: String? = null)
package com.mss.thebigcalendar

import android.Manifest
import android.content.Context
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import com.mss.thebigcalendar.data.model.ActivityType
import com.mss.thebigcalendar.data.model.AppIconMode
import com.mss.thebigcalendar.data.model.Language
import android.util.Log
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInAccount
import com.mss.thebigcalendar.data.model.Theme
import com.mss.thebigcalendar.ui.onboarding.OnboardingFlow
import com.mss.thebigcalendar.ui.screens.AlarmsScreen
import com.mss.thebigcalendar.ui.screens.BackupScreen
import com.mss.thebigcalendar.ui.screens.CalendarScreen
import com.mss.thebigcalendar.ui.screens.CalendarVisualizationSettingsScreen
import com.mss.thebigcalendar.ui.screens.ChartScreen
import com.mss.thebigcalendar.ui.screens.CompletedTasksScreen
import com.mss.thebigcalendar.ui.screens.GeneralSettingsScreen
import com.mss.thebigcalendar.ui.screens.JsonConfigScreen
import com.mss.thebigcalendar.ui.screens.PrintCalendarScreen
import com.mss.thebigcalendar.ui.screens.SchedulesScreen
import com.mss.thebigcalendar.ui.screens.SyncSettingsScreen
import com.mss.thebigcalendar.ui.screens.SearchScreen
import com.mss.thebigcalendar.ui.screens.TrashScreen
import com.mss.thebigcalendar.ui.theme.TheBigCalendarTheme
import com.mss.thebigcalendar.ui.theme.glass.GlassAppBackground
import com.mss.thebigcalendar.ui.viewmodel.CalendarViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.mss.thebigcalendar.ui.components.OnboardingOverlay
import com.mss.thebigcalendar.ui.components.UpdateChangelogDialog
import com.mss.thebigcalendar.update.BigCalendarUpdateManager
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme

class MainActivity : ComponentActivity() {

    private lateinit var viewModel: CalendarViewModel
    
    // ✅ Flag para detectar se o app já estava em execução
    companion object {
        const val ACTION_OPEN_GEMINI = "com.mss.thebigcalendar.action.OPEN_GEMINI"
        const val EXTRA_OPEN_GEMINI = "extra_open_gemini"
        const val ACTION_CREATE_ACTIVITY = "com.mss.thebigcalendar.action.CREATE_ACTIVITY"
        const val EXTRA_OPEN_CREATE_ACTIVITY = "extra_open_create_activity"
        const val EXTRA_ACTIVITY_TYPE = "extra_activity_type"

        private var isAppAlreadyRunning = false
        private var isActivityResumed = false
        private var wasActivityResumedBefore = false
        
        fun setAppRunningState(running: Boolean) {
            isAppAlreadyRunning = running
        }
        
        fun isAppAlreadyRunning(): Boolean {
            // ✅ App está em execução se:
            // 1. Estava rodando antes E
            // 2. A atividade já foi resumida pelo menos uma vez OU está atualmente resumida
            return isAppAlreadyRunning && (wasActivityResumedBefore || isActivityResumed)
        }
    }

    private val googleSignInLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data: Intent? = result.data
        val task = GoogleSignIn.getSignedInAccountFromIntent(data)
        viewModel.handleSignInResult(task)
    }
    
    private val storagePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        // Verificar se a permissão foi concedida
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (Environment.isExternalStorageManager()) {
                // Permissão de gerenciamento concedida
            }
        }
    }
    
    private val writePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            // Permissão de escrita concedida
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            // Permissão de notificação concedida
        }
    }

    private val jsonFilePickerLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        uri?.let {
            // Obter o nome do arquivo
            val fileName = getFileName(uri)
            
            // Abrir tela de configuração
            viewModel.openJsonConfigScreen(fileName, it)
        }
    }
    
    private fun getFileName(uri: Uri): String {
        return try {
            val cursor = contentResolver.query(uri, null, null, null, null)
            cursor?.use {
                if (it.moveToFirst()) {
                    val nameIndex = it.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (nameIndex >= 0) {
                        it.getString(nameIndex) ?: "arquivo.json"
                    } else {
                        "arquivo.json"
                    }
                } else {
                    "arquivo.json"
                }
            } ?: "arquivo.json"
        } catch (e: Exception) {
            "arquivo.json"
        }
    }


    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.onAttach(newBase))
    }

    private fun openJsonFilePicker() {
        jsonFilePickerLauncher.launch("application/json")
    }



    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()



        viewModel = ViewModelProvider(this).get(CalendarViewModel::class.java)
        
        handleIntent(intent)

        // ✅ Verificar se é um retorno via widget ou ícone do app
        val isAppAlreadyRunning = isAppAlreadyRunning()
        if (isAppAlreadyRunning) {
            // ✅ Se o app já está em execução, pular animação de carregamento
            viewModel.skipLoadingAnimation()
        }

        // Removido: requestIgnoreBatteryOptimizations() - agora será solicitado contextualmente
        
        // Configurar callback para o botão de voltar do sistema
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val state = viewModel.uiState.value
                when {
                    state.activityToEdit != null -> viewModel.closeCreateActivityModal()
                    state.isSidebarOpen -> viewModel.closeSidebar()
                    state.isGeminiAssistantOpen -> viewModel.closeGeminiAssistant()
                    state.isGeminiSettingsOpen -> viewModel.closeGeminiSettings()
                    state.isCalendarVisualizationSettingsOpen -> viewModel.closeCalendarVisualizationSettings()
                    state.isSyncScreenOpen -> viewModel.closeSyncSettings()
                    state.isSettingsScreenOpen -> viewModel.closeSettingsScreen()
                    state.isSearchScreenOpen -> viewModel.closeSearchScreen()
                    state.isChartScreenOpen -> viewModel.closeChartScreen()
                    state.isNotesScreenOpen -> viewModel.closeNotesScreen()
                    state.isAlarmsScreenOpen -> viewModel.closeAlarmsScreen()
                    state.isTrashScreenOpen -> viewModel.closeTrashScreen()
                    state.isBackupScreenOpen -> viewModel.closeBackupScreen()
                    state.isCompletedTasksScreenOpen -> viewModel.closeCompletedTasksScreen()
            state.isPrintCalendarScreenOpen -> viewModel.closePrintCalendarScreen()
                    state.isJsonConfigScreenOpen -> viewModel.closeJsonConfigScreen()
                    state.showUpdateDialog -> viewModel.dismissUpdateDialog()
                    else -> finish()
                }
            }
        })

        setContent {
            val uiState by viewModel.uiState.collectAsState()
            var isThemeLoaded by remember { mutableStateOf(false) }
            var showOnboarding by remember { mutableStateOf(true) }

            LaunchedEffect(Unit) {
                viewModel.uiState.first()
                isThemeLoaded = true
            }

            LaunchedEffect(uiState.signInIntent) {
                uiState.signInIntent?.let {
                    googleSignInLauncher.launch(it)
                    viewModel.onSignInLaunched() // Consome o evento
                }
            }

            if (isThemeLoaded) {
                val isGlassActive = uiState.isGlassTheme || uiState.theme == Theme.GLASS
                val resolvedDark = when (uiState.theme) {
                    Theme.LIGHT -> false
                    Theme.DARK -> true
                    else -> isSystemInDarkTheme()
                }
                TheBigCalendarTheme(
                    darkTheme = resolvedDark,
                    dynamicColor = true, // Sempre permitir cores dinâmicas
                    pureBlack = uiState.pureBlackTheme && resolvedDark,
                    primaryColorHex = uiState.primaryColor,
                    isGlassTheme = isGlassActive
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        if (isGlassActive) {
                            GlassAppBackground(
                                isDark = resolvedDark,
                                primaryColorHex = uiState.primaryColor
                            )
                        }
                    if (showOnboarding) {
                        OnboardingFlow(
                            isLoggingIn = uiState.isLoggingIn,
                            googleSignInAccount = uiState.googleSignInAccount,
                            cloudBackupFiles = uiState.cloudBackupFiles,
                            isListingCloudBackups = uiState.isListingCloudBackups,
                            isRestoring = uiState.isRestoring,
                            onCheckBackup = { viewModel.listCloudBackups() },
                            onRestoreBackup = { fileId, fileName, password -> viewModel.restoreFromCloudBackup(fileId, fileName, password) },
                            onComplete = {
                                showOnboarding = false
                            },
                            onGoogleSignIn = {
                                // Usar a função de login do Google existente
                                viewModel.onSignInClicked()
                            },
                            onRequestNotificationPermission = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                }
                            },
                            backupDirectoryUri = uiState.backupDirectoryUri,
                            backupFiles = uiState.backupFiles,
                            isListingLocalBackups = uiState.isListingLocalBackups,
                            isRestoringLocalBackup = uiState.isRestoringBackup,
                            localBackupUriBeingRestored = uiState.localBackupUriBeingRestored,
                            onBackupDirectorySelected = { uri -> viewModel.onBackupDirectorySelected(uri) },
                            onRestoreLocalBackup = { uriString -> viewModel.restoreFromBackup(uriString) },
                            onLoadLocalBackups = { viewModel.loadBackupFiles() },
                            isCrashlyticsEnabled = uiState.isCrashlyticsEnabled,
                            onCrashlyticsToggle = { viewModel.setCrashlyticsEnabled(it) },
                            showDecryptionDialog = uiState.showDecryptionDialog,
                            decryptionErrorMessage = uiState.decryptionErrorMessage,
                            decryptionBackupUri = uiState.decryptionBackupUri,
                            decryptionCloudFileId = uiState.decryptionCloudFileId,
                            decryptionCloudFileName = uiState.decryptionCloudFileName,
                            onConfirmDecryption = { password, backupUri, cloudFileId, cloudFileName ->
                                if (backupUri != null) {
                                    viewModel.restoreFromBackup(backupUri, password)
                                } else if (cloudFileId != null && cloudFileName != null) {
                                    viewModel.restoreFromCloudBackup(cloudFileId, cloudFileName, password)
                                }
                            },
                            onDismissDecryption = { viewModel.dismissDecryptionDialog() }
                        )


                    } else {
//... existing code ...
                        // Mostrar loading até o calendário estar carregado
                        if (!uiState.isCalendarLoaded) {
                            // Tela de loading com barra de progresso reta
                            androidx.compose.foundation.layout.Box(
                                modifier = androidx.compose.ui.Modifier
                                    .fillMaxSize()
                                    .background(MaterialTheme.colorScheme.background),
                                contentAlignment = androidx.compose.ui.Alignment.Center
                            ) {
//... existing code ...
                                androidx.compose.foundation.layout.Column(
                                    horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp)
                                ) {
                                    // Título
                                    androidx.compose.material3.Text(
                                        text = stringResource(id = R.string.main_loading_appointments),
                                        style = androidx.compose.material3.MaterialTheme.typography.headlineSmall,
                                        color = androidx.compose.material3.MaterialTheme.colorScheme.primary
                                    )
                                    
                                    // Controlar o progresso da animação
                                    var progress by androidx.compose.runtime.remember { 
                                        androidx.compose.runtime.mutableStateOf(0f) 
                                    }
                                    
                                    // Iniciar animação quando a tela aparece
                                    androidx.compose.runtime.LaunchedEffect(Unit) {
                                        kotlinx.coroutines.delay(50) // Pequeno delay para garantir que a tela esteja pronta
                                        progress = 1f // Anima de 0 para 1
                                    }
                                    
                                    // Animação fluída do progresso
                                    val animatedProgress = androidx.compose.animation.core.animateFloatAsState(
                                        targetValue = progress,
                                        animationSpec = androidx.compose.animation.core.tween(
                                            durationMillis = 600, // 1 segundo de animação
                                            easing = androidx.compose.animation.core.FastOutSlowInEasing
                                        ),
                                        label = "loading_animation"
                                    )
                                    
                                    // Barra de progresso reta com animação fluída
                                    androidx.compose.material3.LinearProgressIndicator(
                                        progress = animatedProgress.value,
                                        modifier = androidx.compose.ui.Modifier
                                            .width(200.dp)
                                            .height(6.dp),
                                        color = androidx.compose.material3.MaterialTheme.colorScheme.primary,
                                        trackColor = androidx.compose.material3.MaterialTheme.colorScheme.surfaceVariant
                                    )
                                    
                                    // Texto de progresso em porcentagem com animação
                                    androidx.compose.material3.Text(
                                        text = stringResource(id = R.string.main_loading_progress, (animatedProgress.value * 100).toInt()),
                                        style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                                        color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        } else {
                            when {
                        uiState.isJsonConfigScreenOpen -> {
                            val hasMilitaryImported = uiState.jsonCalendars.any { it.id == "PREDEFINED_MILITARY_HOLIDAYS" }
                            val hasSaintsImported = uiState.jsonCalendars.any { it.id == "PREDEFINED_SAINTS" }
                            val hasProfessionalImported = uiState.jsonCalendars.any { it.id == "PREDEFINED_PROFESSIONAL_DAYS" }
                            JsonConfigScreen(
                                fileName = uiState.selectedJsonFileName,
                                onBackClick = { viewModel.closeJsonConfigScreen() },
                                onSaveClick = { title, color, jsonContent -> viewModel.saveJsonConfig(title, color, jsonContent) },
                                onSelectFileClick = { openJsonFilePicker() },
                                unfixHeadersOnScroll = uiState.unfixHeadersOnScroll,
                                hasMilitaryImported = hasMilitaryImported,
                                hasSaintsImported = hasSaintsImported,
                                hasProfessionalImported = hasProfessionalImported,
                                onImportPredefinedMilitaryCalendar = { viewModel.importPredefinedMilitaryCalendar() },
                                onImportPredefinedSaintsCalendar = { viewModel.importPredefinedSaintsCalendar() },
                                onImportPredefinedProfessionalDaysCalendar = { viewModel.importPredefinedProfessionalDaysCalendar() }
                            )
                        }
                        uiState.isCompletedTasksScreenOpen -> {
                            CompletedTasksScreen(
                                onBackClick = { viewModel.closeCompletedTasksScreen() },
                                completedActivities = uiState.completedActivities,
                                onBackPressedDispatcher = onBackPressedDispatcher,
                                onDeleteCompletedActivity = { activityId ->
                                    viewModel.deleteCompletedActivity(activityId)
                                },
                                onRevertCompletedActivity = { activityId ->
                                    viewModel.revertCompletedActivity(activityId)
                                },
                                unfixHeadersOnScroll = uiState.unfixHeadersOnScroll
                            )
                        }
                        uiState.isPrintCalendarScreenOpen -> {
                            PrintCalendarScreen(
                                uiState = uiState,
                                onNavigateBack = { viewModel.closePrintCalendarScreen() },
                                onGeneratePdf = { printOptions, onPdfGenerated ->
                                    viewModel.generateCalendarPdf(printOptions, onPdfGenerated)
                                },
                                onOpenAiPrintAssistant = { viewModel.openAiPrintAssistant() },
                                onCloseAiPrintAssistant = { viewModel.closeAiPrintAssistant() },
                                onGenerateOrModifyAiTemplate = { prompt, images, current ->
                                    viewModel.generateOrModifyAiPrintTemplate(prompt, images, current)
                                },
                                onSaveAiTemplate = { template ->
                                    viewModel.saveAiPrintTemplate(template)
                                },
                                onDeleteAiTemplate = { templateId ->
                                    viewModel.deleteAiPrintTemplate(templateId)
                                },
                                onSetActiveAiTemplate = { template ->
                                    viewModel.setActiveAiPrintTemplate(template)
                                },
                                onOpenGeminiSettings = { viewModel.openGeminiSettings() }
                            )
                        }
                        uiState.isSearchScreenOpen -> {
                            SearchScreen(
                                viewModel = viewModel,
                                onNavigateBack = { viewModel.closeSearchScreen() },
                                onSearchResultClick = { result -> viewModel.onSearchResultClick(result) },
                                onBackPressedDispatcher = onBackPressedDispatcher
                            )
                        }
                        uiState.isTrashScreenOpen -> {
                            TrashScreen(
                                viewModel = viewModel,
                                onNavigateBack = { viewModel.closeTrashScreen() }
                            )
                        }
                        uiState.isChartScreenOpen -> {
                            ChartScreen(
                                onBackClick = { viewModel.closeChartScreen() },
                                activities = uiState.activities,
                                completedActivities = uiState.completedActivities,
                                last7DaysData = viewModel.getLast7DaysCompletedTasksData(),
                                lastYearData = viewModel.getLastYearCompletedTasksData(),
                                currentMonth = uiState.displayedYearMonth, // Added this line
                                onNavigateToCompletedTasks = { viewModel.onCompletedTasksClick() },
                                onBackPressedDispatcher = onBackPressedDispatcher,
                                unfixHeadersOnScroll = uiState.unfixHeadersOnScroll
                            )
                        }
                        uiState.isNotesScreenOpen -> {
                            SchedulesScreen(
                                onBackClick = { viewModel.closeNotesScreen() },
                                activities = uiState.activities,
                                onBackPressedDispatcher = onBackPressedDispatcher,
                                unfixHeadersOnScroll = uiState.unfixHeadersOnScroll
                            )
                        }
                        uiState.isAlarmsScreenOpen -> {
                            AlarmsScreen(
                                viewModel = viewModel,
                                onNavigateBack = { viewModel.closeAlarmsScreen() }
                            )
                        }
                        uiState.isSettingsScreenOpen -> {
                            GeneralSettingsScreen(
                                currentTheme = uiState.theme,
                                onThemeChange = { viewModel.onThemeChange(it) },
                                onBackClick = { viewModel.closeSettingsScreen() },
                                onImportJsonClick = { viewModel.openJsonConfigScreen() },
                                sidebarFilterVisibility = uiState.sidebarFilterVisibility,
                                onToggleSidebarFilterVisibility = { filterKey ->
                                    viewModel.toggleSidebarFilterVisibility(filterKey)
                                },
                                onOpenCalendarVisualization = { viewModel.openCalendarVisualizationSettings() },
                                onOpenSyncSettings = { viewModel.openSyncSettings() },
                                onOpenBackupSettings = { viewModel.onBackupIconClick() },
                                unfixHeadersOnScroll = uiState.unfixHeadersOnScroll,
                                isBetaTester = uiState.isBetaTester,
                                onBetaTesterToggle = { enabled -> viewModel.setBetaTester(enabled) },
                                onCheckForUpdatesClick = {
                                    Toast.makeText(
                                        this@MainActivity,
                                        getString(R.string.update_checking),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                    viewModel.checkForAppUpdates(force = true) { info ->
                                        when {
                                            info == null -> Toast.makeText(
                                                this@MainActivity,
                                                getString(R.string.update_check_failed),
                                                Toast.LENGTH_SHORT
                                            ).show()
                                            info.hasUpdate -> viewModel.openUpdateDialog()
                                            else -> Toast.makeText(
                                                this@MainActivity,
                                                getString(R.string.update_up_to_date),
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    }
                                }
                            )
                        }
                        uiState.isCalendarVisualizationSettingsOpen -> {
                            CalendarVisualizationSettingsScreen(
                                welcomeName = uiState.welcomeName,
                                onWelcomeNameChange = { viewModel.onWelcomeNameChange(it) },
                                onBackClick = { viewModel.closeCalendarVisualizationSettings() },
                                onLanguageChange = { language ->
                                    lifecycleScope.launch {
                                        viewModel.onLanguageChange(language)
                                        recreate()
                                    }
                                }
                            )
                        }
                        uiState.isSyncScreenOpen -> {
                            SyncSettingsScreen(
                                googleAccount = uiState.googleSignInAccount,
                                onSignInClicked = { viewModel.onSignInClicked() },
                                onSignOutClicked = { viewModel.signOut() },
                                isSyncing = uiState.isSyncing,
                                onManualSync = { viewModel.onManualSync() },
                                syncProgress = uiState.syncProgress,
                                isCrashlyticsEnabled = uiState.isCrashlyticsEnabled,
                                onCrashlyticsToggle = { viewModel.setCrashlyticsEnabled(it) },
                                isEncryptionEnabled = uiState.isEncryptionEnabled,
                                onEncryptionToggle = { enabled, password -> 
                                    viewModel.setEncryptionSettings(enabled, password)
                                },
                                onBackClick = { viewModel.closeSyncSettings() },
                                unfixHeadersOnScroll = uiState.unfixHeadersOnScroll,
                                syncedDevices = uiState.syncedDevices,
                                showDecryptionDialog = uiState.showDecryptionDialog,
                                decryptionErrorMessage = uiState.decryptionErrorMessage,
                                onConfirmDecryption = { password -> viewModel.syncActivitiesWithCloud(password) },
                                onDismissDecryption = { viewModel.dismissDecryptionDialog() },
                                isLauncherInstalled = uiState.isLauncherInstalled,
                                isLauncherSyncEnabled = uiState.isLauncherSyncEnabled,
                                onLauncherSyncToggle = { viewModel.setLauncherSyncEnabled(it) },
                                syncLauncherToGoogle = uiState.syncLauncherToGoogle,
                                onSyncLauncherToGoogleToggle = { viewModel.setSyncLauncherToGoogle(it) },
                                isSyncingLauncher = uiState.isSyncingLauncher,
                                onSyncLauncherNow = { viewModel.onSyncLauncherNow() }
                            )
                        }
                        uiState.isBackupScreenOpen -> {
                            BackupScreen(
                                viewModel = viewModel,
                                onNavigateBack = { viewModel.closeBackupScreen() }
                            )
                        }

//... existing code ...
                        else -> {
                            Box(modifier = Modifier.fillMaxSize()) {
                                var onboardingCoordinates by remember { mutableStateOf<Map<String, LayoutCoordinates>>(emptyMap()) }

                                CalendarScreen(
                                    onTutorialPositionsReady = { coordinates ->
                                        onboardingCoordinates = coordinates
                                    }
                                )

                                if (!uiState.hasSeenMainOnboarding && onboardingCoordinates.isNotEmpty()) {
                                    OnboardingOverlay(
                                        positions = onboardingCoordinates,
                                        onFinish = {
                                            viewModel.onMainOnboardingComplete()
                                        }
                                    )
                                }
                            }
                        }
                        }
                        
                        // Dialog de permissão de segundo plano contextual
                        if (uiState.showBackgroundPermissionDialog) {
                            com.mss.thebigcalendar.ui.components.BackgroundPermissionDialog(
                                onDismissRequest = { 
                                    viewModel.dismissBackgroundPermissionDialog() 
                                },
                                onAllowPermission = { 
                                    viewModel.dismissBackgroundPermissionDialog()
                                },
                                onDenyPermission = { 
                                    viewModel.dismissBackgroundPermissionDialog() 
                                }
                            )
                        } else {
                        }

                        val currentUpdateInfo by BigCalendarUpdateManager.updateInfo.collectAsState()
                        val currentStableUpdateInfo by BigCalendarUpdateManager.stableUpdateInfo.collectAsState()
                        val currentDownloadState by BigCalendarUpdateManager.downloadState.collectAsState()
                        val updateCoroutineScope = rememberCoroutineScope()

                        val isOnCalendarHomeScreen =
                            !uiState.isJsonConfigScreenOpen &&
                            !uiState.isCompletedTasksScreenOpen &&
                            !uiState.isPrintCalendarScreenOpen &&
                            !uiState.isSearchScreenOpen &&
                            !uiState.isTrashScreenOpen &&
                            !uiState.isChartScreenOpen &&
                            !uiState.isNotesScreenOpen &&
                            !uiState.isAlarmsScreenOpen &&
                            !uiState.isSettingsScreenOpen &&
                            !uiState.isCalendarVisualizationSettingsOpen &&
                            !uiState.isSyncScreenOpen &&
                            !uiState.isBackupScreenOpen &&
                            uiState.activityToEdit == null &&
                            !uiState.isSidebarOpen &&
                            !uiState.showBackgroundPermissionDialog &&
                            uiState.hasSeenMainOnboarding

                        val autoStableUpdate = if (
                            isOnCalendarHomeScreen &&
                            uiState.isDismissedUpdateLoaded &&
                            currentStableUpdateInfo != null &&
                            currentStableUpdateInfo!!.hasUpdate &&
                            !currentStableUpdateInfo!!.isBeta &&
                            !currentStableUpdateInfo!!.latestVersion.contains("beta", ignoreCase = true) &&
                            uiState.dismissedStableUpdateVersion != currentStableUpdateInfo!!.latestVersion
                        ) {
                            currentStableUpdateInfo
                        } else {
                            null
                        }

                        val activeUpdateInfo = when {
                            uiState.showUpdateDialog && currentUpdateInfo?.hasUpdate == true -> currentUpdateInfo
                            autoStableUpdate != null -> autoStableUpdate
                            else -> null
                        }
                        if (activeUpdateInfo != null) {
                            UpdateChangelogDialog(
                                updateInfo = activeUpdateInfo,
                                downloadState = currentDownloadState,
                                onUpdateClick = {
                                    updateCoroutineScope.launch {
                                        BigCalendarUpdateManager.downloadUpdate(
                                            context = this@MainActivity,
                                            downloadUrl = activeUpdateInfo.downloadUrl,
                                            versionName = activeUpdateInfo.latestVersion
                                        )
                                    }
                                },
                                onDismiss = {
                                    val versionToDismiss = if (!activeUpdateInfo.isBeta) activeUpdateInfo.latestVersion else null
                                    viewModel.dismissUpdateDialog(versionToDismiss)
                                }
                            )
                        }
                        }
                    }
                }
            }
        }
    }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        val openGemini = intent.action == ACTION_OPEN_GEMINI || intent.getBooleanExtra(EXTRA_OPEN_GEMINI, false)
        if (openGemini) {
            intent.action = null
            intent.removeExtra(EXTRA_OPEN_GEMINI)
            if (::viewModel.isInitialized) {
                viewModel.skipLoadingAnimation()
                viewModel.openGeminiAssistantFromOutside()
            }
        }

        val openCreate = intent.action == ACTION_CREATE_ACTIVITY || intent.getBooleanExtra(EXTRA_OPEN_CREATE_ACTIVITY, false)
        if (openCreate) {
            val typeStr = intent.getStringExtra(EXTRA_ACTIVITY_TYPE)
            val activityType = if (typeStr == "EVENT") ActivityType.EVENT else ActivityType.TASK
            intent.action = null
            intent.removeExtra(EXTRA_OPEN_CREATE_ACTIVITY)
            intent.removeExtra(EXTRA_ACTIVITY_TYPE)
            if (::viewModel.isInitialized) {
                viewModel.skipLoadingAnimation()
                viewModel.openCreateActivityFromOutside(activityType = activityType)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // ✅ Marcar que a atividade está ativa
        isActivityResumed = true
        // ✅ Marcar que a atividade já foi resumida pelo menos uma vez
        wasActivityResumedBefore = true
        
        // ✅ Verificar e executar rollover caso o app estivesse em segundo plano durante a virada do dia
        if (::viewModel.isInitialized) {
            viewModel.checkAndPerformRollover()
            viewModel.refreshLauncherStatus()
            viewModel.syncWithLauncher()
            viewModel.checkForAppUpdates(force = false)
        }
    }
    
    override fun onPause() {
        super.onPause()
        // ✅ Marcar que a atividade não está mais ativa
        isActivityResumed = false
    }
    
    override fun onStop() {
        super.onStop()
        // ✅ Marcar que o app ainda está em execução (mas não ativo)
        setAppRunningState(true)
    }
    
    override fun onDestroy() {
        super.onDestroy()
        // ✅ Marcar que o app não está mais em execução
        setAppRunningState(false)
        isActivityResumed = false
        // ✅ Resetar flag para próximo lançamento
        wasActivityResumedBefore = false
    }
}
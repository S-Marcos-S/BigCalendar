package com.mss.thebigcalendar.ui.screens

// import androidx.compose.ui.input.pointer APIs for low-level event if needed
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import com.mss.thebigcalendar.ui.theme.glass.GlassCard
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Today
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.AutoAwesome
import com.mss.thebigcalendar.ui.components.GeminiAssistantDialog
import com.mss.thebigcalendar.ui.components.GeminiSettingsDialog
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.lerp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mss.thebigcalendar.R
import com.mss.thebigcalendar.data.model.ActivityType
import com.mss.thebigcalendar.data.model.ViewMode
import com.mss.thebigcalendar.ui.components.BirthdaysForSelectedDaySection
import com.mss.thebigcalendar.ui.components.CustomDrawer
import com.mss.thebigcalendar.ui.components.DeleteConfirmationDialog
import com.mss.thebigcalendar.ui.components.DeleteJsonCalendarDialog
import com.mss.thebigcalendar.ui.components.HolidaysForSelectedDaySection
import com.mss.thebigcalendar.ui.components.CommemorativeDatesForSelectedDaySection
import com.mss.thebigcalendar.ui.components.JsonCalendarForSelectedDaySection
import com.mss.thebigcalendar.ui.components.JsonHolidayInfoDialog
import com.mss.thebigcalendar.ui.components.MonthlyCalendar
import com.mss.thebigcalendar.ui.components.MoonPhasesComponent
import com.mss.thebigcalendar.ui.components.NotesForSelectedDaySection
import com.mss.thebigcalendar.ui.components.SaintInfoDialog
import com.mss.thebigcalendar.ui.components.Sidebar
import com.mss.thebigcalendar.ui.components.StoragePermissionDialog
import com.mss.thebigcalendar.ui.components.TasksForSelectedDaySection
import com.mss.thebigcalendar.ui.components.tasksForSelectedDaySection
import com.mss.thebigcalendar.ui.components.YearlyCalendarView
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import com.mss.thebigcalendar.ui.viewmodel.CalendarViewModel
import kotlinx.coroutines.launch
import java.time.YearMonth
import java.util.Locale

fun Modifier.clickableWithoutRipple(onClick: () -> Unit): Modifier = composed {
    clickable(indication = null,
        interactionSource = remember { MutableInteractionSource() }) {
        onClick()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarScreen(
    viewModel: CalendarViewModel = viewModel(),
    onTutorialPositionsReady: (Map<String, LayoutCoordinates>) -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(
        initialValue = if (uiState.isSidebarOpen) DrawerValue.Open else DrawerValue.Closed
    )
    val snackbarHostState = remember { SnackbarHostState() }

    var tutorialCoordinates by remember { mutableStateOf<Map<String, LayoutCoordinates>>(emptyMap()) }
    LaunchedEffect(tutorialCoordinates) {
        if (tutorialCoordinates.size >= 3) { // Adjust this number based on how many items you are tracking
            onTutorialPositionsReady(tutorialCoordinates)
        }
    }

    // Bidirectional synchronization between ViewModel state and DrawerState
    LaunchedEffect(uiState.isSidebarOpen) {
        if (uiState.isSidebarOpen && !drawerState.isOpen) {
            drawerState.open()
        } else if (!uiState.isSidebarOpen && (drawerState.isOpen || drawerState.targetValue == DrawerValue.Open)) {
            drawerState.close()
        }
    }

    LaunchedEffect(drawerState) {
        var wasOpen = drawerState.currentValue == DrawerValue.Open
        snapshotFlow { drawerState.currentValue }
            .collect { currentValue ->
                if (wasOpen && currentValue == DrawerValue.Closed && uiState.isSidebarOpen) {
                    viewModel.closeSidebar()
                }
                wasOpen = currentValue == DrawerValue.Open
            }
    }

    // Mostra mensagens de backup
    LaunchedEffect(uiState.backupMessage) {
        uiState.backupMessage?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.clearBackupMessage()
        }
    }

    // Mostra mensagem de mudança de idioma
    LaunchedEffect(uiState.languageChangedMessage) {
        uiState.languageChangedMessage?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.clearLanguageChangedMessage()
        }
    }

    val blurRadius = if (drawerState.targetValue == DrawerValue.Open || drawerState.isOpen) 8f else 0f
    


    if (uiState.activityToEdit != null) {
        CreateActivityScreen(
            activityToEdit = uiState.activityToEdit,
            onDismissRequest = { viewModel.closeCreateActivityModal() },
            onSaveActivity = { activity, syncWithGoogle ->
                viewModel.onSaveActivity(activity, syncWithGoogle)
            },
            isGoogleLoggedIn = uiState.googleSignInAccount != null
        )
    } else {
        CustomDrawer(
            drawerState = drawerState,
            gesturesEnabled = true,
            scrimColor = Color.Black.copy(alpha = 0.7f),
            animationDuration = 350,
            onDismiss = { viewModel.closeSidebar() },
            drawerContent = {
                Sidebar(
                    uiState = uiState,
                    onViewModeChange = { viewModel.onViewModeChange(it) },
                    onFilterChange = { key, value -> viewModel.onFilterChange(key, value) },
                    onNavigateToSettings = { viewModel.onNavigateToSettings(it) },
                    onNotesClick = { viewModel.onNotesClick() },
                    onAlarmsClick = { viewModel.onAlarmsClick() },
                    onPrintCalendar = { viewModel.onPrintCalendarClick() },
                    onRequestClose = {
                        scope.launch { drawerState.close() }
                        viewModel.closeSidebar()
                    },
                    onDeleteJsonCalendar = { jsonCalendar ->
                        viewModel.requestDeleteJsonCalendar(jsonCalendar)
                    },
                    onToggleSidebarFilterVisibility = { filterKey ->
                        viewModel.toggleSidebarFilterVisibility(filterKey)
                    },
                    onOpenUpdateDialog = { viewModel.openUpdateDialog() }
                )
            }
        ) {
            val scaffoldModifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Modifier.graphicsLayer(
                    renderEffect = if (blurRadius > 0) {
                        RenderEffect.createBlurEffect(
                            blurRadius,
                            blurRadius,
                            Shader.TileMode.DECAL
                        ).asComposeRenderEffect()
                    } else {
                        null
                    }
                )
            } else {
                Modifier
            }

            val topAppBarState = rememberTopAppBarState()
            val scrollBehavior = if (uiState.unfixHeadersOnScroll) {
                TopAppBarDefaults.enterAlwaysScrollBehavior(topAppBarState)
            } else {
                null
            }

            val transitionFraction = scrollBehavior?.state?.let { state ->
                maxOf(state.collapsedFraction, state.overlappedFraction)
            } ?: 0f

            val appBarContainerColor = if (MaterialTheme.colorScheme.surface == androidx.compose.ui.graphics.Color.Black) {
                androidx.compose.ui.graphics.Color.Black
            } else {
                lerp(
                    MaterialTheme.colorScheme.primary,
                    MaterialTheme.colorScheme.surface,
                    transitionFraction
                )
            }

            val appBarContentColor = if (MaterialTheme.colorScheme.surface == androidx.compose.ui.graphics.Color.Black) {
                MaterialTheme.colorScheme.onSurface
            } else {
                lerp(
                    MaterialTheme.colorScheme.onPrimary,
                    MaterialTheme.colorScheme.onSurface,
                    transitionFraction
                )
            }

            Scaffold(
                modifier = scaffoldModifier.let { modifier ->
                    if (scrollBehavior != null) {
                        modifier.nestedScroll(scrollBehavior.nestedScrollConnection)
                    } else {
                        modifier
                    }
                },
                topBar = {
                    TopAppBar(
                            scrollBehavior = scrollBehavior,
                            title = {
                                when (uiState.viewMode) {
                                    ViewMode.MONTHLY -> {
                                        val monthName = uiState.displayedYearMonth.month
                                            .getDisplayName(
                                                java.time.format.TextStyle.FULL,
                                                Locale.getDefault()
                                            )
                                            .replaceFirstChar {
                                                it.titlecase(
                                                    Locale.getDefault()
                                                )
                                            }
                                        Column(
                                            horizontalAlignment = Alignment.Start,
                                            verticalArrangement = Arrangement.Center
                                        ) {
                                            Text(
                                                text = monthName,
                                                style = MaterialTheme.typography.titleMedium,
                                                maxLines = 1,
                                                softWrap = false,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = uiState.displayedYearMonth.year.toString(),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = appBarContentColor,
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                    }

                                    ViewMode.YEARLY -> {
                                        Text(
                                            text = uiState.displayedYearMonth.year.toString(),
                                            style = MaterialTheme.typography.titleMedium,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            },
                            navigationIcon = {
                                CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
                                    IconButton(
                                        onClick = {
                                            viewModel.openSidebar()
                                        },
                                        modifier = Modifier.size(44.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Menu,
                                            stringResource(id = R.string.open_close_menu),
                                            tint = appBarContentColor,
                                            modifier = Modifier.size(26.dp)
                                        )
                                    }
                                }
                            },
                            actions = {
                                val (prevAction, nextAction) = when (uiState.viewMode) {
                                    ViewMode.MONTHLY -> Pair(
                                        { viewModel.onPreviousMonth() },
                                        { viewModel.onNextMonth() })

                                    ViewMode.YEARLY -> Pair(
                                        { viewModel.onPreviousYear() },
                                        { viewModel.onNextYear() })
                                }

                                CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
                                    if (uiState.viewMode == ViewMode.MONTHLY) {
                                        if (uiState.duplicateGroups.isNotEmpty()) {
                                            IconButton(
                                                onClick = { viewModel.showDuplicateDialog() },
                                                modifier = Modifier.size(40.dp)
                                            ) {
                                                Icon(
                                                    Icons.Default.Warning,
                                                    contentDescription = stringResource(id = R.string.duplicate_events_detected),
                                                    tint = androidx.compose.ui.graphics.Color.Red,
                                                    modifier = Modifier.size(24.dp)
                                                )
                                            }
                                        }
                                        IconButton(
                                            onClick = {
                                                if (uiState.geminiApiKey.isBlank()) {
                                                    viewModel.openGeminiSettings()
                                                } else {
                                                    viewModel.openGeminiAssistant()
                                                }
                                            },
                                            modifier = Modifier.size(40.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.AutoAwesome,
                                                contentDescription = stringResource(id = R.string.gemini_assistant_title),
                                                tint = appBarContentColor,
                                                modifier = Modifier.size(24.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = { viewModel.onSearchIconClick() },
                                            modifier = Modifier.size(40.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.Search,
                                                stringResource(id = R.string.search),
                                                tint = appBarContentColor,
                                                modifier = Modifier.size(24.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = { viewModel.onGoToToday() },
                                            modifier = Modifier
                                                .size(40.dp)
                                                .onGloballyPositioned {
                                                    tutorialCoordinates = tutorialCoordinates + ("today" to it)
                                                }
                                        ) {
                                            Icon(
                                                Icons.Default.Today,
                                                contentDescription = stringResource(id = R.string.go_to_today),
                                                tint = appBarContentColor,
                                                modifier = Modifier.size(24.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = { viewModel.onChartIconClick() },
                                            modifier = Modifier
                                                .size(40.dp)
                                                .onGloballyPositioned {
                                                    tutorialCoordinates = tutorialCoordinates + ("charts" to it)
                                                }
                                        ) {
                                            Icon(
                                                Icons.Filled.BarChart,
                                                stringResource(id = R.string.chart),
                                                tint = appBarContentColor,
                                                modifier = Modifier.size(24.dp)
                                            )
                                        }
                                        if (uiState.googleSignInAccount != null) {
                                            IconButton(
                                                onClick = { viewModel.syncGoogleCalendarSimple() },
                                                modifier = Modifier.size(40.dp)
                                            ) {
                                                Icon(
                                                    Icons.Filled.Sync,
                                                    contentDescription = stringResource(id = R.string.sync_now),
                                                    modifier = Modifier.size(24.dp),
                                                    tint = appBarContentColor
                                                )
                                            }
                                        }
                                        IconButton(
                                            onClick = { viewModel.onTrashIconClick() },
                                            modifier = Modifier
                                                .size(40.dp)
                                                .onGloballyPositioned {
                                                    tutorialCoordinates = tutorialCoordinates + ("trash" to it)
                                                }
                                        ) {
                                            Icon(
                                                Icons.Default.Delete,
                                                contentDescription = stringResource(id = R.string.trash),
                                                modifier = Modifier.size(24.dp),
                                                tint = appBarContentColor
                                            )
                                        }
                                    } else {
                                        IconButton(
                                            onClick = prevAction,
                                            modifier = Modifier.size(40.dp)
                                        ) {
                                            Icon(
                                                Icons.AutoMirrored.Filled.ArrowBack,
                                                stringResource(id = R.string.previous),
                                                tint = appBarContentColor,
                                                modifier = Modifier.size(24.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = nextAction,
                                            modifier = Modifier.size(40.dp)
                                        ) {
                                            Icon(
                                                Icons.AutoMirrored.Filled.ArrowForward,
                                                stringResource(id = R.string.next),
                                                tint = appBarContentColor,
                                                modifier = Modifier.size(24.dp)
                                            )
                                        }
                                    }
                                }
                            },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = appBarContainerColor,
                                scrolledContainerColor = appBarContainerColor,
                                titleContentColor = appBarContentColor,
                                navigationIconContentColor = appBarContentColor,
                                actionIconContentColor = appBarContentColor
                            )
                        )
                },
                snackbarHost = { SnackbarHost(snackbarHostState) }
            ) { paddingValues ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues)
                ) {
                    // Conteúdo principal do calendário
                    MainCalendarView(
                                viewModel,
                                uiState,
                                scope,
                                drawerState,
                                snackbarHostState,
                                animationType = uiState.animationType,
                                onCalendarReady = {
                                    tutorialCoordinates = tutorialCoordinates + ("calendar" to it)
                                }
                            )
                    }

                    uiState.activityIdToDelete?.let { activityId ->
                        val baseCandidate = Regex("^(.+)_\\d{4}-\\d{2}-\\d{2}(?:_.*)?$")
                            .matchEntire(activityId)
                            ?.groupValues
                            ?.getOrNull(1)
                        val activityToDelete = uiState.activities.find { it.id == activityId }
                            ?: uiState.completedActivities.find { it.id == activityId }
                            ?: (baseCandidate ?: activityId.substringBefore("_")).let { baseId ->
                                uiState.activities.find { it.id == baseId }
                                    ?: uiState.activities.find { it.id.startsWith("${baseId}_") }
                                    ?: uiState.completedActivities.find { it.id == baseId }
                            }

                        if (activityToDelete != null) {
                            DeleteConfirmationDialog(
                                activityTitle = activityToDelete.title,
                                onConfirm = { viewModel.onDeleteActivityConfirm() },
                                onDismiss = { viewModel.cancelDeleteActivity() }
                            )
                        }
                    }

                    uiState.saintInfoToShow?.let { saint ->
                        SaintInfoDialog(
                            saint = saint,
                            onDismiss = { viewModel.onSaintInfoDialogDismiss() }
                        )
                    }
                    
                    // Dialog de confirmação para deletar calendário JSON
                    if (uiState.showDeleteJsonCalendarDialog) {
                        DeleteJsonCalendarDialog(
                            jsonCalendar = uiState.jsonCalendarToDelete,
                            onDismissRequest = { viewModel.cancelDeleteJsonCalendar() },
                            onConfirmDelete = { viewModel.confirmDeleteJsonCalendar() }
                        )
                    }

                    if (uiState.showDuplicateDialog) {
                        androidx.compose.material3.AlertDialog(
                            onDismissRequest = { viewModel.dismissDuplicateDialog() },
                            title = { Text(stringResource(R.string.duplicate_activities_title)) },
                            text = {
                                Column {
                                    Text(
                                        text = stringResource(R.string.duplicate_activities_desc),
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.padding(bottom = 16.dp)
                                    )
                                    
                                    Box(modifier = Modifier.weight(1f, fill = false).height(300.dp)) {
                                        androidx.compose.foundation.lazy.LazyColumn {
                                            uiState.duplicateGroups.forEachIndexed { groupIndex, group ->
                                                item {
                                                    Text(
                                                        text = stringResource(R.string.duplicate_group_format, groupIndex + 1, group.first().title),
                                                        style = MaterialTheme.typography.titleSmall,
                                                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                                        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
                                                    )
                                                }
                                                items(group.size) { index ->
                                                    val activity = group[index]
                                                    Row(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .padding(vertical = 4.dp),
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Column(modifier = Modifier.weight(1f)) {
                                                            Text(
                                                                text = "${activity.date} ${activity.startTime?.toString() ?: ""}",
                                                                style = MaterialTheme.typography.bodySmall
                                                            )
                                                            if (!activity.description.isNullOrBlank()) {
                                                                Text(
                                                                    text = activity.description,
                                                                    style = MaterialTheme.typography.bodySmall,
                                                                    maxLines = 1,
                                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                                )
                                                            }
                                                        }
                                                        IconButton(onClick = { viewModel.deleteActivityDirectly(activity.id) }) {
                                                            Icon(
                                                                imageVector = Icons.Default.Delete,
                                                                contentDescription = stringResource(R.string.delete_this_copy),
                                                                tint = MaterialTheme.colorScheme.error
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            },
                            confirmButton = {
                                androidx.compose.material3.TextButton(
                                    onClick = { viewModel.removeAllDuplicates() }
                                ) {
                                    Text(stringResource(R.string.keep_only_one))
                                }
                            },
                            dismissButton = {
                                androidx.compose.material3.TextButton(
                                    onClick = { viewModel.dismissDuplicateDialog() }
                                ) {
                                    Text(stringResource(R.string.close))
                                }
                            }
                        )
                    }

                    if (uiState.isGeminiAssistantOpen) {
                        GeminiAssistantDialog(
                            isOpen = uiState.isGeminiAssistantOpen,
                            isProcessing = uiState.isGeminiProcessing,
                            apiKey = uiState.geminiApiKey,
                            lastResult = uiState.geminiLastResult,
                            lastActivity = uiState.geminiLastActivity,
                            errorMessage = uiState.geminiErrorMessage,
                            errorDetails = uiState.geminiErrorDetails,
                            canUndo = uiState.canUndoGeminiAction,
                            onSendCommand = { prompt -> viewModel.processGeminiCommand(prompt) },
                            onUndoAction = { viewModel.undoLastGeminiAction() },
                            onUpdateDescription = { newDesc -> viewModel.updateGeminiActivityDescription(newDesc) },
                            onOpenSettings = { viewModel.openGeminiSettings() },
                            onDismissRequest = { viewModel.closeGeminiAssistant() }
                        )
                    }

                    if (uiState.isGeminiSettingsOpen) {
                        GeminiSettingsDialog(
                            currentApiKey = uiState.geminiApiKey,
                            currentVoiceFeedback = uiState.geminiVoiceFeedback,
                            currentModel = uiState.geminiModel,
                            onSaveSettings = { apiKey, voiceFeedback, model ->
                                viewModel.saveGeminiSettings(apiKey, voiceFeedback, model)
                            },
                            onDismissRequest = { viewModel.closeGeminiSettings() }
                        )
                    }
                }
            }
        }
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainCalendarView(
    viewModel: CalendarViewModel,
    uiState: com.mss.thebigcalendar.data.model.CalendarUiState,
    scope: kotlinx.coroutines.CoroutineScope,
    drawerState: androidx.compose.material3.DrawerState,
    snackbarHostState: SnackbarHostState,
    modifier: Modifier = Modifier,
    animationType: com.mss.thebigcalendar.data.model.AnimationType = com.mss.thebigcalendar.data.model.AnimationType.SLIDE,
    onCalendarReady: (LayoutCoordinates) -> Unit
) {
    var horizontalDragOffset by remember { mutableFloatStateOf(0f) }
    
    // Estados de animação para o calendário mensal
    var isAnimating by remember { mutableStateOf(false) }
    var animationDirection by remember { mutableStateOf(0f) } // -1 = previous, 1 = next
    var previousYearMonth by remember { mutableStateOf<YearMonth?>(null) }
    
    // Detectar mudanças no yearMonth para iniciar animação
    LaunchedEffect(uiState.displayedYearMonth) {
        println("DEBUG: LaunchedEffect executado - yearMonth: ${uiState.displayedYearMonth}, previousYearMonth: $previousYearMonth")
        
        if (previousYearMonth != null && uiState.displayedYearMonth != previousYearMonth) {
            println("DEBUG: Mudança detectada!")
            
            // Determinar direção da animação baseada na mudança do mês
            val currentMonth = uiState.displayedYearMonth.monthValue
            val previousMonth = previousYearMonth!!.monthValue
            val currentYear = uiState.displayedYearMonth.year
            val previousYear = previousYearMonth!!.year
            
            // Calcular se está indo para frente ou para trás
            val isGoingForward = if (currentYear > previousYear) {
                true
            } else if (currentYear < previousYear) {
                false
            } else {
                currentMonth > previousMonth
            }
            
            animationDirection = if (isGoingForward) 1f else -1f
            isAnimating = true
            println("DEBUG: Animação iniciada - Direção: $animationDirection, Animando: $isAnimating")
            
            kotlinx.coroutines.delay(400) // Duração da animação
            isAnimating = false
            println("DEBUG: Animação finalizada - Animando: $isAnimating")
        } else {
            println("DEBUG: Nenhuma mudança detectada - Primeira vez ou mesmo mês")
        }
        
        // Sempre atualizar o previousYearMonth
        previousYearMonth = uiState.displayedYearMonth
    }
    Column(
        modifier = modifier
            .fillMaxSize()
            .clickableWithoutRipple { viewModel.hideDeleteButton() }
    ) {
        when (uiState.viewMode) {
            ViewMode.MONTHLY -> {
                val listState = rememberLazyListState()
                var isZooming by remember { mutableStateOf(false) }
                var calendarScale by remember { mutableFloatStateOf(uiState.calendarScale) }
                LazyColumn(
                    modifier = Modifier.fillMaxSize().clickableWithoutRipple { viewModel.hideDeleteButton() },
                    state = listState,
                    userScrollEnabled = !isZooming
                ) {
                    item(
                        key = "calendar-${uiState.displayedYearMonth}",
                        contentType = "calendarHeader"
                    ) {
                        GlassCard(
                            modifier = Modifier
                                .padding(horizontal = 8.dp, vertical = 16.dp)
                                .onGloballyPositioned { onCalendarReady(it) },
                            cornerRadiusDp = 16.dp,
                            fallbackColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.5f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                        ) {
                            Column(
                                modifier = Modifier.padding(vertical = 8.dp)
                            ) {
                                AnimatedMonthlyCalendar(
                                    calendarDays = uiState.calendarDays,
                                    onDateSelected = { viewModel.onDateSelected(it) },
                                    theme = uiState.theme,
                                    yearMonth = uiState.displayedYearMonth,
                                    onPreviousMonth = { viewModel.onPreviousMonth() },
                                    onNextMonth = { viewModel.onNextMonth() },
                                    isAnimating = isAnimating,
                                    animationDirection = animationDirection,
                                    animationType = animationType,
                                    verticalScale = calendarScale,
                                    hideOtherMonthDays = uiState.hideOtherMonthDays
                                )

                                if (uiState.showMoonPhases) {
                                    MoonPhasesComponent(
                                        yearMonth = uiState.displayedYearMonth,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 0.dp)
                                    )
                                }

                                Spacer(modifier = Modifier.height(8.dp))
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(24.dp)
                                        .pointerInput("calendar-resize") {
                                            detectVerticalDragGestures(
                                                onDragStart = { isZooming = true },
                                                onVerticalDrag = { _, dragAmount ->
                                                    // Arrastar para baixo aumenta, para cima diminui
                                                    val delta = (dragAmount) / 800f
                                                    val newScale = (calendarScale + delta).coerceIn(0.5f, 1.22f)
                                                    if (newScale != calendarScale) {
                                                        calendarScale = newScale
                                                    }
                                                },
                                                onDragEnd = { 
                                                    isZooming = false
                                                    viewModel.setCalendarScale(calendarScale)
                                                },
                                                onDragCancel = { 
                                                    isZooming = false
                                                    viewModel.setCalendarScale(calendarScale)
                                                }
                                            )
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(40.dp)
                                            .height(4.dp)
                                            .background(
                                                color = MaterialTheme.colorScheme.outlineVariant,
                                                shape = CircleShape
                                            )
                                    )
                                }
                            }
                        }
                    }

                    if (uiState.holidaysForSelectedDate.isNotEmpty()) {
                        item(
                            key = "holidays-${uiState.selectedDate}",
                            contentType = "holidays"
                        ) {
                            HolidaysForSelectedDaySection(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                                holidays = uiState.holidaysForSelectedDate,
                                onHolidayClick = { holiday ->
                                    viewModel.onSaintDayClick(holiday)
                                }
                            )
                        }
                    }

                    if (uiState.commemorativeDatesForSelectedDate.isNotEmpty()) {
                        item(
                            key = "commemoratives-${uiState.selectedDate}",
                            contentType = "commemoratives"
                        ) {
                            CommemorativeDatesForSelectedDaySection(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                                commemorativeDates = uiState.commemorativeDatesForSelectedDate,
                                onCommemorativeClick = { commemorative ->
                                    viewModel.onSaintDayClick(commemorative)
                                }
                            )
                        }
                    }


                    item(
                        key = "birthdays-${uiState.selectedDate}",
                        contentType = "birthdays"
                    ) {
                        BirthdaysForSelectedDaySection(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                            birthdays = uiState.birthdaysForSelectedDate,
                            selectedDate = uiState.selectedDate,
                            activityIdWithDeleteVisible = uiState.activityIdWithDeleteButtonVisible,
                            onBirthdayClick = {
                                if (uiState.activityIdWithDeleteButtonVisible != null) {
                                    viewModel.hideDeleteButton()
                                } else {
                                    viewModel.openCreateActivityModal(it, it.activityType)
                                }
                            },
                            onBirthdayLongClick = { viewModel.onTaskLongPressed(it) },
                            onDeleteClick = { viewModel.requestDeleteActivity(it) },
                            onAddBirthdayClick = { viewModel.openCreateActivityModal(activityType = ActivityType.BIRTHDAY) }
                        )
                    }
                    
                    item(
                        key = "notes-${uiState.selectedDate}",
                        contentType = "notes"
                    ) {
                        NotesForSelectedDaySection(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                            notes = uiState.notesForSelectedDate,
                            selectedDate = uiState.selectedDate,
                            activityIdWithDeleteVisible = uiState.activityIdWithDeleteButtonVisible,
                            onNoteClick = {
                                if (uiState.activityIdWithDeleteButtonVisible != null) {
                                    viewModel.hideDeleteButton()
                                } else {
                                    viewModel.openCreateActivityModal(it, it.activityType)
                                }
                            },
                            onNoteLongClick = { viewModel.onTaskLongPressed(it) },
                            onDeleteClick = { viewModel.requestDeleteActivity(it) },
                            onCompleteClick = { viewModel.markActivityAsCompleted(it) },
                            onAddNoteClick = { viewModel.openCreateActivityModal(activityType = ActivityType.NOTE) },
                            onUpdateNoteDescription = { activity, newDesc ->
                                viewModel.onSaveActivity(activity.copy(description = newDesc), activity.isFromGoogle)
                            }
                        )
                    }
                    
                    tasksForSelectedDaySection(
                        tasks = uiState.tasksForSelectedDate,
                        selectedDate = uiState.selectedDate,
                        displayedYearMonth = uiState.displayedYearMonth,
                        activityIdWithDeleteVisible = uiState.activityIdWithDeleteButtonVisible,
                        recentlyCompletedTaskId = uiState.recentlyCompletedTaskId,
                        onTaskClick = {
                            if (uiState.activityIdWithDeleteButtonVisible != null) {
                                viewModel.hideDeleteButton()
                            } else {
                                viewModel.openCreateActivityModal(it, it.activityType)
                            }
                        },
                        onTaskLongClick = { viewModel.onTaskLongPressed(it) },
                        onDeleteClick = { viewModel.requestDeleteActivity(it) },
                        onCompleteClick = { viewModel.markActivityAsCompleted(it) },
                        onRevertClick = { viewModel.revertCompletedActivity(it) },
                        onAddTaskClick = { viewModel.openCreateActivityModal(activityType = ActivityType.TASK) },
                        onCommemorativeClick = { task ->
                            val date = java.time.LocalDate.parse(task.date)
                            val commemorativeHoliday = uiState.commemorativeDates[date]
                            if (commemorativeHoliday != null) {
                                viewModel.onSaintDayClick(commemorativeHoliday)
                            }
                        },
                        onUpdateTaskDescription = { activity, newDesc ->
                            viewModel.onSaveActivity(activity.copy(description = newDesc), activity.isFromGoogle)
                        }
                    )
                    
                    // Seções dos calendários JSON importados
                    uiState.jsonCalendarActivitiesForSelectedDate.forEach { (calendarId, activities) ->
                        val jsonCalendar = uiState.jsonCalendars.find { it.id == calendarId }
                        if (jsonCalendar != null && activities.isNotEmpty()) {
                            item(
                                key = "json-calendar-${calendarId}-${uiState.selectedDate}",
                                contentType = "json-calendar"
                            ) {
                                JsonCalendarForSelectedDaySection(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                                    jsonCalendar = jsonCalendar,
                                    activities = activities,
                                    onActivityClick = { activity ->
                                        // Para atividades JSON, mostrar informações do agendamento
                                        // Converter Activity para JsonHoliday para mostrar no diálogo
                                        
                                        val jsonHoliday = com.mss.thebigcalendar.data.model.JsonHoliday(
                                            id = activity.id,
                                            name = activity.title,
                                            date = activity.date.substring(5, 10), // MM-dd
                                            summary = activity.description,
                                            wikipediaLink = activity.wikipediaLink, // Agora temos essa informação na Activity
                                            calendarId = jsonCalendar.id,
                                            calendarTitle = jsonCalendar.title,
                                            calendarColor = jsonCalendar.color
                                        )
                                        
                                        viewModel.showJsonHolidayInfo(jsonHoliday)
                                    }
                                )
                            }
                        }
                    }
                }
            }
            ViewMode.YEARLY -> {
                YearlyCalendarView(
                    modifier = Modifier.fillMaxSize(),
                    year = uiState.displayedYearMonth.year,
                    onMonthClicked = { viewModel.onYearlyMonthClicked(it) }
                )
            }
        }
        
        // Dialog de informações do santo
        uiState.saintInfoToShow?.let { saint ->
            SaintInfoDialog(
                saint = saint,
                onDismiss = { viewModel.onSaintInfoDialogDismiss() }
            )
        }
        
        // Dialog de informações do agendamento JSON
        uiState.jsonHolidayInfoToShow?.let { jsonHoliday ->
            JsonHolidayInfoDialog(
                jsonHoliday = jsonHoliday,
                onDismiss = { viewModel.hideJsonHolidayInfo() }
            )
        }
    }
}

@Composable
fun AnimatedMonthlyCalendar(
    modifier: Modifier = Modifier,
    calendarDays: List<com.mss.thebigcalendar.data.model.CalendarDay>,
    onDateSelected: (java.time.LocalDate) -> Unit,
    theme: com.mss.thebigcalendar.data.model.Theme,
    yearMonth: java.time.YearMonth,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    isAnimating: Boolean,
    animationDirection: Float,
    animationType: com.mss.thebigcalendar.data.model.AnimationType = com.mss.thebigcalendar.data.model.AnimationType.SLIDE,
    verticalScale: Float = 1f,
    hideOtherMonthDays: Boolean = false
) {
    var horizontalDragOffset by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    // Pinch-to-zoom removido. Escala vem do pai via verticalScale.
    
    // Usar o sistema de animações modular
    val animationValues = com.mss.thebigcalendar.ui.animations.CalendarAnimationState(
        isAnimating = isAnimating,
        animationDirection = animationDirection,
        animationType = animationType
    )
    
    
    Column(
        modifier = modifier
            .graphicsLayer {
                this.translationX = animationValues.translationX
                this.translationY = animationValues.translationY
                this.scaleX = animationValues.scaleX
                this.scaleY = animationValues.scaleY
                this.transformOrigin = TransformOrigin(0.5f, 0f)
                this.rotationX = animationValues.rotationX
                this.rotationY = animationValues.rotationY
                this.rotationZ = animationValues.rotationZ
                this.alpha = animationValues.alpha
                this.shadowElevation = animationValues.shadowElevation
                if (isAnimating) {
                    println("DEBUG: Aplicando animação ${animationType.name} - scale: ${animationValues.scaleX}, alpha: ${animationValues.alpha}")
                }
            }
            // nenhum manipulador de pinça aqui
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onHorizontalDrag = { _, dragAmount ->
                        horizontalDragOffset += dragAmount
                    },
                    onDragEnd = {
                        // Usar a lógica de swipe baseada no offset acumulado
                        val swipeThreshold = 100f
                        if (horizontalDragOffset > swipeThreshold) {
                            // Swipe para a direita = mês anterior
                            onPreviousMonth()
                        } else if (horizontalDragOffset < -swipeThreshold) {
                            // Swipe para a esquerda = próximo mês
                            onNextMonth()
                        }
                        horizontalDragOffset = 0f
                    }
                )
            }
    ) {
        MonthlyCalendar(
            calendarDays = calendarDays,
            onDateSelected = onDateSelected,
            theme = theme,
            verticalScale = verticalScale,
            hideOtherMonthDays = hideOtherMonthDays
        )
    }
}
package com.mss.thebigcalendar.ui.components

import androidx.compose.animation.core.EaseInOutCubic
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.mss.thebigcalendar.ui.theme.LocalGlassThemeActive
import com.mss.thebigcalendar.ui.theme.glass.GlassStyle
import com.mss.thebigcalendar.ui.theme.glass.GlassSurface
import kotlinx.coroutines.launch

/**
 * Custom navigation drawer with controlled slide animation, scrim dismissal, and
 * lifecycle/gesture-cancellation resilience.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomDrawer(
    drawerState: DrawerState,
    modifier: Modifier = Modifier,
    gesturesEnabled: Boolean = true,
    scrimColor: Color = Color.Black.copy(alpha = 0.7f),
    animationDuration: Int = 600,
    onDismiss: (() -> Unit)? = null,
    drawerContent: @Composable ColumnScope.() -> Unit,
    content: @Composable () -> Unit
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    val drawerWidth = 320.dp
    val drawerWidthPx = with(density) { drawerWidth.toPx() }

    var dragOffset by remember { mutableFloatStateOf(0f) }
    var isDragging by remember { mutableStateOf(false) }

    val isDrawerActive = drawerState.isOpen || drawerState.targetValue == DrawerValue.Open

    // Reset transient drag state whenever the drawer closes or the Activity leaves/resumes foreground.
    LaunchedEffect(isDrawerActive) {
        if (!isDrawerActive) {
            isDragging = false
            dragOffset = 0f
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE ||
                event == Lifecycle.Event.ON_STOP ||
                event == Lifecycle.Event.ON_RESUME
            ) {
                isDragging = false
                dragOffset = 0f
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val closeDrawer: () -> Unit = {
        isDragging = false
        dragOffset = 0f
        scope.launch {
            drawerState.close()
        }
        onDismiss?.invoke()
    }

    val drawerOffset by animateFloatAsState(
        targetValue = when {
            isDragging -> dragOffset
            isDrawerActive -> 0f
            else -> -drawerWidthPx
        },
        animationSpec = tween(
            durationMillis = if (isDragging) 0 else animationDuration,
            easing = EaseInOutCubic
        ),
        label = "drawerOffset"
    )

    val scrimAlpha by animateFloatAsState(
        targetValue = if (isDrawerActive) 0.7f else 0f,
        animationSpec = tween(
            durationMillis = animationDuration,
            easing = EaseInOutCubic
        ),
        label = "scrimAlpha"
    )

    Box(modifier = modifier.fillMaxSize()) {
        // Main calendar content
        content()

        // Dimmed scrim with tap-to-dismiss
        if (scrimAlpha > 0.001f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(scrimColor.copy(alpha = scrimAlpha))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = closeDrawer
                    )
            )
        }

        // Only mount the drawer panel while open, animating, or actively dragged.
        if (isDrawerActive || isDragging || drawerOffset > -drawerWidthPx + 0.5f) {
            val isGlass = LocalGlassThemeActive.current
            val drawerModifier = Modifier
                .fillMaxHeight()
                .width(drawerWidth)
                .graphicsLayer {
                    translationX = drawerOffset
                }
                .pointerInput(gesturesEnabled, isDrawerActive) {
                    if (gesturesEnabled && isDrawerActive) {
                        try {
                            detectHorizontalDragGestures(
                                onDragStart = {
                                    isDragging = true
                                    dragOffset = 0f
                                },
                                onDragCancel = {
                                    isDragging = false
                                    dragOffset = 0f
                                },
                                onDragEnd = {
                                    val shouldClose = dragOffset < -drawerWidthPx * 0.3f
                                    isDragging = false
                                    dragOffset = 0f
                                    if (shouldClose) {
                                        closeDrawer()
                                    }
                                },
                                onHorizontalDrag = { _, dragAmount ->
                                    val newOffset = dragOffset + dragAmount
                                    dragOffset = newOffset.coerceIn(-drawerWidthPx, 0f)
                                }
                            )
                        } finally {
                            // Ensure cancelled pointerInput blocks never leave drag state pinned.
                            isDragging = false
                            dragOffset = 0f
                        }
                    }
                }

            if (isGlass) {
                GlassSurface(
                    modifier = drawerModifier,
                    cornerPx = 0f,
                    style = GlassStyle.DIALOG
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        content = drawerContent
                    )
                }
            } else {
                Column(
                    modifier = drawerModifier.background(MaterialTheme.colorScheme.surface.copy(alpha = 0.45f)),
                    content = drawerContent
                )
            }
        }
    }
}

package com.self.phonetodo.ui.components

import android.content.Context
import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * Controller exposed by [EditorSheetContainer] so child editors can trigger keyboard dismissal
 * or animated close (discard/delete/save) using the exact same lifecycle without duplicating
 * scrim, drag-handle, or animation plumbing.
 */
class EditorSheetController internal constructor(
    private val hideKeyboardAction: () -> Unit,
    private val closeAnimatedAction: (afterClose: () -> Unit) -> Unit,
    private val isClosingProvider: () -> Boolean,
    private val sheetHeightProvider: () -> Float,
) {
    val isClosing: Boolean get() = isClosingProvider()
    val sheetHeightPx: Float get() = sheetHeightProvider()

    fun hideKeyboard() = hideKeyboardAction()

    /** Runs the exit slide animation once, then invokes [afterClose] to unmount the sheet. */
    fun closeWithAnimation(afterClose: () -> Unit) = closeAnimatedAction(afterClose)
}

/**
 * Single shared in-window bottom editor sheet container used across Todo & Plan editors.
 *
 * Key guarantees:
 * 1. Tapping the dimmed backdrop uses standard [Modifier.clickable] (never stale `pointerInput(Unit)`).
 * 2. [onAutoSaveAndClose] is invoked synchronously on tap-outside, swipe-down, or Back so edits
 *    can be persisted BEFORE the exit animation finishes.
 * 3. Taps on empty whitespace inside the sheet are absorbed and hide the keyboard cleanly.
 */
@Composable
fun EditorSheetContainer(
    topInsetPadding: Dp = 80.dp,
    initialHeightDp: Dp = 600.dp,
    extraTranslationYPx: Float = 0f,
    surfaceModifier: Modifier = Modifier,
    onSheetHeightChanged: (Float) -> Unit = {},
    onBack: (() -> Unit)? = null,
    onAutoSaveAndClose: (EditorSheetController) -> Unit,
    headerContent: @Composable ColumnScope.(EditorSheetController) -> Unit,
    bodyContent: @Composable ColumnScope.(EditorSheetController) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val rootView = LocalView.current

    fun hideKeyboard() {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        val imm = rootView.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(rootView.windowToken, 0)
    }

    val enterProgress = remember { Animatable(0f) }
    val dragOffsetPx = remember { Animatable(0f) }
    var sheetHeightPx by remember { mutableFloatStateOf(with(density) { initialHeightDp.toPx() }) }
    var isClosing by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        enterProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        )
    }

    fun closeWithAnimation(afterClose: () -> Unit) {
        if (isClosing) return
        isClosing = true
        hideKeyboard()
        scope.launch {
            enterProgress.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 165, easing = FastOutSlowInEasing),
            )
            afterClose()
        }
    }

    val controller = remember {
        EditorSheetController(
            hideKeyboardAction = { hideKeyboard() },
            closeAnimatedAction = { after -> closeWithAnimation(after) },
            isClosingProvider = { isClosing },
            sheetHeightProvider = { sheetHeightPx },
        )
    }

    val latestAutoSave by rememberUpdatedState(onAutoSaveAndClose)
    val latestBack by rememberUpdatedState(onBack ?: { latestAutoSave(controller) })

    BackHandler(enabled = !isClosing) {
        latestBack()
    }

    val dismissThresholdPx = with(density) { 105.dp.toPx() }
    val handleDragState = rememberDraggableState { delta ->
        if (!isClosing) {
            scope.launch {
                dragOffsetPx.snapTo((dragOffsetPx.value + delta).coerceAtLeast(0f))
            }
        }
    }

    val scrimAlpha = (0.44f * enterProgress.value * (1f - (dragOffsetPx.value / sheetHeightPx.coerceAtLeast(1f)).coerceIn(0f, 1f)))
        .coerceIn(0f, 0.44f)

    Box(modifier = Modifier.fillMaxSize()) {
        // Full-screen dimmed backdrop — standard clickable guarantees fresh onClick on every recomposition
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = scrimAlpha))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    enabled = !isClosing,
                    onClick = { latestAutoSave(controller) },
                ),
        )

        Surface(
            shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            shadowElevation = 16.dp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .statusBarsPadding()
                .padding(top = topInsetPadding)
                .fillMaxWidth()
                .then(surfaceModifier)
                .onSizeChanged { size ->
                    if (size.height > 0) {
                        val h = size.height.toFloat()
                        sheetHeightPx = h
                        onSheetHeightChanged(h)
                    }
                }
                .graphicsLayer {
                    translationY = (1f - enterProgress.value) * sheetHeightPx + dragOffsetPx.value + extraTranslationYPx
                }
                // Absorb unhandled taps on empty sheet whitespace & dismiss keyboard cleanly
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { hideKeyboard() },
                ),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Drag handle + swipe-down-to-auto-save header zone
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .draggable(
                            state = handleDragState,
                            orientation = Orientation.Vertical,
                            onDragStarted = { hideKeyboard() },
                            onDragStopped = { velocity ->
                                if (dragOffsetPx.value > dismissThresholdPx || velocity > 900f) {
                                    latestAutoSave(controller)
                                } else {
                                    scope.launch {
                                        dragOffsetPx.animateTo(
                                            targetValue = 0f,
                                            animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing),
                                        )
                                    }
                                }
                            },
                        ),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp, bottom = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(36.dp)
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.32f)),
                        )
                    }
                    headerContent(controller)
                }

                bodyContent(controller)
            }
        }
    }
}

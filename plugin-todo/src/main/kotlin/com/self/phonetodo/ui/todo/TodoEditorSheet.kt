package com.self.phonetodo.ui.todo

import android.content.Context
import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.foundation.border
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.self.phonetodo.domain.PlannerEngine
import com.self.phonetodo.model.Category
import com.self.phonetodo.model.Plan
import com.self.phonetodo.model.PlanScope
import com.self.phonetodo.model.PlanStatus
import com.self.phonetodo.model.Reminder
import com.self.phonetodo.model.Repeat
import com.self.phonetodo.model.RepeatKind
import com.self.phonetodo.model.Todo
import com.self.phonetodo.domain.ReminderCalculator
import com.self.phonetodo.ui.components.WheelDateTimePicker
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * Single-screen in-window overlay bottom sheet for creating/editing a todo.
 *
 * Rendered directly inside MainActivity's edge-to-edge root Box (instead of Material3's
 * ModalBottomSheet Dialog which hardcodes outer imePadding() + SOFT_INPUT_ADJUST_RESIZE):
 * - Zero vertical jump or snap-back when the soft keyboard opens or closes (the text box
 *   sits near the top of the sheet, well above the keyboard, so the sheet stays rock-steady
 *   and the top dimmed scrim always remains wide open and tappable).
 * - FocusManager, SoftwareKeyboardController, and InputMethodManager all share MainActivity's
 *   window, so tapping or dragging anywhere outside the text input dismisses the keyboard instantly.
 * - Tapping outside, swiping down, or pressing Back auto-saves non-blank edits; "取消" discards.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TodoEditorSheet(
    editingTodo: Todo?,
    categories: List<Category>,
    plans: List<Plan> = emptyList(),
    defaultCategoryId: String?,
    defaultPlanId: String? = null,
    defaultTimeZone: String,
    defaultPlanScope: PlanScope = PlanScope.DAY,
    defaultPlanTarget: String? = PlannerEngine.todayDayKey(),
    defaultReminderOn: Boolean = false,
    subtasks: List<Todo> = emptyList(),
    onToggleSubtask: ((String) -> Unit)? = null,
    onAddSubtask: ((String) -> Unit)? = null,
    onSetSubtaskPlan: ((String, PlanScope, String?) -> Unit)? = null,
    onDeleteSubtask: ((String) -> Unit)? = null,
    onDismiss: () -> Unit,
    onSave: (
        text: String,
        categoryId: String?,
        reminder: Reminder?,
        strongAlert: Boolean,
        pinned: Boolean,
        planScope: PlanScope,
        planTarget: String?,
        planId: String?,
        autoSaved: Boolean,
    ) -> Unit,
    onDelete: (() -> Unit)? = null,
    onFinishPermanently: (() -> Unit)? = null,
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

    val todayKey = remember { PlannerEngine.todayDayKey() }
    val defaultZdt = remember(defaultTimeZone) {
        ReminderCalculator.defaultNewReminderDateTime(defaultTimeZone)
    }

    val initialText = remember(editingTodo) { editingTodo?.text.orEmpty() }
    val initialCatId = remember(editingTodo, defaultCategoryId) { editingTodo?.categoryId ?: defaultCategoryId }
    val initialPlanId = remember(editingTodo, defaultPlanId) { editingTodo?.planId ?: defaultPlanId }
    val initialPlanScope = remember(editingTodo, defaultPlanScope) {
        when (editingTodo?.planScope) {
            PlanScope.DAY -> PlanScope.DAY
            PlanScope.BACKLOG, PlanScope.WEEK, PlanScope.MONTH -> PlanScope.BACKLOG
            null -> if (editingTodo != null) {
                if (editingTodo.reminder != null) PlanScope.DAY else PlanScope.BACKLOG
            } else {
                if (defaultPlanScope == PlanScope.DAY) PlanScope.DAY else PlanScope.BACKLOG
            }
        }
    }
    val initialPlanTarget = remember(editingTodo, initialPlanScope, defaultPlanTarget, todayKey) {
        if (initialPlanScope != PlanScope.DAY) {
            null
        } else {
            editingTodo?.planTarget?.takeIf { editingTodo.planScope == PlanScope.DAY && it.isNotBlank() }
                ?: editingTodo?.reminder?.let { rem ->
                    PlannerEngine.localDayKeyOfMs(ReminderCalculator.displayEpochMs(rem))
                }
                ?: defaultPlanTarget
                ?: todayKey
        }
    }
    val initialReminderEnabled = remember(editingTodo, defaultReminderOn) {
        if (editingTodo != null) editingTodo.reminder != null else defaultReminderOn
    }
    val initialDate = remember(editingTodo, initialPlanScope, initialPlanTarget) {
        editingTodo?.reminder?.let { rem ->
            Instant.ofEpochMilli(ReminderCalculator.displayEpochMs(rem))
                .atZone(ReminderCalculator.safeZone(rem.timeZone))
                .toLocalDate()
        } ?: if (initialPlanScope == PlanScope.DAY && !initialPlanTarget.isNullOrBlank()) {
            PlannerEngine.parseDayKey(initialPlanTarget)
        } else {
            defaultZdt.toLocalDate()
        }
    }
    val initialTime = remember(editingTodo) {
        editingTodo?.reminder?.let { rem ->
            Instant.ofEpochMilli(ReminderCalculator.displayEpochMs(rem))
                .atZone(ReminderCalculator.safeZone(rem.timeZone))
                .toLocalTime()
        } ?: defaultZdt.toLocalTime()
    }
    val initialRepeat = remember(editingTodo) { editingTodo?.reminder?.repeat ?: Repeat() }
    val initialStrongAlert = remember(editingTodo) { editingTodo?.strongAlert ?: false }
    val initialPinned = remember(editingTodo) { editingTodo?.pinned ?: false }

    val textFieldState = remember(editingTodo?.id) {
        TextFieldState(
            initialText = initialText,
            initialSelection = TextRange(initialText.length),
        )
    }
    val textScrollState = rememberScrollState()
    val text = textFieldState.text.toString()
    var categoryId by remember(editingTodo, defaultCategoryId) { mutableStateOf(initialCatId) }
    var linkedPlanId by remember(editingTodo, defaultPlanId) { mutableStateOf(initialPlanId) }
    var planScope by remember(editingTodo, defaultPlanScope) { mutableStateOf(initialPlanScope) }
    var planTarget by remember(editingTodo, defaultPlanTarget) { mutableStateOf(initialPlanTarget) }
    var newSubtaskDraft by remember(editingTodo?.id) { mutableStateOf("") }
    var reminderEnabled by remember(editingTodo, defaultReminderOn) { mutableStateOf(initialReminderEnabled) }
    var pickedDate by remember(editingTodo) { mutableStateOf(initialDate) }
    var pickedHour by remember(editingTodo) { mutableIntStateOf(initialTime.hour) }
    var pickedMinute by remember(editingTodo) { mutableIntStateOf(initialTime.minute) }
    var repeat by remember(editingTodo) { mutableStateOf(initialRepeat) }
    var customRepeatOpen by remember(editingTodo) {
        mutableStateOf(ReminderCalculator.isCustomRepeat(initialRepeat))
    }
    var strongAlert by remember(editingTodo) { mutableStateOf(initialStrongAlert) }
    var pinned by remember(editingTodo) { mutableStateOf(initialPinned) }

    val reminderFieldsChanged = reminderEnabled != initialReminderEnabled ||
        (
            reminderEnabled && (
                pickedDate != initialDate ||
                    pickedHour != initialTime.hour ||
                    pickedMinute != initialTime.minute ||
                    repeat != initialRepeat
                )
            )

    val hasChanges = text.trim() != initialText.trim() ||
        categoryId != initialCatId ||
        linkedPlanId != initialPlanId ||
        planScope != initialPlanScope ||
        planTarget != initialPlanTarget ||
        reminderFieldsChanged ||
        strongAlert != initialStrongAlert ||
        pinned != initialPinned

    fun buildFinalReminder(): Reminder? {
        if (!reminderEnabled) return null
        if (editingTodo?.reminder != null && !reminderFieldsChanged) {
            return editingTodo.reminder
        }
        val tz = editingTodo?.reminder?.timeZone ?: defaultTimeZone
        return ReminderCalculator.buildReminder(pickedDate, pickedHour, pickedMinute, tz, repeat)
    }

    fun applyQuickPreset(rem: Reminder) {
        hideKeyboard()
        reminderEnabled = true
        pickedDate = ReminderCalculator.parseDate(rem.date)
        val t = ReminderCalculator.parseTime(rem.time)
        pickedHour = t.hour
        pickedMinute = t.minute
        if (planScope == PlanScope.BACKLOG || planScope == PlanScope.DAY) {
            planScope = PlanScope.DAY
            planTarget = rem.date
        }
    }

    // Smooth entry/exit and interactive downward drag
    val enterProgress = remember { Animatable(0f) }
    val dragOffsetPx = remember { Animatable(0f) }
    var sheetHeightPx by remember { mutableFloatStateOf(with(density) { 640.dp.toPx() }) }
    var isClosing by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        enterProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 230, easing = FastOutSlowInEasing),
        )
    }

    fun closeWithAnimation(afterClose: () -> Unit) {
        if (isClosing) return
        isClosing = true
        hideKeyboard()
        scope.launch {
            enterProgress.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 170, easing = FastOutSlowInEasing),
            )
            afterClose()
        }
    }

    fun dismissAutoSave() {
        val trimmed = text.trim()
        val shouldAutoSave = trimmed.isNotEmpty() && (editingTodo == null || hasChanges)
        val finalRem = if (shouldAutoSave) buildFinalReminder() else null
        closeWithAnimation {
            if (shouldAutoSave) {
                onSave(trimmed, categoryId, finalRem, strongAlert, pinned, planScope, planTarget, linkedPlanId, true)
            } else {
                onDismiss()
            }
        }
    }

    // Back gesture closes keyboard first (handled natively by Android IME); next Back auto-saves & closes sheet
    BackHandler(enabled = !isClosing) {
        dismissAutoSave()
    }

    var sheetRootCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var textFieldCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var textFieldBottomInSheetPx by remember { mutableFloatStateOf(0f) }
    val dismissThresholdPx = with(density) { 110.dp.toPx() }
    val imeBottomPx = WindowInsets.ime.getBottom(density).toFloat()
    val imeMarginPx = with(density) { 20.dp.toPx() }
    val tfDistanceFromSheetBottomPx = (sheetHeightPx - textFieldBottomInSheetPx).coerceAtLeast(0f)
    // Only lift the sheet when the IME would actually cover the text box (e.g. compact sheet with no reminder);
    // tall sheets where the text box is already well above the keyboard stay at 0px lift (rock-steady).
    val imeLiftPx = if (imeBottomPx > 0f && textFieldBottomInSheetPx > 0f) {
        (imeBottomPx + imeMarginPx - tfDistanceFromSheetBottomPx).coerceIn(0f, imeBottomPx)
    } else {
        0f
    }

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
        // Full-screen dimmed backdrop scrim — always exposed at top and tappable to auto-save & close
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = scrimAlpha))
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { dismissAutoSave() })
                },
        )

        // Bottom sheet container — strictly anchored at bottom; lifts frame-by-frame ONLY if IME would cover the input
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .statusBarsPadding()
                .padding(top = 84.dp)
                .fillMaxWidth()
                .onSizeChanged { size ->
                    if (size.height > 0) {
                        sheetHeightPx = size.height.toFloat()
                    }
                }
                .graphicsLayer {
                    translationY = (1f - enterProgress.value) * sheetHeightPx + dragOffsetPx.value - imeLiftPx
                }
                .onGloballyPositioned { coords ->
                    sheetRootCoords = coords
                    val tf = textFieldCoords
                    if (coords.isAttached && tf != null && tf.isAttached) {
                        textFieldBottomInSheetPx =
                            coords.localPositionOf(tf, Offset.Zero).y + tf.size.height
                    }
                }
                // Non-consuming Initial-pass observer: any tap or drag outside the text input dismisses the keyboard
                // without ever swallowing button/chip/wheel clicks.
                .pointerInput(Unit) {
                    val touchSlop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        val down = awaitFirstDown(
                            requireUnconsumed = false,
                            pass = PointerEventPass.Initial,
                        )
                        val rootCoords = sheetRootCoords
                        val tfCoords = textFieldCoords
                        val tappedInsideInput = if (
                            rootCoords != null && rootCoords.isAttached &&
                            tfCoords != null && tfCoords.isAttached
                        ) {
                            rootCoords.localBoundingBoxOf(tfCoords, clipBounds = true).contains(down.position)
                        } else {
                            false
                        }
                        if (tappedInsideInput) {
                            return@awaitEachGesture
                        }

                        var movedBeyondSlop = false
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                if (!movedBeyondSlop) {
                                    hideKeyboard()
                                }
                                break
                            }
                            if (!movedBeyondSlop && (change.position - down.position).getDistance() > touchSlop) {
                                movedBeyondSlop = true
                                hideKeyboard()
                            }
                        }
                    }
                }
                // Absorb unhandled taps on empty sheet whitespace so they never pass through to the scrim behind it
                .pointerInput(Unit) {
                    detectTapGestures { /* absorbed inside sheet */ }
                },
            shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            shadowElevation = 16.dp,
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Drag handle + swipe-down-to-dismiss header zone
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .draggable(
                            state = handleDragState,
                            orientation = Orientation.Vertical,
                            onDragStarted = { hideKeyboard() },
                            onDragStopped = { velocity ->
                                if (dragOffsetPx.value > dismissThresholdPx || velocity > 900f) {
                                    dismissAutoSave()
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

                    // Header row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 12.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (editingTodo == null) "新建待办" else "编辑待办",
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = { closeWithAnimation(onDismiss) },
                        ) {
                            Text("取消", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (onDelete != null) {
                            TextButton(
                                onClick = { closeWithAnimation(onDelete) },
                            ) {
                                Text("删除", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }

                // Scrollable editor form
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp)
                        .navigationBarsPadding()
                        .padding(top = 4.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    // Content input (BasicTextField2 / TextFieldState keeps exact tapped cursor & scroll position on IME open)
                    OutlinedTextField(
                        state = textFieldState,
                        scrollState = textScrollState,
                        placeholder = { Text("写下要做的事…") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .onGloballyPositioned { coords ->
                                textFieldCoords = coords
                                val root = sheetRootCoords
                                if (root != null && root.isAttached && coords.isAttached) {
                                    textFieldBottomInSheetPx =
                                        root.localPositionOf(coords, Offset.Zero).y + coords.size.height
                                }
                            },
                        shape = RoundedCornerShape(14.dp),
                        lineLimits = TextFieldLineLimits.MultiLine(
                            minHeightInLines = 2,
                            maxHeightInLines = 6,
                        ),
                    )

                    // Execution Date Card (Decoupled from personal Plans: either unscheduled or a specific day)
                    val tomorrowKey = remember(todayKey) { PlannerEngine.shiftDayKey(todayKey, 1) }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
                        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "执行日期",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                FilterChip(
                                    selected = planScope == PlanScope.BACKLOG,
                                    onClick = {
                                        hideKeyboard()
                                        planScope = PlanScope.BACKLOG
                                        planTarget = null
                                    },
                                    label = { Text("不限日期") },
                                )
                                FilterChip(
                                    selected = planScope == PlanScope.DAY && planTarget == todayKey,
                                    onClick = {
                                        hideKeyboard()
                                        planScope = PlanScope.DAY
                                        planTarget = todayKey
                                    },
                                    label = { Text("今天") },
                                )
                                FilterChip(
                                    selected = planScope == PlanScope.DAY && planTarget == tomorrowKey,
                                    onClick = {
                                        hideKeyboard()
                                        planScope = PlanScope.DAY
                                        planTarget = tomorrowKey
                                    },
                                    label = { Text("明天") },
                                )
                                FilterChip(
                                    selected = planScope == PlanScope.DAY && planTarget != todayKey && planTarget != tomorrowKey,
                                    onClick = {
                                        hideKeyboard()
                                        planScope = PlanScope.DAY
                                        if (planTarget.isNullOrBlank() || planTarget == todayKey || planTarget == tomorrowKey) {
                                            planTarget = PlannerEngine.shiftDayKey(todayKey, 2)
                                        }
                                    },
                                    label = { Text("指定日期") },
                                )
                            }

                            if (planScope == PlanScope.DAY) {
                                val targetStr = planTarget ?: todayKey
                                val h = PlannerEngine.formatDayHeader(targetStr, todayKey)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    IconButton(
                                        onClick = {
                                            hideKeyboard()
                                            planTarget = PlannerEngine.shiftDayKey(targetStr, -1)
                                        },
                                        modifier = Modifier.size(30.dp),
                                    ) {
                                        Icon(Icons.Rounded.ChevronLeft, contentDescription = "前一天", modifier = Modifier.size(18.dp))
                                    }
                                    Text(
                                        text = "${h.title} · ${h.subtitle}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.weight(1f),
                                    )
                                    IconButton(
                                        onClick = {
                                            hideKeyboard()
                                            planTarget = PlannerEngine.shiftDayKey(targetStr, 1)
                                        },
                                        modifier = Modifier.size(30.dp),
                                    ) {
                                        Icon(Icons.Rounded.ChevronRight, contentDescription = "后一天", modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }

                    // Optional Linked Personal Plan Card (only shown when user has created Plans)
                    val selectablePlans = remember(plans, linkedPlanId) {
                        plans.filter {
                            it.status == PlanStatus.ACTIVE || it.status == PlanStatus.IDEA || it.id == linkedPlanId
                        }
                    }
                    if (selectablePlans.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
                            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "关联规划（选填）",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    FilterChip(
                                        selected = linkedPlanId == null,
                                        onClick = {
                                            hideKeyboard()
                                            linkedPlanId = null
                                        },
                                        label = { Text("独立待办") },
                                    )
                                    selectablePlans.forEach { plan ->
                                        val pAccent = habitAccentColor(plan.color, MaterialTheme.colorScheme.primary)
                                        FilterChip(
                                            selected = linkedPlanId == plan.id,
                                            onClick = {
                                                hideKeyboard()
                                                linkedPlanId = plan.id
                                            },
                                            leadingIcon = {
                                                Box(
                                                    modifier = Modifier
                                                        .size(7.dp)
                                                        .clip(CircleShape)
                                                        .background(pAccent),
                                                )
                                            },
                                            label = {
                                                Text(
                                                    text = plan.title,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 2-Level Subtasks Card (when editing an existing top-level todo)
                    if (editingTodo != null && editingTodo.parentId == null && onAddSubtask != null) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
                            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "子任务拆解",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (subtasks.isNotEmpty()) {
                                        Text(
                                            text = "${subtasks.count { it.done }}/${subtasks.size}",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }

                                subtasks.forEach { sub ->
                                    val isToday = sub.planScope == PlanScope.DAY && sub.planTarget == todayKey
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(18.dp)
                                                .clip(RoundedCornerShape(5.dp))
                                                .background(if (sub.done) MaterialTheme.colorScheme.primary else Color.Transparent)
                                                .border(
                                                    1.5.dp,
                                                    if (sub.done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                                    RoundedCornerShape(5.dp),
                                                )
                                                .clickable { onToggleSubtask?.invoke(sub.id) },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (sub.done) {
                                                Icon(Icons.Rounded.Check, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(12.dp))
                                            }
                                        }
                                        Text(
                                            text = sub.text,
                                            style = MaterialTheme.typography.bodySmall,
                                            textDecoration = if (sub.done) TextDecoration.LineThrough else TextDecoration.None,
                                            color = if (sub.done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (!sub.done && onSetSubtaskPlan != null) {
                                            Surface(
                                                shape = RoundedCornerShape(999.dp),
                                                color = if (isToday) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(999.dp))
                                                    .clickable {
                                                        if (isToday) {
                                                            onSetSubtaskPlan(sub.id, PlanScope.BACKLOG, null)
                                                        } else {
                                                            onSetSubtaskPlan(sub.id, PlanScope.DAY, todayKey)
                                                        }
                                                    },
                                            ) {
                                                Text(
                                                    text = if (isToday) "今日" else "→今日",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                                )
                                            }
                                        }
                                        if (onDeleteSubtask != null) {
                                            IconButton(
                                                onClick = { onDeleteSubtask(sub.id) },
                                                modifier = Modifier.size(24.dp),
                                            ) {
                                                Icon(Icons.Rounded.Close, contentDescription = "删除子任务", modifier = Modifier.size(14.dp))
                                            }
                                        }
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    OutlinedTextField(
                                        value = newSubtaskDraft,
                                        onValueChange = { newSubtaskDraft = it },
                                        placeholder = { Text("添加子任务…") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(
                                        onClick = {
                                            val clean = newSubtaskDraft.trim()
                                            if (clean.isNotEmpty()) {
                                                onAddSubtask(clean)
                                                newSubtaskDraft = ""
                                            }
                                        },
                                        enabled = newSubtaskDraft.isNotBlank(),
                                    ) {
                                        Text("添加")
                                    }
                                }
                            }
                        }
                    }

                    // Categories
                    if (categories.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            FilterChip(
                                selected = categoryId == null,
                                onClick = {
                                    hideKeyboard()
                                    categoryId = null
                                },
                                label = { Text("收集箱") },
                            )
                            categories.forEach { cat ->
                                FilterChip(
                                    selected = categoryId == cat.id,
                                    onClick = {
                                        hideKeyboard()
                                        categoryId = cat.id
                                    },
                                    label = { Text(cat.name) },
                                )
                            }
                        }
                    }

                    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)

                    // Timing reminder header (default ON, zero switch; quiet text button to clear or re-enable)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (reminderEnabled) "定时提醒" else "未设定时提醒",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Medium,
                                color = if (reminderEnabled) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                            if (reminderEnabled) {
                                val preview = ReminderCalculator.buildReminder(
                                    pickedDate,
                                    pickedHour,
                                    pickedMinute,
                                    editingTodo?.reminder?.timeZone ?: defaultTimeZone,
                                    repeat,
                                )
                                Text(
                                    text = ReminderCalculator.summary(preview),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                        TextButton(
                            onClick = {
                                hideKeyboard()
                                reminderEnabled = !reminderEnabled
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = if (reminderEnabled) "不提醒" else "+ 设定时",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (reminderEnabled) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                            )
                        }
                    }

                    // Inline dual-mode wheel + quick presets + repeat
                    AnimatedVisibility(visible = reminderEnabled) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                FilterChip(
                                    selected = false,
                                    onClick = { applyQuickPreset(ReminderCalculator.quickReminderAfterMinutes(10, defaultTimeZone)) },
                                    label = { Text("+10分") },
                                )
                                FilterChip(
                                    selected = false,
                                    onClick = { applyQuickPreset(ReminderCalculator.quickReminderAfterMinutes(60, defaultTimeZone)) },
                                    label = { Text("+1小时") },
                                )
                                FilterChip(
                                    selected = false,
                                    onClick = { applyQuickPreset(ReminderCalculator.quickReminderTodayOrTomorrowAt(20, 0, defaultTimeZone)) },
                                    label = { Text("今晚20:00") },
                                )
                                FilterChip(
                                    selected = false,
                                    onClick = {
                                        applyQuickPreset(
                                            ReminderCalculator.quickReminderTodayOrTomorrowAt(9, 0, defaultTimeZone, forceTomorrow = true),
                                        )
                                    },
                                    label = { Text("明早09:00") },
                                )
                            }

                            WheelDateTimePicker(
                                selectedDate = pickedDate,
                                selectedHour = pickedHour,
                                selectedMinute = pickedMinute,
                                onDateChanged = { newDate ->
                                    pickedDate = newDate
                                    if (planScope == PlanScope.BACKLOG || planScope == PlanScope.DAY) {
                                        planScope = PlanScope.DAY
                                        planTarget = PlannerEngine.formatDayKey(newDate)
                                    }
                                },
                                onHourChanged = { pickedHour = it },
                                onMinuteChanged = { pickedMinute = it },
                                onInteract = ::hideKeyboard,
                            )

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                listOf(
                                    RepeatKind.NONE to "不重复",
                                    RepeatKind.DAILY to "每天",
                                    RepeatKind.WEEKLY to "每周",
                                    RepeatKind.MONTHLY to "每月",
                                    RepeatKind.YEARLY to "每年",
                                ).forEach { (kind, label) ->
                                    FilterChip(
                                        selected = !customRepeatOpen && repeat.kind == kind,
                                        onClick = {
                                            hideKeyboard()
                                            customRepeatOpen = false
                                            repeat = Repeat(kind = kind, interval = 1, weekdays = emptyList())
                                        },
                                        label = { Text(label) },
                                    )
                                }
                                FilterChip(
                                    selected = customRepeatOpen,
                                    onClick = {
                                        hideKeyboard()
                                        customRepeatOpen = true
                                        val anchorDay = ReminderCalculator.toDeskWeekday(pickedDate.dayOfWeek)
                                        repeat = when {
                                            repeat.kind == RepeatKind.NONE -> Repeat(
                                                kind = RepeatKind.WEEKLY,
                                                interval = 1,
                                                weekdays = listOf(anchorDay),
                                            )
                                            repeat.kind == RepeatKind.WEEKLY && repeat.weekdays.isEmpty() -> repeat.copy(
                                                weekdays = listOf(anchorDay),
                                            )
                                            else -> repeat
                                        }
                                    },
                                    label = { Text("自定义") },
                                )
                            }

                            AnimatedVisibility(visible = customRepeatOpen) {
                                CustomRepeatPanel(
                                    repeat = repeat,
                                    anchorDate = "%04d-%02d-%02d".format(
                                        pickedDate.year,
                                        pickedDate.monthValue,
                                        pickedDate.dayOfMonth,
                                    ),
                                    anchorWeekday = ReminderCalculator.toDeskWeekday(pickedDate.dayOfWeek),
                                    onRepeatChanged = { next ->
                                        hideKeyboard()
                                        repeat = next
                                    },
                                )
                            }
                        }
                    }

                    // Compact inline options row (Strong alert & Pin)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FilterChip(
                            selected = strongAlert,
                            onClick = {
                                hideKeyboard()
                                strongAlert = !strongAlert
                            },
                            label = { Text("闹钟级强提醒") },
                        )
                        FilterChip(
                            selected = pinned,
                            onClick = {
                                hideKeyboard()
                                pinned = !pinned
                            },
                            label = { Text("置顶") },
                        )
                    }

                    Spacer(Modifier.height(2.dp))

                    val showEndRepeat = onFinishPermanently != null &&
                        editingTodo != null &&
                        !editingTodo.done &&
                        editingTodo.reminder?.repeat?.kind != null &&
                        editingTodo.reminder.repeat.kind != RepeatKind.NONE

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (showEndRepeat) {
                            OutlinedButton(
                                onClick = { closeWithAnimation { onFinishPermanently.invoke() } },
                                enabled = !isClosing,
                                modifier = Modifier.height(50.dp),
                                shape = RoundedCornerShape(14.dp),
                            ) {
                                Text("结束重复")
                            }
                        }
                        Button(
                            onClick = {
                                val trimmed = text.trim()
                                val finalRem = buildFinalReminder()
                                closeWithAnimation {
                                    onSave(trimmed, categoryId, finalRem, strongAlert, pinned, planScope, planTarget, linkedPlanId, false)
                                }
                            },
                            enabled = text.isNotBlank() && !isClosing,
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Text(if (editingTodo == null) "添加待办" else "保存", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}


package com.self.phonetodo.ui.todo

import android.content.Context
import android.view.inputmethod.InputMethodManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.self.phonetodo.domain.PlannerEngine
import com.self.phonetodo.domain.editedField
import com.self.phonetodo.domain.ReminderCalculator
import com.self.phonetodo.model.Category
import com.self.phonetodo.model.DEFAULT_TODO_PRIORITY
import com.self.phonetodo.model.TODO_PRIORITIES
import com.self.phonetodo.model.Plan
import com.self.phonetodo.model.PlanScope
import com.self.phonetodo.model.Reminder
import com.self.phonetodo.model.Repeat
import com.self.phonetodo.model.RepeatKind
import com.self.phonetodo.model.Todo
import com.self.phonetodo.ui.components.EditorSheetContainer
import com.self.phonetodo.ui.components.EditorSheetController
import com.self.phonetodo.ui.components.LocalEditorDraftFlushRegistry
import com.self.phonetodo.ui.components.SubtaskCheckbox
import com.self.phonetodo.ui.components.TodoHaptics
import com.self.phonetodo.ui.components.WheelDateTimePicker
import com.self.phonetodo.ui.components.isolateVerticalNestedScroll
import com.self.phonetodo.ui.theme.warmStudioFilterChipBorder
import com.self.phonetodo.ui.theme.warmStudioFilterChipColors
import java.time.Instant

/**
 * Single-screen in-window overlay bottom sheet for creating/editing a todo (or subtask).
 *
 * - Nested vertical scroll inside the main multiline `OutlinedTextField` is isolated when
 *   `textScrollState.maxValue > 0` so scrolling a long todo never drags the outer sheet.
 * - Uses proper `.imePadding()` and tracks bounds of BOTH the main input AND the subtask input
 *   so tapping/typing in subtasks never prematurely dismisses the keyboard or hides behind IME.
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
    defaultReminderOn: Boolean = true,
    parentTodoTitle: String? = null,
    onBackToParent: (() -> Unit)? = null,
    subtasks: List<Todo> = emptyList(),
    onToggleSubtask: ((String) -> Unit)? = null,
    onAddSubtask: ((String) -> Unit)? = null,
    onEditSubtask: ((Todo) -> Unit)? = null,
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
        priority: String,
        nextStep: String,
        autoSaved: Boolean,
    ) -> Unit,
    onEdit: (todoId: String, autoSaved: Boolean, edit: (Todo) -> Todo) -> Unit,
    onDelete: (() -> Unit)? = null,
    onFinishPermanently: (() -> Unit)? = null,
) {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val rootView = LocalView.current

    fun hideKeyboard() {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        val imm = rootView.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(rootView.windowToken, 0)
    }

    val editingKey = editingTodo?.id
    val isSubtask = editingTodo?.parentId != null
    val todayKey = remember { PlannerEngine.todayDayKey() }
    val defaultZdt = remember(defaultTimeZone) {
        ReminderCalculator.defaultNewReminderDateTime(defaultTimeZone)
    }

    val initialTodo = remember(editingKey) { editingTodo }
    val initialText = remember(editingKey) { initialTodo?.text.orEmpty() }
    val initialCatId = remember(editingKey) { initialTodo?.categoryId ?: defaultCategoryId }
    val initialPlanId = remember(editingKey) { initialTodo?.planId ?: defaultPlanId }
    val initialPlanScope = remember(editingKey) {
        when (initialTodo?.planScope) {
            PlanScope.DAY -> PlanScope.DAY
            PlanScope.BACKLOG, PlanScope.WEEK, PlanScope.MONTH -> PlanScope.BACKLOG
            null -> if (initialTodo != null) {
                if (initialTodo.reminder != null) PlanScope.DAY else PlanScope.BACKLOG
            } else {
                if (defaultPlanScope == PlanScope.DAY) PlanScope.DAY else PlanScope.BACKLOG
            }
        }
    }
    val initialPlanTarget = remember(editingKey) {
        if (initialPlanScope != PlanScope.DAY) {
            null
        } else {
            initialTodo?.planTarget?.takeIf { initialTodo.planScope == PlanScope.DAY && it.isNotBlank() }
                ?: initialTodo?.reminder?.let { rem ->
                    PlannerEngine.localDayKeyOfMs(ReminderCalculator.displayEpochMs(rem))
                }
                ?: defaultPlanTarget
                ?: todayKey
        }
    }
    val initialReminderEnabled = remember(editingKey) {
        if (initialTodo != null) initialTodo.reminder != null else defaultReminderOn
    }
    val initialDate = remember(editingKey) {
        initialTodo?.reminder?.let { rem ->
            Instant.ofEpochMilli(ReminderCalculator.displayEpochMs(rem))
                .atZone(ReminderCalculator.safeZone(rem.timeZone))
                .toLocalDate()
        } ?: if (initialPlanScope == PlanScope.DAY && !initialPlanTarget.isNullOrBlank()) {
            PlannerEngine.parseDayKey(initialPlanTarget)
        } else {
            defaultZdt.toLocalDate()
        }
    }
    val initialTime = remember(editingKey) {
        initialTodo?.reminder?.let { rem ->
            Instant.ofEpochMilli(ReminderCalculator.displayEpochMs(rem))
                .atZone(ReminderCalculator.safeZone(rem.timeZone))
                .toLocalTime()
        } ?: defaultZdt.toLocalTime()
    }
    val initialRepeat = remember(editingKey) { initialTodo?.reminder?.repeat ?: Repeat() }
    val initialStrongAlert = remember(editingKey) { initialTodo?.strongAlert ?: false }
    val initialPinned = remember(editingKey) { initialTodo?.pinned ?: false }
    val initialPriority = remember(editingKey) { initialTodo?.priority ?: DEFAULT_TODO_PRIORITY }
    val initialNextStep = remember(editingKey) { initialTodo?.nextStep.orEmpty() }

    val textFieldState = remember(editingKey) {
        TextFieldState(
            initialText = initialText,
            initialSelection = TextRange(initialText.length),
        )
    }
    // Reset both text and outer form scroll states cleanly whenever switching between todos/subtasks
    val textScrollState = remember(editingKey) { ScrollState(0) }
    val formScrollState = remember(editingKey) { ScrollState(0) }

    var categoryId by remember(editingKey) { mutableStateOf(initialCatId) }
    var linkedPlanId by remember(editingKey) { mutableStateOf(initialPlanId) }
    var planScope by remember(editingKey) { mutableStateOf(initialPlanScope) }
    var planTarget by remember(editingKey) { mutableStateOf(initialPlanTarget) }
    var addingSubtask by remember(editingKey) { mutableStateOf(false) }
    var newSubtaskDraft by remember(editingKey) { mutableStateOf("") }
    var draftResolved by remember(editingKey) { mutableStateOf(false) }
    val subtaskFocusRequester = remember { FocusRequester() }

    var sheetRootCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var textFieldCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var nextStepFieldCoords by remember(editingKey) { mutableStateOf<LayoutCoordinates?>(null) }
    var subtaskFieldCoords by remember(editingKey) { mutableStateOf<LayoutCoordinates?>(null) }

    LaunchedEffect(editingKey, addingSubtask) {
        if (!addingSubtask) {
            subtaskFieldCoords = null
        } else {
            runCatching { subtaskFocusRequester.requestFocus() }
        }
    }

    var reminderEnabled by remember(editingKey) { mutableStateOf(initialReminderEnabled) }
    var pickedDate by remember(editingKey) { mutableStateOf(initialDate) }
    var pickedHour by remember(editingKey) { mutableIntStateOf(initialTime.hour) }
    var pickedMinute by remember(editingKey) { mutableIntStateOf(initialTime.minute) }
    var repeat by remember(editingKey) { mutableStateOf(initialRepeat) }
    var customRepeatOpen by remember(editingKey) {
        mutableStateOf(ReminderCalculator.isCustomRepeat(initialRepeat))
    }
    var strongAlert by remember(editingKey) { mutableStateOf(initialStrongAlert) }
    var pinned by remember(editingKey) { mutableStateOf(initialPinned) }
    var priority by remember(editingKey) { mutableStateOf(initialPriority) }
    var nextStep by remember(editingKey) { mutableStateOf(initialNextStep) }

    val initialReminderDraft = ReminderEditorDraft(
        initialReminderEnabled, initialDate.atTime(initialTime.hour, initialTime.minute), initialRepeat,
    )
    fun reminderDraft() = ReminderEditorDraft(reminderEnabled, pickedDate.atTime(pickedHour, pickedMinute), repeat)

    fun computeHasChanges(trimmedText: String): Boolean = trimmedText != initialText.trim() ||
        categoryId != initialCatId ||
        linkedPlanId != initialPlanId ||
        planScope != initialPlanScope ||
        planTarget != initialPlanTarget ||
        reminderDraft().differsFrom(initialReminderDraft) ||
        strongAlert != initialStrongAlert ||
        pinned != initialPinned || priority != initialPriority || nextStep != initialNextStep

    fun buildFinalReminder(current: Reminder?, nowMs: Long = System.currentTimeMillis()): Reminder? =
        reminderDraft().resolve(
            initial = initialReminderDraft.takeIf { initialTodo != null },
            current = current,
            fallbackZone = initialTodo?.reminder?.timeZone ?: defaultTimeZone,
            nowMs = nowMs,
        )

    fun saveDraft(text: String, autoSaved: Boolean) {
        val initial = initialTodo
        if (initial == null) {
            onSave(
                text, categoryId, buildFinalReminder(null), strongAlert, pinned,
                planScope, planTarget, linkedPlanId, priority, nextStep, autoSaved,
            )
            return
        }
        if (!computeHasChanges(text)) return
        val scheduleChanged = planScope != initialPlanScope || planTarget != initialPlanTarget
        onEdit(initial.id, autoSaved) { current ->
            current.copy(
                text = editedField(initialText.trim(), text, current.text),
                categoryId = editedField(initialCatId, categoryId, current.categoryId),
                reminder = buildFinalReminder(current.reminder),
                strongAlert = editedField(initialStrongAlert, strongAlert, current.strongAlert),
                pinned = editedField(initialPinned, pinned, current.pinned),
                planScope = if (scheduleChanged) planScope else current.planScope,
                planTarget = if (scheduleChanged) planTarget else current.planTarget,
                planId = editedField(initialPlanId, linkedPlanId, current.planId),
                priority = editedField(initialPriority, priority, current.priority),
                nextStep = editedField(initialNextStep, nextStep, current.nextStep),
            )
        }
    }

    fun selectExecutionDay(dayKey: String) {
        planScope = PlanScope.DAY
        planTarget = dayKey
        pickedDate = PlannerEngine.parseDayKey(dayKey)
    }

    fun applyQuickPreset(rem: Reminder) {
        hideKeyboard()
        reminderEnabled = true
        pickedDate = ReminderCalculator.parseDate(rem.date)
        val t = ReminderCalculator.parseTime(rem.time)
        pickedHour = t.hour
        pickedMinute = t.minute
        planScope = PlanScope.DAY
        planTarget = rem.date
    }

    fun commitSubtaskDraftIfAny(): Boolean {
        val cleanSub = newSubtaskDraft.trim()
        if (cleanSub.isNotEmpty() && editingTodo != null) {
            onAddSubtask?.invoke(cleanSub)
            newSubtaskDraft = ""
            return true
        }
        return false
    }

    fun saveInPlaceIfChanged() {
        commitSubtaskDraftIfAny()
        val trimmed = textFieldState.text.toString().trim()
        if (initialTodo != null && trimmed.isNotEmpty()) saveDraft(trimmed, autoSaved = false)
    }

    fun flushPendingDraft() {
        if (draftResolved) return
        draftResolved = true
        commitSubtaskDraftIfAny()
        val trimmed = textFieldState.text.toString().trim()
        if (trimmed.isNotEmpty()) saveDraft(trimmed, autoSaved = true)
    }

    fun autoSaveAndClose(controller: EditorSheetController) {
        if (controller.isClosing) return
        flushPendingDraft()
        controller.closeWithAnimation(onDismiss)
    }

    val flushRegistry = LocalEditorDraftFlushRegistry.current
    val flushKey = remember(editingKey) { editingKey ?: Any() }
    val latestFlush by rememberUpdatedState(::flushPendingDraft)
    DisposableEffect(flushRegistry, flushKey) {
        flushRegistry?.register(flushKey) { latestFlush() }
        onDispose { flushRegistry?.unregister(flushKey) }
    }

    val latestSheetRootCoords by rememberUpdatedState(sheetRootCoords)
    val latestTextFieldCoords by rememberUpdatedState(textFieldCoords)
    val latestNextStepFieldCoords by rememberUpdatedState(nextStepFieldCoords)
    val latestSubtaskFieldCoords by rememberUpdatedState(subtaskFieldCoords)
    val latestAddingSubtask by rememberUpdatedState(addingSubtask)
    val latestHideKeyboard by rememberUpdatedState(::hideKeyboard)

    val keyboardDismissSurfaceModifier = Modifier
        .imePadding()
        .onGloballyPositioned { coords ->
            sheetRootCoords = coords
        }
        .pointerInput(editingKey) {
            val touchSlop = viewConfiguration.touchSlop
            awaitEachGesture {
                val down = awaitFirstDown(
                    requireUnconsumed = false,
                    pass = PointerEventPass.Initial,
                )
                if (isPointerInsideExemptInput(
                        root = latestSheetRootCoords,
                        position = down.position,
                        mainField = latestTextFieldCoords,
                        nextStepField = latestNextStepFieldCoords,
                        subtaskField = latestSubtaskFieldCoords,
                        subtaskFieldActive = latestAddingSubtask,
                    )
                ) {
                    return@awaitEachGesture
                }

                var movedBeyondSlop = false
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) {
                        if (!movedBeyondSlop) {
                            latestHideKeyboard()
                        }
                        break
                    }
                    if (!movedBeyondSlop && (change.position - down.position).getDistance() > touchSlop) {
                        movedBeyondSlop = true
                        latestHideKeyboard()
                    }
                }
            }
        }

    val chipColors = warmStudioFilterChipColors()

    EditorSheetContainer(
        topInsetPadding = 84.dp,
        initialHeightDp = 640.dp,
        surfaceModifier = keyboardDismissSurfaceModifier,
        onBack = onBackToParent?.let { backToParent ->
            {
                hideKeyboard()
                saveInPlaceIfChanged()
                backToParent()
            }
        },
        onAutoSaveAndClose = { controller -> autoSaveAndClose(controller) },
        headerContent = { controller ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = if (onBackToParent != null) 8.dp else 20.dp, end = 12.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onBackToParent != null) {
                    IconButton(
                        onClick = {
                            TodoHaptics.tick(rootView)
                            hideKeyboard()
                            saveInPlaceIfChanged()
                            onBackToParent()
                        },
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "返回父待办",
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = when {
                            editingTodo == null -> "新建待办"
                            isSubtask -> "编辑子任务"
                            else -> "编辑待办"
                        },
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (isSubtask && !parentTodoTitle.isNullOrBlank()) {
                        Text(
                            text = parentTodoTitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                TextButton(
                    onClick = {
                        draftResolved = true
                        controller.closeWithAnimation(onDismiss)
                    },
                ) {
                    Text("取消", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (onDelete != null) {
                    TextButton(
                        onClick = {
                            draftResolved = true
                            if (onBackToParent != null) {
                                hideKeyboard()
                                onDelete()
                            } else {
                                controller.closeWithAnimation(onDelete)
                            }
                        },
                    ) {
                        Text("删除", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        bodyContent = { controller ->
            val currentText = textFieldState.text.toString()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(formScrollState)
                    .padding(horizontal = 20.dp)
                    .navigationBarsPadding()
                    .padding(top = 4.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Content input (TextFieldState + isolated nested scroll prevents long-todo scrolling from dragging the sheet)
                OutlinedTextField(
                    state = textFieldState,
                    scrollState = textScrollState,
                    placeholder = { Text(if (isSubtask) "写下子任务…" else "写下要做的事…") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .isolateVerticalNestedScroll { textScrollState.maxValue > 0 }
                        .onGloballyPositioned { coords ->
                            textFieldCoords = coords
                        },
                    shape = RoundedCornerShape(14.dp),
                    lineLimits = TextFieldLineLimits.MultiLine(
                        minHeightInLines = 2,
                        maxHeightInLines = 6,
                    ),
                )

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "优先级",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TODO_PRIORITIES.forEach { option ->
                            FilterChip(
                                selected = priority == option,
                                onClick = {
                                    TodoHaptics.tick(rootView)
                                    priority = option
                                },
                                label = { Text(option.uppercase()) },
                                colors = chipColors,
                                border = warmStudioFilterChipBorder(priority == option),
                            )
                        }
                    }
                    OutlinedTextField(
                        value = nextStep,
                        onValueChange = { nextStep = it },
                        label = { Text("下一步（可选）") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().onGloballyPositioned { nextStepFieldCoords = it },
                    )
                }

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
                            val backlogSelected = planScope == PlanScope.BACKLOG
                            FilterChip(
                                selected = backlogSelected,
                                onClick = {
                                    hideKeyboard()
                                    planScope = PlanScope.BACKLOG
                                    planTarget = null
                                    reminderEnabled = false
                                },
                                label = { Text("不限日期") },
                                colors = chipColors,
                                border = warmStudioFilterChipBorder(backlogSelected),
                            )
                            val todaySelected = planScope == PlanScope.DAY && planTarget == todayKey
                            FilterChip(
                                selected = todaySelected,
                                onClick = {
                                    hideKeyboard()
                                    selectExecutionDay(todayKey)
                                },
                                label = { Text("今天") },
                                colors = chipColors,
                                border = warmStudioFilterChipBorder(todaySelected),
                            )
                            val tomorrowSelected = planScope == PlanScope.DAY && planTarget == tomorrowKey
                            FilterChip(
                                selected = tomorrowSelected,
                                onClick = {
                                    hideKeyboard()
                                    selectExecutionDay(tomorrowKey)
                                },
                                label = { Text("明天") },
                                colors = chipColors,
                                border = warmStudioFilterChipBorder(tomorrowSelected),
                            )
                            val customDaySelected = planScope == PlanScope.DAY && planTarget != todayKey && planTarget != tomorrowKey
                            FilterChip(
                                selected = customDaySelected,
                                onClick = {
                                    hideKeyboard()
                                    val nextDay = if (planTarget.isNullOrBlank() || planTarget == todayKey || planTarget == tomorrowKey) {
                                        PlannerEngine.shiftDayKey(todayKey, 2)
                                    } else {
                                        planTarget!!
                                    }
                                    selectExecutionDay(nextDay)
                                },
                                label = { Text("指定日期") },
                                colors = chipColors,
                                border = warmStudioFilterChipBorder(customDaySelected),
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
                                        selectExecutionDay(PlannerEngine.shiftDayKey(targetStr, -1))
                                    },
                                    modifier = Modifier.size(32.dp),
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
                                        selectExecutionDay(PlannerEngine.shiftDayKey(targetStr, 1))
                                    },
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(Icons.Rounded.ChevronRight, contentDescription = "后一天", modifier = Modifier.size(18.dp))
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
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = "子任务",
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
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .clickable {
                                            TodoHaptics.tick(rootView)
                                            if (addingSubtask && newSubtaskDraft.isNotBlank()) {
                                                commitSubtaskDraftIfAny()
                                            } else {
                                                addingSubtask = !addingSubtask
                                            }
                                        },
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.Add,
                                            contentDescription = "添加子任务",
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                            }

                            subtasks.forEach { sub ->
                                val isToday = sub.planScope == PlanScope.DAY && sub.planTarget == todayKey
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable(enabled = onEditSubtask != null) {
                                            hideKeyboard()
                                            saveInPlaceIfChanged()
                                            addingSubtask = false
                                            newSubtaskDraft = ""
                                            subtaskFieldCoords = null
                                            onEditSubtask?.invoke(sub)
                                        },
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    SubtaskCheckbox(
                                        checked = sub.done,
                                        onToggle = { onToggleSubtask?.invoke(sub.id) },
                                    )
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
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                    if (onDeleteSubtask != null) {
                                        IconButton(
                                            onClick = { onDeleteSubtask(sub.id) },
                                            modifier = Modifier.size(28.dp),
                                        ) {
                                            Icon(Icons.Rounded.Close, contentDescription = "删除子任务", modifier = Modifier.size(14.dp))
                                        }
                                    }
                                }
                            }

                            AnimatedVisibility(visible = addingSubtask) {
                                DisposableEffect(editingKey) {
                                    onDispose { subtaskFieldCoords = null }
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .onGloballyPositioned { coords ->
                                            subtaskFieldCoords = coords
                                        },
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    OutlinedTextField(
                                        value = newSubtaskDraft,
                                        onValueChange = { newSubtaskDraft = it },
                                        placeholder = { Text("输入子任务…") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(10.dp),
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                        keyboardActions = KeyboardActions(
                                            onDone = {
                                                if (commitSubtaskDraftIfAny()) {
                                                    TodoHaptics.confirm(rootView)
                                                } else {
                                                    addingSubtask = false
                                                    hideKeyboard()
                                                }
                                            },
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .focusRequester(subtaskFocusRequester),
                                    )
                                    TextButton(
                                        onClick = {
                                            if (commitSubtaskDraftIfAny()) {
                                                TodoHaptics.confirm(rootView)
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
                }

                // Categories
                if (categories.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val inboxSelected = categoryId == null
                        FilterChip(
                            selected = inboxSelected,
                            onClick = {
                                hideKeyboard()
                                categoryId = null
                            },
                            label = { Text("收集箱") },
                            colors = chipColors,
                            border = warmStudioFilterChipBorder(inboxSelected),
                        )
                        categories.forEach { cat ->
                            val selected = categoryId == cat.id
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    hideKeyboard()
                                    categoryId = cat.id
                                },
                                label = { Text(cat.name) },
                                colors = chipColors,
                                border = warmStudioFilterChipBorder(selected),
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
                            val previewNow = System.currentTimeMillis()
                            val preview = buildFinalReminder(editingTodo?.reminder, nowMs = previewNow)
                            if (preview != null) {
                                val previewOverdue = editingTodo?.done != true &&
                                    ReminderCalculator.isFiredOrOverdue(preview, previewNow)
                                Text(
                                    text = ReminderCalculator.summary(preview),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (previewOverdue) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (previewOverdue) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                        }
                    }
                    TextButton(
                        onClick = {
                            hideKeyboard()
                            val next = !reminderEnabled
                            reminderEnabled = next
                            if (next && planScope == PlanScope.BACKLOG) {
                                planScope = PlanScope.DAY
                                planTarget = PlannerEngine.formatDayKey(pickedDate)
                            }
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
                                colors = chipColors,
                                border = warmStudioFilterChipBorder(false),
                            )
                            FilterChip(
                                selected = false,
                                onClick = { applyQuickPreset(ReminderCalculator.quickReminderAfterMinutes(60, defaultTimeZone)) },
                                label = { Text("+1小时") },
                                colors = chipColors,
                                border = warmStudioFilterChipBorder(false),
                            )
                            FilterChip(
                                selected = false,
                                onClick = { applyQuickPreset(ReminderCalculator.quickReminderTodayOrTomorrowAt(20, 0, defaultTimeZone)) },
                                label = { Text("今晚20:00") },
                                colors = chipColors,
                                border = warmStudioFilterChipBorder(false),
                            )
                            FilterChip(
                                selected = false,
                                onClick = {
                                    applyQuickPreset(
                                        ReminderCalculator.quickReminderTodayOrTomorrowAt(9, 0, defaultTimeZone, forceTomorrow = true),
                                    )
                                },
                                label = { Text("明早09:00") },
                                colors = chipColors,
                                border = warmStudioFilterChipBorder(false),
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
                                val selected = !customRepeatOpen && repeat.kind == kind
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        hideKeyboard()
                                        customRepeatOpen = false
                                        repeat = Repeat(kind = kind, interval = 1, weekdays = emptyList())
                                    },
                                    label = { Text(label) },
                                    colors = chipColors,
                                    border = warmStudioFilterChipBorder(selected),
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
                                colors = chipColors,
                                border = warmStudioFilterChipBorder(customRepeatOpen),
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
                        colors = chipColors,
                        border = warmStudioFilterChipBorder(strongAlert),
                    )
                    FilterChip(
                        selected = pinned,
                        onClick = {
                            hideKeyboard()
                            pinned = !pinned
                        },
                        label = { Text("置顶") },
                        colors = chipColors,
                        border = warmStudioFilterChipBorder(pinned),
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
                            onClick = {
                                draftResolved = true
                                controller.closeWithAnimation { onFinishPermanently.invoke() }
                            },
                            enabled = !controller.isClosing,
                            modifier = Modifier.height(50.dp),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Text("结束重复")
                        }
                    }
                    Button(
                        onClick = {
                            if (controller.isClosing) return@Button
                            commitSubtaskDraftIfAny()
                            val trimmed = textFieldState.text.toString().trim()
                            if (trimmed.isNotEmpty()) {
                                draftResolved = true
                                if (onBackToParent != null) hideKeyboard()
                                saveDraft(trimmed, autoSaved = false)
                                if (onBackToParent != null) onBackToParent()
                                else controller.closeWithAnimation(onDismiss)
                            }
                        },
                        enabled = currentText.isNotBlank() && !controller.isClosing,
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text(
                            text = when {
                                editingTodo == null -> "添加待办"
                                onBackToParent != null -> "保存并返回"
                                else -> "保存"
                            },
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        },
    )
}

internal fun isPointInsideAnyRect(point: Offset, vararg rects: Rect?): Boolean =
    rects.any { rect -> rect != null && !rect.isEmpty && rect.contains(point) }

private fun isPointerInsideExemptInput(
    root: LayoutCoordinates?,
    position: Offset,
    mainField: LayoutCoordinates?,
    nextStepField: LayoutCoordinates?,
    subtaskField: LayoutCoordinates?,
    subtaskFieldActive: Boolean,
): Boolean {
    if (root == null || !root.isAttached) return false
    fun boundsOf(target: LayoutCoordinates?): Rect? {
        if (target == null || !target.isAttached) return null
        return runCatching { root.localBoundingBoxOf(target, clipBounds = true) }.getOrNull()
    }
    return isPointInsideAnyRect(
        position,
        boundsOf(mainField),
        boundsOf(nextStepField),
        if (subtaskFieldActive) boundsOf(subtaskField) else null,
    )
}

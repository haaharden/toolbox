package com.self.phonetodo.ui.plan

import android.content.Context
import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.self.phonetodo.domain.PlannerEngine
import com.self.phonetodo.model.Plan
import com.self.phonetodo.model.PlanHorizonType
import com.self.phonetodo.ui.components.TodoHaptics
import com.self.phonetodo.ui.components.TodoMotion
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlanEditorSheet(
    editingPlan: Plan?,
    subPlans: List<Plan> = emptyList(),
    parentPlanTitle: String? = null,
    todayKey: String,
    onBackToParent: (() -> Unit)? = null,
    onToggleSubPlan: ((String) -> Unit)? = null,
    onAddSubPlan: ((String) -> Unit)? = null,
    onEditSubPlan: ((Plan) -> Unit)? = null,
    onDeleteSubPlan: ((String) -> Unit)? = null,
    onSendToTodayTodo: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    onSave: (
        title: String,
        note: String,
        horizonType: PlanHorizonType,
        periodKey: String?,
        pinned: Boolean,
        initialSubPlans: List<String>,
        autoSaved: Boolean,
        closeSheet: Boolean,
    ) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val view = LocalView.current

    fun hideKeyboard() {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        val imm = view.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(view.windowToken, 0)
    }

    val isSubPlan = editingPlan?.parentId != null

    var title by remember(editingPlan?.id) { mutableStateOf(editingPlan?.title.orEmpty()) }
    var note by remember(editingPlan?.id) { mutableStateOf(editingPlan?.note.orEmpty()) }
    var horizonType by remember(editingPlan?.id) { mutableStateOf(editingPlan?.horizonType ?: PlanHorizonType.OPEN) }
    var periodKey by remember(editingPlan?.id) { mutableStateOf(editingPlan?.periodKey) }
    var pinned by remember(editingPlan?.id) { mutableStateOf(editingPlan?.pinned ?: false) }

    // Draft sub-plans when creating a brand-new Plan (before it has an id)
    val draftSubPlans = remember(editingPlan?.id) { mutableStateListOf<String>() }
    var editingDraftIndex by remember(editingPlan?.id) { mutableStateOf<Int?>(null) }

    // Compact "+ add sub-plan" input state (hidden until user taps "+")
    var addingSubPlan by remember(editingPlan?.id) { mutableStateOf(false) }
    var newSubDraft by remember(editingPlan?.id) { mutableStateOf("") }
    val subInputFocus = remember { FocusRequester() }

    LaunchedEffect(addingSubPlan, editingDraftIndex) {
        if (addingSubPlan) {
            runCatching { subInputFocus.requestFocus() }
        }
    }

    val enterProgress = remember { Animatable(0f) }
    val dragOffsetPx = remember { Animatable(0f) }
    var sheetHeightPx by remember { mutableFloatStateOf(with(density) { 560.dp.toPx() }) }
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

    fun commitSubDraftIfAny(): Boolean {
        val cleanSub = newSubDraft.trim()
        if (cleanSub.isEmpty()) return false
        if (editingPlan != null) {
            onAddSubPlan?.invoke(cleanSub)
        } else {
            val editIdx = editingDraftIndex
            if (editIdx != null && editIdx in draftSubPlans.indices) {
                draftSubPlans[editIdx] = cleanSub
                editingDraftIndex = null
            } else {
                draftSubPlans.add(cleanSub)
            }
        }
        newSubDraft = ""
        return true
    }

    fun hasMainChanges(): Boolean {
        val clean = title.trim()
        val current = editingPlan ?: return clean.isNotEmpty()
        return clean != current.title.trim() ||
            note.trim() != current.note.trim() ||
            horizonType != current.horizonType ||
            periodKey != current.periodKey ||
            pinned != current.pinned
    }

    fun saveInPlaceIfChanged() {
        commitSubDraftIfAny()
        val clean = title.trim()
        if (editingPlan != null && clean.isNotEmpty() && hasMainChanges()) {
            onSave(clean, note.trim(), horizonType, periodKey, pinned, emptyList(), false, false)
        }
    }

    fun dismissAutoSave() {
        val committedSub = commitSubDraftIfAny()
        val clean = title.trim()
        val shouldSave = clean.isNotEmpty() && (editingPlan == null || hasMainChanges())
        val subsToCreate = if (editingPlan == null) draftSubPlans.toList() else emptyList()
        closeWithAnimation {
            if (shouldSave) {
                onSave(clean, note.trim(), horizonType, periodKey, pinned, subsToCreate, true, true)
            } else {
                if (committedSub) {
                    // Sub-plan was already saved directly to repository; close cleanly
                    onDismiss()
                } else {
                    onDismiss()
                }
            }
        }
    }

    fun handleBackPress() {
        if (onBackToParent != null) {
            hideKeyboard()
            saveInPlaceIfChanged()
            onBackToParent()
        } else {
            dismissAutoSave()
        }
    }

    // Always keep fresh lambdas for pointerInput(Unit) / draggable callbacks!
    val latestDismissAutoSave by rememberUpdatedState(::dismissAutoSave)
    val latestHideKeyboard by rememberUpdatedState(::hideKeyboard)

    BackHandler(enabled = !isClosing) { handleBackPress() }

    val dismissThresholdPx = with(density) { 100.dp.toPx() }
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
        // Dimmed backdrop — tapping outside ALWAYS invokes the latest auto-save closure
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = scrimAlpha))
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { latestDismissAutoSave() })
                },
        )

        Surface(
            shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            shadowElevation = 16.dp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .statusBarsPadding()
                .padding(top = 76.dp)
                .fillMaxWidth()
                .imePadding()
                .onSizeChanged { size ->
                    if (size.height > 0) sheetHeightPx = size.height.toFloat()
                }
                .graphicsLayer {
                    translationY = (1f - enterProgress.value) * sheetHeightPx + dragOffsetPx.value
                }
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { latestHideKeyboard() })
                },
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Drag handle + header zone (swipe down to auto-save & dismiss)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .draggable(
                            state = handleDragState,
                            orientation = Orientation.Vertical,
                            onDragStarted = { latestHideKeyboard() },
                            onDragStopped = { velocity ->
                                if (dragOffsetPx.value > dismissThresholdPx || velocity > 900f) {
                                    latestDismissAutoSave()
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

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = if (onBackToParent != null) 8.dp else 20.dp, end = 12.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (onBackToParent != null) {
                            IconButton(
                                onClick = {
                                    TodoHaptics.tick(view)
                                    handleBackPress()
                                },
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = "返回父规划",
                                    tint = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = when {
                                    editingPlan == null -> "新建规划"
                                    isSubPlan -> "编辑子规划"
                                    else -> "编辑规划"
                                },
                                style = MaterialTheme.typography.titleLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (isSubPlan && !parentPlanTitle.isNullOrBlank()) {
                                Text(
                                    text = parentPlanTitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        TextButton(onClick = { closeWithAnimation(onDismiss) }) {
                            Text("取消", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (onDelete != null) {
                            TextButton(
                                onClick = {
                                    if (onBackToParent != null) {
                                        hideKeyboard()
                                        onDelete()
                                    } else {
                                        closeWithAnimation(onDelete)
                                    }
                                },
                            ) {
                                Text("删除", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp)
                        .navigationBarsPadding()
                        .padding(top = 4.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { if (it.length <= 160) title = it },
                        placeholder = { Text(if (isSubPlan) "输入子规划…" else "输入规划…") },
                        minLines = 1,
                        maxLines = 4,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    OutlinedTextField(
                        value = note,
                        onValueChange = { if (it.length <= 4000) note = it },
                        placeholder = { Text("备注") },
                        minLines = 2,
                        maxLines = 6,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    // Sub-plans card (available both when creating a new top-level Plan AND when editing one!)
                    if (!isSubPlan) {
                        val totalSubs = if (editingPlan != null) subPlans.size else draftSubPlans.size
                        val doneSubs = if (editingPlan != null) subPlans.count { it.isCompleted() } else 0

                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
                            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .animateContentSize(animationSpec = TodoMotion.SpringSizeSmooth),
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = "子规划",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (totalSubs > 0) {
                                        Text(
                                            text = if (editingPlan != null) "$doneSubs/$totalSubs" else "$totalSubs",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                                        modifier = Modifier
                                            .size(26.dp)
                                            .clip(CircleShape)
                                            .clickable {
                                                TodoHaptics.tick(view)
                                                if (addingSubPlan && newSubDraft.isNotBlank()) {
                                                    commitSubDraftIfAny()
                                                } else {
                                                    editingDraftIndex = null
                                                    newSubDraft = ""
                                                    addingSubPlan = !addingSubPlan
                                                }
                                            },
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.Rounded.Add,
                                                contentDescription = "添加子规划",
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    }
                                }

                                if (editingPlan != null) {
                                    subPlans.forEach { sub ->
                                        val subDone = sub.isCompleted()
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable(enabled = onEditSubPlan != null) {
                                                    TodoHaptics.tick(view)
                                                    hideKeyboard()
                                                    saveInPlaceIfChanged()
                                                    onEditSubPlan?.invoke(sub)
                                                }
                                                .padding(vertical = 3.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(18.dp)
                                                    .clip(RoundedCornerShape(5.dp))
                                                    .background(if (subDone) MaterialTheme.colorScheme.primary else Color.Transparent)
                                                    .border(
                                                        1.5.dp,
                                                        if (subDone) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                                        RoundedCornerShape(5.dp),
                                                    )
                                                    .clickable {
                                                        TodoHaptics.tick(view)
                                                        onToggleSubPlan?.invoke(sub.id)
                                                    },
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                if (subDone) {
                                                    Icon(Icons.Rounded.Check, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(12.dp))
                                                }
                                            }
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = sub.title,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    textDecoration = if (subDone) TextDecoration.LineThrough else TextDecoration.None,
                                                    color = if (subDone) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                if (sub.note.isNotBlank()) {
                                                    Text(
                                                        text = sub.note.replace('\n', ' '),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                            }
                                            if (onEditSubPlan != null) {
                                                Icon(
                                                    imageVector = Icons.Rounded.ChevronRight,
                                                    contentDescription = "编辑子规划",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            }
                                            if (onDeleteSubPlan != null) {
                                                IconButton(
                                                    onClick = { onDeleteSubPlan(sub.id) },
                                                    modifier = Modifier.size(24.dp),
                                                ) {
                                                    Icon(Icons.Rounded.Close, contentDescription = "删除子规划", modifier = Modifier.size(14.dp))
                                                }
                                            }
                                        }
                                    }
                                } else {
                                    draftSubPlans.forEachIndexed { idx, draftTitle ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable {
                                                    editingDraftIndex = idx
                                                    newSubDraft = draftTitle
                                                    addingSubPlan = true
                                                }
                                                .padding(vertical = 3.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(6.dp)
                                                    .clip(CircleShape)
                                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)),
                                            )
                                            Text(
                                                text = draftTitle,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                            IconButton(
                                                onClick = {
                                                    if (editingDraftIndex == idx) {
                                                        editingDraftIndex = null
                                                        newSubDraft = ""
                                                    }
                                                    draftSubPlans.removeAt(idx)
                                                },
                                                modifier = Modifier.size(24.dp),
                                            ) {
                                                Icon(Icons.Rounded.Close, contentDescription = "移除", modifier = Modifier.size(14.dp))
                                            }
                                        }
                                    }
                                }

                                AnimatedVisibility(visible = addingSubPlan) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        OutlinedTextField(
                                            value = newSubDraft,
                                            onValueChange = { if (it.length <= 160) newSubDraft = it },
                                            placeholder = {
                                                Text(if (editingDraftIndex != null) "修改子规划…" else "输入子规划…")
                                            },
                                            singleLine = true,
                                            shape = RoundedCornerShape(10.dp),
                                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                            keyboardActions = KeyboardActions(
                                                onDone = {
                                                    if (commitSubDraftIfAny()) {
                                                        TodoHaptics.confirm(view)
                                                    } else {
                                                        addingSubPlan = false
                                                        hideKeyboard()
                                                    }
                                                },
                                            ),
                                            modifier = Modifier
                                                .weight(1f)
                                                .focusRequester(subInputFocus),
                                        )
                                        TextButton(
                                            onClick = {
                                                if (commitSubDraftIfAny()) {
                                                    TodoHaptics.confirm(view)
                                                }
                                            },
                                            enabled = newSubDraft.isNotBlank(),
                                        ) {
                                            Text(if (editingDraftIndex != null) "确定" else "添加")
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Optional period & pin (top-level plans only)
                    if (!isSubPlan) {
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
                                Text("周期", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    listOf(
                                        PlanHorizonType.OPEN to "不限",
                                        PlanHorizonType.MONTH to "月",
                                        PlanHorizonType.QUARTER to "季",
                                        PlanHorizonType.YEAR to "年",
                                        PlanHorizonType.CUSTOM to "截止日",
                                    ).forEach { (ht, label) ->
                                        FilterChip(
                                            selected = horizonType == ht,
                                            onClick = {
                                                hideKeyboard()
                                                TodoHaptics.tick(view)
                                                horizonType = ht
                                                periodKey = PlannerEngine.defaultPeriodKeyForHorizon(ht, todayKey)
                                            },
                                            label = { Text(label) },
                                        )
                                    }
                                }

                                if (horizonType != PlanHorizonType.OPEN) {
                                    val effectiveKey = periodKey ?: PlannerEngine.defaultPeriodKeyForHorizon(horizonType, todayKey)
                                    val displayLabel = PlannerEngine.formatPlanPeriodLabel(horizonType, effectiveKey, todayKey)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        IconButton(
                                            onClick = {
                                                hideKeyboard()
                                                TodoHaptics.tick(view)
                                                periodKey = PlannerEngine.shiftPlanPeriodKey(horizonType, effectiveKey, -1, todayKey)
                                            },
                                            modifier = Modifier.size(30.dp),
                                        ) {
                                            Icon(Icons.Rounded.ChevronLeft, contentDescription = "上一周期", modifier = Modifier.size(18.dp))
                                        }
                                        Text(
                                            text = if (horizonType == PlanHorizonType.CUSTOM && !effectiveKey.isNullOrBlank()) {
                                                "$displayLabel · $effectiveKey"
                                            } else {
                                                displayLabel
                                            },
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.weight(1f),
                                        )
                                        IconButton(
                                            onClick = {
                                                hideKeyboard()
                                                TodoHaptics.tick(view)
                                                periodKey = PlannerEngine.shiftPlanPeriodKey(horizonType, effectiveKey, 1, todayKey)
                                            },
                                            modifier = Modifier.size(30.dp),
                                        ) {
                                            Icon(Icons.Rounded.ChevronRight, contentDescription = "下一周期", modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                        }

                        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            FilterChip(
                                selected = pinned,
                                onClick = {
                                    hideKeyboard()
                                    TodoHaptics.tick(view)
                                    pinned = !pinned
                                },
                                label = { Text("置顶") },
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (onSendToTodayTodo != null && editingPlan != null && !editingPlan.isCompleted()) {
                            OutlinedButton(
                                onClick = {
                                    TodoHaptics.confirm(view)
                                    saveInPlaceIfChanged()
                                    onSendToTodayTodo()
                                },
                                enabled = !isClosing,
                                modifier = Modifier.height(50.dp),
                                shape = RoundedCornerShape(14.dp),
                            ) {
                                Text("发到今日待办")
                            }
                        }
                        Button(
                            onClick = {
                                commitSubDraftIfAny()
                                val cleanTitle = title.trim()
                                if (cleanTitle.isNotEmpty()) {
                                    TodoHaptics.confirm(view)
                                    val subsToCreate = if (editingPlan == null) draftSubPlans.toList() else emptyList()
                                    if (onBackToParent != null) {
                                        hideKeyboard()
                                        onSave(cleanTitle, note.trim(), horizonType, periodKey, pinned, subsToCreate, false, false)
                                        onBackToParent()
                                    } else {
                                        closeWithAnimation {
                                            onSave(cleanTitle, note.trim(), horizonType, periodKey, pinned, subsToCreate, false, true)
                                        }
                                    }
                                }
                            },
                            enabled = title.isNotBlank() && !isClosing,
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Text(
                                text = when {
                                    editingPlan == null -> "添加规划"
                                    onBackToParent != null -> "保存并返回"
                                    else -> "保存"
                                },
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }
    }
}

package com.self.phonetodo.ui.plan

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.self.phonetodo.domain.PlannerEngine
import com.self.phonetodo.model.Plan
import com.self.phonetodo.model.StageFocus
import com.self.phonetodo.model.Todo
import com.self.phonetodo.ui.components.AnimatedTodoCheckbox
import com.self.phonetodo.ui.components.SubtaskCheckbox
import com.self.phonetodo.ui.components.TodoHaptics
import com.self.phonetodo.ui.components.TodoMotion

@Composable
fun PlanScreen(
    plans: List<Plan>,
    stageFocus: StageFocus,
    todos: List<Todo>,
    todayKey: String,
    expandSubPlansByDefault: Boolean,
    onTogglePlan: (String) -> Unit,
    onEditPlan: (Plan) -> Unit,
    onAddSubPlan: (parentId: String, title: String) -> Unit,
    onSendToTodayTodo: (Plan) -> Unit,
    onMigrateLegacyTodoToPlan: (String) -> Unit,
    onClearLegacyTodos: (Set<String>) -> Unit,
) {
    val view = LocalView.current
    var toggledParentIds by remember(expandSubPlansByDefault) { mutableStateOf(setOf<String>()) }
    var addingSubForPlanId by remember { mutableStateOf<String?>(null) }
    var showDone by remember { mutableStateOf(false) }
    var showLegacyDialog by remember { mutableStateOf(false) }

    val rows = remember(plans) { PlannerEngine.buildPlanViewRows(plans) }
    val legacyWeekMonth = remember(todos) { PlannerEngine.legacyWeekMonthTodos(todos) }
    val bgColor = MaterialTheme.colorScheme.background

    fun isPlanExpanded(id: String): Boolean = (id in toggledParentIds) xor expandSubPlansByDefault

    fun toggleExpand(id: String) {
        toggledParentIds = if (id in toggledParentIds) toggledParentIds - id else toggledParentIds + id
        if (!isPlanExpanded(id) && addingSubForPlanId == id) {
            addingSubForPlanId = null
        }
    }

    fun startAddSubPlan(id: String) {
        if (!isPlanExpanded(id)) {
            toggledParentIds = if (id in toggledParentIds) toggledParentIds - id else toggledParentIds + id
        }
        addingSubForPlanId = if (addingSubForPlanId == id) null else id
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 116.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (legacyWeekMonth.isNotEmpty()) {
                item(key = "legacy_migration_banner") {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.10f),
                        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.32f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 14.dp, end = 8.dp, top = 5.dp, bottom = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "有 ${legacyWeekMonth.size} 条旧版周/月项",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = {
                                    TodoHaptics.tick(view)
                                    showLegacyDialog = true
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                            ) {
                                Text("整理", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.secondary)
                            }
                        }
                    }
                }
            }

            if (stageFocus.text.isNotBlank() || stageFocus.guardrails.isNotEmpty()) {
                item(key = "stage_focus") { StageFocusBanner(stageFocus) }
            }

            item(key = "plans_pending") {
                PlanPaperSheet(
                    plans = rows.pendingTop,
                    childrenByParent = rows.childrenByParent,
                    isExpandedFn = ::isPlanExpanded,
                    addingSubForPlanId = addingSubForPlanId,
                    todayKey = todayKey,
                    dimSurface = false,
                    onTogglePlan = onTogglePlan,
                    onEditPlan = onEditPlan,
                    onToggleExpandParent = ::toggleExpand,
                    onToggleAddSubInput = ::startAddSubPlan,
                    onCloseAddSubInput = { addingSubForPlanId = null },
                    onAddSubPlan = onAddSubPlan,
                    onSendToTodayTodo = onSendToTodayTodo,
                )
            }

            if (rows.doneTop.isNotEmpty()) {
                item(key = "plans_done") {
                    Column(
                        modifier = Modifier.animateContentSize(animationSpec = TodoMotion.SpringSizeSmooth),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    TodoHaptics.tick(view)
                                    showDone = !showDone
                                }
                                .padding(horizontal = 4.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "已完成  ${rows.doneTop.size}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(
                                imageVector = if (showDone) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        if (showDone) {
                            PlanPaperSheet(
                                plans = rows.doneTop.take(60),
                                childrenByParent = rows.childrenByParent,
                                isExpandedFn = ::isPlanExpanded,
                                addingSubForPlanId = null,
                                todayKey = todayKey,
                                dimSurface = true,
                                onTogglePlan = onTogglePlan,
                                onEditPlan = onEditPlan,
                                onToggleExpandParent = ::toggleExpand,
                                onToggleAddSubInput = null,
                                onCloseAddSubInput = {},
                                onAddSubPlan = null,
                                onSendToTodayTodo = null,
                            )
                        }
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(22.dp)
                .background(Brush.verticalGradient(listOf(bgColor.copy(alpha = 0f), bgColor))),
        )
    }

    if (showLegacyDialog) {
        AlertDialog(
            onDismissRequest = { showLegacyDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            shape = RoundedCornerShape(18.dp),
            title = { Text("整理旧版周/月项") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    legacyWeekMonth.take(12).forEach { todo ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = todo.text,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .clickable {
                                            TodoHaptics.confirm(view)
                                            onMigrateLegacyTodoToPlan(todo.id)
                                        },
                                ) {
                                    Text(
                                        text = "转为规划",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onClearLegacyTodos(legacyWeekMonth.map { it.id }.toSet())
                        showLegacyDialog = false
                    },
                ) { Text("其余留作待办") }
            },
            dismissButton = {
                TextButton(onClick = { showLegacyDialog = false }) { Text("关闭") }
            },
        )
    }
}

@Composable
private fun StageFocusBanner(focus: StageFocus) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("阶段重心", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (focus.text.isNotBlank()) Text(focus.text, style = MaterialTheme.typography.bodyMedium)
            focus.guardrails.forEach { guardrail ->
                Text("• $guardrail", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private fun planStageLabel(stage: String?): String? = when (stage) {
    "now" -> "当前"
    "next" -> "近期"
    "later" -> "远期"
    else -> null
}

@Composable
private fun PlanMetaBadge(label: String) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun PlanPaperSheet(
    plans: List<Plan>,
    childrenByParent: Map<String, List<Plan>>,
    isExpandedFn: (String) -> Boolean,
    addingSubForPlanId: String?,
    todayKey: String,
    dimSurface: Boolean,
    onTogglePlan: (String) -> Unit,
    onEditPlan: (Plan) -> Unit,
    onToggleExpandParent: (String) -> Unit,
    onToggleAddSubInput: ((String) -> Unit)?,
    onCloseAddSubInput: () -> Unit,
    onAddSubPlan: ((String, String) -> Unit)?,
    onSendToTodayTodo: ((Plan) -> Unit)?,
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val containerColor = if (dimSurface) {
        MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
    } else {
        MaterialTheme.colorScheme.surface
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = if (!isDark && !dimSurface) 0.5.dp else 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(animationSpec = TodoMotion.SpringSizeSmooth),
    ) {
        if (plans.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp, vertical = 32.dp),
            ) {
                Text(
                    text = "暂无规划",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            Column(modifier = Modifier.fillMaxWidth()) {
                plans.forEachIndexed { index, plan ->
                    val subs = childrenByParent[plan.id].orEmpty()
                    val isExpanded = isExpandedFn(plan.id)
                    val isAddingHere = addingSubForPlanId == plan.id
                    PlanPaperRow(
                        plan = plan,
                        subPlans = subs,
                        isExpanded = isExpanded,
                        isAddingSub = isAddingHere,
                        todayKey = todayKey,
                        onToggle = { onTogglePlan(plan.id) },
                        onClick = { onEditPlan(plan) },
                        onToggleExpand = if (subs.isNotEmpty()) ({ onToggleExpandParent(plan.id) }) else null,
                        onToggleAddSub = if (onToggleAddSubInput != null && !plan.isCompleted()) {
                            { onToggleAddSubInput(plan.id) }
                        } else {
                            null
                        },
                        onCloseAddSub = onCloseAddSubInput,
                        onToggleSubPlan = onTogglePlan,
                        onEditSubPlan = onEditPlan,
                        onAddSubPlan = if (onAddSubPlan != null && !plan.isCompleted()) {
                            { title -> onAddSubPlan(plan.id, title) }
                        } else {
                            null
                        },
                        onSendToTodayTodo = if (onSendToTodayTodo != null && !plan.isCompleted()) {
                            { onSendToTodayTodo(plan) }
                        } else {
                            null
                        },
                        onSendSubPlanToTodayTodo = onSendToTodayTodo,
                    )
                    if (index < plans.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(start = 52.dp, end = 16.dp),
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlanPaperRow(
    plan: Plan,
    subPlans: List<Plan>,
    isExpanded: Boolean,
    isAddingSub: Boolean,
    todayKey: String,
    onToggle: () -> Unit,
    onClick: () -> Unit,
    onToggleExpand: (() -> Unit)?,
    onToggleAddSub: (() -> Unit)?,
    onCloseAddSub: () -> Unit,
    onToggleSubPlan: (String) -> Unit,
    onEditSubPlan: (Plan) -> Unit,
    onAddSubPlan: ((String) -> Unit)?,
    onSendToTodayTodo: (() -> Unit)?,
    onSendSubPlanToTodayTodo: ((Plan) -> Unit)?,
) {
    val view = LocalView.current
    val completed = plan.isCompleted()
    val periodTag = remember(plan, todayKey) { PlannerEngine.planPeriodTag(plan, todayKey) }
    val stageLabel = planStageLabel(plan.stage)
    val titleColor by animateColorAsState(
        targetValue = if (completed) {
            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        animationSpec = tween(200),
        label = "planTitleColor",
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(start = 7.dp, end = 10.dp, top = 6.dp, bottom = 10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            AnimatedTodoCheckbox(
                checked = completed,
                checkedFillColor = MaterialTheme.colorScheme.primary,
                checkmarkColor = MaterialTheme.colorScheme.onPrimary,
                uncheckedBorderColor = if (plan.pinned) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outline,
                onToggle = onToggle,
            )

            Spacer(Modifier.width(3.dp))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(top = 7.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (plan.pinned && !completed) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.secondary),
                        )
                    }
                    Text(
                        text = plan.title,
                        style = MaterialTheme.typography.bodyLarge,
                        color = titleColor,
                        textDecoration = if (completed) TextDecoration.LineThrough else TextDecoration.None,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (subPlans.isNotEmpty() && onToggleExpand != null) {
                        val doneSubs = subPlans.count { it.isCompleted() }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (isExpanded) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable {
                                    TodoHaptics.tick(view)
                                    onToggleExpand()
                                },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "$doneSubs/${subPlans.size}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isExpanded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Icon(
                                    imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = null,
                                    tint = if (isExpanded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(13.dp),
                                )
                            }
                        }
                    }
                    if (onToggleAddSub != null && (isExpanded || subPlans.isNotEmpty())) {
                        Surface(
                            shape = CircleShape,
                            color = if (isAddingSub) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                            modifier = Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .clickable {
                                    TodoHaptics.tick(view)
                                    onToggleAddSub()
                                },
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = "添加子规划",
                                    tint = if (isAddingSub) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(13.dp),
                                )
                            }
                        }
                    }
                }

                if (stageLabel != null || periodTag != null || plan.note.isNotBlank()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        stageLabel?.let { PlanMetaBadge(it) }
                        periodTag?.let { PlanMetaBadge(it) }
                        if (plan.note.isNotBlank()) {
                            Text(
                                text = plan.note.replace('\n', ' '),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            if (onSendToTodayTodo != null) {
                IconButton(
                    onClick = {
                        TodoHaptics.confirm(view)
                        onSendToTodayTodo()
                    },
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                        contentDescription = "发到今日待办",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        // Expanded 2-level sub-plans drawer (zero permanent input box — input only appears when user taps '+')
        if ((isExpanded && subPlans.isNotEmpty()) || isAddingSub) {
            val railColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.32f)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 34.dp, end = 14.dp, bottom = 12.dp)
                    .drawWithContent {
                        drawContent()
                        drawRect(
                            color = railColor,
                            topLeft = Offset.Zero,
                            size = Size(2.dp.toPx(), size.height),
                        )
                    }
                    .padding(start = 6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (isExpanded) {
                    subPlans.forEach { sub ->
                        val subDone = sub.isCompleted()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onEditSubPlan(sub) }
                                .padding(end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            SubtaskCheckbox(
                                checked = subDone,
                                onToggle = { onToggleSubPlan(sub.id) },
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = sub.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (subDone) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f) else MaterialTheme.colorScheme.onSurface,
                                    textDecoration = if (subDone) TextDecoration.LineThrough else TextDecoration.None,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (sub.note.isNotBlank() && !subDone) {
                                    Text(
                                        text = sub.note.replace('\n', ' '),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            planStageLabel(sub.stage)?.let { PlanMetaBadge(it) }
                            if (!subDone && onSendSubPlanToTodayTodo != null) {
                                IconButton(
                                    onClick = {
                                        TodoHaptics.confirm(view)
                                        onSendSubPlanToTodayTodo(sub)
                                    },
                                    modifier = Modifier.size(26.dp),
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Rounded.PlaylistAdd,
                                        contentDescription = "发到今日待办",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                        modifier = Modifier.size(15.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                if (isAddingSub && onAddSubPlan != null) {
                    var draftSub by remember(plan.id) { mutableStateOf("") }
                    val focusReq = remember { FocusRequester() }
                    LaunchedEffect(Unit) {
                        runCatching { focusReq.requestFocus() }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(modifier = Modifier.weight(1f)) {
                            if (draftSub.isEmpty()) {
                                Text(
                                    text = "输入子规划…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            BasicTextField(
                                value = draftSub,
                                onValueChange = { if (it.length <= 160) draftSub = it },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurface),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(
                                    onDone = {
                                        val clean = draftSub.trim()
                                        if (clean.isNotEmpty()) {
                                            TodoHaptics.confirm(view)
                                            onAddSubPlan(clean)
                                            draftSub = ""
                                        } else {
                                            onCloseAddSub()
                                        }
                                    },
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(focusReq),
                            )
                        }
                        if (draftSub.isNotBlank()) {
                            Text(
                                text = "添加",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable {
                                        val clean = draftSub.trim()
                                        if (clean.isNotEmpty()) {
                                            TodoHaptics.confirm(view)
                                            onAddSubPlan(clean)
                                            draftSub = ""
                                        }
                                    }
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "收起",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                modifier = Modifier
                                    .size(16.dp)
                                    .clickable { onCloseAddSub() },
                            )
                        }
                    }
                }
            }
        }
    }
}

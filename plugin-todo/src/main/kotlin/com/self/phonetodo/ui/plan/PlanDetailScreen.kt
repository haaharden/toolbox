package com.self.phonetodo.ui.plan

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.self.phonetodo.domain.PlannerEngine
import com.self.phonetodo.model.Habit
import com.self.phonetodo.model.Plan
import com.self.phonetodo.model.PlanScope
import com.self.phonetodo.model.PlanStatus
import com.self.phonetodo.model.Todo
import com.self.phonetodo.ui.components.TodoHaptics
import com.self.phonetodo.ui.components.TodoMotion
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlanDetailScreen(
    plan: Plan,
    allActiveTodos: List<Todo>,
    allActiveHabits: List<Habit>,
    todayKey: String,
    onBack: () -> Unit,
    onEditPlanMeta: () -> Unit,
    onDeletePlan: () -> Unit,
    onSetStatus: (PlanStatus) -> Unit,
    onSetNote: (String) -> Unit,
    onSetManualProgress: (Int) -> Unit,
    onAddMilestone: (String) -> Unit,
    onToggleMilestone: (String) -> Unit,
    onDeleteMilestone: (String) -> Unit,
    onAddLinkedTodo: (text: String, addToToday: Boolean) -> Unit,
    onToggleTodo: (String) -> Unit,
    onEditTodo: (Todo) -> Unit,
    onPromoteTodoToToday: (String, Boolean) -> Unit,
    onLinkTodoToPlan: (todoId: String, planId: String?) -> Unit,
    onLinkHabitToPlan: (habitId: String, planId: String?) -> Unit,
    onToggleHabitCheck: (habitId: String, dayKey: String) -> Unit,
) {
    val view = LocalView.current
    BackHandler { onBack() }

    val accent = planAccentColor(plan.color, MaterialTheme.colorScheme.primary)
    val linkedTodos = remember(allActiveTodos, plan.id) {
        allActiveTodos.filter { it.parentId == null && it.planId == plan.id }
    }
    val pendingLinked = remember(linkedTodos, todayKey) {
        linkedTodos.filter { !it.done }.sortedWith(
            compareByDescending<Todo> { it.planScope == PlanScope.DAY && it.planTarget == todayKey }
                .thenByDescending { it.pinned }
                .thenBy { it.createdAt },
        )
    }
    val doneLinked = remember(linkedTodos) {
        linkedTodos.filter { it.done }.sortedByDescending { it.doneAt ?: it.updatedAt }
    }
    val unlinkedCandidates = remember(allActiveTodos, plan.id) {
        allActiveTodos.filter { !it.done && it.parentId == null && it.planId == null }
    }
    val linkedHabits = remember(allActiveHabits, plan.id) {
        allActiveHabits.filter { !it.archived && it.planId == plan.id }
    }
    val unlinkedHabits = remember(allActiveHabits, plan.id) {
        allActiveHabits.filter { !it.archived && it.planId != plan.id }
    }

    val progress = remember(plan, linkedTodos) { PlannerEngine.computePlanProgress(plan, linkedTodos) }
    val horizonBadge = remember(plan, todayKey) { PlannerEngine.formatPlanHorizonBadge(plan, todayKey) }
    val animRatio by animateFloatAsState(
        targetValue = (progress.percent / 100f).coerceIn(0f, 1f),
        animationSpec = TodoMotion.SpringSmooth,
        label = "planDetailProgress",
    )

    var milestoneDraft by remember { mutableStateOf("") }
    var todoDraft by remember { mutableStateOf("") }
    var addNewTodoToToday by remember { mutableStateOf(true) }
    var showDoneLinked by remember { mutableStateOf(false) }
    var showNoteDialog by remember { mutableStateOf(false) }
    var noteDraft by remember(plan.note) { mutableStateOf(plan.note) }
    var showPickTodoDialog by remember { mutableStateOf(false) }
    var showPickHabitDialog by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var manualSlider by remember(plan.id, plan.manualProgress) {
        mutableFloatStateOf((plan.manualProgress ?: 0).toFloat())
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // Header bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "返回",
                    tint = MaterialTheme.colorScheme.onBackground,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = plan.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = horizonBadge,
                    style = MaterialTheme.typography.labelSmall,
                    color = accent,
                    fontWeight = FontWeight.Medium,
                )
            }
            IconButton(
                onClick = {
                    TodoHaptics.tick(view)
                    onEditPlanMeta()
                },
            ) {
                Icon(Icons.Rounded.Edit, contentDescription = "编辑规划", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(
                onClick = {
                    TodoHaptics.tick(view)
                    confirmDelete = true
                },
            ) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = "删除规划", tint = MaterialTheme.colorScheme.error)
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 1. Status + Progress Overview Card
            item(key = "overview") {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            listOf(
                                PlanStatus.ACTIVE to "进行中",
                                PlanStatus.IDEA to "构想中",
                                PlanStatus.COMPLETED to "已完成",
                                PlanStatus.ARCHIVED to "已归档",
                            ).forEach { (st, label) ->
                                FilterChip(
                                    selected = plan.status == st,
                                    onClick = {
                                        TodoHaptics.tick(view)
                                        onSetStatus(st)
                                    },
                                    label = { Text(label) },
                                )
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = progress.sourceLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = "${progress.percent}%",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = accent,
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                            ) {
                                if (animRatio > 0.005f) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(animRatio)
                                            .height(6.dp)
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(accent),
                                    )
                                }
                            }
                        }

                        if (progress.isManual && plan.status != PlanStatus.COMPLETED) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "未拆步骤时可手动记录进度",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Slider(
                                    value = manualSlider,
                                    onValueChange = { manualSlider = it },
                                    onValueChangeFinished = {
                                        onSetManualProgress(manualSlider.roundToInt())
                                    },
                                    valueRange = 0f..100f,
                                    steps = 19,
                                )
                            }
                        }
                    }
                }
            }

            // 2. Vision / Thoughts / Review Note Card
            item(key = "note_card") {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .clickable {
                            noteDraft = plan.note
                            showNoteDialog = true
                        },
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "思路与复盘",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = if (plan.note.isBlank()) "+ 写思路" else "编辑",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Text(
                            text = plan.note.ifBlank { "记录目标背景、达成标准、关键思路或阶段复盘…" },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (plan.note.isNotBlank()) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                        )
                    }
                }
            }

            // 3. Milestones Card
            item(key = "milestones_card") {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateContentSize(animationSpec = TodoMotion.SpringSizeSmooth),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "阶段里程碑",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            if (plan.milestones.isNotEmpty()) {
                                Text(
                                    text = "${plan.milestones.count { it.done }}/${plan.milestones.size}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = accent,
                                )
                            }
                        }

                        plan.milestones.forEach { ms ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(if (ms.done) accent else Color.Transparent)
                                        .border(1.5.dp, if (ms.done) accent else MaterialTheme.colorScheme.outline, CircleShape)
                                        .clickable {
                                            TodoHaptics.confirm(view)
                                            onToggleMilestone(ms.id)
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (ms.done) {
                                        Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(13.dp))
                                    }
                                }
                                Text(
                                    text = ms.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    textDecoration = if (ms.done) TextDecoration.LineThrough else TextDecoration.None,
                                    color = if (ms.done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    onClick = {
                                        TodoHaptics.tick(view)
                                        onDeleteMilestone(ms.id)
                                    },
                                    modifier = Modifier.size(26.dp),
                                ) {
                                    Icon(
                                        Icons.Rounded.Close,
                                        contentDescription = "删除里程碑",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                        modifier = Modifier.size(15.dp),
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedTextField(
                                value = milestoneDraft,
                                onValueChange = { milestoneDraft = it },
                                placeholder = { Text("添加一个关键节点…") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = {
                                    val clean = milestoneDraft.trim()
                                    if (clean.isNotEmpty()) {
                                        TodoHaptics.confirm(view)
                                        onAddMilestone(clean)
                                        milestoneDraft = ""
                                    }
                                },
                                enabled = milestoneDraft.isNotBlank(),
                            ) { Text("添加") }
                        }
                    }
                }
            }

            // 4. Linked Todos Card (Core Decoupled-Yet-Linked Action Bridge)
            item(key = "linked_todos_card") {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateContentSize(animationSpec = TodoMotion.SpringSizeSmooth),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "关联待办",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            if (unlinkedCandidates.isNotEmpty()) {
                                TextButton(
                                    onClick = {
                                        TodoHaptics.tick(view)
                                        showPickTodoDialog = true
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                ) {
                                    Text("关联已有待办", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }

                        // Inline quick decompose todo
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedTextField(
                                    value = todoDraft,
                                    onValueChange = { todoDraft = it },
                                    placeholder = { Text("拆解一条可执行待办…") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(
                                    onClick = {
                                        val clean = todoDraft.trim()
                                        if (clean.isNotEmpty()) {
                                            TodoHaptics.confirm(view)
                                            onAddLinkedTodo(clean, addNewTodoToToday)
                                            todoDraft = ""
                                        }
                                    },
                                    enabled = todoDraft.isNotBlank(),
                                ) { Text("拆入") }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = if (addNewTodoToToday) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .clickable {
                                            TodoHaptics.tick(view)
                                            addNewTodoToToday = !addNewTodoToToday
                                        },
                                ) {
                                    Text(
                                        text = if (addNewTodoToToday) "✓ 同时排入今日待办" else "仅放所有待办（不排期）",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Medium,
                                        color = if (addNewTodoToToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    )
                                }
                            }
                        }

                        if (pendingLinked.isEmpty() && doneLinked.isEmpty()) {
                            Text(
                                text = "还没有拆解具体待办。规划完全可以先只写思路与里程碑，随时按需拆成待办推进。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            pendingLinked.forEachIndexed { idx, todo ->
                                if (idx > 0) {
                                    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                                }
                                val isToday = todo.planScope == PlanScope.DAY && todo.planTarget == todayKey
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { onEditTodo(todo) }
                                        .padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(20.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .border(1.5.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(6.dp))
                                            .clickable {
                                                TodoHaptics.confirm(view)
                                                onToggleTodo(todo.id)
                                            },
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = todo.text,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        val dateBadge = PlannerEngine.planBadgeLabel(todo, todayKey)
                                        if (dateBadge != null && !isToday) {
                                            Text(
                                                text = dateBadge,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = if (isToday) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .clickable {
                                                TodoHaptics.tick(view)
                                                onPromoteTodoToToday(todo.id, !isToday)
                                            },
                                    ) {
                                        Text(
                                            text = if (isToday) "今日 ✓" else "→今日",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            TodoHaptics.tick(view)
                                            onLinkTodoToPlan(todo.id, null)
                                        },
                                        modifier = Modifier.size(26.dp),
                                    ) {
                                        Icon(
                                            Icons.Rounded.LinkOff,
                                            contentDescription = "取消关联",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                            modifier = Modifier.size(15.dp),
                                        )
                                    }
                                }
                            }

                            if (doneLinked.isNotEmpty()) {
                                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { showDoneLinked = !showDoneLinked }
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "已完成待办  ${doneLinked.size}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Icon(
                                        imageVector = if (showDoneLinked) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                if (showDoneLinked) {
                                    doneLinked.forEach { todo ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(18.dp)
                                                    .clip(RoundedCornerShape(5.dp))
                                                    .background(MaterialTheme.colorScheme.primary)
                                                    .clickable {
                                                        TodoHaptics.tick(view)
                                                        onToggleTodo(todo.id)
                                                    },
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Icon(Icons.Rounded.Check, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(12.dp))
                                            }
                                            Text(
                                                text = todo.text,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                textDecoration = TextDecoration.LineThrough,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 5. Linked Habits Card
            if (allActiveHabits.any { !it.archived }) {
                item(key = "linked_habits_card") {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "关联习惯",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                                if (unlinkedHabits.isNotEmpty()) {
                                    TextButton(
                                        onClick = {
                                            TodoHaptics.tick(view)
                                            showPickHabitDialog = true
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    ) {
                                        Text("+ 关联习惯", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }

                            if (linkedHabits.isEmpty()) {
                                Text(
                                    text = "可将长期重复的习惯（如运动、背单词）挂到本规划下统一跟踪。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else {
                                linkedHabits.forEach { h ->
                                    val doneToday = PlannerEngine.isHabitDoneOnDay(h, todayKey)
                                    val status = PlannerEngine.habitStatusChip(h, todayKey)
                                    val hAccent = planAccentColor(h.color, accent)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(20.dp)
                                                .clip(CircleShape)
                                                .background(if (doneToday) hAccent else Color.Transparent)
                                                .border(1.5.dp, if (doneToday) hAccent else MaterialTheme.colorScheme.outline, CircleShape)
                                                .clickable {
                                                    TodoHaptics.confirm(view)
                                                    onToggleHabitCheck(h.id, todayKey)
                                                },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (doneToday) {
                                                Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(12.dp))
                                            }
                                        }
                                        Text(
                                            text = h.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            text = status.text,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (status.met) hAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        IconButton(
                                            onClick = { onLinkHabitToPlan(h.id, null) },
                                            modifier = Modifier.size(24.dp),
                                        ) {
                                            Icon(
                                                Icons.Rounded.LinkOff,
                                                contentDescription = "取消关联习惯",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                                modifier = Modifier.size(14.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNoteDialog) {
        AlertDialog(
            onDismissRequest = { showNoteDialog = false },
            title = { Text("思路与复盘") },
            text = {
                OutlinedTextField(
                    value = noteDraft,
                    onValueChange = { if (it.length <= 4000) noteDraft = it },
                    placeholder = { Text("写下你的规划思路、达成标准、参考链接或阶段复盘…") },
                    minLines = 5,
                    maxLines = 10,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onSetNote(noteDraft)
                        showNoteDialog = false
                    },
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { showNoteDialog = false }) { Text("取消") }
            },
        )
    }

    if (showPickTodoDialog) {
        AlertDialog(
            onDismissRequest = { showPickTodoDialog = false },
            title = { Text("从已有待办关联") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    unlinkedCandidates.take(15).forEach { candidate ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    TodoHaptics.confirm(view)
                                    onLinkTodoToPlan(candidate.id, plan.id)
                                    showPickTodoDialog = false
                                },
                        ) {
                            Text(
                                text = candidate.text,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showPickTodoDialog = false }) { Text("关闭") }
            },
        )
    }

    if (showPickHabitDialog) {
        AlertDialog(
            onDismissRequest = { showPickHabitDialog = false },
            title = { Text("关联已有习惯") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    unlinkedHabits.forEach { h ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    TodoHaptics.confirm(view)
                                    onLinkHabitToPlan(h.id, plan.id)
                                    showPickHabitDialog = false
                                },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(h.name, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                Text(
                                    PlannerEngine.describeHabitFrequency(h),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showPickHabitDialog = false }) { Text("关闭") }
            },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除规划「${plan.title}」？") },
            text = { Text("删除规划不会删除你已拆出的待办，它们仍会保留在待办列表中。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        onDeletePlan()
                    },
                ) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("取消") }
            },
        )
    }
}

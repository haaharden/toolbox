package com.self.phonetodo.ui.plan

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.self.phonetodo.domain.PlannerEngine
import com.self.phonetodo.model.Habit
import com.self.phonetodo.model.Plan
import com.self.phonetodo.model.PlanScope
import com.self.phonetodo.model.PlanStatus
import com.self.phonetodo.model.StageFocus
import com.self.phonetodo.model.Todo
import com.self.phonetodo.ui.components.TodoHaptics
import com.self.phonetodo.ui.components.TodoMotion
import com.self.phonetodo.ui.components.applePress

internal val PLAN_COLOR_CHOICES: List<Pair<String, Color>> = listOf(
    "pine" to Color(0xFF34C7A8),
    "amber" to Color(0xFFFF9F0A),
    "coral" to Color(0xFFFF6B63),
    "sky" to Color(0xFF4DB2FF),
    "violet" to Color(0xFFA78BFA),
)

internal fun planAccentColor(key: String, fallback: Color): Color =
    PLAN_COLOR_CHOICES.firstOrNull { it.first == key }?.second ?: fallback

private enum class PlanTabFilter(val label: String) {
    ACTIVE("进行中"),
    IDEA("构想中"),
    DONE("已完成"),
}

@Composable
fun PlanScreen(
    plans: List<Plan>,
    todos: List<Todo>,
    habits: List<Habit>,
    stageFocus: StageFocus,
    todayKey: String,
    onUpdateStageFocus: (String) -> Unit,
    onOpenPlanDetail: (String) -> Unit,
    onCreatePlan: () -> Unit,
    onToggleTodo: (String) -> Unit,
    onPromoteTodoToToday: (String, Boolean) -> Unit,
    onMigrateLegacyTodoToPlan: (String) -> Unit,
    onClearLegacyTodos: (Set<String>) -> Unit,
) {
    val view = LocalView.current
    var selectedFilter by remember { mutableStateOf(PlanTabFilter.ACTIVE) }
    var showFocusDialog by remember { mutableStateOf(false) }
    var focusDraft by remember(stageFocus.text) { mutableStateOf(stageFocus.text) }
    var showLegacyDialog by remember { mutableStateOf(false) }

    val activePlans = remember(plans) { PlannerEngine.sortPlans(plans.filter { it.status == PlanStatus.ACTIVE }) }
    val ideaPlans = remember(plans) { PlannerEngine.sortPlans(plans.filter { it.status == PlanStatus.IDEA }) }
    val donePlans = remember(plans) {
        PlannerEngine.sortPlans(plans.filter { it.status == PlanStatus.COMPLETED || it.status == PlanStatus.ARCHIVED })
    }
    val legacyWeekMonth = remember(todos) { PlannerEngine.legacyWeekMonthTodos(todos) }

    val visiblePlans = when (selectedFilter) {
        PlanTabFilter.ACTIVE -> activePlans
        PlanTabFilter.IDEA -> ideaPlans
        PlanTabFilter.DONE -> donePlans
    }

    val todosByPlan = remember(todos) {
        todos.filter { it.deletedAt == null && it.parentId == null && it.planId != null }
            .groupBy { it.planId!! }
    }
    val habitsByPlan = remember(habits) {
        habits.filter { it.deletedAt == null && !it.archived && it.planId != null }
            .groupBy { it.planId!! }
    }

    val bgColor = MaterialTheme.colorScheme.background

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 18.dp),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 4.dp, bottom = 116.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 1. Lightweight Stage Focus Banner
            item(key = "stage_focus") {
                StageFocusBanner(
                    text = stageFocus.text,
                    onClick = {
                        focusDraft = stageFocus.text
                        showFocusDialog = true
                    },
                )
            }

            // 2. Optional one-time migration helper for legacy Week/Month todos
            if (legacyWeekMonth.isNotEmpty()) {
                item(key = "legacy_migration_banner") {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.11f),
                        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.36f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "发现 ${legacyWeekMonth.size} 条旧版周/月任务",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.secondary,
                                )
                                Text(
                                    text = "可一键升格为正式规划，或直接保留为普通待办",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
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

            // 3. Status Filter Segmented Bar
            item(key = "plan_status_bar") {
                PlanFilterSegmentedBar(
                    selected = selectedFilter,
                    counts = mapOf(
                        PlanTabFilter.ACTIVE to activePlans.size,
                        PlanTabFilter.IDEA to ideaPlans.size,
                        PlanTabFilter.DONE to donePlans.size,
                    ),
                    onSelect = { selectedFilter = it },
                )
            }

            // 4. Plan Cards or Clean Empty State
            if (visiblePlans.isEmpty()) {
                item(key = "plans_empty") {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 22.dp, vertical = 30.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = when (selectedFilter) {
                                    PlanTabFilter.ACTIVE -> "还没有进行中的规划"
                                    PlanTabFilter.IDEA -> "暂无构想中的规划"
                                    PlanTabFilter.DONE -> "还没有已完成的规划"
                                },
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = when (selectedFilter) {
                                    PlanTabFilter.ACTIVE -> "把真正想推进的目标、项目或阶段方向写在这里。它不混入日常零碎待办，需要行动时随时拆出一步推到今日。"
                                    PlanTabFilter.IDEA -> "先把以后想做的点子或长期蓝图放进构想，准备好了随时开启推进。"
                                    PlanTabFilter.DONE -> "完成或归档的规划会沉淀在这里，方便回头复盘。"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (selectedFilter != PlanTabFilter.DONE) {
                                TextButton(
                                    onClick = {
                                        TodoHaptics.confirm(view)
                                        onCreatePlan()
                                    },
                                    contentPadding = PaddingValues(0.dp),
                                ) {
                                    Text("+ 新建规划", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            } else {
                items(visiblePlans, key = { it.id }) { plan ->
                    val linkedTodos = todosByPlan[plan.id].orEmpty()
                    val linkedHabits = habitsByPlan[plan.id].orEmpty()
                    PlanCard(
                        plan = plan,
                        linkedTodos = linkedTodos,
                        linkedHabits = linkedHabits,
                        todayKey = todayKey,
                        onOpenDetail = { onOpenPlanDetail(plan.id) },
                        onToggleTodo = onToggleTodo,
                        onPromoteTodoToToday = onPromoteTodoToToday,
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(22.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, bgColor))),
        )
    }

    if (showFocusDialog) {
        AlertDialog(
            onDismissRequest = { showFocusDialog = false },
            title = { Text("当前阶段焦点") },
            text = {
                OutlinedTextField(
                    value = focusDraft,
                    onValueChange = { if (it.length <= 140) focusDraft = it },
                    placeholder = { Text("例如：12月主线：把 Toolbox 改顺手 + 坚持早睡") },
                    minLines = 2,
                    maxLines = 4,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onUpdateStageFocus(focusDraft)
                        showFocusDialog = false
                    },
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { showFocusDialog = false }) { Text("取消") }
            },
        )
    }

    if (showLegacyDialog) {
        AlertDialog(
            onDismissRequest = { showLegacyDialog = false },
            title = { Text("整理旧版周/月任务") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "点右侧「升为规划」可将其转为独立规划（子任务会自动挂到该规划下）；其余项可一键保留为普通待办。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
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
                                        text = "升为规划",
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
                ) { Text("其余留作普通待办") }
            },
            dismissButton = {
                TextButton(onClick = { showLegacyDialog = false }) { Text("关闭") }
            },
        )
    }
}

@Composable
private fun StageFocusBanner(
    text: String,
    onClick: () -> Unit,
) {
    val view = LocalView.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable {
                TodoHaptics.tick(view)
                onClick()
            },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Flag,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "阶段焦点",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(1.dp))
                Text(
                    text = text.ifBlank { "写一句当前阶段主线，提醒自己为什么出发" },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (text.isNotBlank()) FontWeight.Medium else FontWeight.Normal,
                    color = if (text.isNotBlank()) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = Icons.Rounded.Edit,
                contentDescription = "编辑阶段焦点",
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
private fun PlanFilterSegmentedBar(
    selected: PlanTabFilter,
    counts: Map<PlanTabFilter, Int>,
    onSelect: (PlanTabFilter) -> Unit,
) {
    val view = LocalView.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            PlanTabFilter.entries.forEach { tab ->
                val isSelected = selected == tab
                val count = counts[tab] ?: 0
                val bg by animateColorAsState(
                    targetValue = if (isSelected) MaterialTheme.colorScheme.surface else Color.Transparent,
                    animationSpec = tween(160),
                    label = "planFilterBg",
                )
                val fg by animateColorAsState(
                    targetValue = if (isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    animationSpec = tween(160),
                    label = "planFilterFg",
                )
                Surface(
                    shape = RoundedCornerShape(11.dp),
                    color = bg,
                    shadowElevation = if (isSelected) 1.dp else 0.dp,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(11.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {
                                if (!isSelected) TodoHaptics.tick(view)
                                onSelect(tab)
                            },
                        ),
                ) {
                    Row(
                        modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = fg,
                        )
                        if (count > 0 || isSelected) {
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "$count",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlanCard(
    plan: Plan,
    linkedTodos: List<Todo>,
    linkedHabits: List<Habit>,
    todayKey: String,
    onOpenDetail: () -> Unit,
    onToggleTodo: (String) -> Unit,
    onPromoteTodoToToday: (String, Boolean) -> Unit,
) {
    val view = LocalView.current
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val accent = planAccentColor(plan.color, MaterialTheme.colorScheme.primary)
    val progress = remember(plan, linkedTodos) { PlannerEngine.computePlanProgress(plan, linkedTodos) }
    val horizonBadge = remember(plan, todayKey) { PlannerEngine.formatPlanHorizonBadge(plan, todayKey) }
    val animRatio by animateFloatAsState(
        targetValue = (progress.percent / 100f).coerceIn(0f, 1f),
        animationSpec = TodoMotion.SpringSmooth,
        label = "planCardProgress",
    )
    val nextPendingTodos = remember(linkedTodos) {
        linkedTodos.filter { !it.done }
            .sortedWith(
                compareByDescending<Todo> { it.planScope == PlanScope.DAY && it.planTarget == todayKey }
                    .thenByDescending { it.pinned }
                    .thenBy { it.createdAt },
            )
            .take(2)
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = if (!isDark) 1.5.dp else 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(animationSpec = TodoMotion.SpringSizeSmooth)
            .clip(RoundedCornerShape(20.dp))
            .drawWithContent {
                drawContent()
                drawRect(
                    color = accent.copy(alpha = 0.85f),
                    topLeft = Offset.Zero,
                    size = Size(3.dp.toPx(), size.height),
                )
            }
            .applePress(
                scaleDown = 0.985f,
                onClick = onOpenDetail,
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 14.dp, top = 14.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Header row: title + pin + horizon badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (plan.pinned) {
                        Icon(
                            imageVector = Icons.Rounded.PushPin,
                            contentDescription = "已置顶",
                            tint = accent,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                    Text(
                        text = plan.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = accent.copy(alpha = 0.13f),
                ) {
                    Text(
                        text = horizonBadge,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = accent,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }

            // Optional vision/note preview
            if (plan.note.isNotBlank()) {
                Text(
                    text = plan.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Progress bar & summary
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = progress.sourceLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    if (linkedHabits.isNotEmpty()) {
                        Text(
                            text = "习惯 ${linkedHabits.size} · ",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = "${progress.percent}%",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = accent,
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    if (animRatio > 0.005f) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(animRatio)
                                .height(5.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(accent),
                        )
                    }
                }
            }

            // Next Action preview (up to 2 pending linked todos, with one-tap "→今日")
            if (nextPendingTodos.isNotEmpty() && plan.status != PlanStatus.COMPLETED && plan.status != PlanStatus.ARCHIVED) {
                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    nextPendingTodos.forEach { todo ->
                        val isToday = todo.planScope == PlanScope.DAY && todo.planTarget == todayKey
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(18.dp)
                                    .clip(RoundedCornerShape(5.dp))
                                    .border(1.5.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(5.dp))
                                    .clickable {
                                        TodoHaptics.confirm(view)
                                        onToggleTodo(todo.id)
                                    },
                                contentAlignment = Alignment.Center,
                            ) {}

                            Text(
                                text = todo.text,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )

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
                        }
                    }
                }
            }
        }
    }
}

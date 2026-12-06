package com.self.phonetodo.ui.todo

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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.self.phonetodo.data.UsageRepository
import com.self.phonetodo.domain.PlannerEngine
import com.self.phonetodo.domain.ReminderCalculator
import com.self.phonetodo.model.AppSettings
import com.self.phonetodo.model.Habit
import com.self.phonetodo.model.Plan
import com.self.phonetodo.model.Todo
import com.self.phonetodo.model.UsageOverview
import com.self.phonetodo.ui.components.AnimatedTodoCheckbox
import com.self.phonetodo.ui.components.TodoHaptics
import com.self.phonetodo.ui.components.TodoMotion
import com.self.phonetodo.ui.components.applePress

/**
 * Clean 2-tab Segmented Bar for decoupled Todo execution views:
 * 今日 | 所有
 */
@Composable
internal fun TodoSegmentedBar(
    selectedPage: Int,
    todayCount: Int,
    allCount: Int,
    onSelectPage: (Int) -> Unit,
) {
    val view = LocalView.current
    val tabs = remember(todayCount, allCount) {
        listOf("今日" to todayCount, "所有" to allCount)
    }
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
            tabs.forEachIndexed { idx, (label, count) ->
                val selected = selectedPage == idx
                val bg by animateColorAsState(
                    targetValue = if (selected) MaterialTheme.colorScheme.surface else Color.Transparent,
                    animationSpec = tween(160),
                    label = "todoTabBg",
                )
                val fg by animateColorAsState(
                    targetValue = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    animationSpec = tween(160),
                    label = "todoTabFg",
                )
                Surface(
                    shape = RoundedCornerShape(11.dp),
                    color = bg,
                    shadowElevation = if (selected) 1.dp else 0.dp,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(11.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {
                                if (!selected) TodoHaptics.tick(view)
                                onSelectPage(idx)
                            },
                        ),
                ) {
                    Row(
                        modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = fg,
                        )
                        if (count > 0 || selected) {
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = "$count",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Period navigator (< 今天 · 11月29日 周日 > + 回今天) for planning ahead & reviewing past periods.
 */
@Composable
internal fun PeriodNavigatorBar(
    title: String,
    subtitle: String,
    showReset: Boolean,
    resetLabel: String,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onReset: () -> Unit,
) {
    val view = LocalView.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(
            onClick = {
                TodoHaptics.tick(view)
                onPrev()
            },
            modifier = Modifier.size(32.dp),
        ) {
            Icon(
                Icons.Rounded.ChevronLeft,
                contentDescription = "上一周期",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }

        Row(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(10.dp))
                .clickable {
                    if (showReset) {
                        TodoHaptics.tick(view)
                        onReset()
                    }
                }
                .padding(horizontal = 4.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (showReset) {
                Spacer(Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Text(
                        text = resetLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
            }
        }

        IconButton(
            onClick = {
                TodoHaptics.tick(view)
                onNext()
            },
            modifier = Modifier.size(32.dp),
        ) {
            Icon(
                Icons.Rounded.ChevronRight,
                contentDescription = "下一周期",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/**
 * Compact Daily / Flexible Habit Check-in Strip for the Day view.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HabitStripCard(
    habits: List<Habit>,
    dayKey: String,
    collapsed: Boolean,
    onToggleCollapse: () -> Unit,
    onToggleHabit: (String) -> Unit,
    onManageHabits: () -> Unit,
) {
    val view = LocalView.current
    val summary = remember(habits, dayKey) { PlannerEngine.habitDaySummary(habits, dayKey) }
    val allMet = summary.totalCount > 0 && summary.completedCount == summary.totalCount

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(animationSpec = TodoMotion.SpringSizeSmooth),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {
                                if (summary.totalCount == 0) onManageHabits() else onToggleCollapse()
                            },
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "每日习惯",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (summary.totalCount > 0) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (allMet) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                        ) {
                            Text(
                                text = "${summary.completedCount}/${summary.totalCount}" + if (allMet) " ✓" else "",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (allMet) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            )
                        }
                    }
                }

                Text(
                    text = if (summary.totalCount == 0) "+ 新建习惯" else "管理",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            TodoHaptics.tick(view)
                            onManageHabits()
                        }
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                )
            }

            if (summary.totalCount > 0 && !collapsed) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    summary.scheduled.forEach { h ->
                        val done = PlannerEngine.isHabitDoneOnDay(h, dayKey)
                        val status = PlannerEngine.habitStatusChip(h, dayKey)
                        val accent = habitAccentColor(h.color, MaterialTheme.colorScheme.primary)
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (done) accent.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            border = BorderStroke(
                                width = if (done || status.met) 1.dp else 0.5.dp,
                                color = if (done || status.met) accent.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant,
                            ),
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .applePress(
                                    scaleDown = 0.95f,
                                    hapticTick = false,
                                    onClick = {
                                        TodoHaptics.confirm(view)
                                        onToggleHabit(h.id)
                                    },
                                ),
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 7.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(18.dp)
                                        .clip(CircleShape)
                                        .background(if (done) accent else Color.Transparent)
                                        .border(1.5.dp, if (done) accent else MaterialTheme.colorScheme.outline, CircleShape),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (done) {
                                        Icon(
                                            Icons.Rounded.Check,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(12.dp),
                                        )
                                    }
                                }
                                Text(
                                    text = h.name,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (done) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f) else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = status.text,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (done || status.met) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (done || status.met) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun HorizonProgressCard(
    label: String,
    done: Int,
    total: Int,
) {
    val ratio = if (total > 0) (done.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
    val animRatio by animateFloatAsState(
        targetValue = ratio,
        animationSpec = TodoMotion.SpringSmooth,
        label = "horizonProgress",
    )
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "$done / $total",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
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
                            .background(MaterialTheme.colorScheme.primary),
                    )
                }
            }
        }
    }
}

@Composable
internal fun TodoPaperSheet(
    todos: List<Todo>,
    categoryNameMap: Map<String, String>,
    nowMillis: Long,
    showCategoryName: Boolean,
    emptyTitle: String,
    emptySubtitle: String,
    emptyActionLabel: String?,
    onEmptyAction: () -> Unit,
    onToggleTodo: (String) -> Unit,
    onEditTodo: (Todo) -> Unit,
    dimSurface: Boolean = false,
    isCarryoverZone: Boolean = false,
    isRolloverZone: Boolean = false,
    showPlanBadge: Boolean = false,
    todayKey: String = PlannerEngine.todayDayKey(nowMillis),
    childrenByParent: Map<String, List<Todo>> = emptyMap(),
    parentById: Map<String, Todo> = emptyMap(),
    planById: Map<String, Plan> = emptyMap(),
    expandedParentIds: Set<String> = emptySet(),
    onToggleExpandParent: ((String) -> Unit)? = null,
    onAddSubtask: ((String, String) -> Unit)? = null,
    onQuickReschedule: ((Todo) -> Unit)? = null,
    onOpenPlan: ((String) -> Unit)? = null,
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val errorTint = MaterialTheme.colorScheme.error
    val amberTint = MaterialTheme.colorScheme.secondary
    val containerColor = when {
        dimSurface -> MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
        else -> MaterialTheme.colorScheme.surface
    }
    val borderColor = when {
        isCarryoverZone -> errorTint.copy(alpha = 0.24f)
        isRolloverZone -> amberTint.copy(alpha = 0.28f)
        else -> MaterialTheme.colorScheme.outlineVariant
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = containerColor,
        border = BorderStroke(0.5.dp, borderColor),
        shadowElevation = if (!isDark && !dimSurface) 1.5.dp else 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(animationSpec = TodoMotion.SpringSizeSmooth)
            .then(
                if (isCarryoverZone || isRolloverZone) {
                    val railTint = if (isCarryoverZone) errorTint else amberTint
                    Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .drawWithContent {
                            drawRect(color = railTint.copy(alpha = 0.038f))
                            drawContent()
                            drawRect(
                                color = railTint.copy(alpha = 0.78f),
                                topLeft = Offset.Zero,
                                size = Size(2.5.dp.toPx(), size.height),
                            )
                        }
                } else {
                    Modifier
                },
            ),
    ) {
        if (todos.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp, vertical = 32.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(emptyTitle, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (emptySubtitle.isNotBlank()) {
                    Text(
                        emptySubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (emptyActionLabel != null) {
                    TextButton(
                        onClick = onEmptyAction,
                        contentPadding = PaddingValues(0.dp),
                    ) {
                        Text(emptyActionLabel, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        } else {
            Column(modifier = Modifier.fillMaxWidth()) {
                todos.forEachIndexed { index, todo ->
                    val subs = if (todo.parentId == null) childrenByParent[todo.id].orEmpty() else emptyList()
                    val parentName = todo.parentId?.let { parentById[it]?.text }
                    val linkedPlan = todo.planId?.let { planById[it] }
                    val isExpanded = todo.parentId == null && todo.id in expandedParentIds

                    TodoPaperRow(
                        todo = todo,
                        categoryName = if (showCategoryName) todo.categoryId?.let { categoryNameMap[it] } else null,
                        parentName = parentName,
                        linkedPlan = linkedPlan,
                        planBadge = if (showPlanBadge && !todo.done) PlannerEngine.planBadgeLabel(todo, todayKey) else null,
                        subtasks = subs,
                        isExpanded = isExpanded,
                        nowMillis = nowMillis,
                        todayKey = todayKey,
                        onToggle = { onToggleTodo(todo.id) },
                        onClick = { onEditTodo(todo) },
                        onOpenPlan = linkedPlan?.let { lp ->
                            onOpenPlan?.let { open -> { open(lp.id) } }
                        },
                        onToggleExpand = if (subs.isNotEmpty() && onToggleExpandParent != null) {
                            { onToggleExpandParent(todo.id) }
                        } else {
                            null
                        },
                        onQuickReschedule = if (!todo.done && onQuickReschedule != null) {
                            { onQuickReschedule(todo) }
                        } else {
                            null
                        },
                        onToggleSubtask = onToggleTodo,
                        onEditSubtask = onEditTodo,
                        onRescheduleSubtask = onQuickReschedule,
                        onAddSubtask = if (onAddSubtask != null && !todo.done) {
                            { text -> onAddSubtask(todo.id, text) }
                        } else {
                            null
                        },
                    )
                    if (index < todos.lastIndex) {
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

@Composable
internal fun CategoryPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val view = LocalView.current
    val bgColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
        animationSpec = tween(180),
        label = "categoryPillBg",
    )
    val textColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = tween(180),
        label = "categoryPillText",
    )

    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(bgColor)
            .applePress(
                scaleDown = 0.94f,
                hapticTick = false,
                onClick = {
                    TodoHaptics.tick(view)
                    onClick()
                },
            )
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = textColor,
        )
    }
}

@Composable
internal fun WatchDialTelemetryStrip(
    overview: UsageOverview,
    settings: AppSettings,
    pendingCount: Int,
    onClick: () -> Unit,
) {
    val threshold = settings.dailyUnlockWarningThreshold.coerceAtLeast(1)
    val unlockRatio = (overview.todayUnlocks.toFloat() / threshold.toFloat()).coerceIn(0f, 1f)
    val animatedRatio by animateFloatAsState(
        targetValue = if (unlockRatio > 0f) unlockRatio.coerceAtLeast(0.03f) else 0f,
        animationSpec = TodoMotion.SpringSmooth,
        label = "unlockRatioBar",
    )
    val warnUnlock = overview.todayUnlocks >= threshold
    val warnTime = (overview.todayScreenMillis / 60_000L) >= settings.dailyScreenMinutesWarningThreshold
    val accent = if (warnUnlock || warnTime) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .applePress(scaleDown = 0.985f, onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    text = "${overview.todayUnlocks}",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (warnUnlock) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.alignByBaseline(),
                )
                Text(
                    text = "解锁",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.alignByBaseline(),
                )
            }

            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    text = UsageRepository.formatDurationShort(overview.todayScreenMillis),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (warnTime) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.alignByBaseline(),
                )
                Text(
                    text = "亮屏",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.alignByBaseline(),
                )
            }

            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    text = "$pendingCount",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.alignByBaseline(),
                )
                Text(
                    text = "待办",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.alignByBaseline(),
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
                .clip(RoundedCornerShape(1.dp))
                .background(MaterialTheme.colorScheme.outlineVariant),
        ) {
            if (animatedRatio > 0.005f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(animatedRatio)
                        .height(2.dp)
                        .background(accent),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TodoPaperRow(
    todo: Todo,
    categoryName: String?,
    parentName: String?,
    linkedPlan: Plan? = null,
    planBadge: String?,
    subtasks: List<Todo>,
    isExpanded: Boolean,
    nowMillis: Long,
    todayKey: String,
    onToggle: () -> Unit,
    onClick: () -> Unit,
    onOpenPlan: (() -> Unit)? = null,
    onToggleExpand: (() -> Unit)?,
    onQuickReschedule: (() -> Unit)?,
    onToggleSubtask: (String) -> Unit,
    onEditSubtask: (Todo) -> Unit,
    onRescheduleSubtask: ((Todo) -> Unit)?,
    onAddSubtask: ((String) -> Unit)?,
) {
    val view = LocalView.current
    val reminder = todo.reminder
    val isPast = !todo.done && ReminderCalculator.isPastCarryover(todo, nowMillis)
    val isFiredRed = !todo.done && (isPast || (reminder != null && ReminderCalculator.isFiredOrOverdue(reminder, nowMillis)))
    val pastUnscheduledText = if (isPast && reminder == null) ReminderCalculator.pastUnscheduledLabel(todo, nowMillis) else null
    val titleColor by animateColorAsState(
        targetValue = if (todo.done) {
            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        animationSpec = tween(200),
        label = "todoTitleColor",
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(start = 16.dp, end = 10.dp, top = 13.dp, bottom = 13.dp),
            verticalAlignment = Alignment.Top,
        ) {
            AnimatedTodoCheckbox(
                checked = todo.done,
                checkedFillColor = MaterialTheme.colorScheme.primary,
                checkmarkColor = MaterialTheme.colorScheme.onPrimary,
                uncheckedBorderColor = when {
                    isFiredRed -> MaterialTheme.colorScheme.error
                    todo.pinned -> MaterialTheme.colorScheme.secondary
                    else -> MaterialTheme.colorScheme.outline
                },
                onToggle = onToggle,
                modifier = Modifier.padding(top = 1.dp),
            )

            Spacer(Modifier.width(12.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (todo.pinned && !todo.done) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.secondary),
                        )
                    }
                    Text(
                        text = todo.text,
                        style = MaterialTheme.typography.bodyLarge,
                        color = titleColor,
                        textDecoration = if (todo.done) TextDecoration.LineThrough else TextDecoration.None,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (subtasks.isNotEmpty() && onToggleExpand != null) {
                        val doneSubs = subtasks.count { it.done }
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
                                    text = "子项 $doneSubs/${subtasks.size}",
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
                }

                if (parentName != null || linkedPlan != null || planBadge != null || reminder != null || pastUnscheduledText != null || !categoryName.isNullOrBlank()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (linkedPlan != null) {
                            val pAccent = habitAccentColor(linkedPlan.color, MaterialTheme.colorScheme.primary)
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = pAccent.copy(alpha = 0.13f),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable(enabled = onOpenPlan != null) {
                                        TodoHaptics.tick(view)
                                        onOpenPlan?.invoke()
                                    },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(5.dp)
                                            .clip(CircleShape)
                                            .background(pAccent),
                                    )
                                    Text(
                                        text = linkedPlan.title,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Medium,
                                        color = pAccent,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        if (parentName != null) {
                            Text(
                                text = "↳ $parentName",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (planBadge != null) {
                            val isTodayTag = planBadge == "今天"
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = if (isTodayTag) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable(enabled = onQuickReschedule != null) {
                                        TodoHaptics.tick(view)
                                        onQuickReschedule?.invoke()
                                    },
                            ) {
                                Text(
                                    text = planBadge,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isTodayTag) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                        if (reminder != null) {
                            val tint = when {
                                todo.done -> MaterialTheme.colorScheme.onSurfaceVariant
                                isFiredRed -> MaterialTheme.colorScheme.error
                                todo.strongAlert -> MaterialTheme.colorScheme.secondary
                                else -> MaterialTheme.colorScheme.primary
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = if (todo.strongAlert && !todo.done) {
                                        Icons.Rounded.NotificationsActive
                                    } else {
                                        Icons.Rounded.Alarm
                                    },
                                    contentDescription = null,
                                    tint = tint,
                                    modifier = Modifier.size(13.dp),
                                )
                                Spacer(Modifier.width(3.dp))
                                Text(
                                    text = ReminderCalculator.summary(reminder),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (isFiredRed) FontWeight.SemiBold else FontWeight.Medium,
                                    color = tint,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        } else if (pastUnscheduledText != null) {
                            Text(
                                text = pastUnscheduledText,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.error,
                                maxLines = 1,
                            )
                        }

                        if (!categoryName.isNullOrBlank()) {
                            Text(
                                text = categoryName,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            if (onQuickReschedule != null) {
                IconButton(
                    onClick = {
                        TodoHaptics.tick(view)
                        onQuickReschedule()
                    },
                    modifier = Modifier.size(30.dp),
                ) {
                    Icon(
                        Icons.Rounded.CalendarMonth,
                        contentDescription = "快捷排期",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        // Expanded 2-level subtasks drawer
        if (isExpanded && (subtasks.isNotEmpty() || onAddSubtask != null)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 34.dp, end = 14.dp, bottom = 12.dp)
                    .drawWithContent {
                        drawContent()
                        drawRect(
                            color = Color(0xFF34C7A8).copy(alpha = 0.35f),
                            topLeft = Offset.Zero,
                            size = Size(2.dp.toPx(), size.height),
                        )
                    }
                    .padding(start = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                subtasks.forEach { sub ->
                    val sBadge = if (!sub.done && (sub.planScope != todo.planScope || sub.planTarget != todo.planTarget)) {
                        PlannerEngine.planBadgeLabel(sub, todayKey)
                    } else {
                        null
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onEditSubtask(sub) }
                            .padding(vertical = 4.dp, horizontal = 4.dp),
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
                                .clickable {
                                    TodoHaptics.tick(view)
                                    onToggleSubtask(sub.id)
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (sub.done) {
                                Icon(
                                    Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(12.dp),
                                )
                            }
                        }
                        Text(
                            text = sub.text,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (sub.done) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f) else MaterialTheme.colorScheme.onSurface,
                            textDecoration = if (sub.done) TextDecoration.LineThrough else TextDecoration.None,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (sBadge != null) {
                            Surface(
                                shape = RoundedCornerShape(5.dp),
                                color = if (sBadge == "今天") MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                            ) {
                                Text(
                                    text = sBadge,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (sBadge == "今天") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                )
                            }
                        }
                        if (!sub.done && onRescheduleSubtask != null) {
                            IconButton(
                                onClick = {
                                    TodoHaptics.tick(view)
                                    onRescheduleSubtask(sub)
                                },
                                modifier = Modifier.size(26.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.CalendarMonth,
                                    contentDescription = "子任务排期",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                    }
                }

                if (onAddSubtask != null) {
                    var draftSub by remember(todo.id) { mutableStateOf("") }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(modifier = Modifier.weight(1f)) {
                            if (draftSub.isEmpty()) {
                                Text(
                                    text = "+ 添加子任务…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            BasicTextField(
                                value = draftSub,
                                onValueChange = { draftSub = it },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurface),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(
                                    onDone = {
                                        val clean = draftSub.trim()
                                        if (clean.isNotEmpty()) {
                                            onAddSubtask(clean)
                                            draftSub = ""
                                        }
                                    },
                                ),
                                modifier = Modifier.fillMaxWidth(),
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
                                            onAddSubtask(clean)
                                            draftSub = ""
                                        }
                                    }
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

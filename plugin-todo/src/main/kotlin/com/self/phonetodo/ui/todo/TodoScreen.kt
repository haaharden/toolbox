package com.self.phonetodo.ui.todo

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.self.phonetodo.domain.PlannerEngine
import com.self.phonetodo.domain.ReminderCalculator
import com.self.phonetodo.model.AppSettings
import com.self.phonetodo.model.Category
import com.self.phonetodo.model.Habit
import com.self.phonetodo.model.PlanScope
import com.self.phonetodo.model.Todo
import com.self.phonetodo.model.TodoData
import com.self.phonetodo.model.UsageOverview
import com.self.phonetodo.ui.components.TodoHaptics
import com.self.phonetodo.ui.components.TodoMotion
import kotlinx.coroutines.launch

@Composable
fun TodoScreen(
    todoData: TodoData,
    usageOverview: UsageOverview,
    settings: AppSettings,
    nowMillis: Long,
    hasOverlayPermission: Boolean,
    isMonitorRunning: Boolean,
    isTopScreen: Boolean,
    selectedCategoryFilter: String?,
    onSelectCategoryFilter: (String?) -> Unit,
    onPlanContextChanged: (scope: PlanScope, target: String?, isToday: Boolean) -> Unit,
    onToggleTodo: (String) -> Unit,
    onEditTodo: (Todo) -> Unit,
    onQuickReschedule: (Todo) -> Unit,
    onBatchSetPlan: (Set<String>, PlanScope, String?, String) -> Unit,
    onAddSubtask: (String, String) -> Unit,
    onToggleHabitCheck: (String, String) -> Unit,
    onOpenHabits: () -> Unit,
    onAddCategory: (String) -> Unit,
    onToggleShowDone: () -> Unit,
    onOpenStats: () -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onRestartMonitor: () -> Unit,
) {
    val view = LocalView.current
    val todayKey = remember(nowMillis) { PlannerEngine.todayDayKey(nowMillis) }
    val curWeekKey = remember(todayKey) { PlannerEngine.weekKeyOfDay(todayKey) }
    val curMonthKey = remember(todayKey) { PlannerEngine.monthKeyOfDay(todayKey) }

    var viewedDay by remember { mutableStateOf(todayKey) }
    var viewedWeek by remember { mutableStateOf(curWeekKey) }
    var viewedMonth by remember { mutableStateOf(curMonthKey) }
    var backlogOnlyMode by remember { mutableStateOf(true) }
    var habitsCollapsed by remember { mutableStateOf(false) }
    var expandedParentIds by remember { mutableStateOf(setOf<String>()) }
    var showNewCatDialog by remember { mutableStateOf(false) }
    var newCatName by remember { mutableStateOf("") }

    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 4 })
    val scope = rememberCoroutineScope()
    var lastHapticPage by remember { mutableStateOf(0) }

    LaunchedEffect(pagerState.currentPage) {
        if (pagerState.currentPage != lastHapticPage) {
            lastHapticPage = pagerState.currentPage
            TodoHaptics.tick(view)
        }
    }

    // Report active planning context to MainActivity so FAB '+' defaults to the current viewed horizon & period!
    LaunchedEffect(pagerState.currentPage, viewedDay, viewedWeek, viewedMonth, todayKey) {
        when (pagerState.currentPage) {
            0 -> onPlanContextChanged(PlanScope.DAY, viewedDay, viewedDay == todayKey)
            1 -> onPlanContextChanged(PlanScope.WEEK, viewedWeek, false)
            2 -> onPlanContextChanged(PlanScope.MONTH, viewedMonth, false)
            else -> onPlanContextChanged(PlanScope.BACKLOG, null, false)
        }
    }

    BackHandler(enabled = isTopScreen && !showNewCatDialog && pagerState.currentPage != 0) {
        scope.launch { pagerState.animateScrollToPage(0) }
    }

    val activeCategories = remember(todoData) { todoData.activeCategories() }
    val categoryNameMap = remember(activeCategories) { activeCategories.associate { it.id to it.name } }
    val activeTodos = remember(todoData) { todoData.activeTodos() }
    val activeHabits = remember(todoData) { todoData.activeHabits().filter { !it.archived } }
    val allPending = remember(activeTodos) { ReminderCalculator.sortPendingTodos(activeTodos.filter { !it.done }) }

    // Counts for 4-horizon tabs
    val todayCarryover = remember(allPending, nowMillis) { allPending.filter { ReminderCalculator.isPastCarryover(it, nowMillis) } }
    val todayPendingCount = remember(activeTodos, todayCarryover, todayKey, nowMillis) {
        val matched = activeTodos.filter { !it.done && PlannerEngine.matchesDayView(it, todayKey, nowMillis) }
        todayCarryover.size + PlannerEngine.buildViewRows(activeTodos, matched).topLevel.size
    }
    val curWeekPendingCount = remember(activeTodos, curWeekKey) {
        val matched = activeTodos.filter { !it.done && PlannerEngine.matchesWeekView(it, curWeekKey) }
        PlannerEngine.buildViewRows(activeTodos, matched).topLevel.size
    }
    val curMonthPendingCount = remember(activeTodos, curMonthKey) {
        val matched = activeTodos.filter { !it.done && PlannerEngine.matchesMonthView(it, curMonthKey) }
        PlannerEngine.buildViewRows(activeTodos, matched).topLevel.size
    }
    val backlogPendingCount = remember(activeTodos) {
        activeTodos.count { !it.done && it.parentId == null && it.planScope == PlanScope.BACKLOG }
    }

    fun toggleExpand(id: String) {
        expandedParentIds = if (id in expandedParentIds) expandedParentIds - id else expandedParentIds + id
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 1. Compact Watch-Dial Telemetry Strip
        WatchDialTelemetryStrip(
            overview = usageOverview,
            settings = settings,
            pendingCount = allPending.size,
            onClick = onOpenStats,
        )

        // 2. Quiet actionable permission nudge only when enabled & needed
        val needOverlay = settings.keepAliveServiceEnabled && settings.unlockBannerEnabled && !hasOverlayPermission
        val needMonitor = settings.keepAliveServiceEnabled && !isMonitorRunning
        if (needOverlay || needMonitor) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.11f),
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 8.dp, top = 5.dp, bottom = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (needOverlay) "未开启悬浮窗，解锁横幅已降级为通知" else "常驻监听服务未运行",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = { if (needOverlay) onRequestOverlayPermission() else onRestartMonitor() },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = if (needOverlay) "去开启" else "启动",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.secondary,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }

        // 3. Unified 4-Horizon Segmented Bar (今日 | 本周 | 本月 | 待办)
        HorizonSegmentedBar(
            selectedPage = pagerState.currentPage,
            counts = listOf(todayPendingCount, curWeekPendingCount, curMonthPendingCount, backlogPendingCount),
            onSelectPage = { idx -> scope.launch { pagerState.animateScrollToPage(idx) } },
        )

        // 4. Swipeable 4-Horizon Pager
        val bgColor = MaterialTheme.colorScheme.background
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                pageSpacing = 14.dp,
                verticalAlignment = Alignment.Top,
            ) { page ->
                when (page) {
                    0 -> DayHorizonPage(
                        viewedDay = viewedDay,
                        todayKey = todayKey,
                        nowMillis = nowMillis,
                        activeTodos = activeTodos,
                        todayCarryover = todayCarryover,
                        activeHabits = activeHabits,
                        habitsCollapsed = habitsCollapsed,
                        categoryNameMap = categoryNameMap,
                        expandedParentIds = expandedParentIds,
                        onShiftDay = { delta -> viewedDay = PlannerEngine.shiftDayKey(viewedDay, delta) },
                        onResetToday = { viewedDay = todayKey },
                        onToggleHabitsCollapsed = { habitsCollapsed = !habitsCollapsed },
                        onToggleHabitCheck = { hid -> onToggleHabitCheck(hid, viewedDay) },
                        onOpenHabits = onOpenHabits,
                        onToggleTodo = onToggleTodo,
                        onEditTodo = onEditTodo,
                        onQuickReschedule = onQuickReschedule,
                        onBatchSetPlan = onBatchSetPlan,
                        onToggleExpandParent = ::toggleExpand,
                        onAddSubtask = onAddSubtask,
                        onSwitchToWeek = { scope.launch { pagerState.animateScrollToPage(1) } },
                    )

                    1 -> WeekHorizonPage(
                        viewedWeek = viewedWeek,
                        curWeekKey = curWeekKey,
                        todayKey = todayKey,
                        nowMillis = nowMillis,
                        activeTodos = activeTodos,
                        categoryNameMap = categoryNameMap,
                        expandedParentIds = expandedParentIds,
                        onShiftWeek = { delta -> viewedWeek = PlannerEngine.shiftWeekKey(viewedWeek, delta) },
                        onResetWeek = { viewedWeek = curWeekKey },
                        onToggleTodo = onToggleTodo,
                        onEditTodo = onEditTodo,
                        onQuickReschedule = onQuickReschedule,
                        onBatchSetPlan = onBatchSetPlan,
                        onToggleExpandParent = ::toggleExpand,
                        onAddSubtask = onAddSubtask,
                        onSwitchToMonth = { scope.launch { pagerState.animateScrollToPage(2) } },
                    )

                    2 -> MonthHorizonPage(
                        viewedMonth = viewedMonth,
                        curMonthKey = curMonthKey,
                        todayKey = todayKey,
                        nowMillis = nowMillis,
                        activeTodos = activeTodos,
                        categoryNameMap = categoryNameMap,
                        expandedParentIds = expandedParentIds,
                        onShiftMonth = { delta -> viewedMonth = PlannerEngine.shiftMonthKey(viewedMonth, delta) },
                        onResetMonth = { viewedMonth = curMonthKey },
                        onToggleTodo = onToggleTodo,
                        onEditTodo = onEditTodo,
                        onQuickReschedule = onQuickReschedule,
                        onBatchSetPlan = onBatchSetPlan,
                        onToggleExpandParent = ::toggleExpand,
                        onAddSubtask = onAddSubtask,
                        onSwitchToBacklog = { scope.launch { pagerState.animateScrollToPage(3) } },
                    )

                    else -> BacklogHorizonPage(
                        activeTodos = activeTodos,
                        activeCategories = activeCategories,
                        categoryNameMap = categoryNameMap,
                        backlogOnlyMode = backlogOnlyMode,
                        selectedCategoryFilter = selectedCategoryFilter,
                        showDone = settings.showDone,
                        nowMillis = nowMillis,
                        todayKey = todayKey,
                        expandedParentIds = expandedParentIds,
                        onToggleBacklogMode = { backlogOnlyMode = it },
                        onSelectCategoryFilter = onSelectCategoryFilter,
                        onOpenNewCategory = { showNewCatDialog = true },
                        onToggleTodo = onToggleTodo,
                        onEditTodo = onEditTodo,
                        onQuickReschedule = onQuickReschedule,
                        onToggleExpandParent = ::toggleExpand,
                        onAddSubtask = onAddSubtask,
                        onToggleShowDone = {
                            TodoHaptics.tick(view)
                            onToggleShowDone()
                        },
                    )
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
    }

    if (showNewCatDialog) {
        AlertDialog(
            onDismissRequest = { showNewCatDialog = false },
            title = { Text("新建分类") },
            text = {
                OutlinedTextField(
                    value = newCatName,
                    onValueChange = { newCatName = it },
                    placeholder = { Text("输入分类名称") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (newCatName.isNotBlank()) {
                            onAddCategory(newCatName.trim())
                            newCatName = ""
                            showNewCatDialog = false
                        }
                    },
                ) { Text("创建") }
            },
            dismissButton = {
                TextButton(onClick = { showNewCatDialog = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun DayHorizonPage(
    viewedDay: String,
    todayKey: String,
    nowMillis: Long,
    activeTodos: List<Todo>,
    todayCarryover: List<Todo>,
    activeHabits: List<Habit>,
    habitsCollapsed: Boolean,
    categoryNameMap: Map<String, String>,
    expandedParentIds: Set<String>,
    onShiftDay: (Long) -> Unit,
    onResetToday: () -> Unit,
    onToggleHabitsCollapsed: () -> Unit,
    onToggleHabitCheck: (String) -> Unit,
    onOpenHabits: () -> Unit,
    onToggleTodo: (String) -> Unit,
    onEditTodo: (Todo) -> Unit,
    onQuickReschedule: (Todo) -> Unit,
    onBatchSetPlan: (Set<String>, PlanScope, String?, String) -> Unit,
    onToggleExpandParent: (String) -> Unit,
    onAddSubtask: (String, String) -> Unit,
    onSwitchToWeek: () -> Unit,
) {
    val isToday = viewedDay == todayKey
    val header = remember(viewedDay, todayKey) { PlannerEngine.formatDayHeader(viewedDay, todayKey) }
    val matched = remember(activeTodos, viewedDay, nowMillis) {
        activeTodos.filter { PlannerEngine.matchesDayView(it, viewedDay, nowMillis) }
    }
    val pendingRows = remember(activeTodos, matched) {
        PlannerEngine.buildViewRows(activeTodos, matched.filter { !it.done })
    }
    val doneRows = remember(activeTodos, matched) {
        PlannerEngine.buildViewRows(activeTodos, matched.filter { it.done })
    }
    val carryover = if (isToday) todayCarryover else emptyList()
    var showDayDone by remember(viewedDay) { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 2.dp, bottom = 116.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "day_nav") {
            PeriodNavigatorBar(
                title = header.title,
                subtitle = header.subtitle,
                showReset = !isToday,
                resetLabel = "回今天",
                onPrev = { onShiftDay(-1) },
                onNext = { onShiftDay(1) },
                onReset = onResetToday,
            )
        }

        item(key = "habit_strip") {
            HabitStripCard(
                habits = activeHabits,
                dayKey = viewedDay,
                collapsed = habitsCollapsed,
                onToggleCollapse = onToggleHabitsCollapsed,
                onToggleHabit = onToggleHabitCheck,
                onManageHabits = onOpenHabits,
            )
        }

        if (carryover.isNotEmpty()) {
            item(key = "past_carryover_zone") {
                Column(
                    modifier = Modifier.animateItem(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ZoneBulkHeader(
                        title = "往日遗留",
                        count = carryover.size,
                        dotColor = MaterialTheme.colorScheme.error,
                        titleColor = MaterialTheme.colorScheme.error,
                        primaryActionLabel = "全顺延今天",
                        onPrimaryAction = {
                            onBatchSetPlan(carryover.map { it.id }.toSet(), PlanScope.DAY, todayKey, "已顺延到今天")
                        },
                        secondaryActionLabel = "退回待办",
                        onSecondaryAction = {
                            onBatchSetPlan(carryover.map { it.id }.toSet(), PlanScope.BACKLOG, null, "已退回待办池")
                        },
                    )
                    TodoPaperSheet(
                        todos = carryover,
                        categoryNameMap = categoryNameMap,
                        nowMillis = nowMillis,
                        showCategoryName = true,
                        emptyTitle = "",
                        emptySubtitle = "",
                        emptyActionLabel = null,
                        onEmptyAction = {},
                        onToggleTodo = onToggleTodo,
                        onEditTodo = onEditTodo,
                        isCarryoverZone = true,
                        todayKey = todayKey,
                        childrenByParent = pendingRows.childrenByParent,
                        parentById = pendingRows.parentById,
                        expandedParentIds = expandedParentIds,
                        onToggleExpandParent = onToggleExpandParent,
                        onAddSubtask = onAddSubtask,
                        onQuickReschedule = onQuickReschedule,
                    )
                }
            }
        }

        item(key = "day_main_zone") {
            Column(
                modifier = Modifier.animateItem(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (carryover.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary),
                        )
                        Spacer(Modifier.width(7.dp))
                        Text(
                            text = "今日计划",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "${pendingRows.topLevel.size}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                        )
                    }
                }

                TodoPaperSheet(
                    todos = pendingRows.topLevel,
                    categoryNameMap = categoryNameMap,
                    nowMillis = nowMillis,
                    showCategoryName = true,
                    emptyTitle = if (isToday) "今日计划已清空" else "${header.title}暂无排期",
                    emptySubtitle = if (isToday) {
                        "轻触右下角加号写下今日计划，或切到「本周」挑选任务推到今天。"
                    } else {
                        "轻触右下角加号即可提前安排到 ${header.title}。"
                    },
                    emptyActionLabel = if (isToday) "去本周挑任务" else null,
                    onEmptyAction = onSwitchToWeek,
                    onToggleTodo = onToggleTodo,
                    onEditTodo = onEditTodo,
                    todayKey = todayKey,
                    childrenByParent = pendingRows.childrenByParent,
                    parentById = pendingRows.parentById,
                    expandedParentIds = expandedParentIds,
                    onToggleExpandParent = onToggleExpandParent,
                    onAddSubtask = onAddSubtask,
                    onQuickReschedule = onQuickReschedule,
                )
            }
        }

        if (doneRows.topLevel.isNotEmpty()) {
            item(key = "day_done_zone") {
                CollapsibleDoneBlock(
                    label = "当日已完成  ${doneRows.topLevel.size}",
                    expanded = showDayDone,
                    todos = doneRows.topLevel,
                    categoryNameMap = categoryNameMap,
                    nowMillis = nowMillis,
                    todayKey = todayKey,
                    onToggleExpand = { showDayDone = !showDayDone },
                    onToggleTodo = onToggleTodo,
                    onEditTodo = onEditTodo,
                )
            }
        }
    }
}

@Composable
private fun WeekHorizonPage(
    viewedWeek: String,
    curWeekKey: String,
    todayKey: String,
    nowMillis: Long,
    activeTodos: List<Todo>,
    categoryNameMap: Map<String, String>,
    expandedParentIds: Set<String>,
    onShiftWeek: (Long) -> Unit,
    onResetWeek: () -> Unit,
    onToggleTodo: (String) -> Unit,
    onEditTodo: (Todo) -> Unit,
    onQuickReschedule: (Todo) -> Unit,
    onBatchSetPlan: (Set<String>, PlanScope, String?, String) -> Unit,
    onToggleExpandParent: (String) -> Unit,
    onAddSubtask: (String, String) -> Unit,
    onSwitchToMonth: () -> Unit,
) {
    val isCurrent = viewedWeek == curWeekKey
    val header = remember(viewedWeek, todayKey) { PlannerEngine.formatWeekHeader(viewedWeek, todayKey) }
    val rollovers = remember(activeTodos, viewedWeek, curWeekKey) {
        if (viewedWeek == curWeekKey) PlannerEngine.pastWeekRollovers(activeTodos, curWeekKey) else emptyList()
    }
    val matched = remember(activeTodos, viewedWeek) {
        activeTodos.filter { PlannerEngine.matchesWeekView(it, viewedWeek) }
    }
    val pendingRows = remember(activeTodos, matched) {
        PlannerEngine.buildViewRows(activeTodos, matched.filter { !it.done })
    }
    val doneRows = remember(activeTodos, matched) {
        PlannerEngine.buildViewRows(activeTodos, matched.filter { it.done })
    }
    var showWeekDone by remember(viewedWeek) { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 2.dp, bottom = 116.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "week_nav") {
            PeriodNavigatorBar(
                title = header.title,
                subtitle = header.subtitle,
                showReset = !isCurrent,
                resetLabel = "回本周",
                onPrev = { onShiftWeek(-1) },
                onNext = { onShiftWeek(1) },
                onReset = onResetWeek,
            )
        }

        val total = pendingRows.topLevel.size + doneRows.topLevel.size
        if (total > 0) {
            item(key = "week_progress") {
                HorizonProgressCard(label = "${header.title}推进", done = doneRows.topLevel.size, total = total)
            }
        }

        if (rollovers.isNotEmpty()) {
            item(key = "week_rollover") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ZoneBulkHeader(
                        title = "上周未完成",
                        count = rollovers.size,
                        dotColor = MaterialTheme.colorScheme.secondary,
                        titleColor = MaterialTheme.colorScheme.secondary,
                        primaryActionLabel = "全转本周",
                        onPrimaryAction = {
                            onBatchSetPlan(rollovers.map { it.id }.toSet(), PlanScope.WEEK, curWeekKey, "已转入本周")
                        },
                        secondaryActionLabel = "退回待办",
                        onSecondaryAction = {
                            onBatchSetPlan(rollovers.map { it.id }.toSet(), PlanScope.BACKLOG, null, "已退回待办池")
                        },
                    )
                    TodoPaperSheet(
                        todos = rollovers,
                        categoryNameMap = categoryNameMap,
                        nowMillis = nowMillis,
                        showCategoryName = true,
                        emptyTitle = "",
                        emptySubtitle = "",
                        emptyActionLabel = null,
                        onEmptyAction = {},
                        onToggleTodo = onToggleTodo,
                        onEditTodo = onEditTodo,
                        isRolloverZone = true,
                        showPlanBadge = true,
                        todayKey = todayKey,
                        childrenByParent = pendingRows.childrenByParent,
                        parentById = pendingRows.parentById,
                        expandedParentIds = expandedParentIds,
                        onToggleExpandParent = onToggleExpandParent,
                        onAddSubtask = onAddSubtask,
                        onQuickReschedule = onQuickReschedule,
                    )
                }
            }
        }

        item(key = "week_main") {
            TodoPaperSheet(
                todos = pendingRows.topLevel,
                categoryNameMap = categoryNameMap,
                nowMillis = nowMillis,
                showCategoryName = true,
                emptyTitle = "${header.title}暂无待办",
                emptySubtitle = "点右下角加号直接排入${header.title}，或去「本月」把目标拆解推进本周。",
                emptyActionLabel = "去本月挑任务",
                onEmptyAction = onSwitchToMonth,
                onToggleTodo = onToggleTodo,
                onEditTodo = onEditTodo,
                showPlanBadge = true,
                todayKey = todayKey,
                childrenByParent = pendingRows.childrenByParent,
                parentById = pendingRows.parentById,
                expandedParentIds = expandedParentIds,
                onToggleExpandParent = onToggleExpandParent,
                onAddSubtask = onAddSubtask,
                onQuickReschedule = onQuickReschedule,
            )
        }

        if (doneRows.topLevel.isNotEmpty()) {
            item(key = "week_done") {
                CollapsibleDoneBlock(
                    label = "${header.title}已完成  ${doneRows.topLevel.size}",
                    expanded = showWeekDone,
                    todos = doneRows.topLevel,
                    categoryNameMap = categoryNameMap,
                    nowMillis = nowMillis,
                    todayKey = todayKey,
                    onToggleExpand = { showWeekDone = !showWeekDone },
                    onToggleTodo = onToggleTodo,
                    onEditTodo = onEditTodo,
                )
            }
        }
    }
}

@Composable
private fun MonthHorizonPage(
    viewedMonth: String,
    curMonthKey: String,
    todayKey: String,
    nowMillis: Long,
    activeTodos: List<Todo>,
    categoryNameMap: Map<String, String>,
    expandedParentIds: Set<String>,
    onShiftMonth: (Long) -> Unit,
    onResetMonth: () -> Unit,
    onToggleTodo: (String) -> Unit,
    onEditTodo: (Todo) -> Unit,
    onQuickReschedule: (Todo) -> Unit,
    onBatchSetPlan: (Set<String>, PlanScope, String?, String) -> Unit,
    onToggleExpandParent: (String) -> Unit,
    onAddSubtask: (String, String) -> Unit,
    onSwitchToBacklog: () -> Unit,
) {
    val isCurrent = viewedMonth == curMonthKey
    val header = remember(viewedMonth, todayKey) { PlannerEngine.formatMonthHeader(viewedMonth, todayKey) }
    val rollovers = remember(activeTodos, viewedMonth, curMonthKey) {
        if (viewedMonth == curMonthKey) PlannerEngine.pastMonthRollovers(activeTodos, curMonthKey) else emptyList()
    }
    val matched = remember(activeTodos, viewedMonth) {
        activeTodos.filter { PlannerEngine.matchesMonthView(it, viewedMonth) }
    }
    val pendingRows = remember(activeTodos, matched) {
        PlannerEngine.buildViewRows(activeTodos, matched.filter { !it.done })
    }
    val doneRows = remember(activeTodos, matched) {
        PlannerEngine.buildViewRows(activeTodos, matched.filter { it.done })
    }
    var showMonthDone by remember(viewedMonth) { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 2.dp, bottom = 116.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "month_nav") {
            PeriodNavigatorBar(
                title = header.title,
                subtitle = header.subtitle,
                showReset = !isCurrent,
                resetLabel = "回本月",
                onPrev = { onShiftMonth(-1) },
                onNext = { onShiftMonth(1) },
                onReset = onResetMonth,
            )
        }

        val total = pendingRows.topLevel.size + doneRows.topLevel.size
        if (total > 0) {
            item(key = "month_progress") {
                HorizonProgressCard(label = "${header.title}推进", done = doneRows.topLevel.size, total = total)
            }
        }

        if (rollovers.isNotEmpty()) {
            item(key = "month_rollover") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ZoneBulkHeader(
                        title = "上月未完成",
                        count = rollovers.size,
                        dotColor = MaterialTheme.colorScheme.secondary,
                        titleColor = MaterialTheme.colorScheme.secondary,
                        primaryActionLabel = "全转本月",
                        onPrimaryAction = {
                            onBatchSetPlan(rollovers.map { it.id }.toSet(), PlanScope.MONTH, curMonthKey, "已转入本月")
                        },
                        secondaryActionLabel = "退回待办",
                        onSecondaryAction = {
                            onBatchSetPlan(rollovers.map { it.id }.toSet(), PlanScope.BACKLOG, null, "已退回待办池")
                        },
                    )
                    TodoPaperSheet(
                        todos = rollovers,
                        categoryNameMap = categoryNameMap,
                        nowMillis = nowMillis,
                        showCategoryName = true,
                        emptyTitle = "",
                        emptySubtitle = "",
                        emptyActionLabel = null,
                        onEmptyAction = {},
                        onToggleTodo = onToggleTodo,
                        onEditTodo = onEditTodo,
                        isRolloverZone = true,
                        showPlanBadge = true,
                        todayKey = todayKey,
                        childrenByParent = pendingRows.childrenByParent,
                        parentById = pendingRows.parentById,
                        expandedParentIds = expandedParentIds,
                        onToggleExpandParent = onToggleExpandParent,
                        onAddSubtask = onAddSubtask,
                        onQuickReschedule = onQuickReschedule,
                    )
                }
            }
        }

        item(key = "month_main") {
            TodoPaperSheet(
                todos = pendingRows.topLevel,
                categoryNameMap = categoryNameMap,
                nowMillis = nowMillis,
                showCategoryName = true,
                emptyTitle = "${header.title}暂无规划",
                emptySubtitle = "记录本月重要事项，点进详情或展开即可拆分子任务并分配到每周/每天。",
                emptyActionLabel = "去待办池看看",
                onEmptyAction = onSwitchToBacklog,
                onToggleTodo = onToggleTodo,
                onEditTodo = onEditTodo,
                showPlanBadge = true,
                todayKey = todayKey,
                childrenByParent = pendingRows.childrenByParent,
                parentById = pendingRows.parentById,
                expandedParentIds = expandedParentIds,
                onToggleExpandParent = onToggleExpandParent,
                onAddSubtask = onAddSubtask,
                onQuickReschedule = onQuickReschedule,
            )
        }

        if (doneRows.topLevel.isNotEmpty()) {
            item(key = "month_done") {
                CollapsibleDoneBlock(
                    label = "${header.title}已完成  ${doneRows.topLevel.size}",
                    expanded = showMonthDone,
                    todos = doneRows.topLevel,
                    categoryNameMap = categoryNameMap,
                    nowMillis = nowMillis,
                    todayKey = todayKey,
                    onToggleExpand = { showMonthDone = !showMonthDone },
                    onToggleTodo = onToggleTodo,
                    onEditTodo = onEditTodo,
                )
            }
        }
    }
}

@Composable
private fun BacklogHorizonPage(
    activeTodos: List<Todo>,
    activeCategories: List<Category>,
    categoryNameMap: Map<String, String>,
    backlogOnlyMode: Boolean,
    selectedCategoryFilter: String?,
    showDone: Boolean,
    nowMillis: Long,
    todayKey: String,
    expandedParentIds: Set<String>,
    onToggleBacklogMode: (Boolean) -> Unit,
    onSelectCategoryFilter: (String?) -> Unit,
    onOpenNewCategory: () -> Unit,
    onToggleTodo: (String) -> Unit,
    onEditTodo: (Todo) -> Unit,
    onQuickReschedule: (Todo) -> Unit,
    onToggleExpandParent: (String) -> Unit,
    onAddSubtask: (String, String) -> Unit,
    onToggleShowDone: () -> Unit,
) {
    val filtered = remember(activeTodos, backlogOnlyMode, selectedCategoryFilter) {
        activeTodos.filter { t ->
            if (backlogOnlyMode && t.planScope != PlanScope.BACKLOG) return@filter false
            when (selectedCategoryFilter) {
                null -> true
                "__inbox__" -> t.categoryId == null
                else -> t.categoryId == selectedCategoryFilter
            }
        }
    }
    val pendingRows = remember(activeTodos, filtered) {
        PlannerEngine.buildViewRows(activeTodos, filtered.filter { !it.done })
    }
    val done = remember(filtered) {
        filtered.filter { it.done && it.parentId == null }.sortedByDescending { it.doneAt ?: it.updatedAt }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 4.dp, bottom = 116.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Backlog vs All switch + Categories
        item(key = "backlog_filters") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CategoryPill(label = "未排期", selected = backlogOnlyMode, onClick = { onToggleBacklogMode(true) })
                    CategoryPill(label = "全部待办", selected = !backlogOnlyMode, onClick = { onToggleBacklogMode(false) })
                }

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    item {
                        CategoryPill(label = "全部分类", selected = selectedCategoryFilter == null, onClick = { onSelectCategoryFilter(null) })
                    }
                    item {
                        CategoryPill(label = "收集箱", selected = selectedCategoryFilter == "__inbox__", onClick = { onSelectCategoryFilter("__inbox__") })
                    }
                    items(activeCategories, key = { it.id }) { cat ->
                        CategoryPill(label = cat.name, selected = selectedCategoryFilter == cat.id, onClick = { onSelectCategoryFilter(cat.id) })
                    }
                    item {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(onClick = onOpenNewCategory)
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = "新建分类", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(2.dp))
                            Text("分类", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }

        item(key = "backlog_sheet") {
            TodoPaperSheet(
                todos = pendingRows.topLevel,
                categoryNameMap = categoryNameMap,
                nowMillis = nowMillis,
                showCategoryName = selectedCategoryFilter == null,
                emptyTitle = if (backlogOnlyMode) "待办池为空" else "暂无未完成待办",
                emptySubtitle = "随手记下以后要做的事，不会污染今日，随时点右侧日历图标排进本周/本月/今日。",
                emptyActionLabel = null,
                onEmptyAction = {},
                onToggleTodo = onToggleTodo,
                onEditTodo = onEditTodo,
                showPlanBadge = !backlogOnlyMode,
                todayKey = todayKey,
                childrenByParent = pendingRows.childrenByParent,
                parentById = pendingRows.parentById,
                expandedParentIds = expandedParentIds,
                onToggleExpandParent = onToggleExpandParent,
                onAddSubtask = onAddSubtask,
                onQuickReschedule = onQuickReschedule,
            )
        }

        if (done.isNotEmpty()) {
            item(key = "backlog_done") {
                CollapsibleDoneBlock(
                    label = "已完成  ${done.size}",
                    expanded = showDone,
                    todos = done.take(60),
                    categoryNameMap = categoryNameMap,
                    nowMillis = nowMillis,
                    todayKey = todayKey,
                    onToggleExpand = onToggleShowDone,
                    onToggleTodo = onToggleTodo,
                    onEditTodo = onEditTodo,
                )
            }
        }
    }
}

@Composable
private fun ZoneBulkHeader(
    title: String,
    count: Int,
    dotColor: Color,
    titleColor: Color,
    primaryActionLabel: String,
    onPrimaryAction: () -> Unit,
    secondaryActionLabel: String,
    onSecondaryAction: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(5.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        Text(
            text = "$title $count",
            style = MaterialTheme.typography.labelLarge,
            color = titleColor,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
        )
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .clickable(onClick = onPrimaryAction),
        ) {
            Text(
                text = primaryActionLabel,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .clickable(onClick = onSecondaryAction),
        ) {
            Text(
                text = secondaryActionLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun CollapsibleDoneBlock(
    label: String,
    expanded: Boolean,
    todos: List<Todo>,
    categoryNameMap: Map<String, String>,
    nowMillis: Long,
    todayKey: String,
    onToggleExpand: () -> Unit,
    onToggleTodo: (String) -> Unit,
    onEditTodo: (Todo) -> Unit,
) {
    Column(
        modifier = Modifier.animateContentSize(animationSpec = TodoMotion.SpringSizeSmooth),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable(onClick = onToggleExpand)
                .padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
        if (expanded) {
            TodoPaperSheet(
                todos = todos,
                categoryNameMap = categoryNameMap,
                nowMillis = nowMillis,
                showCategoryName = false,
                emptyTitle = "",
                emptySubtitle = "",
                emptyActionLabel = null,
                onEmptyAction = {},
                onToggleTodo = onToggleTodo,
                onEditTodo = onEditTodo,
                dimSurface = true,
                todayKey = todayKey,
            )
        }
    }
}

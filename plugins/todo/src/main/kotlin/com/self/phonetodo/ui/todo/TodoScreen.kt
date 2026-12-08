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
import androidx.compose.runtime.mutableIntStateOf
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
import com.self.phonetodo.model.Plan
import com.self.phonetodo.model.PlanScope
import com.self.phonetodo.model.Todo
import com.self.phonetodo.model.TodoData
import com.self.phonetodo.model.UsageOverview
import com.self.phonetodo.ui.components.TodoHaptics
import com.self.phonetodo.ui.components.TodoMotion
import kotlinx.coroutines.launch

private enum class AllTodoFilter(val label: String) {
    ALL("全部"),
    UNSCHEDULED("未排期"),
    SCHEDULED("已排期"),
}

@Composable
fun TodoScreen(
    todoData: TodoData,
    usageOverview: UsageOverview,
    settings: AppSettings,
    nowMillis: Long,
    hasOverlayPermission: Boolean,
    isMonitorRunning: Boolean,
    isTopScreen: Boolean,
    initialPage: Int = 0,
    selectedCategoryFilter: String?,
    onSelectCategoryFilter: (String?) -> Unit,
    onTodoContextChanged: (isAllView: Boolean, viewedDay: String, isToday: Boolean) -> Unit,
    onToggleTodo: (String) -> Unit,
    onEditTodo: (Todo) -> Unit,
    onQuickReschedule: (Todo) -> Unit,
    onBatchSetPlan: (Set<String>, PlanScope, String?, String) -> Unit,
    onAddSubtask: (String, String) -> Unit,
    onToggleHabitCheck: (String, String) -> Unit,
    onOpenHabits: () -> Unit,
    onOpenPlan: (String) -> Unit,
    onSwitchToPlansTab: () -> Unit,
    onAddCategory: (String) -> Unit,
    onToggleShowDone: () -> Unit,
    onOpenStats: () -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onRestartMonitor: () -> Unit,
) {
    val view = LocalView.current
    val todayKey = remember(nowMillis) { PlannerEngine.todayDayKey(nowMillis) }

    var viewedDay by remember { mutableStateOf(todayKey) }
    var allFilter by remember { mutableStateOf(AllTodoFilter.ALL) }
    var habitsCollapsed by remember { mutableStateOf(false) }
    var expandedParentIds by remember { mutableStateOf(setOf<String>()) }
    var showNewCatDialog by remember { mutableStateOf(false) }
    var newCatName by remember { mutableStateOf("") }

    val pagerState = rememberPagerState(
        initialPage = initialPage.coerceIn(0, 1),
        pageCount = { 2 },
    )
    val scope = rememberCoroutineScope()
    var lastHapticPage by remember { mutableIntStateOf(pagerState.currentPage) }

    LaunchedEffect(pagerState.settledPage) {
        if (pagerState.settledPage != lastHapticPage) {
            lastHapticPage = pagerState.settledPage
            TodoHaptics.tick(view)
        }
    }

    LaunchedEffect(pagerState.currentPage, viewedDay, todayKey) {
        onTodoContextChanged(
            pagerState.currentPage == 1,
            viewedDay,
            viewedDay == todayKey,
        )
    }

    BackHandler(enabled = isTopScreen && !showNewCatDialog && pagerState.currentPage != 0) {
        scope.launch { pagerState.animateScrollToPage(0) }
    }

    val activeCategories = remember(todoData) { todoData.activeCategories() }
    val categoryNameMap = remember(activeCategories) { activeCategories.associate { it.id to it.name } }
    val activeTodos = remember(todoData) { todoData.activeTodos() }
    val planById = emptyMap<String, Plan>()
    val activeHabits = remember(todoData) { todoData.activeHabits().filter { !it.archived } }
    val todayCarryover = remember(activeTodos, nowMillis) {
        ReminderCalculator.sortPendingTodos(
            activeTodos.filter { ReminderCalculator.isPastCarryover(it, nowMillis) },
            todayFocusFirst = true,
        )
    }
    val todayPendingCount = remember(activeTodos, todayCarryover, todayKey, nowMillis) {
        val matched = activeTodos.filter { !it.done && PlannerEngine.matchesDayView(it, todayKey, nowMillis) }
        todayCarryover.size + PlannerEngine.buildViewRows(activeTodos, matched).topLevel.size
    }
    val allTopPendingCount = remember(activeTodos) {
        activeTodos.count { !it.done && it.parentId == null }
    }

    fun toggleExpand(id: String) {
        expandedParentIds = if (id in expandedParentIds) expandedParentIds - id else expandedParentIds + id
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 1. Compact Watch-Dial Telemetry Strip (taps through to Usage Rhythm Stats)
        WatchDialTelemetryStrip(
            overview = usageOverview,
            settings = settings,
            pendingCount = allTopPendingCount,
            onClick = onOpenStats,
            modifier = Modifier.padding(horizontal = 18.dp),
        )

        // 2. Quiet actionable permission nudge only when enabled & needed
        val needOverlay = settings.keepAliveServiceEnabled && settings.unlockBannerEnabled && !hasOverlayPermission
        val needMonitor = settings.keepAliveServiceEnabled && !isMonitorRunning
        if (needOverlay || needMonitor) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.11f),
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp),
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

        // 3. Clean 2-tab Sliding Segmented Bar (今日 | 所有)
        val pagerProgress = (pagerState.currentPage + pagerState.currentPageOffsetFraction).coerceIn(0f, 1f)
        TodoSegmentedBar(
            progress = pagerProgress,
            todayCount = todayPendingCount,
            allCount = allTopPendingCount,
            onSelectPage = { idx ->
                if (idx != pagerState.currentPage) {
                    lastHapticPage = idx
                    TodoHaptics.tick(view)
                }
                scope.launch { pagerState.animateScrollToPage(idx) }
            },
            modifier = Modifier.padding(horizontal = 18.dp),
        )

        // 4. Full-width Swipeable 2-Page Pager (今日 / 所有)
        val bgColor = MaterialTheme.colorScheme.background
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 1,
                modifier = Modifier.fillMaxSize(),
                pageSpacing = 0.dp,
                verticalAlignment = Alignment.Top,
            ) { page ->
                when (page) {
                    0 -> TodayTodosPage(
                        viewedDay = viewedDay,
                        todayKey = todayKey,
                        nowMillis = nowMillis,
                        activeTodos = activeTodos,
                        todayCarryover = todayCarryover,
                        activeHabits = activeHabits,
                        habitsCollapsed = habitsCollapsed,
                        categoryNameMap = categoryNameMap,
                        planById = planById,
                        expandedParentIds = expandedParentIds,
                        onShiftDay = { delta -> viewedDay = PlannerEngine.shiftDayKey(viewedDay, delta) },
                        onResetToday = { viewedDay = todayKey },
                        onToggleHabitsCollapsed = { habitsCollapsed = !habitsCollapsed },
                        onToggleHabitCheck = { hid -> onToggleHabitCheck(hid, viewedDay) },
                        onOpenHabits = onOpenHabits,
                        onToggleTodo = onToggleTodo,
                        onEditTodo = onEditTodo,
                        onQuickReschedule = onQuickReschedule,
                        onOpenPlan = onOpenPlan,
                        onBatchSetPlan = onBatchSetPlan,
                        onToggleExpandParent = ::toggleExpand,
                        onAddSubtask = onAddSubtask,
                        onEmptyAction = { scope.launch { pagerState.animateScrollToPage(1) } },
                        emptyActionLabel = "",
                    )

                    else -> AllTodosPage(
                        activeTodos = activeTodos,
                        activeCategories = activeCategories,
                        categoryNameMap = categoryNameMap,
                        planById = planById,
                        allFilter = allFilter,
                        selectedCategoryFilter = selectedCategoryFilter,
                        showDone = settings.showDone,
                        nowMillis = nowMillis,
                        todayKey = todayKey,
                        expandedParentIds = expandedParentIds,
                        onSelectAllFilter = { allFilter = it },
                        onSelectCategoryFilter = onSelectCategoryFilter,
                        onOpenNewCategory = { showNewCatDialog = true },
                        onToggleTodo = onToggleTodo,
                        onEditTodo = onEditTodo,
                        onQuickReschedule = onQuickReschedule,
                        onOpenPlan = onOpenPlan,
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
                    .background(Brush.verticalGradient(listOf(bgColor.copy(alpha = 0f), bgColor))),
            )
        }
    }

    if (showNewCatDialog) {
        AlertDialog(
            onDismissRequest = { showNewCatDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            shape = RoundedCornerShape(18.dp),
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
private fun TodayTodosPage(
    viewedDay: String,
    todayKey: String,
    nowMillis: Long,
    activeTodos: List<Todo>,
    todayCarryover: List<Todo>,
    activeHabits: List<Habit>,
    habitsCollapsed: Boolean,
    categoryNameMap: Map<String, String>,
    planById: Map<String, Plan>,
    expandedParentIds: Set<String>,
    onShiftDay: (Long) -> Unit,
    onResetToday: () -> Unit,
    onToggleHabitsCollapsed: () -> Unit,
    onToggleHabitCheck: (String) -> Unit,
    onOpenHabits: () -> Unit,
    onToggleTodo: (String) -> Unit,
    onEditTodo: (Todo) -> Unit,
    onQuickReschedule: (Todo) -> Unit,
    onOpenPlan: (String) -> Unit,
    onBatchSetPlan: (Set<String>, PlanScope, String?, String) -> Unit,
    onToggleExpandParent: (String) -> Unit,
    onAddSubtask: (String, String) -> Unit,
    onEmptyAction: () -> Unit,
    emptyActionLabel: String,
) {
    val isToday = viewedDay == todayKey
    val header = remember(viewedDay, todayKey) { PlannerEngine.formatDayHeader(viewedDay, todayKey) }
    val matched = remember(activeTodos, viewedDay, nowMillis) {
        activeTodos.filter { PlannerEngine.matchesDayView(it, viewedDay, nowMillis) }
    }
    val pendingRows = remember(activeTodos, matched, isToday) {
        PlannerEngine.buildViewRows(activeTodos, matched.filter { !it.done }, todayFocusFirst = isToday)
    }
    val doneRows = remember(activeTodos, matched) {
        PlannerEngine.buildViewRows(activeTodos, matched.filter { it.done })
    }
    val carryover = if (isToday) todayCarryover else emptyList()
    var showDayDone by remember(viewedDay) { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 2.dp, bottom = 116.dp),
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
                        secondaryActionLabel = "移出今日",
                        onSecondaryAction = {
                            onBatchSetPlan(carryover.map { it.id }.toSet(), PlanScope.BACKLOG, null, "已移至所有待办")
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
                        planById = planById,
                        expandedParentIds = expandedParentIds,
                        onToggleExpandParent = onToggleExpandParent,
                        onAddSubtask = onAddSubtask,
                        onQuickReschedule = onQuickReschedule,
                        onOpenPlan = onOpenPlan,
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
                            text = "今日待办",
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
                    emptyTitle = if (isToday) "今日暂无待办" else "${header.title}暂无待办",
                    emptySubtitle = "",
                    emptyActionLabel = null,
                    onEmptyAction = onEmptyAction,
                    onToggleTodo = onToggleTodo,
                    onEditTodo = onEditTodo,
                    todayKey = todayKey,
                    childrenByParent = pendingRows.childrenByParent,
                    parentById = pendingRows.parentById,
                    planById = planById,
                    expandedParentIds = expandedParentIds,
                    onToggleExpandParent = onToggleExpandParent,
                    onAddSubtask = onAddSubtask,
                    onQuickReschedule = onQuickReschedule,
                    onOpenPlan = onOpenPlan,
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
                    planById = planById,
                    nowMillis = nowMillis,
                    todayKey = todayKey,
                    onToggleExpand = { showDayDone = !showDayDone },
                    onToggleTodo = onToggleTodo,
                    onEditTodo = onEditTodo,
                    onOpenPlan = onOpenPlan,
                )
            }
        }
    }
}

@Composable
private fun AllTodosPage(
    activeTodos: List<Todo>,
    activeCategories: List<Category>,
    categoryNameMap: Map<String, String>,
    planById: Map<String, Plan>,
    allFilter: AllTodoFilter,
    selectedCategoryFilter: String?,
    showDone: Boolean,
    nowMillis: Long,
    todayKey: String,
    expandedParentIds: Set<String>,
    onSelectAllFilter: (AllTodoFilter) -> Unit,
    onSelectCategoryFilter: (String?) -> Unit,
    onOpenNewCategory: () -> Unit,
    onToggleTodo: (String) -> Unit,
    onEditTodo: (Todo) -> Unit,
    onQuickReschedule: (Todo) -> Unit,
    onOpenPlan: (String) -> Unit,
    onToggleExpandParent: (String) -> Unit,
    onAddSubtask: (String, String) -> Unit,
    onToggleShowDone: () -> Unit,
) {
    val filtered = remember(activeTodos, allFilter, selectedCategoryFilter) {
        activeTodos.filter { t ->
            val matchesScopeFilter = when (allFilter) {
                AllTodoFilter.ALL -> true
                AllTodoFilter.UNSCHEDULED -> t.reminder == null && (t.planScope == PlanScope.BACKLOG || (t.planScope == null && t.planTarget == null))
                AllTodoFilter.SCHEDULED -> t.reminder != null || (t.planScope == PlanScope.DAY && !t.planTarget.isNullOrBlank())
            }
            if (!matchesScopeFilter) return@filter false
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
        item(key = "all_filters") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    items(AllTodoFilter.entries, key = { it.name }) { filter ->
                        CategoryPill(
                            label = filter.label,
                            selected = allFilter == filter,
                            onClick = { onSelectAllFilter(filter) },
                        )
                    }
                }

                LazyRow(
                    contentPadding = PaddingValues(horizontal = 18.dp),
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

        item(key = "all_sheet") {
            Box(modifier = Modifier.padding(horizontal = 18.dp)) {
                TodoPaperSheet(
                    todos = pendingRows.topLevel,
                    categoryNameMap = categoryNameMap,
                    nowMillis = nowMillis,
                    showCategoryName = selectedCategoryFilter == null,
                    emptyTitle = when (allFilter) {
                        AllTodoFilter.UNSCHEDULED -> "暂无未排期待办"
                        AllTodoFilter.SCHEDULED -> "暂无已排期待办"
                        AllTodoFilter.ALL -> "暂无待办"
                    },
                    emptySubtitle = "",
                    emptyActionLabel = null,
                    onEmptyAction = {},
                    onToggleTodo = onToggleTodo,
                    onEditTodo = onEditTodo,
                    showPlanBadge = true,
                    todayKey = todayKey,
                    childrenByParent = pendingRows.childrenByParent,
                    parentById = pendingRows.parentById,
                    planById = planById,
                    expandedParentIds = expandedParentIds,
                    onToggleExpandParent = onToggleExpandParent,
                    onAddSubtask = onAddSubtask,
                    onQuickReschedule = onQuickReschedule,
                    onOpenPlan = onOpenPlan,
                )
            }
        }

        if (done.isNotEmpty()) {
            item(key = "all_done") {
                Box(modifier = Modifier.padding(horizontal = 18.dp)) {
                    CollapsibleDoneBlock(
                        label = "已完成  ${done.size}",
                        expanded = showDone,
                        todos = done.take(60),
                        categoryNameMap = categoryNameMap,
                        planById = planById,
                        nowMillis = nowMillis,
                        todayKey = todayKey,
                        onToggleExpand = onToggleShowDone,
                        onToggleTodo = onToggleTodo,
                        onEditTodo = onEditTodo,
                        onOpenPlan = onOpenPlan,
                    )
                }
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
    planById: Map<String, Plan>,
    nowMillis: Long,
    todayKey: String,
    onToggleExpand: () -> Unit,
    onToggleTodo: (String) -> Unit,
    onEditTodo: (Todo) -> Unit,
    onOpenPlan: (String) -> Unit,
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
                planById = planById,
                onOpenPlan = onOpenPlan,
            )
        }
    }
}

package com.self.phonetodo.ui.todo

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.self.phonetodo.domain.FocusClock
import com.self.phonetodo.domain.PlannerEngine
import com.self.phonetodo.model.*
import com.self.phonetodo.ui.components.PointsField
import com.self.phonetodo.ui.components.ReminderTimeField
import com.self.phonetodo.ui.journal.ReflectionInput
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TodoScreen(
    data: TodoData,
    journals: JournalData,
    settings: AppSettings,
    today: String,
    edit: (Todo) -> Unit,
    toggle: (String) -> Unit,
    reschedule: (Todo) -> Unit,
    manageHabits: () -> Unit,
    checkHabit: (String, String) -> Unit,
    toggleFocus: () -> Unit,
    setRate: (Int) -> Unit,
    setReminder: (String?) -> Unit,
    saveReflection: (String, String) -> Unit,
    manageReflections: () -> Unit,
    showDone: () -> Unit,
    selectDay: (String) -> Unit,
) {
    var range by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(range, today) {
        selectDay(PlannerEngine.shiftDayKey(today, listOf(0L, 1L, 15L)[range]))
    }
    val byId = remember(data) { data.activeTodos().associateBy { it.id } }
    fun day(task: Todo) =
        PlannerEngine.scheduledDay(task)
            ?: task.parentId
                ?.takeIf { task.planScope == null }
                ?.let { byId[it]?.let(PlannerEngine::scheduledDay) }
    val end = PlannerEngine.shiftDayKey(today, 7)
    val tasks =
        byId.values
            .filter { task ->
                val date = day(task)
                val group =
                    when {
                        date == null || date > end -> 2
                        date > today -> 1
                        else -> 0
                    }
                group == range && (settings.showDone || !task.done)
            }
            .sortedWith(
                compareBy<Todo> { it.done }
                    .thenBy { it.sortOrder ?: Int.MAX_VALUE }
                    .thenBy { day(it) }
                    .thenByDescending { it.createdAt }
                    .thenBy { it.id }
            )
    val topics =
        journals.reflectionTopics
            .filter { !it.archived && it.deletedAt == null }
            .sortedBy { it.order }
    Column(Modifier.fillMaxSize()) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
            listOf("今日", "本周", "未来").forEachIndexed { index, title ->
                SegmentedButton(
                    selected = range == index,
                    onClick = { range = index },
                    shape = SegmentedButtonDefaults.itemShape(index, 3),
                ) {
                    Text(title)
                }
            }
        }
        LazyColumn(
            contentPadding =
                PaddingValues(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (range == 0) item { FocusControl(settings.focusTracker, toggleFocus, setRate) }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("待办", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = showDone) {
                        Text(if (settings.showDone) "隐藏已完成" else "显示已完成")
                    }
                }
            }
            if (tasks.isEmpty())
                item {
                    Text(
                        "暂无待办",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            items(tasks, key = { "todo:" + it.id }) { task ->
                Row(
                    Modifier.fillMaxWidth().clickable { edit(task) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(task.done, { toggle(task.id) })
                    Column(Modifier.weight(1f)) {
                        Text(task.text)
                        val parent = byId[task.parentId]
                        if (parent != null)
                            Text(parent.text, style = MaterialTheme.typography.labelSmall)
                    }
                    task.reminder?.let { reminder ->
                        val at =
                            java.time.Instant.ofEpochMilli(
                                    com.self.phonetodo.domain.ReminderCalculator.displayEpochMs(
                                        reminder
                                    )
                                )
                                .atZone(java.time.ZoneId.systemDefault())
                        Text(
                            at.format(
                                java.time.format.DateTimeFormatter.ofPattern(
                                    if (range == 0) "HH:mm" else "MM-dd HH:mm"
                                )
                            ),
                            modifier = Modifier.clickable { reschedule(task) }.padding(8.dp),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
            if (range == 0) {
                item {
                    HorizontalDivider()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "每日习惯",
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        TextButton(onClick = manageHabits) { Text("管理习惯") }
                    }
                }
                items(
                    data
                        .activeHabits()
                        .filter { PlannerEngine.isHabitScheduledOnDay(it, today) }
                        .sortedBy { it.sortOrder ?: Int.MAX_VALUE },
                    key = { "habit:" + it.id },
                ) { habit ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(today in habit.completedDates, { checkHabit(habit.id, today) })
                        Text(habit.name, Modifier.weight(1f))
                        habit.reminderTime?.let {
                            Text(it, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                item {
                    HorizontalDivider()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "今晚反思",
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        TextButton(onClick = manageReflections) { Text("管理主题") }
                    }
                }
                items(topics, key = { "topic:" + it.id }) { topic ->
                    ReflectionInput(
                        topic,
                        today,
                        journals
                            .activeEntries()
                            .filter { it.topicId == topic.id && it.dateKey == today }
                            .maxByOrNull { it.updatedAt },
                    ) {
                        saveReflection(topic.id, it)
                    }
                }
                item { ReminderTimeField("晚间提醒", settings.reflectionReminderTime, setReminder) }
            }
        }
    }
}

@Composable
private fun FocusControl(tracker: FocusTracker, toggle: () -> Unit, setRate: (Int) -> Unit) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var adjusting by remember { mutableStateOf(false) }
    LaunchedEffect(tracker.runningStartedAt) {
        while (tracker.runningStartedAt != null) {
            now = System.currentTimeMillis()
            delay(500)
        }
    }
    val seconds = FocusClock.elapsed(tracker, now)
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).clickable { adjusting = true }) {
                Text("专注计时", style = MaterialTheme.typography.titleMedium)
                Text(
                    "今日 " +
                        (tracker.todaySeconds + seconds) / 60 +
                        " 分钟 · 本月 " +
                        (tracker.monthSeconds + seconds) / 60 +
                        " 分钟",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text("${tracker.pointsPerMinute} 分/分钟", style = MaterialTheme.typography.labelSmall)
            }
            FilledTonalButton(onClick = toggle) {
                Text(
                    if (tracker.runningStartedAt == null) "开始专注"
                    else "停止专注 %d:%02d".format(seconds / 60, seconds % 60)
                )
            }
        }
    }
    if (adjusting) {
        var value by remember { mutableStateOf(tracker.pointsPerMinute.toString()) }
        AlertDialog(
            onDismissRequest = { adjusting = false },
            title = { Text("专注积分") },
            text = { PointsField(value, { value = it }, "每分钟积分") },
            confirmButton = {
                TextButton(
                    enabled = (value.toIntOrNull() ?: -1) >= 0,
                    onClick = {
                        setRate(value.toInt())
                        adjusting = false
                    },
                ) {
                    Text("保存")
                }
            },
            dismissButton = { TextButton(onClick = { adjusting = false }) { Text("取消") } },
        )
    }
}

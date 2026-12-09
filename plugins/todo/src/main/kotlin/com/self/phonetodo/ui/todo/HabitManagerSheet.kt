package com.self.phonetodo.ui.todo

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.self.phonetodo.domain.PlannerEngine
import com.self.phonetodo.domain.ReminderCalculator
import com.self.phonetodo.model.Habit
import com.self.phonetodo.model.HabitFrequencyKind
import com.self.phonetodo.ui.components.TodoHaptics
import com.self.phonetodo.ui.theme.warmStudioFilterChipBorder
import com.self.phonetodo.ui.theme.warmStudioFilterChipColors

private val HABIT_COLOR_CHOICES: List<Pair<String, Color>> = listOf(
    "pine" to Color(0xFF2E8B64),
    "amber" to Color(0xFFD48A2B),
    "coral" to Color(0xFFC4613C),
    "sky" to Color(0xFF4B83A6),
    "violet" to Color(0xFF8B7AA8),
)

internal fun habitAccentColor(key: String, fallback: Color): Color =
    HABIT_COLOR_CHOICES.firstOrNull { it.first == key }?.second ?: fallback

private val WEEKDAY_ORDER = listOf(1, 2, 3, 4, 5, 6, 0)
private val WEEKDAY_SHORT = mapOf(1 to "一", 2 to "二", 3 to "三", 4 to "四", 5 to "五", 6 to "六", 0 to "日")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HabitManagerScreen(
    habits: List<Habit>,
    todayKey: String,
    onAddHabit: (name: String, freq: HabitFrequencyKind, weekdays: List<Int>, weeklyTarget: Int, color: String, reminderTime: String?, points: Int) -> Unit,
    onUpdateHabit: (Habit) -> Unit,
    onToggleHabitCheck: (String, String) -> Unit,
    onDeleteHabit: (String) -> Unit,
    onBack: () -> Unit,
) {
    val view = LocalView.current

    var editingHabit by remember { mutableStateOf<Habit?>(null) }
    var pendingDeleteHabit by remember { mutableStateOf<Habit?>(null) }
    var name by remember { mutableStateOf("") }
    var freqKind by remember { mutableStateOf(HabitFrequencyKind.DAILY) }
    var weekdays by remember { mutableStateOf(listOf(1, 2, 3, 4, 5)) }
    var weeklyTarget by remember { mutableIntStateOf(3) }
    var points by remember { mutableStateOf("0") }
    var time by remember { mutableStateOf<String?>(null) }
    var colorKey by remember { mutableStateOf("pine") }

    fun resetForm() {
        editingHabit = null
        name = ""
        freqKind = HabitFrequencyKind.DAILY
        weekdays = listOf(1, 2, 3, 4, 5)
        weeklyTarget = 3
        points = "0"
        time = null
        colorKey = "pine"
    }

    BackHandler {
        if (editingHabit != null) {
            resetForm()
        } else {
            onBack()
        }
    }

    val weekDays = remember(todayKey) { PlannerEngine.daysOfWeek(PlannerEngine.weekKeyOfDay(todayKey)) }
    val dayLetters = remember { listOf("一", "二", "三", "四", "五", "六", "日") }
    val chipColors = warmStudioFilterChipColors()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
            }
            Text(
                text = "每日习惯",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Create / Edit Habit Form Card
            item(key = "habit_form") {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = if (editingHabit == null) "新建习惯" else "编辑习惯",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                            )
                            if (editingHabit != null) {
                                TextButton(onClick = ::resetForm) {
                                    Text("取消编辑")
                                }
                            }
                        }

                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it },
                            placeholder = { Text("例如：背单词、运动、早睡…") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )

                        com.self.phonetodo.ui.components.PointsField(points, { points = it })
                        com.self.phonetodo.ui.components.ReminderTimeField("打卡提醒", time, { time = it })

                        // Frequency selector
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                HabitFrequencyKind.DAILY to "每天",
                                HabitFrequencyKind.WEEKDAYS to "指定星期",
                                HabitFrequencyKind.WEEKLY_COUNT to "每周 N 次",
                            ).forEach { (kind, label) ->
                                val selected = freqKind == kind
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        TodoHaptics.tick(view)
                                        freqKind = kind
                                    },
                                    label = { Text(label) },
                                    colors = chipColors,
                                    border = warmStudioFilterChipBorder(selected),
                                )
                            }
                        }

                        if (freqKind == HabitFrequencyKind.WEEKDAYS) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                WEEKDAY_ORDER.forEach { wd ->
                                    val selected = wd in weekdays
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(34.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(
                                                if (selected) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                                            )
                                            .clickable {
                                                TodoHaptics.tick(view)
                                                weekdays = ReminderCalculator.toggleWeekday(weekdays, wd)
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = WEEKDAY_SHORT[wd].orEmpty(),
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (selected) MaterialTheme.colorScheme.onPrimary
                                            else MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }

                        if (freqKind == HabitFrequencyKind.WEEKLY_COUNT) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text(
                                    text = "每周目标",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(
                                            onClick = {
                                                TodoHaptics.tick(view)
                                                weeklyTarget = (weeklyTarget - 1).coerceAtLeast(1)
                                            },
                                            modifier = Modifier.size(34.dp),
                                        ) {
                                            Icon(Icons.Rounded.Remove, contentDescription = "减少", modifier = Modifier.size(16.dp))
                                        }
                                        Text(
                                            text = "$weeklyTarget 次/周",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 8.dp),
                                        )
                                        IconButton(
                                            onClick = {
                                                TodoHaptics.tick(view)
                                                weeklyTarget = (weeklyTarget + 1).coerceAtMost(7)
                                            },
                                            modifier = Modifier.size(34.dp),
                                        ) {
                                            Icon(Icons.Rounded.Add, contentDescription = "增加", modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f),
                            ) {
                                HABIT_COLOR_CHOICES.forEach { (key, col) ->
                                    val selected = colorKey == key
                                    Box(
                                        modifier = Modifier
                                            .size(24.dp)
                                            .clip(CircleShape)
                                            .background(col)
                                            .then(
                                                if (selected) Modifier.border(2.5.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                                else Modifier,
                                            )
                                            .clickable {
                                                TodoHaptics.tick(view)
                                                colorKey = key
                                            },
                                    )
                                }
                            }

                            Button(
                                onClick = {
                                    val trimmed = name.trim()
                                    if (trimmed.isEmpty()) return@Button
                                    TodoHaptics.confirm(view)
                                    val cur = editingHabit
                                    if (cur == null) {
                                        onAddHabit(trimmed, freqKind, weekdays, weeklyTarget, colorKey, time, points.toIntOrNull() ?: 0)
                                    } else {
                                        onUpdateHabit(
                                            cur.copy(
                                                name = trimmed,
                                                frequencyKind = freqKind,
                                                weekdays = weekdays,
                                                weeklyTarget = weeklyTarget,
                                                color = colorKey, reminderTime = time, rewardPoints = points.toIntOrNull() ?: 0,
                                            ),
                                        )
                                    }
                                    resetForm()
                                },
                                enabled = name.isNotBlank(),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Text(if (editingHabit == null) "添加习惯" else "保存")
                            }
                        }
                    }
                }
            }

            if (habits.isEmpty()) {
                item(key = "habits_empty") {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(22.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text("还没有每日习惯", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "支持每天、指定星期或每周弹性 N 次打卡；跨天自动翻新，绝不会变成红色往日遗留。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                items(habits, key = { it.id }) { habit ->
                    val accent = habitAccentColor(habit.color, MaterialTheme.colorScheme.primary)
                    val chip = PlannerEngine.habitStatusChip(habit, todayKey)
                    Surface(
                        shape = RoundedCornerShape(16.dp),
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
                                Box(
                                    modifier = Modifier
                                        .size(9.dp)
                                        .clip(CircleShape)
                                        .background(accent),
                                )
                                Spacer(Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = habit.name,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${PlannerEngine.describeHabitFrequency(habit)}  ·  ${chip.text}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (chip.met) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        editingHabit = habit
                                        name = habit.name
                                        freqKind = habit.frequencyKind
                                        weekdays = habit.weekdays.ifEmpty { listOf(1, 2, 3, 4, 5) }
                                        weeklyTarget = habit.weeklyTarget
                                        time = habit.reminderTime
                                        points = habit.rewardPoints.toString()
                                        colorKey = habit.color
                                    },
                                    modifier = Modifier.size(34.dp),
                                ) {
                                    Icon(Icons.Rounded.Edit, contentDescription = "编辑", modifier = Modifier.size(18.dp))
                                }
                                IconButton(
                                    onClick = {
                                        TodoHaptics.tick(view)
                                        pendingDeleteHabit = habit
                                    },
                                    modifier = Modifier.size(34.dp),
                                ) {
                                    Icon(
                                        Icons.Rounded.DeleteOutline,
                                        contentDescription = "删除",
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }

                            // Mon..Sun interactive check-in / backfill strip
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                weekDays.forEachIndexed { idx, dk ->
                                    val done = PlannerEngine.isHabitDoneOnDay(habit, dk)
                                    val isToday = dk == todayKey
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(32.dp)
                                            .clip(RoundedCornerShape(9.dp))
                                            .background(
                                                if (done) accent
                                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                            )
                                            .then(
                                                if (isToday && !done) {
                                                    Modifier.border(1.dp, accent.copy(alpha = 0.7f), RoundedCornerShape(9.dp))
                                                } else {
                                                    Modifier
                                                },
                                            )
                                            .clickable {
                                                TodoHaptics.tick(view)
                                                onToggleHabitCheck(habit.id, dk)
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = dayLetters[idx],
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (done || isToday) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (done) {
                                                if (accent.luminance() > 0.55f) MaterialTheme.colorScheme.onPrimary else Color.White
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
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

    val deleteTarget = pendingDeleteHabit
    if (deleteTarget != null) {
        AlertDialog(
            onDismissRequest = { pendingDeleteHabit = null },
            containerColor = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            shape = RoundedCornerShape(18.dp),
            title = { Text("删除习惯") },
            text = { Text("确定删除「${deleteTarget.name}」吗？删除后将不再出现在每日习惯列表中。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        TodoHaptics.confirm(view)
                        if (editingHabit?.id == deleteTarget.id) {
                            resetForm()
                        }
                        onDeleteHabit(deleteTarget.id)
                        pendingDeleteHabit = null
                    },
                ) {
                    Text("删除", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteHabit = null }) {
                    Text("取消")
                }
            },
        )
    }
}

package com.self.phonetodo.ui.preview

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.self.phonetodo.model.AppSettings
import com.self.phonetodo.model.FocusTracker
import com.self.phonetodo.model.Habit
import com.self.phonetodo.model.HabitFrequencyKind
import com.self.phonetodo.model.JournalData
import com.self.phonetodo.model.JournalEntry
import com.self.phonetodo.model.Plan
import com.self.phonetodo.model.PlanMilestone
import com.self.phonetodo.model.PlanScope
import com.self.phonetodo.model.PlanStatus
import com.self.phonetodo.model.ReflectionTopic
import com.self.phonetodo.model.Reminder
import com.self.phonetodo.model.RewardData
import com.self.phonetodo.model.RewardItem
import com.self.phonetodo.model.RewardLedgerEntry
import com.self.phonetodo.model.RewardLedgerKind
import com.self.phonetodo.model.RewardRule
import com.self.phonetodo.model.RewardTriggerKind
import com.self.phonetodo.model.ThemeMode
import com.self.phonetodo.model.Thought
import com.self.phonetodo.model.Todo
import com.self.phonetodo.model.TodoData
import com.self.phonetodo.ui.journal.ReflectionsScreenContent
import com.self.phonetodo.ui.plan.PlanScreenContent
import com.self.phonetodo.ui.reward.RewardScreen
import com.self.phonetodo.ui.theme.PhoneToDoTheme
import com.self.phonetodo.ui.thought.ThoughtScreen
import com.self.phonetodo.ui.todo.TodoScreen
import java.time.Instant

private const val SAMPLE_TODAY = "2026-12-09"
private val SAMPLE_NOW = Instant.parse("2026-12-09T12:30:00Z").toEpochMilli()

private fun sampleTodoData(): TodoData {
    val planLearn = Plan(
        id = "pl_cat_learn",
        title = "深度学习与成长",
        note = "保持每日复利输入与输出",
        createdAt = 100L,
    )
    val planWork = Plan(
        id = "pl_cat_work",
        title = "核心项目交付",
        note = "聚焦 Q4 移动端体验打磨",
        createdAt = 90L,
    )
    val plan1 = Plan(
        id = "pl_1",
        parentId = "pl_cat_learn",
        title = "完成 Compose 渲染性能与暗色视觉规范整理",
        note = "覆盖浅色、深色与 AMOLED 三个主题下的对比度验证",
        rewardPoints = 30,
        milestones = listOf(
            PlanMilestone("m1", "梳理色板与无障碍对比度", done = true),
            PlanMilestone("m2", "补齐 5 大主界面渲染预览", done = true),
            PlanMilestone("m3", "真机暗色实测通过", done = false),
        ),
        createdAt = 200L,
    )
    val subPlan1 = Plan(
        id = "pl_1_sub1",
        parentId = "pl_1",
        title = "核对所有勾选框首行光学对齐与多行换行表现",
        rewardPoints = 10,
        createdAt = 210L,
    )
    val subPlan2 = Plan(
        id = "pl_1_sub2",
        parentId = "pl_1",
        title = "统一底部弹窗与时间日期选择器主题",
        done = true,
        status = PlanStatus.COMPLETED,
        createdAt = 220L,
    )
    val plan2 = Plan(
        id = "pl_2",
        parentId = "pl_cat_learn",
        title = "每周精读两篇系统架构长文并沉淀思考卡片",
        done = true,
        status = PlanStatus.COMPLETED,
        rewardPoints = 20,
        createdAt = 230L,
    )

    val parentTodo = Todo(
        id = "t_1",
        text = "完成 Toolbox Mobile v2.4.6 视觉验收与多行标题首行勾选框对齐检查，确保长文本换行时圆环稳稳锚定在第一行",
        planScope = PlanScope.DAY,
        planTarget = SAMPLE_TODAY,
        planId = "pl_1",
        rewardPoints = 15,
        reminder = Reminder(date = SAMPLE_TODAY, time = "20:30", timeZone = "Asia/Shanghai", nextAt = SAMPLE_NOW + 3_600_000L),
        createdAt = 300L,
    )
    val subTodo = Todo(
        id = "t_1_sub",
        parentId = "t_1",
        text = "检查深色与 AMOLED 主题下所有文本与按钮对比度",
        createdAt = 310L,
    )
    val overdueTodo = Todo(
        id = "t_overdue",
        text = "补齐昨日遗留的单元测试用例并核验跨午夜逻辑",
        planScope = PlanScope.DAY,
        planTarget = "2026-12-08",
        rewardPoints = 10,
        createdAt = 250L,
    )
    val doneTodayTodo = Todo(
        id = "t_done",
        text = "晨间 25 分钟深度阅读",
        done = true,
        doneAt = SAMPLE_NOW - 1_800_000L,
        planScope = PlanScope.DAY,
        planTarget = SAMPLE_TODAY,
        createdAt = 200L,
    )
    val weekTodo = Todo(
        id = "t_week",
        text = "准备周末复盘大纲",
        planScope = PlanScope.DAY,
        planTarget = "2026-12-11",
        createdAt = 400L,
    )

    val habits = listOf(
        Habit(
            id = "h_1",
            name = "早起喝一杯温水并拉伸 5 分钟",
            color = "pine",
            completedDates = listOf("2026-12-07", "2026-12-08", SAMPLE_TODAY),
            reminderTime = "07:30",
            rewardPoints = 5,
            createdAt = 10L,
        ),
        Habit(
            id = "h_2",
            name = "晚间 22:30 前放下手机准备入睡",
            color = "amber",
            completedDates = listOf("2026-12-07", "2026-12-08"),
            reminderTime = "22:15",
            rewardPoints = 10,
            createdAt = 20L,
        ),
        Habit(
            id = "h_3",
            name = "每周力量训练 3 次",
            frequencyKind = HabitFrequencyKind.WEEKLY_COUNT,
            weeklyTarget = 3,
            color = "coral",
            completedDates = listOf("2026-12-07"),
            createdAt = 30L,
        ),
    )

    return TodoData(
        todos = listOf(parentTodo, subTodo, overdueTodo, doneTodayTodo, weekTodo),
        habits = habits,
        plans = listOf(planLearn, planWork, plan1, subPlan1, subPlan2, plan2),
    )
}

private fun sampleJournalData(): JournalData = JournalData(
    reflectionTopics = listOf(
        ReflectionTopic(
            id = "rt_1",
            name = "今日最有成就感的一件事",
            prompt = "哪怕是很小的推进，也值得认真写下来强化正反馈。",
            points = 5,
            order = 0,
            createdAt = 1L,
        ),
        ReflectionTopic(
            id = "rt_2",
            name = "精力与注意力复盘",
            prompt = "今天什么时候最专注？什么打断了你？明天如何微调？",
            points = 5,
            order = 1,
            createdAt = 2L,
        ),
    ),
    entries = listOf(
        JournalEntry(
            id = "reflection:rt_1:$SAMPLE_TODAY",
            dateKey = SAMPLE_TODAY,
            topicId = "rt_1",
            title = "今日最有成就感的一件事",
            content = "彻底修掉了暗色模式黑字问题，所有卡片层次清晰温润。",
            createdAt = SAMPLE_NOW - 600_000L,
            updatedAt = SAMPLE_NOW - 600_000L,
        ),
        JournalEntry(
            id = "reflection:deleted_old:$SAMPLE_TODAY",
            dateKey = SAMPLE_TODAY,
            topicId = "deleted_old",
            title = "已删除的旧主题",
            content = "这是历史保留下来的只读复盘内容，不会被误改或绕过积分结算。",
            createdAt = SAMPLE_NOW - 900_000L,
            updatedAt = SAMPLE_NOW - 900_000L,
        ),
    ),
)

private fun sampleSettings(): AppSettings = AppSettings(
    reflectionReminderTime = "21:30",
    focusTracker = FocusTracker(
        dayKey = SAMPLE_TODAY,
        todaySeconds = 45 * 60L,
        monthKey = "2026-12",
        monthSeconds = 320 * 60L,
        runningStartedAt = null,
        pointsPerMinute = 2,
    ),
)

private fun sampleThoughts(): List<Thought> = listOf(
    Thought(
        id = "th_1",
        title = "关于 Warm Studio 移动界面的克制与呼吸感",
        content = "好的工具界面不应该在视觉上抢戏。\n\n留白、发丝边、温润纸面、清晰的排版层级，让注意力始终停留在当下要完成的事上。",
        pinned = true,
        createdAt = SAMPLE_NOW - 86_400_000L,
        updatedAt = SAMPLE_NOW - 3_600_000L,
    ),
    Thought(
        id = "th_2",
        title = "ADHD 友好的即时正反馈机制设计",
        content = "把大目标拆解到 15 分钟能启动的最小动作，用温和的积分与可视化进度替代内疚感。",
        pinned = false,
        createdAt = SAMPLE_NOW - 172_800_000L,
        updatedAt = SAMPLE_NOW - 86_400_000L,
    ),
)

private fun sampleRewardData(): RewardData = RewardData(
    rules = listOf(
        RewardRule(
            id = "r_study",
            name = "专注学习 25 分钟",
            points = 20,
            triggerKind = RewardTriggerKind.MANUAL_ACTION,
            dailyLimit = 6,
            iconKey = "study",
            createdAt = 1L,
        ),
        RewardRule(
            id = "r_exercise",
            name = "运动 / 活动身体",
            points = 15,
            triggerKind = RewardTriggerKind.MANUAL_ACTION,
            dailyLimit = 2,
            iconKey = "fitness",
            createdAt = 2L,
        ),
        RewardRule(
            id = "rule_penalty_fingers",
            name = "咬手指",
            points = -5,
            triggerKind = RewardTriggerKind.MANUAL_ACTION,
            iconKey = "alert",
            createdAt = 3L,
        ),
        RewardRule(
            id = "rule_penalty_posture",
            name = "二郎腿",
            points = -5,
            triggerKind = RewardTriggerKind.MANUAL_ACTION,
            iconKey = "alert",
            createdAt = 4L,
        ),
    ),
    rewards = listOf(
        RewardItem("rw_1", "心安理得刷 20 分钟视频", cost = 30, note = "光明正大放松，不带愧疚感", iconKey = "video", createdAt = 1L),
        RewardItem("rw_2", "买一杯手冲咖啡", cost = 80, note = "给自己一点切实的仪式感", iconKey = "coffee", createdAt = 2L),
        RewardItem("rw_3", "畅玩半天主机游戏", cost = 200, note = "攒够大额积分痛快玩一场", iconKey = "game", createdAt = 3L),
    ),
    ledger = listOf(
        RewardLedgerEntry("l_1", RewardLedgerKind.EARN, 20, "专注学习 25 分钟", ruleId = "r_study", dayKey = SAMPLE_TODAY, createdAt = SAMPLE_NOW - 120_000L),
        RewardLedgerEntry("l_2", RewardLedgerKind.ADJUST, -5, "咬手指", ruleId = "rule_penalty_fingers", dayKey = SAMPLE_TODAY, createdAt = SAMPLE_NOW - 600_000L),
        RewardLedgerEntry("l_3", RewardLedgerKind.EARN, 100, "本周阶段规划达成", dayKey = "2026-12-08", createdAt = SAMPLE_NOW - 86_400_000L),
    ),
)

@Composable
private fun PreviewFrame(mode: ThemeMode, content: @Composable () -> Unit) {
    PhoneToDoTheme(themeMode = mode) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onBackground,
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                content()
            }
        }
    }
}

@Composable
private fun RenderTodoPreview(mode: ThemeMode) {
    PreviewFrame(mode) {
        TodoScreen(
            data = remember { sampleTodoData() },
            journals = remember { sampleJournalData() },
            settings = remember { sampleSettings() },
            today = SAMPLE_TODAY,
            range = 0,
            onRangeChange = {},
            reflectionDrafts = remember { mutableStateMapOf() },
            edit = {},
            toggle = {},
            reschedule = {},
            postponeIds = {},
            deleteTodo = {},
            manageHabits = {},
            checkHabit = { _, _ -> },
            updateHabitReminder = { _, _ -> },
            toggleFocus = {},
            setRate = {},
            setReminder = {},
            saveReflection = { _, _ -> },
            manageReflections = {},
            selectDay = {},
        )
    }
}

@Composable
private fun RenderPlanPreview(mode: ThemeMode) {
    PreviewFrame(mode) {
        PlanScreenContent(
            plans = remember { sampleTodoData().activePlans() },
            expandSubplansByDefault = true,
            openCreateTrigger = 0,
            bottomPadding = 24.dp,
            onToggleDone = {},
            onSendToToday = {},
            onMoveUp = { _, _ -> },
            onCreatePlan = { _, _, _, _, _ -> null },
            onUpdatePlan = { _, _, _, _, _ -> },
            onDeletePlan = {},
        )
    }
}

@Composable
private fun RenderReflectionsPreview(mode: ThemeMode) {
    PreviewFrame(mode) {
        ReflectionsScreenContent(
            data = remember { sampleJournalData() },
            settings = remember { sampleSettings() },
            todayKey = SAMPLE_TODAY,
            openManageTick = 1,
            resetTodayTick = 0,
            bottomPadding = 24.dp,
            drafts = remember { mutableStateMapOf() },
            setTime = {},
            onSaveReflection = { _, _, _ -> },
            onAddTopic = {},
            onUpdateTopic = { _, _, _, _ -> },
            onToggleArchiveTopic = {},
            onDeleteTopic = {},
            onOrderTopics = {},
        )
    }
}

@Composable
private fun RenderThoughtPreview(mode: ThemeMode) {
    PreviewFrame(mode) {
        ThoughtScreen(
            thoughts = remember { sampleThoughts() },
            nowMillis = SAMPLE_NOW,
            expandByDefault = true,
            bottomPadding = 24.dp,
            onEditThought = {},
            onTogglePin = {},
            onCreateNew = {},
        )
    }
}

@Composable
private fun RenderRewardPreview(mode: ThemeMode) {
    PreviewFrame(mode) {
        RewardScreen(
            rewardData = remember { sampleRewardData() },
            todayKey = SAMPLE_TODAY,
            bottomPadding = 24.dp,
            onRevoke = {},
            onAddCustomEntry = { _, _, _ -> },
            onTriggerManualRule = {},
            onRedeemReward = {},
            onOpenRewardEditor = {},
            onOpenRules = {},
            onOpenAddManualRule = {},
            onOpenLedger = {},
        )
    }
}

@Preview(name = "Todo Light", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
fun TodoLightPreview() = RenderTodoPreview(ThemeMode.LIGHT)

@Preview(name = "Todo Dark", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
fun TodoDarkPreview() = RenderTodoPreview(ThemeMode.DARK)

@Preview(name = "Todo AMOLED", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
fun TodoAmoledPreview() = RenderTodoPreview(ThemeMode.AMOLED)

@Preview(name = "Plan Light", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
fun PlanLightPreview() = RenderPlanPreview(ThemeMode.LIGHT)

@Preview(name = "Plan Dark", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
fun PlanDarkPreview() = RenderPlanPreview(ThemeMode.DARK)

@Preview(name = "Reflections Light", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
fun ReflectionsLightPreview() = RenderReflectionsPreview(ThemeMode.LIGHT)

@Preview(name = "Reflections Dark", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
fun ReflectionsDarkPreview() = RenderReflectionsPreview(ThemeMode.DARK)

@Preview(name = "Thought Light", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
fun ThoughtLightPreview() = RenderThoughtPreview(ThemeMode.LIGHT)

@Preview(name = "Thought Dark", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
fun ThoughtDarkPreview() = RenderThoughtPreview(ThemeMode.DARK)

@Preview(name = "Reward Light", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
fun RewardLightPreview() = RenderRewardPreview(ThemeMode.LIGHT)

@Preview(name = "Reward Dark", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
fun RewardDarkPreview() = RenderRewardPreview(ThemeMode.DARK)

@Preview(name = "Reward AMOLED", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
fun RewardAmoledPreview() = RenderRewardPreview(ThemeMode.AMOLED)

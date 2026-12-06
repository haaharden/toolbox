package com.self.phonetodo.ui.reward

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.self.phonetodo.model.Category
import com.self.phonetodo.model.Habit
import com.self.phonetodo.model.PhoneUsageMetric
import com.self.phonetodo.model.Plan
import com.self.phonetodo.model.PlanMatchScope
import com.self.phonetodo.model.RewardRule
import com.self.phonetodo.model.RewardTriggerKind
import com.self.phonetodo.model.TodoMatchScope

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RewardRulesScreen(
    rules: List<RewardRule>,
    categories: List<Category>,
    plans: List<Plan>,
    habits: List<Habit>,
    initialCreateKind: RewardTriggerKind? = null,
    onInitialCreateConsumed: () -> Unit = {},
    onSaveRule: (RewardRule) -> Unit,
    onToggleRuleEnabled: (String, Boolean) -> Unit,
    onDeleteRule: (String) -> Unit,
    onBack: () -> Unit,
) {
    var showEditor by remember { mutableStateOf(false) }
    var editingRule by remember { mutableStateOf<RewardRule?>(null) }
    var defaultNewKind by remember { mutableStateOf(RewardTriggerKind.MANUAL_ACTION) }

    LaunchedEffect(initialCreateKind) {
        if (initialCreateKind != null) {
            editingRule = null
            defaultNewKind = initialCreateKind
            showEditor = true
            onInitialCreateConsumed()
        }
    }

    val categoryNames = remember(categories) { categories.associate { it.id to it.name } }
    val planNames = remember(plans) { plans.associate { it.id to it.title } }
    val habitNames = remember(habits) { habits.associate { it.id to it.name } }

    val sections = remember(rules) {
        listOf(
            "快捷动作（手动一键）" to rules.filter { it.triggerKind == RewardTriggerKind.MANUAL_ACTION },
            "待办联动（完成自动加分）" to rules.filter { it.triggerKind == RewardTriggerKind.TODO_COMPLETE },
            "习惯与规划联动" to rules.filter {
                it.triggerKind == RewardTriggerKind.HABIT_CHECKIN || it.triggerKind == RewardTriggerKind.PLAN_COMPLETE
            },
            "手机克制（次日自动结算）" to rules.filter { it.triggerKind == RewardTriggerKind.PHONE_USAGE },
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = { Text("积分规则", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    TextButton(
                        onClick = {
                            editingRule = null
                            defaultNewKind = RewardTriggerKind.MANUAL_ACTION
                            showEditor = true
                        },
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("新建规则")
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            sections.forEach { (title, list) ->
                item(key = "sec_$title") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (list.isEmpty()) {
                                Text(
                                    text = "暂无此类规则，点击右上角「新建规则」添加",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(14.dp),
                                )
                            } else {
                                Column {
                                    list.forEachIndexed { idx, rule ->
                                        if (idx > 0) {
                                            HorizontalDivider(
                                                thickness = 0.5.dp,
                                                color = MaterialTheme.colorScheme.outlineVariant,
                                                modifier = Modifier.padding(horizontal = 14.dp),
                                            )
                                        }
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    editingRule = rule
                                                    showEditor = true
                                                }
                                                .padding(horizontal = 14.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                ) {
                                                    Text(
                                                        text = rule.name,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontWeight = FontWeight.Medium,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                    Surface(
                                                        shape = RoundedCornerShape(6.dp),
                                                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                                                    ) {
                                                        Text(
                                                            text = "+${rule.points}",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontWeight = FontWeight.Bold,
                                                            color = MaterialTheme.colorScheme.primary,
                                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                                        )
                                                    }
                                                }
                                                Spacer(Modifier.height(2.dp))
                                                Text(
                                                    text = describeRule(rule, categoryNames, planNames, habitNames),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            Spacer(Modifier.width(8.dp))
                                            Switch(
                                                checked = rule.enabled,
                                                onCheckedChange = { onToggleRuleEnabled(rule.id, it) },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(20.dp)) }
        }
    }

    if (showEditor) {
        RewardRuleEditorSheet(
            editing = editingRule,
            defaultKind = defaultNewKind,
            categories = categories,
            plans = plans,
            habits = habits,
            onDismiss = { showEditor = false },
            onSave = { saved ->
                onSaveRule(saved)
                showEditor = false
            },
            onDelete = editingRule?.let { target ->
                {
                    onDeleteRule(target.id)
                    showEditor = false
                }
            },
        )
    }
}

private fun describeRule(
    rule: RewardRule,
    categoryNames: Map<String, String>,
    planNames: Map<String, String>,
    habitNames: Map<String, String>,
): String {
    val parts = mutableListOf<String>()
    when (rule.triggerKind) {
        RewardTriggerKind.MANUAL_ACTION -> parts += "手动一键加分"
        RewardTriggerKind.TODO_COMPLETE -> {
            parts += when (rule.todoScope) {
                TodoMatchScope.ANY -> "任意待办"
                TodoMatchScope.TOP_LEVEL_ONLY -> "仅主待办"
                TodoMatchScope.SUBTASK_ONLY -> "仅子任务"
                TodoMatchScope.PINNED_ONLY -> "仅置顶待办"
            }
            rule.categoryId?.let { cid -> categoryNames[cid]?.let { parts += "分类：$it" } }
            rule.planId?.let { pid -> planNames[pid]?.let { parts += "规划：$it" } }
            if (rule.keyword.isNotBlank()) parts += "关键词：${rule.keyword}"
        }
        RewardTriggerKind.HABIT_CHECKIN -> {
            val hName = rule.habitId?.let { habitNames[it] }
            parts += if (hName != null) "习惯：$hName" else "任意习惯打卡"
        }
        RewardTriggerKind.PLAN_COMPLETE -> {
            parts += when (rule.planScope) {
                PlanMatchScope.ANY -> "任意规划"
                PlanMatchScope.TOP_LEVEL_ONLY -> "仅主规划"
                PlanMatchScope.SUBPLAN_ONLY -> "仅子规划"
            }
            if (rule.keyword.isNotBlank()) parts += "关键词：${rule.keyword}"
        }
        RewardTriggerKind.PHONE_USAGE -> {
            parts += when (rule.usageMetric) {
                PhoneUsageMetric.UNLOCKS_UNDER -> "全天解锁 ≤ ${rule.maxUnlocks} 次"
                PhoneUsageMetric.SCREEN_MINUTES_UNDER -> "屏幕时长 ≤ ${formatMinutes(rule.maxScreenMinutes)}"
                PhoneUsageMetric.BOTH_UNDER -> "解锁 ≤ ${rule.maxUnlocks} 次且屏幕 ≤ ${formatMinutes(rule.maxScreenMinutes)}"
            }
            if (rule.tierGroup) parts += "同指标取最高档"
        }
    }
    rule.dailyLimit?.takeIf { it > 0 }?.let { parts += "每日限 $it 次" }
    return parts.joinToString(" · ")
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun RewardRuleEditorSheet(
    editing: RewardRule?,
    defaultKind: RewardTriggerKind,
    categories: List<Category>,
    plans: List<Plan>,
    habits: List<Habit>,
    onDismiss: () -> Unit,
    onSave: (RewardRule) -> Unit,
    onDelete: (() -> Unit)?,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var kind by remember(editing, defaultKind) { mutableStateOf(editing?.triggerKind ?: defaultKind) }
    var name by remember(editing) { mutableStateOf(editing?.name.orEmpty()) }
    var pointsText by remember(editing) { mutableStateOf((editing?.points ?: 15).toString()) }
    var dailyLimitText by remember(editing) { mutableStateOf(editing?.dailyLimit?.toString().orEmpty()) }
    var iconKey by remember(editing) { mutableStateOf(editing?.iconKey ?: "bolt") }

    // Todo filters
    var todoScope by remember(editing) { mutableStateOf(editing?.todoScope ?: TodoMatchScope.TOP_LEVEL_ONLY) }
    var categoryId by remember(editing) { mutableStateOf(editing?.categoryId) }
    var planId by remember(editing) { mutableStateOf(editing?.planId) }
    var keyword by remember(editing) { mutableStateOf(editing?.keyword.orEmpty()) }

    // Habit / Plan filters
    var habitId by remember(editing) { mutableStateOf(editing?.habitId) }
    var planScope by remember(editing) { mutableStateOf(editing?.planScope ?: PlanMatchScope.ANY) }

    // Usage filters
    var usageMetric by remember(editing) { mutableStateOf(editing?.usageMetric ?: PhoneUsageMetric.UNLOCKS_UNDER) }
    var maxUnlocksText by remember(editing) { mutableStateOf((editing?.maxUnlocks ?: 25).toString()) }
    var maxScreenText by remember(editing) { mutableStateOf((editing?.maxScreenMinutes ?: 120).toString()) }
    var tierGroup by remember(editing) { mutableStateOf(editing?.tierGroup ?: true) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (editing == null) "新建积分规则" else "编辑积分规则",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (onDelete != null) {
                    TextButton(onClick = onDelete) {
                        Icon(
                            Icons.Rounded.DeleteOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("删除", color = MaterialTheme.colorScheme.error)
                    }
                }
            }

            // Trigger kind picker
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    RewardTriggerKind.MANUAL_ACTION to "快捷动作",
                    RewardTriggerKind.TODO_COMPLETE to "完成待办",
                    RewardTriggerKind.HABIT_CHECKIN to "习惯打卡",
                    RewardTriggerKind.PLAN_COMPLETE to "完成规划",
                    RewardTriggerKind.PHONE_USAGE to "手机克制",
                ).forEach { (k, label) ->
                    FilterChip(
                        selected = kind == k,
                        onClick = { kind = k },
                        label = { Text(label) },
                    )
                }
            }

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("规则名称") },
                placeholder = {
                    Text(
                        when (kind) {
                            RewardTriggerKind.MANUAL_ACTION -> "例如：背 30 个单词"
                            RewardTriggerKind.TODO_COMPLETE -> "例如：完成英语学习待办"
                            RewardTriggerKind.HABIT_CHECKIN -> "例如：早起喝水打卡"
                            RewardTriggerKind.PLAN_COMPLETE -> "例如：完成阶段规划"
                            RewardTriggerKind.PHONE_USAGE -> "例如：全天解锁 ≤ 20 次"
                        },
                    )
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = pointsText,
                    onValueChange = { s -> pointsText = s.filter { it.isDigit() }.take(4) },
                    label = { Text("加分 (+)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
                if (kind != RewardTriggerKind.PHONE_USAGE) {
                    OutlinedTextField(
                        value = dailyLimitText,
                        onValueChange = { s -> dailyLimitText = s.filter { it.isDigit() }.take(2) },
                        label = { Text("每日上限(空=不限)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // Quick point presets
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(5, 10, 15, 20, 30, 50).forEach { preset ->
                    val selected = pointsText.toIntOrNull() == preset
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { pointsText = preset.toString() },
                    ) {
                        Text(
                            text = "+$preset",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                        )
                    }
                }
            }

            // Context-specific dynamic rule controls
            when (kind) {
                RewardTriggerKind.MANUAL_ACTION -> {
                    Text("按钮图标", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            "study" to "学习",
                            "bolt" to "启动",
                            "fitness" to "运动",
                            "phone" to "放下手机",
                            "star" to "专注",
                            "spark" to "通用",
                        ).forEach { (k, label) ->
                            FilterChip(
                                selected = iconKey == k,
                                onClick = { iconKey = k },
                                label = { Text(label) },
                            )
                        }
                    }
                }

                RewardTriggerKind.TODO_COMPLETE -> {
                    Text("适用待办范围", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            TodoMatchScope.ANY to "任意待办",
                            TodoMatchScope.TOP_LEVEL_ONLY to "仅主待办",
                            TodoMatchScope.PINNED_ONLY to "仅置顶",
                            TodoMatchScope.SUBTASK_ONLY to "仅子任务",
                        ).forEach { (sc, label) ->
                            FilterChip(
                                selected = todoScope == sc,
                                onClick = { todoScope = sc },
                                label = { Text(label) },
                            )
                        }
                    }

                    if (categories.isNotEmpty()) {
                        Text("限定分类（可选）", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = categoryId == null,
                                onClick = { categoryId = null },
                                label = { Text("不限分类") },
                            )
                            categories.forEach { cat ->
                                FilterChip(
                                    selected = categoryId == cat.id,
                                    onClick = { categoryId = cat.id },
                                    label = { Text(cat.name) },
                                )
                            }
                        }
                    }

                    val topPlans = remember(plans) { plans.filter { it.parentId == null && !it.isCompleted() } }
                    if (topPlans.isNotEmpty()) {
                        Text("限定关联规划（可选）", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = planId == null,
                                onClick = { planId = null },
                                label = { Text("不限规划") },
                            )
                            topPlans.forEach { p ->
                                FilterChip(
                                    selected = planId == p.id,
                                    onClick = { planId = p.id },
                                    label = { Text(p.title.take(12)) },
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = keyword,
                        onValueChange = { keyword = it },
                        label = { Text("标题关键词（可选，逗号分隔）") },
                        placeholder = { Text("例如：学习,阅读,背单词") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                RewardTriggerKind.HABIT_CHECKIN -> {
                    Text("限定习惯（可选）", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = habitId == null,
                            onClick = { habitId = null },
                            label = { Text("任意习惯") },
                        )
                        habits.filter { !it.archived }.forEach { h ->
                            FilterChip(
                                selected = habitId == h.id,
                                onClick = { habitId = h.id },
                                label = { Text(h.name.take(12)) },
                            )
                        }
                    }
                }

                RewardTriggerKind.PLAN_COMPLETE -> {
                    Text("适用规划范围", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            PlanMatchScope.ANY to "任意规划",
                            PlanMatchScope.TOP_LEVEL_ONLY to "仅主规划",
                            PlanMatchScope.SUBPLAN_ONLY to "仅子规划",
                        ).forEach { (sc, label) ->
                            FilterChip(
                                selected = planScope == sc,
                                onClick = { planScope = sc },
                                label = { Text(label) },
                            )
                        }
                    }
                    OutlinedTextField(
                        value = keyword,
                        onValueChange = { keyword = it },
                        label = { Text("规划标题关键词（可选）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                RewardTriggerKind.PHONE_USAGE -> {
                    Text("克制指标", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            PhoneUsageMetric.UNLOCKS_UNDER to "解锁次数上限",
                            PhoneUsageMetric.SCREEN_MINUTES_UNDER to "屏幕时长上限",
                            PhoneUsageMetric.BOTH_UNDER to "双重达标",
                        ).forEach { (m, label) ->
                            FilterChip(
                                selected = usageMetric == m,
                                onClick = { usageMetric = m },
                                label = { Text(label) },
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (usageMetric != PhoneUsageMetric.SCREEN_MINUTES_UNDER) {
                            OutlinedTextField(
                                value = maxUnlocksText,
                                onValueChange = { s -> maxUnlocksText = s.filter { it.isDigit() }.take(3) },
                                label = { Text("解锁 ≤ (次)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (usageMetric != PhoneUsageMetric.UNLOCKS_UNDER) {
                            OutlinedTextField(
                                value = maxScreenText,
                                onValueChange = { s -> maxScreenText = s.filter { it.isDigit() }.take(4) },
                                label = { Text("总时长 ≤ (分钟)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("同指标阶梯只取最高档", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(
                                "开启后如同时满足 ≤25 次和 ≤40 次，只发最高一档，不重复叠加",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = tierGroup, onCheckedChange = { tierGroup = it })
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("取消")
                }
                val parsedPoints = pointsText.toIntOrNull() ?: 0
                Button(
                    enabled = name.isNotBlank() && parsedPoints > 0,
                    onClick = {
                        val base = editing ?: RewardRule(
                            id = "",
                            name = name.trim(),
                            points = parsedPoints,
                            triggerKind = kind,
                        )
                        onSave(
                            base.copy(
                                name = name.trim(),
                                points = parsedPoints,
                                triggerKind = kind,
                                dailyLimit = if (kind == RewardTriggerKind.PHONE_USAGE) null else dailyLimitText.toIntOrNull(),
                                iconKey = iconKey,
                                todoScope = todoScope,
                                categoryId = categoryId,
                                planId = planId,
                                keyword = keyword.trim(),
                                habitId = habitId,
                                planScope = planScope,
                                usageMetric = usageMetric,
                                maxUnlocks = (maxUnlocksText.toIntOrNull() ?: 25).coerceAtLeast(1),
                                maxScreenMinutes = (maxScreenText.toIntOrNull() ?: 120).coerceAtLeast(5),
                                tierGroup = tierGroup,
                            ),
                        )
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("保存规则")
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

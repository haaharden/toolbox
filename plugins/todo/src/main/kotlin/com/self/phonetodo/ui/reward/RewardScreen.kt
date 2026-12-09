package com.self.phonetodo.ui.reward

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Coffee
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Fastfood
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.self.phonetodo.model.RewardData
import com.self.phonetodo.model.RewardItem
import com.self.phonetodo.model.RewardRule
import com.self.phonetodo.model.RewardTriggerKind
import com.self.phonetodo.ui.components.EditorSheetContainer
import com.self.phonetodo.ui.components.EditorSheetController
import com.self.phonetodo.ui.components.LocalEditorDraftFlushRegistry
import com.self.phonetodo.ui.components.TodoHaptics

@Composable
fun RewardScreen(
    rewardData: RewardData,
    todayKey: String,
    onRevoke: (String) -> Unit,
    onTriggerManualRule: (RewardRule) -> Unit,
    onRedeemReward: (RewardItem) -> Unit,
    onOpenRewardEditor: (RewardItem?) -> Unit,
    onOpenRules: () -> Unit,
    onOpenAddManualRule: () -> Unit,
    onOpenLedger: () -> Unit,
) {
    val balance = rewardData.availableBalance()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { Text("$balance 分", style = MaterialTheme.typography.headlineLarge) }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("手动记分", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = onOpenAddManualRule) { Text("添加动作") }
                TextButton(onClick = onOpenRules) { Text("管理") }
            }
        }
        rewardData
            .enabledRules()
            .filter { it.triggerKind == RewardTriggerKind.MANUAL_ACTION }
            .forEach { rule ->
                item(key = "rule:" + rule.id) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(rule.name, Modifier.weight(1f))
                        TextButton(onClick = { onTriggerManualRule(rule) }) {
                            Text((if (rule.points > 0) "+" else "") + rule.points + " 分")
                        }
                    }
                }
            }
        item {
            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("兑换奖励", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { onOpenRewardEditor(null) }) { Text("添加奖励") }
            }
        }
        rewardData.activeRewards().forEach { reward ->
            item(key = "reward:" + reward.id) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = { onOpenRewardEditor(reward) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(reward.name)
                    }
                    TextButton(
                        enabled = balance >= reward.cost,
                        onClick = { onRedeemReward(reward) },
                    ) {
                        Text("${reward.cost} 分兑换")
                    }
                }
            }
        }
        item {
            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("积分明细", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = onOpenLedger) { Text("全部 / 记一笔") }
            }
        }
        rewardData.activeLedger().take(20).forEach { entry ->
            item(key = "entry:" + entry.id) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(entry.title)
                        Text(
                            if (entry.dayKey == todayKey) "今天" else entry.dayKey,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                    Text(entry.pointsDelta.toString())
                    TextButton(onClick = { onRevoke(entry.id) }) { Text("撤销") }
                }
            }
        }
    }
}

@Composable
fun RewardItemEditorSheet(
    editing: RewardItem?,
    onDismiss: () -> Unit,
    onSave: (initial: RewardItem?, draft: RewardItem, autoSaved: Boolean) -> Unit,
    onDelete: (() -> Unit)?,
) {
    val view = LocalView.current
    val initial = remember(editing?.id) { editing }
    var name by remember(editing?.id) { mutableStateOf(editing?.name.orEmpty()) }
    var costText by remember(editing?.id) { mutableStateOf((editing?.cost ?: 50).toString()) }
    var note by remember(editing?.id) { mutableStateOf(editing?.note.orEmpty()) }
    var iconKey by remember(editing?.id) { mutableStateOf(editing?.iconKey ?: "gift") }
    var draftResolved by remember(editing?.id) { mutableStateOf(false) }

    val iconChoices = remember {
        listOf(
            "gift" to "礼物",
            "video" to "视频",
            "coffee" to "饮品",
            "food" to "美食",
            "game" to "游戏",
            "star" to "特别",
        )
    }

    fun buildItemOrNull(): RewardItem? {
        val trimmedName = name.trim()
        val parsedCost = costText.toIntOrNull() ?: 0
        if (trimmedName.isEmpty() || parsedCost <= 0) return null
        val base = initial ?: RewardItem(id = "", name = trimmedName, cost = parsedCost)
        return base.copy(
            name = trimmedName,
            cost = parsedCost,
            note = note.trim(),
            iconKey = iconKey,
        )
    }

    fun hasChanges(): Boolean {
        val current = initial ?: return name.trim().isNotEmpty()
        return name.trim() != current.name.trim() ||
            (costText.toIntOrNull() ?: 0) != current.cost ||
            note.trim() != current.note.trim() ||
            iconKey != current.iconKey
    }

    fun flushPendingDraft() {
        if (draftResolved) return
        draftResolved = true
        val item = buildItemOrNull()
        if (item != null && (editing == null || hasChanges())) {
            onSave(initial, item, true)
        }
    }

    fun autoSaveAndClose(controller: EditorSheetController) {
        if (controller.isClosing) return
        flushPendingDraft()
        controller.closeWithAnimation(onDismiss)
    }

    val flushRegistry = LocalEditorDraftFlushRegistry.current
    val flushKey = remember(editing?.id) { Any() }
    val latestFlush by rememberUpdatedState(::flushPendingDraft)
    DisposableEffect(flushRegistry, flushKey) {
        flushRegistry?.register(flushKey) { latestFlush() }
        onDispose { flushRegistry?.unregister(flushKey) }
    }

    EditorSheetContainer(
        topInsetPadding = 96.dp,
        initialHeightDp = 500.dp,
        surfaceModifier = Modifier.imePadding(),
        onAutoSaveAndClose = { controller -> autoSaveAndClose(controller) },
        headerContent = { controller ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 12.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (editing == null) "新建奖励项" else "编辑奖励项",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = {
                        draftResolved = true
                        controller.closeWithAnimation(onDismiss)
                    },
                ) {
                    Text("取消", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (onDelete != null) {
                    TextButton(
                        onClick = {
                            draftResolved = true
                            TodoHaptics.tap(view)
                            controller.closeWithAnimation(onDelete)
                        },
                    ) {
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
        },
        bodyContent = { controller ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(top = 4.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("奖励名称") },
                    placeholder = { Text("例如：心安理得看一集剧") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = costText,
                    onValueChange = { s -> costText = s.filter { it.isDigit() }.take(5) },
                    label = { Text("所需积分") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(20, 30, 50, 80, 120, 200).forEach { preset ->
                        val selected = costText.toIntOrNull() == preset
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(
                                width = 0.5.dp,
                                color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f) else MaterialTheme.colorScheme.outlineVariant,
                            ),
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    TodoHaptics.tick(view)
                                    costText = preset.toString()
                                },
                        ) {
                            Text(
                                text = "$preset",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("备注（可选）") },
                    placeholder = { Text("例如：不带愧疚感地享受") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    iconChoices.forEach { (key, label) ->
                        val selected = iconKey == key
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            border = if (selected) BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)) else BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    TodoHaptics.tick(view)
                                    iconKey = key
                                },
                        ) {
                            Column(
                                modifier = Modifier.padding(vertical = 7.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Icon(
                                    imageVector = rewardIconFor(key),
                                    contentDescription = label,
                                    tint = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                val parsedCost = costText.toIntOrNull() ?: 0
                Button(
                    enabled = name.isNotBlank() && parsedCost > 0 && !controller.isClosing,
                    onClick = {
                        val item = buildItemOrNull() ?: return@Button
                        draftResolved = true
                        TodoHaptics.confirm(view)
                        if (initial == null || hasChanges()) onSave(initial, item, false)
                        controller.closeWithAnimation(onDismiss)
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                ) {
                    Text(if (editing == null) "添加奖励" else "保存", fontWeight = FontWeight.SemiBold)
                }
            }
        },
    )
}

internal fun rewardIconFor(key: String): ImageVector = when (key.trim().lowercase()) {
    "study", "book" -> Icons.AutoMirrored.Rounded.MenuBook
    "fitness", "sport" -> Icons.Rounded.FitnessCenter
    "phone" -> Icons.Rounded.PhoneAndroid
    "timer" -> Icons.Rounded.Timer
    "check" -> Icons.Rounded.CheckCircle
    "star" -> Icons.Rounded.Star
    "flame", "habit" -> Icons.Rounded.LocalFireDepartment
    "flag" -> Icons.Rounded.Flag
    "trophy" -> Icons.Rounded.EmojiEvents
    "video" -> Icons.Rounded.PlayCircleOutline
    "coffee" -> Icons.Rounded.Coffee
    "food" -> Icons.Rounded.Fastfood
    "game" -> Icons.Rounded.SportsEsports
    "spark" -> Icons.Rounded.AutoAwesome
    "gift" -> Icons.Rounded.CardGiftcard
    else -> Icons.Rounded.Bolt
}

internal fun formatMinutes(minutes: Int): String {
    val safe = minutes.coerceAtLeast(0)
    val h = safe / 60
    val m = safe % 60
    return when {
        h == 0 -> "${m}分"
        m == 0 -> "${h}小时"
        else -> "${h}h${m}m"
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

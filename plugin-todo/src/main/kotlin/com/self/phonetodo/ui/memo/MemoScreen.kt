package com.self.phonetodo.ui.memo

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.self.phonetodo.domain.MemoTidyStatus
import com.self.phonetodo.domain.PlannerEngine
import com.self.phonetodo.model.Memo
import com.self.phonetodo.model.Plan
import com.self.phonetodo.model.PlanStatus
import com.self.phonetodo.ui.components.TodoHaptics
import com.self.phonetodo.ui.components.TodoMotion

@Composable
fun MemoScreen(
    activeMemos: List<Memo>,
    archivedMemos: List<Memo>,
    activePlans: List<Plan> = emptyList(),
    tidyStatus: MemoTidyStatus,
    nowMillis: Long,
    onAddMemo: (String) -> Unit,
    onUpdateMemo: (String, String) -> Unit,
    onArchiveMemo: (Memo) -> Unit,
    onUnarchiveMemo: (String) -> Unit,
    onArchiveAll: () -> Unit,
    onConvertToTodo: (Memo) -> Unit,
    onConvertToNewPlan: (Memo) -> Unit = {},
    onAppendToPlanNote: (Memo, String) -> Unit = { _, _ -> },
    onDeleteMemo: (Memo) -> Unit,
    onClearArchived: () -> Unit,
    onSnoozeToday: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val view = LocalView.current
    val focusManager = LocalFocusManager.current
    var draft by remember { mutableStateOf("") }
    var showArchived by remember { mutableStateOf(false) }
    var editingMemo by remember { mutableStateOf<Memo?>(null) }
    var editingText by remember { mutableStateOf("") }
    var promotingMemo by remember { mutableStateOf<Memo?>(null) }
    var confirmArchiveAll by remember { mutableStateOf(false) }
    var confirmClearArchived by remember { mutableStateOf(false) }

    val sortedActive = remember(activeMemos) { activeMemos.sortedByDescending { it.createdAt } }
    val sortedArchived = remember(archivedMemos) {
        archivedMemos.sortedByDescending { it.archivedAt ?: it.updatedAt }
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
            // 1. Always-ready zero-friction quick memo capture
            item(key = "memo_capture") {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = draft,
                            onValueChange = { if (it.length <= 2000) draft = it },
                            placeholder = { Text("随手记一句碎碎念…（不进待办，随时收纳）") },
                            minLines = 2,
                            maxLines = 5,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "未收纳 ${tidyStatus.activeCount} / ${tidyStatus.threshold} 条",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (tidyStatus.needsTidy) {
                                    MaterialTheme.colorScheme.secondary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.weight(1f),
                            )
                            Button(
                                onClick = {
                                    val clean = draft.trim()
                                    if (clean.isNotEmpty()) {
                                        TodoHaptics.confirm(view)
                                        onAddMemo(clean)
                                        draft = ""
                                        focusManager.clearFocus()
                                    }
                                },
                                enabled = draft.isNotBlank(),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            ) {
                                Text("记下", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            // 2. Clear Tidy Reminder Banner when threshold or max-days exceeded
            if (tidyStatus.needsTidy && !tidyStatus.snoozedToday) {
                item(key = "memo_tidy_banner") {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.42f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = tidyStatus.bannerTitle,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.secondary,
                            )
                            Text(
                                text = tidyStatus.bannerSubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                ActionChip(
                                    label = "全部收纳",
                                    primary = true,
                                    onClick = { confirmArchiveAll = true },
                                )
                                ActionChip(
                                    label = "今天先不理",
                                    primary = false,
                                    onClick = {
                                        TodoHaptics.tick(view)
                                        onSnoozeToday()
                                    },
                                )
                                ActionChip(
                                    label = "调阈值",
                                    primary = false,
                                    onClick = {
                                        TodoHaptics.tick(view)
                                        onOpenSettings()
                                    },
                                )
                            }
                        }
                    }
                }
            }

            // 3. Active Memo Stream (no checkboxes, clean readable cards + explicit Chinese actions)
            if (sortedActive.isEmpty()) {
                item(key = "memo_empty") {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(22.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text("还没有未收纳的碎碎念", style = MaterialTheme.typography.titleMedium)
                            val daysHint = if (tidyStatus.maxDays > 0) "或满 ${tidyStatus.maxDays} 天" else ""
                            Text(
                                text = "把脑子里的灵感、吐槽或临时备忘记在上面；攒满 ${tidyStatus.threshold} 条${daysHint}会自动提醒你收纳。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                items(sortedActive, key = { it.id }) { memo ->
                    MemoCard(
                        memo = memo,
                        archived = false,
                        nowMillis = nowMillis,
                        onEdit = {
                            editingMemo = memo
                            editingText = memo.content
                        },
                        onArchive = {
                            TodoHaptics.tick(view)
                            onArchiveMemo(memo)
                        },
                        onConvertToTodo = {
                            TodoHaptics.confirm(view)
                            onConvertToTodo(memo)
                        },
                        onConvertToPlan = {
                            TodoHaptics.tick(view)
                            val openPlans = activePlans.filter { it.status == PlanStatus.ACTIVE || it.status == PlanStatus.IDEA }
                            if (openPlans.isEmpty()) {
                                onConvertToNewPlan(memo)
                            } else {
                                promotingMemo = memo
                            }
                        },
                        onRestore = {},
                        onDelete = {
                            TodoHaptics.tick(view)
                            onDeleteMemo(memo)
                        },
                    )
                }
            }

            // 4. Collapsible Archived Memos Drawer
            if (sortedArchived.isNotEmpty()) {
                item(key = "memo_archived_header") {
                    Column(
                        modifier = Modifier.animateContentSize(animationSpec = TodoMotion.SpringSizeSmooth),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    TodoHaptics.tick(view)
                                    showArchived = !showArchived
                                }
                                .padding(horizontal = 4.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "已收纳归档  ${sortedArchived.size}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            if (showArchived) {
                                TextButton(
                                    onClick = { confirmClearArchived = true },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                ) {
                                    Text("清空已收纳", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
                                }
                            }
                            Icon(
                                imageVector = if (showArchived) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }

                        if (showArchived) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                sortedArchived.take(80).forEach { m ->
                                    MemoCard(
                                        memo = m,
                                        archived = true,
                                        nowMillis = nowMillis,
                                        onEdit = {},
                                        onArchive = {},
                                        onConvertToTodo = {},
                                        onConvertToPlan = {},
                                        onRestore = {
                                            TodoHaptics.tick(view)
                                            onUnarchiveMemo(m.id)
                                        },
                                        onDelete = {
                                            TodoHaptics.tick(view)
                                            onDeleteMemo(m)
                                        },
                                    )
                                }
                            }
                        }
                    }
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

    // Edit memo dialog
    val editTarget = editingMemo
    if (editTarget != null) {
        AlertDialog(
            onDismissRequest = { editingMemo = null },
            title = { Text("编辑碎碎念") },
            text = {
                OutlinedTextField(
                    value = editingText,
                    onValueChange = { if (it.length <= 2000) editingText = it },
                    minLines = 3,
                    maxLines = 8,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onUpdateMemo(editTarget.id, editingText)
                        editingMemo = null
                    },
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { editingMemo = null }) { Text("取消") }
            },
        )
    }

    if (confirmArchiveAll) {
        AlertDialog(
            onDismissRequest = { confirmArchiveAll = false },
            title = { Text("全部收纳归档？") },
            text = { Text("当前 ${sortedActive.size} 条未收纳碎碎念会移入底部「已收纳归档」，随时可以翻看或恢复。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmArchiveAll = false
                        onArchiveAll()
                    },
                ) { Text("全部收纳") }
            },
            dismissButton = {
                TextButton(onClick = { confirmArchiveAll = false }) { Text("取消") }
            },
        )
    }

    if (confirmClearArchived) {
        AlertDialog(
            onDismissRequest = { confirmClearArchived = false },
            title = { Text("清空已收纳？") },
            text = { Text("将删除 ${sortedArchived.size} 条已收纳的碎碎念。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClearArchived = false
                        onClearArchived()
                    },
                ) { Text("清空", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearArchived = false }) { Text("取消") }
            },
        )
    }

    val promoTarget = promotingMemo
    if (promoTarget != null) {
        val selectablePlans = activePlans.filter { it.status == PlanStatus.ACTIVE || it.status == PlanStatus.IDEA }
        AlertDialog(
            onDismissRequest = { promotingMemo = null },
            title = { Text("转为规划") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                TodoHaptics.confirm(view)
                                onConvertToNewPlan(promoTarget)
                                promotingMemo = null
                            },
                    ) {
                        Text(
                            text = "+ 升格为一条新规划",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        )
                    }
                    if (selectablePlans.isNotEmpty()) {
                        Text(
                            text = "或追加到已有规划的思路笔记：",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        selectablePlans.take(8).forEach { plan ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        TodoHaptics.confirm(view)
                                        onAppendToPlanNote(promoTarget, plan.id)
                                        promotingMemo = null
                                    },
                            ) {
                                Text(
                                    text = plan.title,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { promotingMemo = null }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun MemoCard(
    memo: Memo,
    archived: Boolean,
    nowMillis: Long,
    onEdit: () -> Unit,
    onArchive: () -> Unit,
    onConvertToTodo: () -> Unit,
    onConvertToPlan: () -> Unit,
    onRestore: () -> Unit,
    onDelete: () -> Unit,
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (archived) MaterialTheme.colorScheme.surface.copy(alpha = 0.68f) else MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = if (!isDark && !archived) 1.dp else 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (!archived) Modifier.clickable(onClick = onEdit) else Modifier),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 15.dp, vertical = 13.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = memo.content,
                style = MaterialTheme.typography.bodyLarge,
                color = if (archived) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )

            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val timeText = if (archived && memo.archivedAt != null) {
                    "收纳于 ${PlannerEngine.formatMemoTime(memo.archivedAt, nowMillis)}"
                } else {
                    PlannerEngine.formatMemoTime(memo.createdAt, nowMillis)
                }
                Text(
                    text = timeText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )

                if (!archived) {
                    ActionChip(label = "收纳", primary = true, onClick = onArchive)
                    ActionChip(label = "转待办", primary = false, onClick = onConvertToTodo)
                    ActionChip(label = "转规划", primary = false, onClick = onConvertToPlan)
                    ActionChip(label = "删除", primary = false, danger = true, onClick = onDelete)
                } else {
                    ActionChip(label = "恢复", primary = false, onClick = onRestore)
                    ActionChip(label = "删除", primary = false, danger = true, onClick = onDelete)
                }
            }
        }
    }
}

@Composable
private fun ActionChip(
    label: String,
    primary: Boolean,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val bg = when {
        primary -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
    }
    val fg = when {
        primary -> MaterialTheme.colorScheme.primary
        danger -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = bg,
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (primary) FontWeight.SemiBold else FontWeight.Medium,
            color = fg,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
        )
    }
}

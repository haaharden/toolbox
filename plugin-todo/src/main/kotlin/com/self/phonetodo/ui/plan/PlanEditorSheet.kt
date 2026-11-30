package com.self.phonetodo.ui.plan

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.self.phonetodo.domain.PlannerEngine
import com.self.phonetodo.model.Plan
import com.self.phonetodo.model.PlanHorizonType
import com.self.phonetodo.ui.components.TodoHaptics

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlanEditorSheet(
    editingPlan: Plan?,
    subPlans: List<Plan> = emptyList(),
    todayKey: String,
    onToggleSubPlan: ((String) -> Unit)? = null,
    onAddSubPlan: ((String) -> Unit)? = null,
    onDeleteSubPlan: ((String) -> Unit)? = null,
    onSendToTodayTodo: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    onSave: (
        title: String,
        note: String,
        horizonType: PlanHorizonType,
        periodKey: String?,
        pinned: Boolean,
    ) -> Unit,
) {
    val view = LocalView.current
    val isSubPlan = editingPlan?.parentId != null

    var title by remember(editingPlan?.id) { mutableStateOf(editingPlan?.title.orEmpty()) }
    var note by remember(editingPlan?.id) { mutableStateOf(editingPlan?.note.orEmpty()) }
    var horizonType by remember(editingPlan?.id) { mutableStateOf(editingPlan?.horizonType ?: PlanHorizonType.OPEN) }
    var periodKey by remember(editingPlan?.id) { mutableStateOf(editingPlan?.periodKey) }
    var pinned by remember(editingPlan?.id) { mutableStateOf(editingPlan?.pinned ?: false) }
    var newSubDraft by remember(editingPlan?.id) { mutableStateOf("") }

    fun dismissAutoSave() {
        val clean = title.trim()
        val hasChanges = editingPlan == null ||
            clean != editingPlan.title.trim() ||
            note.trim() != editingPlan.note.trim() ||
            horizonType != editingPlan.horizonType ||
            periodKey != editingPlan.periodKey ||
            pinned != editingPlan.pinned
        if (clean.isNotEmpty() && hasChanges) {
            onSave(clean, note.trim(), horizonType, periodKey, pinned)
        } else {
            onDismiss()
        }
    }

    BackHandler { dismissAutoSave() }

    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.44f))
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { dismissAutoSave() })
                },
        )

        Surface(
            shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            shadowElevation = 16.dp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .statusBarsPadding()
                .padding(top = 84.dp)
                .fillMaxWidth()
                .imePadding()
                .pointerInput(Unit) {
                    detectTapGestures { /* absorb inside sheet */ }
                },
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp, bottom = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .width(36.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.32f)),
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 12.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = when {
                            editingPlan == null -> "新建规划"
                            isSubPlan -> "编辑子规划"
                            else -> "编辑规划"
                        },
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onDismiss) {
                        Text("取消", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (onDelete != null) {
                        TextButton(onClick = onDelete) {
                            Text("删除", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp)
                        .navigationBarsPadding()
                        .padding(top = 4.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { if (it.length <= 160) title = it },
                        placeholder = { Text("输入规划…") },
                        minLines = 1,
                        maxLines = 4,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    OutlinedTextField(
                        value = note,
                        onValueChange = { if (it.length <= 4000) note = it },
                        placeholder = { Text("备注") },
                        minLines = 2,
                        maxLines = 6,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    // Sub-plans card (when editing an existing top-level plan)
                    if (editingPlan != null && !isSubPlan && onAddSubPlan != null) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
                            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "子规划",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (subPlans.isNotEmpty()) {
                                        Text(
                                            text = "${subPlans.count { it.isCompleted() }}/${subPlans.size}",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }

                                subPlans.forEach { sub ->
                                    val subDone = sub.isCompleted()
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(18.dp)
                                                .clip(RoundedCornerShape(5.dp))
                                                .background(if (subDone) MaterialTheme.colorScheme.primary else Color.Transparent)
                                                .border(
                                                    1.5.dp,
                                                    if (subDone) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                                    RoundedCornerShape(5.dp),
                                                )
                                                .clickable { onToggleSubPlan?.invoke(sub.id) },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (subDone) {
                                                Icon(Icons.Rounded.Check, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(12.dp))
                                            }
                                        }
                                        Text(
                                            text = sub.title,
                                            style = MaterialTheme.typography.bodySmall,
                                            textDecoration = if (subDone) TextDecoration.LineThrough else TextDecoration.None,
                                            color = if (subDone) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (onDeleteSubPlan != null) {
                                            IconButton(
                                                onClick = { onDeleteSubPlan(sub.id) },
                                                modifier = Modifier.size(24.dp),
                                            ) {
                                                Icon(Icons.Rounded.Close, contentDescription = "删除子规划", modifier = Modifier.size(14.dp))
                                            }
                                        }
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    OutlinedTextField(
                                        value = newSubDraft,
                                        onValueChange = { newSubDraft = it },
                                        placeholder = { Text("添加子规划…") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(
                                        onClick = {
                                            val clean = newSubDraft.trim()
                                            if (clean.isNotEmpty()) {
                                                onAddSubPlan(clean)
                                                newSubDraft = ""
                                            }
                                        },
                                        enabled = newSubDraft.isNotBlank(),
                                    ) {
                                        Text("添加")
                                    }
                                }
                            }
                        }
                    }

                    // Optional period & pin (top-level plans only)
                    if (!isSubPlan) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
                            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text("周期", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    listOf(
                                        PlanHorizonType.OPEN to "不限",
                                        PlanHorizonType.MONTH to "月",
                                        PlanHorizonType.QUARTER to "季",
                                        PlanHorizonType.YEAR to "年",
                                        PlanHorizonType.CUSTOM to "截止日",
                                    ).forEach { (ht, label) ->
                                        FilterChip(
                                            selected = horizonType == ht,
                                            onClick = {
                                                TodoHaptics.tick(view)
                                                horizonType = ht
                                                periodKey = PlannerEngine.defaultPeriodKeyForHorizon(ht, todayKey)
                                            },
                                            label = { Text(label) },
                                        )
                                    }
                                }

                                if (horizonType != PlanHorizonType.OPEN) {
                                    val effectiveKey = periodKey ?: PlannerEngine.defaultPeriodKeyForHorizon(horizonType, todayKey)
                                    val displayLabel = PlannerEngine.formatPlanPeriodLabel(horizonType, effectiveKey, todayKey)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        IconButton(
                                            onClick = {
                                                TodoHaptics.tick(view)
                                                periodKey = PlannerEngine.shiftPlanPeriodKey(horizonType, effectiveKey, -1, todayKey)
                                            },
                                            modifier = Modifier.size(30.dp),
                                        ) {
                                            Icon(Icons.Rounded.ChevronLeft, contentDescription = "上一周期", modifier = Modifier.size(18.dp))
                                        }
                                        Text(
                                            text = if (horizonType == PlanHorizonType.CUSTOM && !effectiveKey.isNullOrBlank()) {
                                                "$displayLabel · $effectiveKey"
                                            } else {
                                                displayLabel
                                            },
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.weight(1f),
                                        )
                                        IconButton(
                                            onClick = {
                                                TodoHaptics.tick(view)
                                                periodKey = PlannerEngine.shiftPlanPeriodKey(horizonType, effectiveKey, 1, todayKey)
                                            },
                                            modifier = Modifier.size(30.dp),
                                        ) {
                                            Icon(Icons.Rounded.ChevronRight, contentDescription = "下一周期", modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                        }

                        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            FilterChip(
                                selected = pinned,
                                onClick = {
                                    TodoHaptics.tick(view)
                                    pinned = !pinned
                                },
                                label = { Text("置顶") },
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (onSendToTodayTodo != null && editingPlan != null && !editingPlan.isCompleted()) {
                            OutlinedButton(
                                onClick = {
                                    TodoHaptics.confirm(view)
                                    onSendToTodayTodo()
                                },
                                modifier = Modifier.height(50.dp),
                                shape = RoundedCornerShape(14.dp),
                            ) {
                                Text("发到今日待办")
                            }
                        }
                        Button(
                            onClick = {
                                val cleanTitle = title.trim()
                                if (cleanTitle.isNotEmpty()) {
                                    TodoHaptics.confirm(view)
                                    onSave(cleanTitle, note.trim(), horizonType, periodKey, pinned)
                                }
                            },
                            enabled = title.isNotBlank(),
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Text(
                                text = if (editingPlan == null) "添加规划" else "保存",
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }
    }
}

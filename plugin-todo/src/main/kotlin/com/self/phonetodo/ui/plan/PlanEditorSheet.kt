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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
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
import androidx.compose.ui.unit.dp
import com.self.phonetodo.domain.PlannerEngine
import com.self.phonetodo.model.Plan
import com.self.phonetodo.model.PlanHorizonType
import com.self.phonetodo.model.PlanStatus
import com.self.phonetodo.ui.components.TodoHaptics

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlanEditorSheet(
    editingPlan: Plan?,
    todayKey: String,
    onDismiss: () -> Unit,
    onSave: (
        title: String,
        note: String,
        status: PlanStatus,
        horizonType: PlanHorizonType,
        periodKey: String?,
        color: String,
        pinned: Boolean,
    ) -> Unit,
) {
    val view = LocalView.current
    BackHandler { onDismiss() }

    var title by remember(editingPlan?.id) { mutableStateOf(editingPlan?.title.orEmpty()) }
    var note by remember(editingPlan?.id) { mutableStateOf(editingPlan?.note.orEmpty()) }
    var status by remember(editingPlan?.id) { mutableStateOf(editingPlan?.status ?: PlanStatus.ACTIVE) }
    var horizonType by remember(editingPlan?.id) { mutableStateOf(editingPlan?.horizonType ?: PlanHorizonType.OPEN) }
    var periodKey by remember(editingPlan?.id) { mutableStateOf(editingPlan?.periodKey) }
    var colorKey by remember(editingPlan?.id) { mutableStateOf(editingPlan?.color ?: "pine") }
    var pinned by remember(editingPlan?.id) { mutableStateOf(editingPlan?.pinned ?: false) }

    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.44f))
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { onDismiss() })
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
                .padding(top = 64.dp)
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
                        text = if (editingPlan == null) "新建规划" else "编辑规划",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onDismiss) {
                        Text("取消", color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                        onValueChange = { if (it.length <= 120) title = it },
                        placeholder = { Text("例如：完成 Toolbox 重构、减脂到 65kg、Q4 读完 4 本书") },
                        label = { Text("规划名称") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    OutlinedTextField(
                        value = note,
                        onValueChange = { if (it.length <= 4000) note = it },
                        placeholder = { Text("为什么做这件事？达成标准或初步思路（选填）") },
                        label = { Text("思路与说明") },
                        minLines = 3,
                        maxLines = 6,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    // Status selector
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
                            Text("状态", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                listOf(
                                    PlanStatus.ACTIVE to "进行中",
                                    PlanStatus.IDEA to "构想中",
                                    PlanStatus.COMPLETED to "已完成",
                                    PlanStatus.ARCHIVED to "已归档",
                                ).forEach { (st, label) ->
                                    FilterChip(
                                        selected = status == st,
                                        onClick = {
                                            TodoHaptics.tick(view)
                                            status = st
                                        },
                                        label = { Text(label) },
                                    )
                                }
                            }
                        }
                    }

                    // Horizon selector (optional target timeframe, completely decoupled from todo list roll-up)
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
                            Text("目标周期（选填）", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                listOf(
                                    PlanHorizonType.OPEN to "长期不限",
                                    PlanHorizonType.MONTH to "月度",
                                    PlanHorizonType.QUARTER to "季度",
                                    PlanHorizonType.YEAR to "年度",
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
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                    ) {
                                        Text(
                                            text = displayLabel,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            textAlign = TextAlign.Center,
                                        )
                                        if (horizonType == PlanHorizonType.CUSTOM && !effectiveKey.isNullOrBlank()) {
                                            Text(
                                                text = "$effectiveKey（每次调整 ±7 天）",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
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

                    // Theme color + Pin
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        PLAN_COLOR_CHOICES.forEach { (key, col) ->
                            val selected = colorKey == key
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(col)
                                    .then(
                                        if (selected) {
                                            Modifier.border(2.5.dp, MaterialTheme.colorScheme.onBackground, CircleShape)
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .clickable {
                                        TodoHaptics.tick(view)
                                        colorKey = key
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (selected) {
                                    Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp))
                                }
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        FilterChip(
                            selected = pinned,
                            onClick = {
                                TodoHaptics.tick(view)
                                pinned = !pinned
                            },
                            label = { Text("置顶") },
                        )
                    }

                    Button(
                        onClick = {
                            val cleanTitle = title.trim()
                            if (cleanTitle.isNotEmpty()) {
                                TodoHaptics.confirm(view)
                                onSave(cleanTitle, note.trim(), status, horizonType, periodKey, colorKey, pinned)
                            }
                        },
                        enabled = title.isNotBlank(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text(
                            text = if (editingPlan == null) "创建规划" else "保存修改",
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}

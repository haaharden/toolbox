package com.self.phonetodo.ui.todo

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.self.phonetodo.domain.PlannerEngine
import com.self.phonetodo.model.PlanScope
import com.self.phonetodo.model.Todo
import com.self.phonetodo.ui.components.TodoHaptics

private data class QuickPlanOption(
    val label: String,
    val sub: String,
    val scope: PlanScope,
    val target: String?,
)

@Composable
fun QuickPlanDialog(
    todo: Todo,
    todayKey: String,
    onSelectPlan: (PlanScope, String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val view = LocalView.current
    val tomorrow = PlannerEngine.shiftDayKey(todayKey, 1)
    val curWeek = PlannerEngine.weekKeyOfDay(todayKey)
    val nextWeek = PlannerEngine.shiftWeekKey(curWeek, 1)
    val curMonth = PlannerEngine.monthKeyOfDay(todayKey)
    val nextMonth = PlannerEngine.shiftMonthKey(curMonth, 1)

    val options = listOf(
        QuickPlanOption("今天", todayKey.substring(5), PlanScope.DAY, todayKey),
        QuickPlanOption("明天", tomorrow.substring(5), PlanScope.DAY, tomorrow),
        QuickPlanOption("本周", curWeek.substring(5), PlanScope.WEEK, curWeek),
        QuickPlanOption("下周", nextWeek.substring(5), PlanScope.WEEK, nextWeek),
        QuickPlanOption("本月", "${curMonth.substring(5).toIntOrNull() ?: 1}月", PlanScope.MONTH, curMonth),
        QuickPlanOption("下月", "${nextMonth.substring(5).toIntOrNull() ?: 1}月", PlanScope.MONTH, nextMonth),
        QuickPlanOption("退回待办池", "未排期", PlanScope.BACKLOG, null),
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("调整规划周期", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(2.dp))
                Text(
                    text = todo.text,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                options.forEach { opt ->
                    val isCurrent = todo.planScope == opt.scope &&
                        (opt.scope == PlanScope.BACKLOG || todo.planTarget == opt.target)
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isCurrent) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        border = if (isCurrent) BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)) else null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                TodoHaptics.tick(view)
                                onSelectPlan(opt.scope, opt.target)
                                onDismiss()
                            },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = opt.label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (isCurrent) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = opt.sub,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
    )
}

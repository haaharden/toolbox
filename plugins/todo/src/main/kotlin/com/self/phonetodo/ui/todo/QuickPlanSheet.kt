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

private data class QuickDateOption(
    val label: String,
    val sub: String,
    val scope: PlanScope,
    val target: String?,
)

/**
 * Lightweight execution-date quick scheduler for Todos (decoupled from personal Plans).
 */
@Composable
fun QuickPlanDialog(
    todo: Todo,
    todayKey: String,
    onSelectPlan: (PlanScope, String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val view = LocalView.current
    val tomorrow = PlannerEngine.shiftDayKey(todayKey, 1)
    val dayAfter = PlannerEngine.shiftDayKey(todayKey, 2)
    val nextMon = PlannerEngine.nextMondayDayKey(todayKey)

    val options = listOf(
        QuickDateOption("今天", todayKey.substring(5), PlanScope.DAY, todayKey),
        QuickDateOption("明天", tomorrow.substring(5), PlanScope.DAY, tomorrow),
        QuickDateOption("后天", dayAfter.substring(5), PlanScope.DAY, dayAfter),
        QuickDateOption("下周一", nextMon.substring(5), PlanScope.DAY, nextMon),
        QuickDateOption("不限日期", "", PlanScope.BACKLOG, null),
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shape = RoundedCornerShape(18.dp),
        title = {
            Column {
                Text("安排执行日期", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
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

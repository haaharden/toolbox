package com.self.phonetodo.ui.reward

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.self.phonetodo.model.RewardData
import com.self.phonetodo.model.RewardRule
import com.self.phonetodo.model.RewardTriggerKind
import com.self.phonetodo.ui.components.applePress
import com.self.phonetodo.ui.theme.studioColors

internal fun RewardData.netPointsOn(day: String): Int = activeLedger().filter { it.dayKey == day }.sumOf { it.pointsDelta }

@Composable
internal fun HomeRewardCard(data: RewardData, today: String, onOpen: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val studio = MaterialTheme.studioColors
    val balance = remember(data) { data.availableBalance() }
    val net = remember(data, today) { data.netPointsOn(today) }
    Surface(shape = RoundedCornerShape(16.dp), color = colors.surface, border = BorderStroke(0.5.dp, colors.outlineVariant)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text("可用积分", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(balance.toString(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        "今日 " + (if (net > 0) "+$net" else net.toString()),
                        style = MaterialTheme.typography.labelMedium,
                        color = when {
                            net > 0 -> studio.success
                            net < 0 -> studio.danger
                            else -> colors.onSurfaceVariant
                        },
                        modifier = Modifier.padding(bottom = 3.dp),
                    )
                }
            }
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = colors.tertiary,
                contentColor = colors.onTertiary,
                modifier = Modifier.applePress(onClick = onOpen).semantics { contentDescription = "加分" },
            ) {
                Row(
                    Modifier.heightIn(min = 44.dp).padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("加分", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
internal fun HomeRewardPanel(
    data: RewardData,
    today: String,
    onTrigger: (RewardRule) -> Unit,
    onManual: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val rules = remember(data) {
        data.enabledRules().filter { it.triggerKind == RewardTriggerKind.MANUAL_ACTION && it.points > 0 }
    }
    Surface(shape = RoundedCornerShape(16.dp), color = colors.surface, border = BorderStroke(0.5.dp, colors.outlineVariant)) {
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("快捷加分", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = onDismiss) { Text("关闭") }
            }
            if (rules.isEmpty()) {
                Text("暂无快捷加分动作", Modifier.padding(18.dp), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            } else {
                LazyColumn(Modifier.weight(1f, fill = false)) {
                    itemsIndexed(rules, key = { _, rule -> rule.id }) { index, rule ->
                        if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), thickness = 0.5.dp)
                        ManualRuleRow(rule, data, today, onTrigger)
                    }
                }
            }
            Button(onClick = onManual, modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) {
                Text("手动记一笔")
            }
        }
    }
}

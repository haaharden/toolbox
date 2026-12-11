package com.self.phonetodo.ui.reward

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.self.phonetodo.model.RewardData
import com.self.phonetodo.model.RewardRule
import com.self.phonetodo.ui.components.TodoHaptics
import com.self.phonetodo.ui.components.applePress
import com.self.phonetodo.ui.theme.studioColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QuickScoreSection(
    data: RewardData,
    today: String,
    onManual: () -> Unit,
    onTrigger: (RewardRule) -> Unit,
    onOpenRewards: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val studio = MaterialTheme.studioColors
    val balance = remember(data.ledger) { data.availableBalance() }
    val rules = remember(data.rules) { data.enabledManualRules() }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                "快速记分", style = MaterialTheme.typography.titleMedium, color = colors.onBackground,
                modifier = Modifier.semantics { heading() },
            )
            Row(
                modifier = Modifier.heightIn(min = 48.dp).applePress(onClick = onOpenRewards).semantics {
                    role = Role.Button
                    contentDescription = "余额 $balance 分，查看积分"
                },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(shape = CircleShape, color = studio.surfaceSubtle, contentColor = colors.onSurfaceVariant) {
                    Row(
                        Modifier.padding(start = 10.dp, end = 5.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text("$balance 分", style = MaterialTheme.typography.labelMedium)
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(14.dp))
                    }
                }
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val gap = 8.dp
            val columns = ((maxWidth + gap) / (146.dp + gap)).toInt().coerceAtLeast(1)
            // Round down so pixel rounding never pushes the last button onto its own line.
            val cellWidth = with(LocalDensity.current) {
                val availablePixels = constraints.maxWidth - gap.roundToPx() * (columns - 1)
                (availablePixels / columns).toDp()
            }
            val buttonSize = Modifier.widthIn(min = cellWidth)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(gap),
                verticalArrangement = Arrangement.spacedBy(gap),
            ) {
                CustomScoreButton(onManual, buttonSize)
                rules.forEach { rule ->
                    key(rule.id) {
                        val atLimit = remember(rule, data.ledger, today) {
                            val limit = rule.dailyLimit ?: 0
                            limit > 0 && data.todayTriggerCount(rule.id, today) >= limit
                        }
                        RuleScoreButton(rule, atLimit, onTrigger, buttonSize)
                    }
                }
            }
        }
    }
}

@Composable
private fun CustomScoreButton(onClick: () -> Unit, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.applePress(onClick = onClick).semantics { role = Role.Button },
        shape = RoundedCornerShape(14.dp),
        color = colors.primaryContainer,
        contentColor = colors.onPrimaryContainer,
        border = BorderStroke(0.5.dp, MaterialTheme.studioColors.hairlineStrong),
    ) {
        Row(
            Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
        ) {
            Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
            Text("自定义加分", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun RuleScoreButton(rule: RewardRule, atLimit: Boolean, onTrigger: (RewardRule) -> Unit, modifier: Modifier) {
    val view = LocalView.current
    val colors = MaterialTheme.colorScheme
    val studio = MaterialTheme.studioColors
    val accent = if (rule.points > 0) studio.success else studio.warning
    Surface(
        modifier = modifier.applePress(enabled = !atLimit, hapticTick = false) {
            TodoHaptics.confirm(view)
            onTrigger(rule)
        }.semantics { role = Role.Button },
        shape = RoundedCornerShape(14.dp),
        color = colors.surface,
        contentColor = colors.onSurface,
        border = BorderStroke(0.5.dp, colors.outlineVariant),
    ) {
        Row(
            modifier = Modifier.width(IntrinsicSize.Max).heightIn(min = 48.dp)
                .padding(start = 10.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    rule.name, modifier = Modifier.basicMarquee(), maxLines = 1,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (atLimit) colors.onSurfaceVariant else colors.onSurface,
                )
                if (atLimit) Text("今日已达上限", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
            Surface(
                shape = CircleShape,
                color = if (atLimit) studio.surfaceSubtle else accent.copy(alpha = if (studio.isDark) 0.14f else 0.07f),
                contentColor = if (atLimit) colors.onSurfaceVariant else accent,
            ) {
                Text(
                    if (rule.points > 0) "+${rule.points}" else rule.points.toString(),
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                    style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

package com.self.phonetodo.ui.reward

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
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
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.self.phonetodo.domain.RewardEngine
import com.self.phonetodo.model.PhoneUsageMetric
import com.self.phonetodo.model.RewardData
import com.self.phonetodo.model.RewardItem
import com.self.phonetodo.model.RewardRule
import com.self.phonetodo.model.RewardTriggerKind
import com.self.phonetodo.model.UsageOverview
import com.self.phonetodo.ui.components.EditorSheetContainer
import com.self.phonetodo.ui.components.EditorSheetController
import com.self.phonetodo.ui.components.LocalEditorDraftFlushRegistry
import com.self.phonetodo.ui.components.TodoHaptics
import com.self.phonetodo.ui.components.applePress
import com.self.phonetodo.ui.theme.studioColors

@Composable
fun RewardScreen(
    rewardData: RewardData,
    usageOverview: UsageOverview,
    todayKey: String,
    yesterdayKey: String,
    onTriggerManualRule: (RewardRule) -> Unit,
    onRedeemReward: (RewardItem) -> Unit,
    onOpenRewardEditor: (RewardItem?) -> Unit,
    onSettleYesterdayUsage: () -> Unit,
    onOpenRules: () -> Unit,
    onOpenAddManualRule: () -> Unit,
    onOpenLedger: () -> Unit,
) {
    val view = LocalView.current
    val studio = MaterialTheme.studioColors
    val balance = remember(rewardData) { rewardData.availableBalance() }
    val todayEarned = remember(rewardData, todayKey) { rewardData.todayEarned(todayKey) }
    val todaySpent = remember(rewardData, todayKey) { rewardData.todaySpent(todayKey) }
    val manualRules = remember(rewardData) {
        rewardData.enabledRules().filter { it.triggerKind == RewardTriggerKind.MANUAL_ACTION }
    }
    val rewardItems = remember(rewardData) { rewardData.activeRewards() }
    val usagePreview = remember(usageOverview, rewardData) {
        RewardEngine.buildTodayUsagePreview(
            unlocks = usageOverview.todayUnlocks,
            screenMillis = usageOverview.todayScreenMillis,
            rules = rewardData.rules,
        )
    }
    val yesterdayUsageEarned = remember(rewardData, yesterdayKey) {
        rewardData.activeLedger()
            .filter { it.sourceKey?.startsWith("usage:$yesterdayKey:") == true }
            .sumOf { it.pointsDelta }
    }
    val canSettleYesterday = yesterdayKey !in rewardData.settledUsageDays &&
        (usageOverview.yesterdayUnlocks > 0 || usageOverview.yesterdayScreenMillis > 0L)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 108.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // 1. Balance & Phone-Discipline Guard Card
        item(key = "hero_card") {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "当前可用积分",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(2.dp))
                            Row(
                                verticalAlignment = Alignment.Bottom,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = balance.toString(),
                                    fontSize = 36.sp,
                                    lineHeight = 40.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                                    modifier = Modifier.padding(bottom = 5.dp),
                                ) {
                                    Text(
                                        text = "今日 +$todayEarned",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    )
                                }
                                if (todaySpent > 0) {
                                    Text(
                                        text = "已兑 $todaySpent",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(bottom = 7.dp),
                                    )
                                }
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            CompactChipAction(
                                icon = Icons.Rounded.Tune,
                                label = "规则",
                                onClick = {
                                    TodoHaptics.tap(view)
                                    onOpenRules()
                                },
                            )
                            CompactChipAction(
                                icon = Icons.Rounded.History,
                                label = "明细",
                                onClick = {
                                    TodoHaptics.tap(view)
                                    onOpenLedger()
                                },
                            )
                        }
                    }

                    if (usagePreview.hasActiveRules) {
                        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PhoneAndroid,
                                    contentDescription = null,
                                    tint = if (usagePreview.projectedPoints > 0) studio.success else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "今日手机克制守擂",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = if (usagePreview.projectedPoints > 0) {
                                        "保持可得 +${usagePreview.projectedPoints}"
                                    } else {
                                        "今日已超阈值"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (usagePreview.projectedPoints > 0) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                usagePreview.metricProgresses.take(2).forEach { mp ->
                                    val (label, currentText, targetText, ratio) = when (mp.metric) {
                                        PhoneUsageMetric.UNLOCKS_UNDER -> {
                                            val cap = (mp.activeBestRule?.maxUnlocks ?: mp.strictestRule?.maxUnlocks ?: 40).coerceAtLeast(1)
                                            Quad(
                                                "解锁次数",
                                                "${mp.currentUnlocks} 次",
                                                "≤ $cap 次",
                                                (mp.currentUnlocks.toFloat() / cap.toFloat()).coerceIn(0f, 1f),
                                            )
                                        }
                                        PhoneUsageMetric.SCREEN_MINUTES_UNDER -> {
                                            val cap = (mp.activeBestRule?.maxScreenMinutes ?: mp.strictestRule?.maxScreenMinutes ?: 180).coerceAtLeast(1)
                                            Quad(
                                                "屏幕时长",
                                                formatMinutes(mp.currentScreenMinutes),
                                                "≤ ${formatMinutes(cap)}",
                                                (mp.currentScreenMinutes.toFloat() / cap.toFloat()).coerceIn(0f, 1f),
                                            )
                                        }
                                        PhoneUsageMetric.BOTH_UNDER -> {
                                            val capU = (mp.activeBestRule?.maxUnlocks ?: mp.strictestRule?.maxUnlocks ?: 30).coerceAtLeast(1)
                                            Quad(
                                                "双重克制",
                                                "${mp.currentUnlocks}次/${mp.currentScreenMinutes}分",
                                                "≤${capU}次",
                                                (mp.currentUnlocks.toFloat() / capU.toFloat()).coerceIn(0f, 1f),
                                            )
                                        }
                                    }
                                    val holding = mp.activeBestRule != null
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(
                                                    text = label,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                if (mp.activeBestRule != null) {
                                                    Text(
                                                        text = "+${mp.activeBestRule.points}",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = MaterialTheme.colorScheme.primary,
                                                    )
                                                }
                                            }
                                            Text(
                                                text = "$currentText · $targetText",
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            LinearProgressIndicator(
                                                progress = { ratio },
                                                color = if (holding) studio.success else studio.warning,
                                                trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(4.dp)
                                                    .clip(CircleShape),
                                            )
                                        }
                                    }
                                }
                            }

                            if (yesterdayUsageEarned > 0) {
                                Text(
                                    text = "昨日手机克制已自动结算 +$yesterdayUsageEarned 积分（次日自动结算当日最终数据）",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            } else if (canSettleYesterday) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "昨日用机数据可结算（${usageOverview.yesterdayUnlocks}次 · ${formatMinutes((usageOverview.yesterdayScreenMillis / 60_000L).toInt())}）",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(
                                        onClick = {
                                            TodoHaptics.confirm(view)
                                            onSettleYesterdayUsage()
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    ) {
                                        Text("立即结算", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 2. Quick Manual Action Grid
        item(key = "manual_header") {
            SectionHeader(
                title = "快捷加分",
                actionLabel = "新增动作",
                onAction = {
                    TodoHaptics.tap(view)
                    onOpenAddManualRule()
                },
            )
        }

        if (manualRules.isEmpty()) {
            item(key = "manual_empty") {
                EmptyHintCard(
                    text = "还没有快捷加分动作，点击右上角「新增动作」创建（如“今日学习 +20”）",
                )
            }
        } else {
            val rows = manualRules.chunked(2)
            items(rows, key = { pair -> pair.joinToString("_") { it.id } }) { rowRules ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    rowRules.forEach { rule ->
                        val usedToday = rewardData.todayTriggerCount(rule.id, todayKey)
                        val limit = rule.dailyLimit
                        val reachedLimit = limit != null && limit > 0 && usedToday >= limit
                        ManualActionCard(
                            rule = rule,
                            usedToday = usedToday,
                            reachedLimit = reachedLimit,
                            onClick = {
                                if (!reachedLimit) {
                                    TodoHaptics.confirm(view)
                                } else {
                                    TodoHaptics.tick(view)
                                }
                                onTriggerManualRule(rule)
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (rowRules.size == 1) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }

        // 3. Guilt-Free Reward Redemption Pool
        item(key = "rewards_header") {
            SectionHeader(
                title = "无愧疚奖励池",
                actionLabel = "新增奖励",
                onAction = {
                    TodoHaptics.tap(view)
                    onOpenRewardEditor(null)
                },
            )
        }

        if (rewardItems.isEmpty()) {
            item(key = "rewards_empty") {
                EmptyHintCard(
                    text = "添加几个你真正喜欢的奖励（如刷 20 分钟视频、喝杯咖啡），让每一分都有正向出口",
                )
            }
        } else {
            items(rewardItems, key = { it.id }) { item ->
                val affordable = balance >= item.cost
                val ratio = (balance.toFloat() / item.cost.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(
                        width = if (affordable) 0.9.dp else 0.5.dp,
                        color = if (affordable) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.38f)
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        },
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable {
                            TodoHaptics.tap(view)
                            onOpenRewardEditor(item)
                        },
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(
                                        if (affordable) {
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                        } else {
                                            MaterialTheme.colorScheme.surfaceVariant
                                        },
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = rewardIconFor(item.iconKey),
                                    contentDescription = null,
                                    tint = if (affordable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = item.note.ifBlank { "${item.cost} 积分可兑换" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            if (affordable) {
                                Button(
                                    onClick = {
                                        TodoHaptics.confirm(view)
                                        onRedeemReward(item)
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                                ) {
                                    Text("兑换 ${item.cost}", style = MaterialTheme.typography.labelLarge)
                                }
                            } else {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                ) {
                                    Text(
                                        text = "差 ${item.cost - balance} 分",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    )
                                }
                            }
                        }

                        if (!affordable) {
                            LinearProgressIndicator(
                                progress = { ratio },
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f),
                                trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(3.5.dp)
                                    .clip(CircleShape),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ManualActionCard(
    rule: RewardRule,
    usedToday: Int,
    reachedLimit: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (reachedLimit) {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            width = 0.5.dp,
            color = if (reachedLimit) {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            },
        ),
        modifier = modifier.applePress(scaleDown = 0.95f, hapticTick = false, onClick = onClick),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 13.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(
                            if (reachedLimit) {
                                MaterialTheme.colorScheme.surfaceVariant
                            } else {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.13f)
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = rewardIconFor(rule.iconKey),
                        contentDescription = null,
                        tint = if (reachedLimit) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(17.dp),
                    )
                }
                Spacer(Modifier.weight(1f))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (reachedLimit) {
                        MaterialTheme.colorScheme.surfaceVariant
                    } else {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                    },
                ) {
                    Text(
                        text = "+${rule.points}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (reachedLimit) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = rule.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = if (reachedLimit) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val limit = rule.dailyLimit
                val sub = when {
                    reachedLimit -> "今日已满 ($usedToday/$limit)"
                    limit != null && limit > 0 -> "今日 $usedToday/$limit 次"
                    usedToday > 0 -> "今日已记 $usedToday 次"
                    else -> "轻点加分"
                }
                Text(
                    text = sub,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun CompactChipAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SectionHeader(
    title: String,
    actionLabel: String,
    onAction: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f),
        )
        TextButton(
            onClick = onAction,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
        ) {
            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(3.dp))
            Text(actionLabel, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun EmptyHintCard(text: String) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(16.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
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
    "study", "book" -> Icons.Rounded.MenuBook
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

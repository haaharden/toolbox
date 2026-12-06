package com.self.phonetodo.ui.journal

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.self.phonetodo.domain.JournalEngine
import com.self.phonetodo.model.JournalEntry
import com.self.phonetodo.model.JournalMood
import com.self.phonetodo.ui.components.TodoHaptics
import com.self.phonetodo.ui.components.TodoMotion
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun JournalScreen(
    entries: List<JournalEntry>,
    todayKey: String,
    nowMillis: Long,
    expandByDefault: Boolean,
    onEditEntry: (JournalEntry) -> Unit,
    onCreateNew: () -> Unit,
) {
    val view = LocalView.current
    val monthGroups = remember(entries) { JournalEngine.groupByMonth(entries) }
    var toggledIds by remember(expandByDefault) { mutableStateOf(setOf<String>()) }
    val bgColor = MaterialTheme.colorScheme.background

    fun isExpanded(id: String): Boolean = (id in toggledIds) xor expandByDefault

    fun toggleExpand(id: String) {
        TodoHaptics.tick(view)
        toggledIds = if (id in toggledIds) toggledIds - id else toggledIds + id
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 18.dp),
    ) {
        if (monthGroups.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = 96.dp),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                            modifier = Modifier.size(44.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoStories,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = "还没有日记记录",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "不必每天打卡，偶尔停下来总结一下最近的状态、收获或想对自己说的话就好。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(18.dp))
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                            modifier = Modifier
                                .clip(RoundedCornerShape(20.dp))
                                .clickable {
                                    TodoHaptics.confirm(view)
                                    onCreateNew()
                                },
                        ) {
                            Text(
                                text = "写下第一篇日记",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp),
                            )
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 6.dp, bottom = 116.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                monthGroups.forEach { group ->
                    item(key = "month_${group.monthKey}") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = group.headerLabel,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "${group.entries.size} 篇",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                            )
                        }
                    }

                    items(items = group.entries, key = { it.id }) { entry ->
                        JournalCard(
                            entry = entry,
                            todayKey = todayKey,
                            nowMillis = nowMillis,
                            expanded = isExpanded(entry.id),
                            onToggleExpand = { toggleExpand(entry.id) },
                            onEdit = {
                                TodoHaptics.tap(view)
                                onEditEntry(entry)
                            },
                        )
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
}

@Composable
private fun JournalCard(
    entry: JournalEntry,
    todayKey: String,
    nowMillis: Long,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onEdit: () -> Unit,
) {
    val dateLabel = remember(entry.dateKey, todayKey) {
        JournalEngine.formatDateBadge(entry.dateKey, todayKey)
    }
    val preview = remember(entry.content) { JournalEngine.previewText(entry.content) }
    val charCount = remember(entry.content) { entry.content.count { !it.isWhitespace() } }
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = TodoMotion.SpringSnappy,
        label = "journalChevronRotation",
    )

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(animationSpec = TodoMotion.SpringSizeSmooth),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Header zone: tap anywhere to expand / collapse
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpand)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = dateLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (entry.dateKey == todayKey) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )

                    if (entry.mood != null) {
                        Spacer(Modifier.width(8.dp))
                        JournalMoodBadge(mood = entry.mood)
                    }

                    Spacer(Modifier.weight(1f))

                    Icon(
                        imageVector = Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "收起日记" else "展开日记",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                        modifier = Modifier
                            .size(20.dp)
                            .graphicsLayer { rotationZ = chevronRotation },
                    )
                }

                if (entry.title.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = entry.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = if (expanded) Int.MAX_VALUE else 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (!expanded && preview.isNotBlank()) {
                    Spacer(Modifier.height(5.dp))
                    Text(
                        text = preview,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.80f),
                        maxLines = if (entry.title.isNotBlank()) 2 else 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (expanded) {
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 10.dp),
                ) {
                    if (entry.content.isNotBlank()) {
                        SelectionContainer {
                            Text(
                                text = entry.content,
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    lineHeight = 25.sp,
                                ),
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.90f),
                            )
                        }
                    } else {
                        Text(
                            text = "暂无正文，点下方「编辑」补充这一天的总结…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 8.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = formatJournalMeta(entry.updatedAt, nowMillis, charCount),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )

                    TextButton(
                        onClick = onEdit,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "编辑",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun JournalMoodBadge(mood: JournalMood) {
    val accent = journalMoodColor(mood)
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = accent.copy(alpha = 0.13f),
    ) {
        Text(
            text = mood.label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = accent,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
        )
    }
}

@Composable
internal fun journalMoodColor(mood: JournalMood): Color = when (mood) {
    JournalMood.FULFILLED -> MaterialTheme.colorScheme.primary
    JournalMood.CALM -> Color(0xFF4B83A6)
    JournalMood.HAPPY -> MaterialTheme.colorScheme.secondary
    JournalMood.TIRED -> Color(0xFF8B7AA8)
    JournalMood.LOST -> MaterialTheme.colorScheme.onSurfaceVariant
}

private fun formatJournalMeta(updatedAt: Long, nowMillis: Long, charCount: Int): String {
    val zone = ZoneId.systemDefault()
    val updatedZoned = Instant.ofEpochMilli(updatedAt).atZone(zone)
    val nowZoned = Instant.ofEpochMilli(nowMillis).atZone(zone)
    val datePart = when {
        updatedZoned.toLocalDate() == nowZoned.toLocalDate() ->
            "今天 ${updatedZoned.format(DateTimeFormatter.ofPattern("HH:mm"))}"
        updatedZoned.year == nowZoned.year ->
            "${updatedZoned.monthValue}月${updatedZoned.dayOfMonth}日"
        else ->
            "${updatedZoned.year}年${updatedZoned.monthValue}月${updatedZoned.dayOfMonth}日"
    }
    return if (charCount > 0) "更新于 $datePart · $charCount 字" else "更新于 $datePart"
}

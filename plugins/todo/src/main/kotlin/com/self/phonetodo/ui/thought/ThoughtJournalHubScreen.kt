package com.self.phonetodo.ui.thought

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.self.phonetodo.model.JournalEntry
import com.self.phonetodo.model.Thought
import com.self.phonetodo.ui.components.TodoHaptics
import com.self.phonetodo.ui.journal.JournalScreen
import kotlinx.coroutines.launch

/**
 * Combined reflective space hosting two complementary swipeable views:
 * - Page 0: Topic-centered Thoughts ("主题思考")
 * - Page 1: Time-anchored Self-Reflection Journal ("日记")
 */
@Composable
fun ThoughtJournalHubScreen(
    thoughts: List<Thought>,
    journals: List<JournalEntry>,
    todayKey: String,
    nowMillis: Long,
    isTopScreen: Boolean,
    initialPage: Int,
    requestedSubPage: Int?,
    onRequestedSubPageConsumed: () -> Unit,
    onPageChanged: (Int) -> Unit,
    thoughtsExpandByDefault: Boolean,
    journalsExpandByDefault: Boolean,
    onEditThought: (Thought) -> Unit,
    onTogglePinThought: (Thought) -> Unit,
    onCreateThought: () -> Unit,
    onEditJournal: (JournalEntry) -> Unit,
    onCreateJournal: () -> Unit,
) {
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val pagerState = rememberPagerState(
        initialPage = initialPage.coerceIn(0, 1),
        pageCount = { 2 },
    )
    var lastHapticPage by remember { mutableIntStateOf(pagerState.currentPage) }

    LaunchedEffect(pagerState.currentPage) {
        if (pagerState.currentPage != lastHapticPage) {
            lastHapticPage = pagerState.currentPage
            TodoHaptics.tick(view)
        }
        onPageChanged(pagerState.currentPage)
    }

    LaunchedEffect(requestedSubPage) {
        if (requestedSubPage != null) {
            val target = requestedSubPage.coerceIn(0, 1)
            if (pagerState.currentPage != target) {
                pagerState.animateScrollToPage(target)
            }
            onRequestedSubPageConsumed()
        }
    }

    BackHandler(enabled = isTopScreen && pagerState.currentPage != 0) {
        scope.launch { pagerState.animateScrollToPage(0) }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.padding(horizontal = 18.dp)) {
            ThoughtJournalSegmentedBar(
                selectedPage = pagerState.currentPage,
                thoughtCount = thoughts.size,
                journalCount = journals.size,
                onSelectPage = { idx -> scope.launch { pagerState.animateScrollToPage(idx) } },
            )
        }

        Spacer(Modifier.height(10.dp))

        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            pageSpacing = 14.dp,
            verticalAlignment = Alignment.Top,
        ) { page ->
            when (page) {
                0 -> ThoughtScreen(
                    thoughts = thoughts,
                    nowMillis = nowMillis,
                    expandByDefault = thoughtsExpandByDefault,
                    onEditThought = onEditThought,
                    onTogglePin = onTogglePinThought,
                    onCreateNew = onCreateThought,
                )

                else -> JournalScreen(
                    entries = journals,
                    todayKey = todayKey,
                    nowMillis = nowMillis,
                    expandByDefault = journalsExpandByDefault,
                    onEditEntry = onEditJournal,
                    onCreateNew = onCreateJournal,
                )
            }
        }
    }
}

@Composable
private fun ThoughtJournalSegmentedBar(
    selectedPage: Int,
    thoughtCount: Int,
    journalCount: Int,
    onSelectPage: (Int) -> Unit,
) {
    val view = LocalView.current
    val tabs = remember(thoughtCount, journalCount) {
        listOf("主题思考" to thoughtCount, "日记" to journalCount)
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            tabs.forEachIndexed { idx, (label, count) ->
                val selected = selectedPage == idx
                val bg by animateColorAsState(
                    targetValue = if (selected) MaterialTheme.colorScheme.surface else Color.Transparent,
                    animationSpec = tween(160),
                    label = "thoughtSubTabBg",
                )
                val fg by animateColorAsState(
                    targetValue = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    animationSpec = tween(160),
                    label = "thoughtSubTabFg",
                )
                Surface(
                    shape = RoundedCornerShape(11.dp),
                    color = bg,
                    shadowElevation = if (selected) 1.dp else 0.dp,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(11.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {
                                if (!selected) TodoHaptics.tick(view)
                                onSelectPage(idx)
                            },
                        ),
                ) {
                    Row(
                        modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = fg,
                        )
                        if (count > 0 || selected) {
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = "$count",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

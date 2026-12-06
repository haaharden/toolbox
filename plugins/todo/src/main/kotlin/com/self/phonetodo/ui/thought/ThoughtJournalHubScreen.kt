package com.self.phonetodo.ui.thought

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import com.self.phonetodo.model.JournalEntry
import com.self.phonetodo.model.Thought
import com.self.phonetodo.ui.components.StudioSlidingSegmentedBar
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

    LaunchedEffect(pagerState.settledPage) {
        if (pagerState.settledPage != lastHapticPage) {
            lastHapticPage = pagerState.settledPage
            TodoHaptics.tick(view)
        }
    }

    LaunchedEffect(pagerState.currentPage) {
        onPageChanged(pagerState.currentPage)
    }

    LaunchedEffect(requestedSubPage) {
        if (requestedSubPage != null) {
            val target = requestedSubPage.coerceIn(0, 1)
            if (pagerState.currentPage != target) {
                lastHapticPage = target
                pagerState.animateScrollToPage(target)
            }
            onRequestedSubPageConsumed()
        }
    }

    BackHandler(enabled = isTopScreen && pagerState.currentPage != 0) {
        scope.launch { pagerState.animateScrollToPage(0) }
    }

    val bgColor = MaterialTheme.colorScheme.background
    val pagerProgress = (pagerState.currentPage + pagerState.currentPageOffsetFraction).coerceIn(0f, 1f)

    Column(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.padding(horizontal = 18.dp)) {
            ThoughtJournalSegmentedBar(
                progress = pagerProgress,
                thoughtCount = thoughts.size,
                journalCount = journals.size,
                onSelectPage = { idx ->
                    if (idx != pagerState.currentPage) {
                        lastHapticPage = idx
                        TodoHaptics.tick(view)
                    }
                    scope.launch { pagerState.animateScrollToPage(idx) }
                },
            )
        }

        Spacer(Modifier.height(10.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 1,
                modifier = Modifier.fillMaxSize(),
                pageSpacing = 0.dp,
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

            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(22.dp)
                    .background(Brush.verticalGradient(listOf(bgColor.copy(alpha = 0f), bgColor))),
            )
        }
    }
}

@Composable
private fun ThoughtJournalSegmentedBar(
    progress: Float,
    thoughtCount: Int,
    journalCount: Int,
    onSelectPage: (Int) -> Unit,
) {
    val tabs = remember(thoughtCount, journalCount) {
        listOf("主题思考" to thoughtCount, "日记" to journalCount)
    }
    StudioSlidingSegmentedBar(
        progress = progress,
        tabs = tabs,
        onSelectTab = onSelectPage,
    )
}

package com.self.phonetodo.domain

import com.self.phonetodo.model.THOUGHT_DATA_VERSION
import com.self.phonetodo.model.Thought
import com.self.phonetodo.model.ThoughtData
import java.time.Instant
import java.time.ZoneId

/**
 * Pure domain helpers and LWW tombstone merge engine for Thoughts ("思考").
 */
object ThoughtEngine {

    const val TOMBSTONE_TTL_MS = SyncMerger.TOMBSTONE_TTL_MS
    private val recordOrder = syncRecordOrder(Thought.serializer(), Thought::deletedAt) {
        maxOf(it.createdAt, it.updatedAt, it.deletedAt ?: 0L)
    }

    private val DIVIDER_LINE_REGEX = Regex("""^[—\-=·\s]{2,}.*[—\-=·\s]{2,}$""")

    /** Pinned topics first, then most recently updated, then most recently created. */
    fun sortThoughts(thoughts: List<Thought>): List<Thought> =
        thoughts.sortedWith(
            compareByDescending<Thought> { it.pinned }
                .thenByDescending { it.updatedAt }
                .thenByDescending { it.createdAt }
                .thenBy { it.id },
        )

    /**
     * Extracts a clean single-line preview for collapsed cards.
     * Prefers the first substantive line (skipping pure date-divider lines when possible).
     */
    fun previewLine(content: String): String {
        val lines = content.lineSequence()
            .map { it.trim().replace(Regex("""\s+"""), " ") }
            .filter { it.isNotEmpty() }
            .toList()
        if (lines.isEmpty()) return ""
        return lines.firstOrNull { !DIVIDER_LINE_REGEX.matches(it) } ?: lines.first()
    }

    /** Formats a lightweight date divider such as "—— 12月1日 ——". */
    fun formatDateDivider(
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        val date = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        return "—— ${date.monthValue}月${date.dayOfMonth}日 ——"
    }

    /**
     * Inserts a date divider cleanly at [cursorIndex] (clamped to [0, content.length])
     * and returns the updated text plus the recommended new cursor position right after the divider.
     */
    fun insertDateDivider(
        content: String,
        cursorIndex: Int = content.length,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Pair<String, Int> {
        val divider = formatDateDivider(nowMs, zoneId)
        val safeCursor = cursorIndex.coerceIn(0, content.length)
        val before = content.substring(0, safeCursor)
        val after = content.substring(safeCursor)

        val leadingBreak = when {
            before.isEmpty() -> ""
            before.endsWith("\n\n") -> ""
            before.endsWith("\n") -> "\n"
            else -> "\n\n"
        }
        val trailingBreak = when {
            after.startsWith("\n") -> ""
            else -> "\n"
        }
        val inserted = "$leadingBreak$divider$trailingBreak"
        val nextText = before + inserted + after
        val nextCursor = (before.length + inserted.length).coerceAtMost(nextText.length)
        return nextText to nextCursor
    }

    fun isSemanticallyEqual(a: ThoughtData, b: ThoughtData): Boolean = a == b

    /** Deterministic per-item LWW + deletedAt tombstone merge with 30-day pruning. */
    fun merge(
        local: ThoughtData,
        remote: ThoughtData,
        nowMs: Long = System.currentTimeMillis(),
    ): ThoughtData {
        val merged = mergeSyncRecords(
            local.thoughts, remote.thoughts, Thought::id, Thought::deletedAt, nowMs - TOMBSTONE_TTL_MS, recordOrder,
        )
        return ThoughtData(version = THOUGHT_DATA_VERSION, thoughts = sortThoughts(merged))
    }
}

package com.self.phonetodo.domain

import com.self.phonetodo.model.Category
import com.self.phonetodo.model.DATA_VERSION
import com.self.phonetodo.model.Habit
import com.self.phonetodo.model.Memo
import com.self.phonetodo.model.Todo
import com.self.phonetodo.model.TodoData
import java.util.TreeMap
import java.util.TreeSet

/**
 * Deterministic per-item LWW + deletedAt tombstone merger with 30-day tombstone pruning
 * and per-date CRDT merging for habit check-ins.
 * Matches DeskTodo's v5 sync semantics 1:1.
 */
object SyncMerger {

    const val TOMBSTONE_TTL_MS = 30L * 86_400_000L
    const val HABIT_LOG_TTL_MS = 90L * 86_400_000L

    fun isSemanticallyEqual(a: TodoData, b: TodoData): Boolean {
        if (a.todos != b.todos) return false
        if (a.habits != b.habits) return false
        if (a.memos != b.memos) return false
        if (a.memoLastTidiedAt != b.memoLastTidiedAt) return false
        val catsA = a.categories.map { it.copy(collapsed = false) }
        val catsB = b.categories.map { it.copy(collapsed = false) }
        return catsA == catsB
    }

    fun merge(
        local: TodoData,
        remote: TodoData,
        nowMs: Long = System.currentTimeMillis(),
    ): TodoData {
        val cutoff = nowMs - TOMBSTONE_TTL_MS
        val logCutoff = nowMs - HABIT_LOG_TTL_MS
        val mergedCategories = mergeCategories(local.categories, remote.categories)
            .filter { it.deletedAt == null || it.deletedAt >= cutoff }
        val mergedTodos = mergeTodos(local.todos, remote.todos)
            .filter { it.deletedAt == null || it.deletedAt >= cutoff }
        val mergedHabits = mergeHabits(local.habits, remote.habits, logCutoff)
            .filter { it.deletedAt == null || it.deletedAt >= cutoff }
        val mergedMemos = mergeMemos(local.memos, remote.memos)
            .filter { it.deletedAt == null || it.deletedAt >= cutoff }
        val mergedTidiedAt = listOfNotNull(local.memoLastTidiedAt, remote.memoLastTidiedAt).maxOrNull()
        return TodoData(
            version = DATA_VERSION,
            categories = mergedCategories,
            inboxCollapsed = local.inboxCollapsed,
            todos = mergedTodos,
            habits = mergedHabits,
            memos = mergedMemos,
            memoLastTidiedAt = mergedTidiedAt,
        )
    }

    private fun mergeCategories(local: List<Category>, remote: List<Category>): List<Category> {
        val byId = LinkedHashMap<String, Category>()
        for (c in local) byId[c.id] = c
        for (rc in remote) {
            val lc = byId[rc.id]
            if (lc == null) {
                byId[rc.id] = rc
            } else {
                val lTime = maxOf(lc.updatedAt, lc.deletedAt ?: 0L)
                val rTime = maxOf(rc.updatedAt, rc.deletedAt ?: 0L)
                byId[rc.id] = if (rTime > lTime) {
                    rc.copy(collapsed = lc.collapsed)
                } else {
                    lc
                }
            }
        }
        return byId.values.toList()
    }

    private fun mergeTodos(local: List<Todo>, remote: List<Todo>): List<Todo> {
        val byId = LinkedHashMap<String, Todo>()
        for (t in local) byId[t.id] = t
        for (rt in remote) {
            val lt = byId[rt.id]
            if (lt == null) {
                byId[rt.id] = rt
            } else {
                val lTime = maxOf(lt.updatedAt, lt.deletedAt ?: 0L, lt.doneAt ?: 0L, lt.createdAt)
                val rTime = maxOf(rt.updatedAt, rt.deletedAt ?: 0L, rt.doneAt ?: 0L, rt.createdAt)
                byId[rt.id] = if (rTime > lTime) rt else lt
            }
        }
        return byId.values.toList()
    }

    private fun mergeHabits(local: List<Habit>, remote: List<Habit>, logCutoff: Long): List<Habit> {
        val byId = LinkedHashMap<String, Habit>()
        for (h in local) byId[h.id] = h
        for (rh in remote) {
            val lh = byId[rh.id]
            byId[rh.id] = if (lh == null) rh else mergeHabitPair(lh, rh, logCutoff)
        }
        return byId.values.toList()
    }

    private fun mergeHabitPair(local: Habit, remote: Habit, logCutoff: Long): Habit {
        val lMetaTs = maxOf(local.updatedAt, local.deletedAt ?: 0L, local.createdAt)
        val rMetaTs = maxOf(remote.updatedAt, remote.deletedAt ?: 0L, remote.createdAt)
        val base = if (rMetaTs > lMetaTs) remote else local

        val lDone = local.completedDates.toHashSet()
        val rDone = remote.completedDates.toHashSet()
        val allDates = TreeSet<String>()
        allDates.addAll(local.completedDates)
        allDates.addAll(remote.completedDates)
        allDates.addAll(local.checkUpdatedAt.keys)
        allDates.addAll(remote.checkUpdatedAt.keys)

        val mergedDates = ArrayList<String>()
        val mergedLog = TreeMap<String, Long>()
        for (d in allDates) {
            val lIn = d in lDone
            val rIn = d in rDone
            val lTs = local.checkUpdatedAt[d] ?: if (lIn) maxOf(local.updatedAt, 1L) else 0L
            val rTs = remote.checkUpdatedAt[d] ?: if (rIn) maxOf(remote.updatedAt, 1L) else 0L

            val (chosenDone, chosenTs) = when {
                rTs > lTs -> rIn to rTs
                lTs > rTs -> lIn to lTs
                else -> (lIn || rIn) to lTs
            }

            if (chosenDone) mergedDates.add(d)
            if (chosenTs >= logCutoff && chosenTs > 0L) mergedLog[d] = chosenTs
        }

        return base.copy(
            completedDates = mergedDates,
            checkUpdatedAt = mergedLog,
            updatedAt = maxOf(local.updatedAt, remote.updatedAt),
        )
    }

    private fun mergeMemos(local: List<Memo>, remote: List<Memo>): List<Memo> {
        val byId = LinkedHashMap<String, Memo>()
        for (m in local) byId[m.id] = m
        for (rm in remote) {
            val lm = byId[rm.id]
            if (lm == null) {
                byId[rm.id] = rm
            } else {
                val lTime = maxOf(lm.updatedAt, lm.deletedAt ?: 0L, lm.archivedAt ?: 0L, lm.createdAt)
                val rTime = maxOf(rm.updatedAt, rm.deletedAt ?: 0L, rm.archivedAt ?: 0L, rm.createdAt)
                byId[rm.id] = if (rTime > lTime) rm else lm
            }
        }
        return byId.values.toList()
    }
}

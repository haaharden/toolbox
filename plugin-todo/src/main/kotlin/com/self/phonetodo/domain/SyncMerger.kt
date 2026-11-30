package com.self.phonetodo.domain

import com.self.phonetodo.model.Category
import com.self.phonetodo.model.DATA_VERSION
import com.self.phonetodo.model.Habit
import com.self.phonetodo.model.Memo
import com.self.phonetodo.model.Plan
import com.self.phonetodo.model.StageFocus
import com.self.phonetodo.model.Todo
import com.self.phonetodo.model.TodoData
import java.util.TreeMap
import java.util.TreeSet

/**
 * Deterministic per-item LWW + deletedAt tombstone merger with 30-day tombstone pruning
 * and per-date CRDT merging for habit check-ins.
 *
 * v6 backward compatibility:
 * When merging against a legacy v5 (or older) client such as DeskTodo v5 that does not know about
 * `plans`, `stageFocus`, or `Todo.planId`/`Habit.planId`, local plan links and plans are safely
 * preserved instead of being stripped on remote edits.
 */
object SyncMerger {

    const val TOMBSTONE_TTL_MS = 30L * 86_400_000L
    const val HABIT_LOG_TTL_MS = 90L * 86_400_000L
    private const val PLAN_SCHEMA_MIN_VERSION = 6

    fun isSemanticallyEqual(a: TodoData, b: TodoData): Boolean {
        if (a.todos != b.todos) return false
        if (a.habits != b.habits) return false
        if (a.memos != b.memos) return false
        if (a.memoLastTidiedAt != b.memoLastTidiedAt) return false
        if (a.plans != b.plans) return false
        if (a.stageFocus != b.stageFocus) return false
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
        val remoteKnowsPlans = remote.version >= PLAN_SCHEMA_MIN_VERSION
        val localKnowsPlans = local.version >= PLAN_SCHEMA_MIN_VERSION

        val mergedCategories = mergeCategories(local.categories, remote.categories)
            .filter { it.deletedAt == null || it.deletedAt >= cutoff }
        val mergedTodos = mergeTodos(
            local = local.todos,
            remote = remote.todos,
            localKnowsPlans = localKnowsPlans,
            remoteKnowsPlans = remoteKnowsPlans,
        ).filter { it.deletedAt == null || it.deletedAt >= cutoff }
        val mergedHabits = mergeHabits(
            local = local.habits,
            remote = remote.habits,
            logCutoff = logCutoff,
            localKnowsPlans = localKnowsPlans,
            remoteKnowsPlans = remoteKnowsPlans,
        ).filter { it.deletedAt == null || it.deletedAt >= cutoff }
        val mergedMemos = mergeMemos(local.memos, remote.memos)
            .filter { it.deletedAt == null || it.deletedAt >= cutoff }
        val mergedPlans = mergePlans(local.plans, remote.plans)
            .filter { it.deletedAt == null || it.deletedAt >= cutoff }
        val mergedStageFocus = mergeStageFocus(local.stageFocus, remote.stageFocus)
        val mergedTidiedAt = listOfNotNull(local.memoLastTidiedAt, remote.memoLastTidiedAt).maxOrNull()

        return TodoData(
            version = DATA_VERSION,
            categories = mergedCategories,
            inboxCollapsed = local.inboxCollapsed,
            todos = mergedTodos,
            habits = mergedHabits,
            memos = mergedMemos,
            memoLastTidiedAt = mergedTidiedAt,
            plans = mergedPlans,
            stageFocus = mergedStageFocus,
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

    private fun mergeTodos(
        local: List<Todo>,
        remote: List<Todo>,
        localKnowsPlans: Boolean,
        remoteKnowsPlans: Boolean,
    ): List<Todo> {
        val byId = LinkedHashMap<String, Todo>()
        for (t in local) byId[t.id] = t
        for (rt in remote) {
            val lt = byId[rt.id]
            if (lt == null) {
                byId[rt.id] = rt
            } else {
                val lTime = maxOf(lt.updatedAt, lt.deletedAt ?: 0L, lt.doneAt ?: 0L, lt.createdAt)
                val rTime = maxOf(rt.updatedAt, rt.deletedAt ?: 0L, rt.doneAt ?: 0L, rt.createdAt)
                byId[rt.id] = if (rTime > lTime) {
                    if (!remoteKnowsPlans && rt.planId == null && lt.planId != null) {
                        rt.copy(planId = lt.planId)
                    } else {
                        rt
                    }
                } else {
                    if (!localKnowsPlans && lt.planId == null && rt.planId != null) {
                        lt.copy(planId = rt.planId)
                    } else {
                        lt
                    }
                }
            }
        }
        return byId.values.toList()
    }

    private fun mergeHabits(
        local: List<Habit>,
        remote: List<Habit>,
        logCutoff: Long,
        localKnowsPlans: Boolean,
        remoteKnowsPlans: Boolean,
    ): List<Habit> {
        val byId = LinkedHashMap<String, Habit>()
        for (h in local) byId[h.id] = h
        for (rh in remote) {
            val lh = byId[rh.id]
            byId[rh.id] = if (lh == null) {
                rh
            } else {
                mergeHabitPair(lh, rh, logCutoff, localKnowsPlans, remoteKnowsPlans)
            }
        }
        return byId.values.toList()
    }

    private fun mergeHabitPair(
        local: Habit,
        remote: Habit,
        logCutoff: Long,
        localKnowsPlans: Boolean,
        remoteKnowsPlans: Boolean,
    ): Habit {
        val lMetaTs = maxOf(local.updatedAt, local.deletedAt ?: 0L, local.createdAt)
        val rMetaTs = maxOf(remote.updatedAt, remote.deletedAt ?: 0L, remote.createdAt)
        val base = if (rMetaTs > lMetaTs) {
            if (!remoteKnowsPlans && remote.planId == null && local.planId != null) {
                remote.copy(planId = local.planId)
            } else {
                remote
            }
        } else {
            if (!localKnowsPlans && local.planId == null && remote.planId != null) {
                local.copy(planId = remote.planId)
            } else {
                local
            }
        }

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

    private fun mergePlans(local: List<Plan>, remote: List<Plan>): List<Plan> {
        val byId = LinkedHashMap<String, Plan>()
        for (p in local) byId[p.id] = p
        for (rp in remote) {
            val lp = byId[rp.id]
            if (lp == null) {
                byId[rp.id] = rp
            } else {
                val lTime = maxOf(lp.updatedAt, lp.deletedAt ?: 0L, lp.createdAt)
                val rTime = maxOf(rp.updatedAt, rp.deletedAt ?: 0L, rp.createdAt)
                byId[rp.id] = if (rTime > lTime) rp else lp
            }
        }
        return byId.values.toList()
    }

    private fun mergeStageFocus(local: StageFocus, remote: StageFocus): StageFocus =
        if (remote.updatedAt > local.updatedAt) remote else local
}

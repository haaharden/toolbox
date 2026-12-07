package com.self.phonetodo.data

import android.content.Context
import com.self.phonetodo.domain.editedField
import com.self.phonetodo.domain.effectiveTs
import com.self.phonetodo.domain.monotonicTs
import com.self.phonetodo.domain.RewardEngine
import com.self.phonetodo.model.Habit
import com.self.phonetodo.model.Plan
import com.self.phonetodo.model.REWARD_DATA_VERSION
import com.self.phonetodo.model.RewardData
import com.self.phonetodo.model.RewardItem
import com.self.phonetodo.model.RewardLedgerEntry
import com.self.phonetodo.model.RewardLedgerKind
import com.self.phonetodo.model.RewardRule
import com.self.phonetodo.model.RewardTriggerKind
import com.self.phonetodo.model.Todo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

data class RewardGrantResult(
    val totalPoints: Int,
    val entries: List<RewardLedgerEntry>,
) {
    val awarded: Boolean get() = totalPoints > 0 && entries.isNotEmpty()
}

data class UsageSettlementResult(
    val dayKey: String,
    val alreadySettled: Boolean,
    val totalPoints: Int,
    val matchedRuleNames: List<String>,
)

class RewardRepository internal constructor(private val dataDir: File) {

    constructor(context: Context) : this(File(context.filesDir, "phone-todo-data"))

    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    private val lock = Any()
    private val dataFile = File(dataDir.apply { mkdirs() }, "rewards.json")
    private val backupFile = File(dataDir, "rewards.json.bak")

    private val _data = MutableStateFlow(loadInitial())
    val data: StateFlow<RewardData> = _data.asStateFlow()

    @Volatile
    var onDataMutated: ((RewardData, Boolean) -> Unit)? = null

    private fun loadInitial(): RewardData {
        if (!dataFile.exists()) {
            val defaults = RewardEngine.defaultRewardData()
            runCatching { writeAtomically(defaults) }
            return defaults
        }
        val primary = runCatching {
            json.decodeFromString<RewardData>(dataFile.readText(Charsets.UTF_8))
        }.getOrNull()
        if (primary != null) return primary

        val backup = if (backupFile.isFile) {
            runCatching { json.decodeFromString<RewardData>(backupFile.readText(Charsets.UTF_8)) }.getOrNull()
        } else {
            null
        }
        return backup ?: RewardEngine.defaultRewardData()
    }

    private fun writeAtomically(next: RewardData) {
        dataDir.mkdirs()
        if (dataFile.isFile) {
            runCatching { dataFile.copyTo(backupFile, overwrite = true) }
        }
        val tmp = File(dataDir, "rewards.json.tmp")
        tmp.writeText(json.encodeToString(RewardData.serializer(), next), Charsets.UTF_8)
        if (!tmp.renameTo(dataFile)) {
            tmp.copyTo(dataFile, overwrite = true)
            tmp.delete()
        }
    }

    private inline fun mutate(
        triggerSync: Boolean = true,
        transform: (RewardData) -> RewardData,
    ): RewardData {
        val next = synchronized(lock) {
            val current = _data.value
            val updated = transform(current).copy(version = REWARD_DATA_VERSION)
            if (updated == current) return current
            writeAtomically(updated)
            _data.value = updated
            updated
        }
        onDataMutated?.invoke(next, triggerSync)
        return next
    }

    // ─── Linked Auto-Awards (Todo / Habit / Plan) ────────────────────────────

    fun applyTodoToggle(result: TodoToggleResult, dayKey: String, nowMs: Long = System.currentTimeMillis()): RewardGrantResult {
        if (result.previous.done) {
            for ((before, after) in result.changes) {
                if (before.done && !after.done) revokeForTodoUncompleted(before.id, nowMs = nowMs)
            }
            return RewardGrantResult(0, emptyList())
        }
        return awardForTodosCompleted(listOfNotNull(result.previous, result.completedParent), dayKey, nowMs)
    }

    fun awardForTodoCompleted(
        todo: Todo,
        dayKey: String,
        nowMs: Long = System.currentTimeMillis(),
    ): RewardGrantResult = awardForTodosCompleted(listOf(todo), dayKey, nowMs)

    private fun awardForTodosCompleted(todos: List<Todo>, dayKey: String, nowMs: Long): RewardGrantResult {
        val granted = mutableListOf<RewardLedgerEntry>()
        mutate { cur ->
            var updated = cur
            for (todo in todos) {
                val activeKeys = updated.activeLedger().mapNotNull { it.sourceKey }.toSet()
                val newEntries = RewardEngine.matchTodoRules(todo, updated, dayKey).mapNotNull { rule ->
                    val source = RewardEngine.todoSourceKey(todo.id, dayKey, rule.id)
                    if (source in activeKeys) return@mapNotNull null
                    RewardLedgerEntry(
                        id = newId("led"),
                        kind = RewardLedgerKind.EARN,
                        pointsDelta = rule.points,
                        title = rule.name,
                        detail = todo.text.take(40),
                        ruleId = rule.id,
                        dayKey = dayKey,
                        sourceKey = source,
                        createdAt = updated.ledger.nextAwardTimestamp(source, nowMs),
                    )
                }
                if (newEntries.isEmpty()) continue
                granted.addAll(newEntries)
                updated = updated.copy(ledger = RewardEngine.normalizeLedger(newEntries + updated.ledger))
            }
            updated
        }
        return RewardGrantResult(granted.sumOf { it.pointsDelta }, granted)
    }

    fun revokeForTodoUncompleted(
        todoId: String,
        dayKey: String? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): Int {
        var reversed = 0
        val prefix = "todo:$todoId:"
        mutate { cur ->
            val candidates = cur.activeLedger().filter { it.sourceKey?.startsWith(prefix) == true }
            val day = dayKey ?: candidates.maxOfOrNull { it.dayKey } ?: return@mutate cur
            val matchingIds = candidates.asSequence()
                .filter { it.dayKey == day }
                .map { it.id }
                .toSet()
            if (matchingIds.isEmpty()) return@mutate cur
            val nextLedger = cur.ledger.map { entry ->
                if (entry.id in matchingIds) {
                    reversed += entry.pointsDelta
                    entry.revoke(nowMs)
                } else {
                    entry
                }
            }
            cur.copy(ledger = RewardEngine.normalizeLedger(nextLedger))
        }
        return reversed
    }

    fun awardForHabitChecked(
        habit: Habit,
        dayKey: String,
        nowMs: Long = System.currentTimeMillis(),
    ): RewardGrantResult {
        var granted = emptyList<RewardLedgerEntry>()
        mutate { cur ->
            val activeKeys = cur.activeLedger().mapNotNull { it.sourceKey }.toSet()
            val matched = RewardEngine.matchHabitRules(habit, cur, dayKey)
            val newEntries = matched.mapNotNull { rule ->
                val sk = RewardEngine.habitSourceKey(habit.id, dayKey, rule.id)
                if (sk in activeKeys) return@mapNotNull null
                RewardLedgerEntry(
                    id = newId("led"),
                    kind = RewardLedgerKind.EARN,
                    pointsDelta = rule.points,
                    title = rule.name,
                    detail = habit.name.take(40),
                    ruleId = rule.id,
                    dayKey = dayKey,
                    sourceKey = sk,
                    createdAt = cur.ledger.nextAwardTimestamp(sk, nowMs),
                )
            }
            if (newEntries.isEmpty()) return@mutate cur
            granted = newEntries
            cur.copy(ledger = RewardEngine.normalizeLedger(newEntries + cur.ledger))
        }
        return RewardGrantResult(granted.sumOf { it.pointsDelta }, granted)
    }

    fun revokeForHabitUnchecked(
        habitId: String,
        dayKey: String,
        nowMs: Long = System.currentTimeMillis(),
    ): Int {
        var reversed = 0
        val prefix = "habit:$habitId:$dayKey:"
        mutate { cur ->
            val matchingIds = cur.activeLedger()
                .filter { it.sourceKey?.startsWith(prefix) == true }
                .map { it.id }
                .toSet()
            if (matchingIds.isEmpty()) return@mutate cur
            cur.copy(
                ledger = cur.ledger.map { entry ->
                    if (entry.id in matchingIds) {
                        reversed += entry.pointsDelta
                        entry.revoke(nowMs)
                    } else {
                        entry
                    }
                },
            )
        }
        return reversed
    }

    fun awardForPlanCompleted(
        plan: Plan,
        dayKey: String,
        nowMs: Long = System.currentTimeMillis(),
    ): RewardGrantResult {
        var granted = emptyList<RewardLedgerEntry>()
        mutate { cur ->
            val activeKeys = cur.activeLedger().mapNotNull { it.sourceKey }.toSet()
            val matched = RewardEngine.matchPlanRules(plan, cur, dayKey)
            val newEntries = matched.mapNotNull { rule ->
                val sk = RewardEngine.planSourceKey(plan.id, rule.id)
                if (sk in activeKeys) return@mapNotNull null
                RewardLedgerEntry(
                    id = newId("led"),
                    kind = RewardLedgerKind.EARN,
                    pointsDelta = rule.points,
                    title = rule.name,
                    detail = plan.title.take(40),
                    ruleId = rule.id,
                    dayKey = dayKey,
                    sourceKey = sk,
                    createdAt = cur.ledger.nextAwardTimestamp(sk, nowMs),
                )
            }
            if (newEntries.isEmpty()) return@mutate cur
            granted = newEntries
            cur.copy(ledger = RewardEngine.normalizeLedger(newEntries + cur.ledger))
        }
        return RewardGrantResult(granted.sumOf { it.pointsDelta }, granted)
    }

    fun revokeForPlanUncompleted(
        planId: String,
        nowMs: Long = System.currentTimeMillis(),
    ): Int {
        var reversed = 0
        val prefix = "plan:$planId:"
        mutate { cur ->
            val matchingIds = cur.activeLedger()
                .filter { it.sourceKey?.startsWith(prefix) == true }
                .map { it.id }
                .toSet()
            if (matchingIds.isEmpty()) return@mutate cur
            cur.copy(
                ledger = cur.ledger.map { entry ->
                    if (entry.id in matchingIds) {
                        reversed += entry.pointsDelta
                        entry.revoke(nowMs)
                    } else {
                        entry
                    }
                },
            )
        }
        return reversed
    }

    // ─── Phone Discipline Auto-Settlement ────────────────────────────────────

    fun settlePhoneUsageForDay(
        targetDayKey: String,
        unlocks: Int,
        screenMillis: Long,
        force: Boolean = false,
        nowMs: Long = System.currentTimeMillis(),
    ): UsageSettlementResult {
        // Avoid handing out phantom awards on brand-new installs where yesterday had 0 recorded usage
        if (!force && unlocks <= 0 && screenMillis <= 0L) {
            return UsageSettlementResult(targetDayKey, alreadySettled = true, totalPoints = 0, matchedRuleNames = emptyList())
        }
        var alreadySettled = false
        var awardedTotal = 0
        var ruleNames = emptyList<String>()

        mutate { cur ->
            if (!force && targetDayKey in cur.settledUsageDays) {
                alreadySettled = true
                return@mutate cur
            }
            val screenMinutes = (screenMillis / 60_000L).toInt().coerceAtLeast(0)
            val usagePrefix = "usage:$targetDayKey:"
            val cleanedLedger = if (force) {
                cur.ledger.map { e ->
                    if (e.revokedAt == null && e.sourceKey?.startsWith(usagePrefix) == true) {
                        e.revoke(nowMs)
                    } else {
                        e
                    }
                }
            } else {
                cur.ledger
            }
            val activeKeys = cleanedLedger.filter { it.revokedAt == null }.mapNotNull { it.sourceKey }.toSet()
            val matched = RewardEngine.evaluatePhoneUsageRules(unlocks, screenMinutes, cur.rules)
            val newEntries = matched.mapNotNull { rule ->
                val sk = RewardEngine.usageSourceKey(targetDayKey, rule.id)
                if (sk in activeKeys) return@mapNotNull null
                RewardLedgerEntry(
                    id = newId("led"),
                    kind = RewardLedgerKind.EARN,
                    pointsDelta = rule.points,
                    title = "手机克制 · ${rule.name}",
                    detail = "$targetDayKey：解锁 $unlocks 次 · 屏幕 ${screenMinutes} 分钟",
                    ruleId = rule.id,
                    dayKey = targetDayKey,
                    sourceKey = sk,
                    createdAt = cleanedLedger.nextAwardTimestamp(sk, nowMs),
                )
            }
            awardedTotal = newEntries.sumOf { it.pointsDelta }
            ruleNames = matched.map { it.name }
            val nextSettled = (cur.settledUsageDays + targetDayKey).distinct().sorted().takeLast(180)
            cur.copy(
                ledger = RewardEngine.normalizeLedger(newEntries + cleanedLedger),
                settledUsageDays = nextSettled,
            )
        }
        return UsageSettlementResult(
            dayKey = targetDayKey,
            alreadySettled = alreadySettled,
            totalPoints = awardedTotal,
            matchedRuleNames = ruleNames,
        )
    }

    // ─── Manual Actions, Custom Bonus & Redemptions ──────────────────────────

    fun triggerManualRule(
        ruleId: String,
        dayKey: String,
        detail: String = "",
        nowMs: Long = System.currentTimeMillis(),
    ): Result<RewardLedgerEntry> {
        val cur = _data.value
        val rule = cur.enabledRules().firstOrNull {
            it.id == ruleId && it.triggerKind == RewardTriggerKind.MANUAL_ACTION
        } ?: return Result.failure(IllegalArgumentException("未找到可用的快捷加分规则"))

        val limit = rule.dailyLimit
        if (limit != null && limit > 0) {
            val used = cur.todayTriggerCount(rule.id, dayKey)
            if (used >= limit) {
                return Result.failure(IllegalStateException("「${rule.name}」今日已达上限（$used/$limit）"))
            }
        }

        val entry = RewardLedgerEntry(
            id = newId("led"),
            kind = RewardLedgerKind.EARN,
            pointsDelta = rule.points,
            title = rule.name,
            detail = detail.trim(),
            ruleId = rule.id,
            dayKey = dayKey,
            createdAt = nowMs,
        )
        mutate { c -> c.copy(ledger = RewardEngine.normalizeLedger(listOf(entry) + c.ledger)) }
        return Result.success(entry)
    }

    fun addCustomBonus(
        title: String,
        points: Int,
        detail: String = "",
        dayKey: String,
        nowMs: Long = System.currentTimeMillis(),
    ): Result<RewardLedgerEntry> {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return Result.failure(IllegalArgumentException("名称不能为空"))
        if (points <= 0) return Result.failure(IllegalArgumentException("加分数值需大于 0"))
        val entry = RewardLedgerEntry(
            id = newId("led"),
            kind = RewardLedgerKind.ADJUST,
            pointsDelta = points,
            title = cleanTitle,
            detail = detail.trim(),
            dayKey = dayKey,
            createdAt = nowMs,
        )
        mutate { c -> c.copy(ledger = RewardEngine.normalizeLedger(listOf(entry) + c.ledger)) }
        return Result.success(entry)
    }

    fun redeemReward(
        rewardItemId: String,
        dayKey: String,
        nowMs: Long = System.currentTimeMillis(),
    ): Result<RewardLedgerEntry> {
        val cur = _data.value
        val item = cur.activeRewards().firstOrNull { it.id == rewardItemId }
            ?: return Result.failure(IllegalArgumentException("未找到该奖励项"))
        val bal = cur.availableBalance()
        if (bal < item.cost) {
            return Result.failure(IllegalStateException("积分不足（当前 $bal，需要 ${item.cost}）"))
        }
        val entry = RewardLedgerEntry(
            id = newId("led"),
            kind = RewardLedgerKind.REDEEM,
            pointsDelta = -item.cost,
            title = "兑换 · ${item.name}",
            detail = item.note,
            rewardItemId = item.id,
            dayKey = dayKey,
            createdAt = nowMs,
        )
        mutate { c -> c.copy(ledger = RewardEngine.normalizeLedger(listOf(entry) + c.ledger)) }
        return Result.success(entry)
    }

    fun revokeEntry(entryId: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        var found = false
        mutate { cur ->
            val next = cur.ledger.map { e ->
                if (e.id == entryId && (e.revokedAt == null || (e.sourceKey != null && e.revokedAt == e.createdAt))) {
                    found = true
                    e.revoke(nowMs)
                } else {
                    e
                }
            }
            if (!found) cur else cur.copy(ledger = RewardEngine.normalizeLedger(next))
        }
        return found
    }

    fun revokeEntries(entryIds: Collection<String>, nowMs: Long = System.currentTimeMillis()): Int {
        if (entryIds.isEmpty()) return 0
        val idSet = entryIds.toSet()
        var count = 0
        mutate { cur ->
            val next = cur.ledger.map { e ->
                if (e.id in idSet && (e.revokedAt == null || (e.sourceKey != null && e.revokedAt == e.createdAt))) {
                    count++
                    e.revoke(nowMs)
                } else {
                    e
                }
            }
            if (count == 0) cur else cur.copy(ledger = RewardEngine.normalizeLedger(next))
        }
        return count
    }

    // ─── Dynamic Rule & Reward Pool CRUD ─────────────────────────────────────

    fun saveRule(rule: RewardRule, nowMs: Long = System.currentTimeMillis()): RewardRule =
        persistRule(rule, null, nowMs) ?: rule

    internal fun saveRule(initial: RewardRule?, draft: RewardRule): RewardRule? =
        persistRule(draft, initial, System.currentTimeMillis())

    private fun persistRule(rule: RewardRule, initial: RewardRule?, nowMs: Long): RewardRule? {
        val clean = rule.copy(
            id = rule.id.ifBlank { newId("rule") },
            name = rule.name.trim(),
            points = rule.points.coerceIn(1, 9999),
            dailyLimit = rule.dailyLimit?.takeIf { it > 0 },
            maxUnlocks = rule.maxUnlocks.coerceIn(1, 500),
            maxScreenMinutes = rule.maxScreenMinutes.coerceIn(5, 1440),
        )
        var saved: RewardRule? = null
        mutate { cur ->
            val current = cur.rules.firstOrNull { it.id == clean.id }
            if (current?.deletedAt != null) return@mutate cur
            if (current == null) {
                if (initial != null) return@mutate cur
                val created = clean.copy(createdAt = nowMs, updatedAt = nowMs, deletedAt = null)
                saved = created
                return@mutate cur.copy(rules = cur.rules + created)
            }
            val draft = if (initial == null) clean else {
                current.copy(
                    name = editedField(initial.name.trim(), clean.name, current.name),
                    points = editedField(initial.points.coerceIn(1, 9999), clean.points, current.points),
                    triggerKind = editedField(initial.triggerKind, clean.triggerKind, current.triggerKind),
                    dailyLimit = editedField(initial.dailyLimit?.takeIf { it > 0 }, clean.dailyLimit, current.dailyLimit),
                    iconKey = editedField(initial.iconKey, clean.iconKey, current.iconKey),
                    todoScope = editedField(initial.todoScope, clean.todoScope, current.todoScope),
                    categoryId = editedField(initial.categoryId, clean.categoryId, current.categoryId),
                    planId = editedField(initial.planId, clean.planId, current.planId),
                    keyword = editedField(initial.keyword.trim(), clean.keyword, current.keyword),
                    habitId = editedField(initial.habitId, clean.habitId, current.habitId),
                    planScope = editedField(initial.planScope, clean.planScope, current.planScope),
                    usageMetric = editedField(initial.usageMetric, clean.usageMetric, current.usageMetric),
                    maxUnlocks = editedField(initial.maxUnlocks.coerceIn(1, 500), clean.maxUnlocks, current.maxUnlocks),
                    maxScreenMinutes = editedField(initial.maxScreenMinutes.coerceIn(5, 1440), clean.maxScreenMinutes, current.maxScreenMinutes),
                    tierGroup = editedField(initial.tierGroup, clean.tierGroup, current.tierGroup),
                )
            }
            val normalized = draft.copy(createdAt = current.createdAt, updatedAt = current.updatedAt, deletedAt = null)
            if (normalized == current) {
                saved = current
                return@mutate cur
            }
            val updated = normalized.copy(updatedAt = monotonicTs(nowMs, current.effectiveTs()))
            saved = updated
            cur.copy(rules = cur.rules.map { if (it.id == current.id) updated else it })
        }
        return saved
    }

    fun toggleRuleEnabled(ruleId: String, enabled: Boolean, nowMs: Long = System.currentTimeMillis()) {
        mutate { cur ->
            cur.copy(
                rules = cur.rules.map { r ->
                    if (r.id == ruleId && r.deletedAt == null && r.enabled != enabled) {
                        r.copy(enabled = enabled, updatedAt = monotonicTs(nowMs, r.effectiveTs()))
                    } else r
                },
            )
        }
    }

    fun deleteRule(ruleId: String, nowMs: Long = System.currentTimeMillis()) {
        mutate { cur ->
            cur.copy(
                rules = cur.rules.map { r ->
                    if (r.id == ruleId && r.deletedAt == null) {
                        val at = monotonicTs(nowMs, r.effectiveTs())
                        r.copy(deletedAt = at, updatedAt = at)
                    } else r
                },
            )
        }
    }

    fun saveRewardItem(item: RewardItem, nowMs: Long = System.currentTimeMillis()): RewardItem =
        persistRewardItem(item, null, nowMs) ?: item

    internal fun saveRewardItem(initial: RewardItem?, draft: RewardItem): RewardItem? =
        persistRewardItem(draft, initial, System.currentTimeMillis())

    private fun persistRewardItem(item: RewardItem, initial: RewardItem?, nowMs: Long): RewardItem? {
        val clean = item.copy(
            id = item.id.ifBlank { newId("rew") },
            name = item.name.trim(),
            cost = item.cost.coerceIn(1, 99999),
            note = item.note.trim(),
        )
        var saved: RewardItem? = null
        mutate { cur ->
            val current = cur.rewards.firstOrNull { it.id == clean.id }
            if (current?.deletedAt != null) return@mutate cur
            if (current == null) {
                if (initial != null) return@mutate cur
                val created = clean.copy(createdAt = nowMs, updatedAt = nowMs, deletedAt = null)
                saved = created
                return@mutate cur.copy(rewards = cur.rewards + created)
            }
            val draft = if (initial == null) clean else {
                current.copy(
                    name = editedField(initial.name.trim(), clean.name, current.name),
                    cost = editedField(initial.cost.coerceIn(1, 99999), clean.cost, current.cost),
                    note = editedField(initial.note.trim(), clean.note, current.note),
                    iconKey = editedField(initial.iconKey, clean.iconKey, current.iconKey),
                    enabled = editedField(initial.enabled, clean.enabled, current.enabled),
                )
            }
            val normalized = draft.copy(createdAt = current.createdAt, updatedAt = current.updatedAt, deletedAt = null)
            if (normalized == current) {
                saved = current
                return@mutate cur
            }
            val updated = normalized.copy(updatedAt = monotonicTs(nowMs, current.effectiveTs()))
            saved = updated
            cur.copy(rewards = cur.rewards.map { if (it.id == current.id) updated else it })
        }
        return saved
    }

    fun deleteRewardItem(itemId: String, nowMs: Long = System.currentTimeMillis()) {
        mutate { cur ->
            cur.copy(
                rewards = cur.rewards.map { item ->
                    if (item.id == itemId && item.deletedAt == null) {
                        val at = monotonicTs(nowMs, item.effectiveTs())
                        item.copy(deletedAt = at, updatedAt = at)
                    } else item
                },
            )
        }
    }

    fun mergeFromSync(incoming: RewardData, nowMs: Long = System.currentTimeMillis()): RewardData {
        val result = synchronized(lock) {
            val current = _data.value
            val merged = RewardEngine.merge(current, incoming, nowMs)
            if (RewardEngine.isSemanticallyEqual(current, merged)) return current
            writeAtomically(merged)
            _data.value = merged
            merged
        }
        onDataMutated?.invoke(result, false)
        return result
    }

    // Reserve revokedAt == createdAt for deduplication markers on source-linked entries.
    private fun RewardLedgerEntry.revoke(nowMs: Long): RewardLedgerEntry =
        copy(revokedAt = if (sourceKey == null || nowMs > createdAt) nowMs else createdAt + 1)

    private fun List<RewardLedgerEntry>.nextAwardTimestamp(source: String, nowMs: Long): Long =
        maxOf(nowMs, asSequence().filter { it.sourceKey == source }.mapNotNull { it.revokedAt }.maxOrNull() ?: nowMs)

    private fun newId(prefix: String): String =
        "${prefix}_${UUID.randomUUID().toString().replace("-", "").take(10)}"
}

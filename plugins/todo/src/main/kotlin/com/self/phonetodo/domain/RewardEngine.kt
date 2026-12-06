package com.self.phonetodo.domain

import com.self.phonetodo.model.Habit
import com.self.phonetodo.model.PhoneUsageMetric
import com.self.phonetodo.model.Plan
import com.self.phonetodo.model.PlanMatchScope
import com.self.phonetodo.model.REWARD_DATA_VERSION
import com.self.phonetodo.model.RewardData
import com.self.phonetodo.model.RewardItem
import com.self.phonetodo.model.RewardLedgerEntry
import com.self.phonetodo.model.RewardRule
import com.self.phonetodo.model.RewardTriggerKind
import com.self.phonetodo.model.TodayUsageRewardPreview
import com.self.phonetodo.model.Todo
import com.self.phonetodo.model.TodoMatchScope
import com.self.phonetodo.model.UsageMetricProgress

/**
 * Pure, deterministic ADHD-friendly reward rule evaluator & sync merger.
 * Depends strictly on `com.self.phonetodo.model` (enforced by ArchitectureGuardTest).
 */
object RewardEngine {

    private const val LEDGER_MAX_ENTRIES = 600
    private val ruleOrder = syncRecordOrder(RewardRule.serializer(), RewardRule::deletedAt) {
        maxOf(it.createdAt, it.updatedAt, it.deletedAt ?: 0L)
    }
    private val rewardOrder = syncRecordOrder(RewardItem.serializer(), RewardItem::deletedAt) {
        maxOf(it.createdAt, it.updatedAt, it.deletedAt ?: 0L)
    }
    private val ledgerOrder = compareBy(RewardLedgerEntry::createdAt).thenBy(RewardLedgerEntry::id)
    private val ledgerOutputOrder = compareByDescending(RewardLedgerEntry::createdAt).thenBy(RewardLedgerEntry::id)
    private val ledgerPayloadOrder = compareBy(RewardLedgerEntry::createdAt).thenComparator { a, b ->
        compareSyncPayload(a.copy(revokedAt = null), b.copy(revokedAt = null), RewardLedgerEntry.serializer())
    }

    fun defaultRewardData(nowMs: Long = System.currentTimeMillis()): RewardData = RewardData(
        version = REWARD_DATA_VERSION,
        rules = defaultRules(nowMs),
        rewards = defaultRewards(nowMs),
        ledger = emptyList(),
        settledUsageDays = emptyList(),
    )

    fun defaultRules(nowMs: Long = System.currentTimeMillis()): List<RewardRule> = listOf(
        // 1. One-tap Manual Actions (ADHD-friendly: reward starting & studying!)
        RewardRule(
            id = "rule_manual_study",
            name = "今日学习 25 分钟",
            points = 20,
            triggerKind = RewardTriggerKind.MANUAL_ACTION,
            dailyLimit = 6,
            iconKey = "study",
            createdAt = nowMs,
            updatedAt = nowMs,
        ),
        RewardRule(
            id = "rule_manual_start",
            name = "克服拖延启动 5 分钟",
            points = 10,
            triggerKind = RewardTriggerKind.MANUAL_ACTION,
            dailyLimit = 5,
            iconKey = "bolt",
            createdAt = nowMs + 1,
            updatedAt = nowMs + 1,
        ),
        RewardRule(
            id = "rule_manual_exercise",
            name = "运动 / 活动身体",
            points = 20,
            triggerKind = RewardTriggerKind.MANUAL_ACTION,
            dailyLimit = 2,
            iconKey = "fitness",
            createdAt = nowMs + 2,
            updatedAt = nowMs + 2,
        ),
        RewardRule(
            id = "rule_manual_putdown",
            name = "按时放下手机",
            points = 15,
            triggerKind = RewardTriggerKind.MANUAL_ACTION,
            dailyLimit = 2,
            iconKey = "phone",
            createdAt = nowMs + 3,
            updatedAt = nowMs + 3,
        ),
        // 2. Todo auto-link rules
        RewardRule(
            id = "rule_todo_basic",
            name = "完成一条待办",
            points = 5,
            triggerKind = RewardTriggerKind.TODO_COMPLETE,
            dailyLimit = 12,
            iconKey = "check",
            todoScope = TodoMatchScope.TOP_LEVEL_ONLY,
            createdAt = nowMs + 10,
            updatedAt = nowMs + 10,
        ),
        RewardRule(
            id = "rule_todo_pinned",
            name = "置顶关键待办加成",
            points = 10,
            triggerKind = RewardTriggerKind.TODO_COMPLETE,
            dailyLimit = 6,
            iconKey = "star",
            todoScope = TodoMatchScope.PINNED_ONLY,
            createdAt = nowMs + 11,
            updatedAt = nowMs + 11,
        ),
        RewardRule(
            id = "rule_todo_subtask",
            name = "完成子任务",
            points = 2,
            triggerKind = RewardTriggerKind.TODO_COMPLETE,
            dailyLimit = 15,
            iconKey = "check",
            todoScope = TodoMatchScope.SUBTASK_ONLY,
            createdAt = nowMs + 12,
            updatedAt = nowMs + 12,
        ),
        RewardRule(
            id = "rule_todo_study_kw",
            name = "学习类待办加成",
            points = 10,
            triggerKind = RewardTriggerKind.TODO_COMPLETE,
            dailyLimit = 6,
            iconKey = "study",
            todoScope = TodoMatchScope.ANY,
            keyword = "学习,阅读,背单词,复习,看书",
            createdAt = nowMs + 13,
            updatedAt = nowMs + 13,
        ),
        // 3. Habit & Plan auto-link rules
        RewardRule(
            id = "rule_habit_any",
            name = "习惯打卡完成",
            points = 10,
            triggerKind = RewardTriggerKind.HABIT_CHECKIN,
            iconKey = "flame",
            createdAt = nowMs + 20,
            updatedAt = nowMs + 20,
        ),
        RewardRule(
            id = "rule_plan_sub",
            name = "完成子规划",
            points = 25,
            triggerKind = RewardTriggerKind.PLAN_COMPLETE,
            iconKey = "flag",
            planScope = PlanMatchScope.SUBPLAN_ONLY,
            createdAt = nowMs + 21,
            updatedAt = nowMs + 21,
        ),
        RewardRule(
            id = "rule_plan_main",
            name = "完成主规划",
            points = 80,
            triggerKind = RewardTriggerKind.PLAN_COMPLETE,
            iconKey = "trophy",
            planScope = PlanMatchScope.TOP_LEVEL_ONLY,
            createdAt = nowMs + 22,
            updatedAt = nowMs + 22,
        ),
        // 4. Phone discipline rules (tiered by default to prevent all-or-nothing relapse)
        RewardRule(
            id = "rule_usage_unlocks_25",
            name = "全天解锁 ≤ 25 次",
            points = 30,
            triggerKind = RewardTriggerKind.PHONE_USAGE,
            iconKey = "phone",
            usageMetric = PhoneUsageMetric.UNLOCKS_UNDER,
            maxUnlocks = 25,
            tierGroup = true,
            createdAt = nowMs + 30,
            updatedAt = nowMs + 30,
        ),
        RewardRule(
            id = "rule_usage_unlocks_40",
            name = "全天解锁 ≤ 40 次",
            points = 15,
            triggerKind = RewardTriggerKind.PHONE_USAGE,
            iconKey = "phone",
            usageMetric = PhoneUsageMetric.UNLOCKS_UNDER,
            maxUnlocks = 40,
            tierGroup = true,
            createdAt = nowMs + 31,
            updatedAt = nowMs + 31,
        ),
        RewardRule(
            id = "rule_usage_screen_120",
            name = "屏幕时长 ≤ 120 分钟",
            points = 30,
            triggerKind = RewardTriggerKind.PHONE_USAGE,
            iconKey = "timer",
            usageMetric = PhoneUsageMetric.SCREEN_MINUTES_UNDER,
            maxScreenMinutes = 120,
            tierGroup = true,
            createdAt = nowMs + 32,
            updatedAt = nowMs + 32,
        ),
        RewardRule(
            id = "rule_usage_screen_210",
            name = "屏幕时长 ≤ 210 分钟",
            points = 15,
            triggerKind = RewardTriggerKind.PHONE_USAGE,
            iconKey = "timer",
            usageMetric = PhoneUsageMetric.SCREEN_MINUTES_UNDER,
            maxScreenMinutes = 210,
            tierGroup = true,
            createdAt = nowMs + 33,
            updatedAt = nowMs + 33,
        ),
    )

    fun defaultRewards(nowMs: Long = System.currentTimeMillis()): List<RewardItem> = listOf(
        RewardItem(
            id = "reward_video_20m",
            name = "心安理得刷 20 分钟视频",
            cost = 30,
            note = "光明正大放松，不带愧疚感",
            iconKey = "video",
            createdAt = nowMs,
            updatedAt = nowMs,
        ),
        RewardItem(
            id = "reward_coffee",
            name = "买一杯喜欢的咖啡 / 奶茶",
            cost = 80,
            note = "给自己一点切实的仪式感",
            iconKey = "coffee",
            createdAt = nowMs + 1,
            updatedAt = nowMs + 1,
        ),
        RewardItem(
            id = "reward_treat",
            name = "点顿好吃的 / 零食自由",
            cost = 120,
            note = "奖励认真生活的自己",
            iconKey = "food",
            createdAt = nowMs + 2,
            updatedAt = nowMs + 2,
        ),
        RewardItem(
            id = "reward_game",
            name = "无负担畅玩半天游戏",
            cost = 200,
            note = "攒够大额积分，痛快玩一场",
            iconKey = "game",
            createdAt = nowMs + 3,
            updatedAt = nowMs + 3,
        ),
    )

    fun parseKeywords(raw: String): List<String> = raw
        .split(",", "，", "/", "|", "、", "\n", " ")
        .map { it.trim() }
        .filter { it.isNotEmpty() }

    fun matchTodoRules(
        todo: Todo,
        data: RewardData,
        dayKey: String,
    ): List<RewardRule> {
        val activeLedger = data.activeLedger()
        return data.enabledRules()
            .filter { it.triggerKind == RewardTriggerKind.TODO_COMPLETE && it.points > 0 }
            .filter { rule ->
                val scopeOk = when (rule.todoScope) {
                    TodoMatchScope.ANY -> true
                    TodoMatchScope.TOP_LEVEL_ONLY -> todo.parentId == null
                    TodoMatchScope.SUBTASK_ONLY -> todo.parentId != null
                    TodoMatchScope.PINNED_ONLY -> todo.pinned
                }
                if (!scopeOk) return@filter false
                if (!rule.categoryId.isNullOrBlank() && todo.categoryId != rule.categoryId) return@filter false
                if (!rule.planId.isNullOrBlank() && todo.planId != rule.planId) return@filter false
                val kws = parseKeywords(rule.keyword)
                if (kws.isNotEmpty() && kws.none { kw -> todo.text.contains(kw, ignoreCase = true) }) {
                    return@filter false
                }
                val limit = rule.dailyLimit
                if (limit != null && limit > 0) {
                    val used = activeLedger.count { it.dayKey == dayKey && it.ruleId == rule.id && it.pointsDelta > 0 }
                    if (used >= limit) return@filter false
                }
                true
            }
    }

    fun matchHabitRules(
        habit: Habit,
        data: RewardData,
        dayKey: String,
    ): List<RewardRule> {
        val activeLedger = data.activeLedger()
        return data.enabledRules()
            .filter { it.triggerKind == RewardTriggerKind.HABIT_CHECKIN && it.points > 0 }
            .filter { rule ->
                if (!rule.habitId.isNullOrBlank() && rule.habitId != habit.id) return@filter false
                val limit = rule.dailyLimit
                if (limit != null && limit > 0) {
                    val used = activeLedger.count { it.dayKey == dayKey && it.ruleId == rule.id && it.pointsDelta > 0 }
                    if (used >= limit) return@filter false
                }
                true
            }
    }

    fun matchPlanRules(
        plan: Plan,
        data: RewardData,
        dayKey: String,
    ): List<RewardRule> {
        val activeLedger = data.activeLedger()
        return data.enabledRules()
            .filter { it.triggerKind == RewardTriggerKind.PLAN_COMPLETE && it.points > 0 }
            .filter { rule ->
                val scopeOk = when (rule.planScope) {
                    PlanMatchScope.ANY -> true
                    PlanMatchScope.TOP_LEVEL_ONLY -> plan.parentId == null
                    PlanMatchScope.SUBPLAN_ONLY -> plan.parentId != null
                }
                if (!scopeOk) return@filter false
                val kws = parseKeywords(rule.keyword)
                if (kws.isNotEmpty() && kws.none { kw -> plan.title.contains(kw, ignoreCase = true) }) {
                    return@filter false
                }
                val limit = rule.dailyLimit
                if (limit != null && limit > 0) {
                    val used = activeLedger.count { it.dayKey == dayKey && it.ruleId == rule.id && it.pointsDelta > 0 }
                    if (used >= limit) return@filter false
                }
                true
            }
    }

    fun ruleSatisfiesUsage(rule: RewardRule, unlocks: Int, screenMinutes: Int): Boolean = when (rule.usageMetric) {
        PhoneUsageMetric.UNLOCKS_UNDER -> unlocks <= rule.maxUnlocks
        PhoneUsageMetric.SCREEN_MINUTES_UNDER -> screenMinutes <= rule.maxScreenMinutes
        PhoneUsageMetric.BOTH_UNDER -> unlocks <= rule.maxUnlocks && screenMinutes <= rule.maxScreenMinutes
    }

    /**
     * Evaluates all enabled [RewardTriggerKind.PHONE_USAGE] rules for a completed day.
     * Rules with `tierGroup == true` compete within the same [PhoneUsageMetric] and only the
     * highest-point satisfied tier is awarded (preventing double-counting while still offering a
     * softer fallback tier for ADHD users).
     */
    fun evaluatePhoneUsageRules(
        unlocks: Int,
        screenMinutes: Int,
        rules: List<RewardRule>,
    ): List<RewardRule> {
        val candidates = rules.filter {
            it.deletedAt == null &&
                it.enabled &&
                it.triggerKind == RewardTriggerKind.PHONE_USAGE &&
                it.points > 0 &&
                ruleSatisfiesUsage(it, unlocks, screenMinutes)
        }
        val tiered = candidates.filter { it.tierGroup }
        val stacked = candidates.filter { !it.tierGroup }

        val bestPerMetric = tiered
            .groupBy { it.usageMetric }
            .values
            .mapNotNull { group ->
                group.maxWithOrNull(
                    compareBy<RewardRule> { it.points }
                        .thenByDescending { -it.maxUnlocks }
                        .thenByDescending { -it.maxScreenMinutes },
                )
            }

        return (bestPerMetric + stacked).sortedBy { it.createdAt }
    }

    fun buildTodayUsagePreview(
        unlocks: Int,
        screenMillis: Long,
        rules: List<RewardRule>,
    ): TodayUsageRewardPreview {
        val screenMinutes = (screenMillis / 60_000L).toInt().coerceAtLeast(0)
        val usageRules = rules.filter {
            it.deletedAt == null &&
                it.enabled &&
                it.triggerKind == RewardTriggerKind.PHONE_USAGE &&
                it.points > 0
        }
        if (usageRules.isEmpty()) {
            return TodayUsageRewardPreview(
                unlocks = unlocks,
                screenMinutes = screenMinutes,
                metricProgresses = emptyList(),
                projectedPoints = 0,
                hasActiveRules = false,
            )
        }

        val winning = evaluatePhoneUsageRules(unlocks, screenMinutes, usageRules)
        val winningByMetric = winning.groupBy { it.usageMetric }

        val progresses = listOf(
            PhoneUsageMetric.UNLOCKS_UNDER,
            PhoneUsageMetric.SCREEN_MINUTES_UNDER,
            PhoneUsageMetric.BOTH_UNDER,
        ).mapNotNull { metric ->
            val group = usageRules.filter { it.usageMetric == metric }
            if (group.isEmpty()) return@mapNotNull null
            val activeBest = winningByMetric[metric]?.maxByOrNull { it.points }
            val strictest = when (metric) {
                PhoneUsageMetric.UNLOCKS_UNDER -> group.minByOrNull { it.maxUnlocks }
                PhoneUsageMetric.SCREEN_MINUTES_UNDER -> group.minByOrNull { it.maxScreenMinutes }
                PhoneUsageMetric.BOTH_UNDER -> group.maxByOrNull { it.points }
            }
            UsageMetricProgress(
                metric = metric,
                currentUnlocks = unlocks,
                currentScreenMinutes = screenMinutes,
                activeBestRule = activeBest,
                strictestRule = strictest,
            )
        }

        return TodayUsageRewardPreview(
            unlocks = unlocks,
            screenMinutes = screenMinutes,
            metricProgresses = progresses,
            projectedPoints = winning.sumOf { it.points },
            hasActiveRules = true,
        )
    }

    fun isSemanticallyEqual(a: RewardData, b: RewardData): Boolean = a == b

    fun merge(local: RewardData, remote: RewardData, nowMs: Long = System.currentTimeMillis()): RewardData {
        val cutoff = nowMs - SyncMerger.TOMBSTONE_TTL_MS
        return RewardData(
            version = REWARD_DATA_VERSION,
            rules = mergeSyncRecords(local.rules, remote.rules, RewardRule::id, RewardRule::deletedAt, cutoff, ruleOrder)
                .sortedWith(compareBy(RewardRule::createdAt).thenBy(RewardRule::id)),
            rewards = mergeSyncRecords(local.rewards, remote.rewards, RewardItem::id, RewardItem::deletedAt, cutoff, rewardOrder)
                .sortedWith(compareBy(RewardItem::createdAt).thenBy(RewardItem::id)),
            ledger = normalizeLedger(local.ledger + remote.ledger),
            settledUsageDays = (local.settledUsageDays + remote.settledUsageDays).distinct().sorted().takeLast(180),
        )
    }

    fun normalizeLedger(entries: List<RewardLedgerEntry>): List<RewardLedgerEntry> {
        val byId = entries.groupBy { it.id }.values.map { versions ->
            val winner = versions.maxWith(ledgerPayloadOrder)
            val revokedAt = versions.mapNotNull { entry ->
                entry.revokedAt?.takeIf { entry.sourceKey == null || it != entry.createdAt }
            }.maxOrNull()
            winner.copy(revokedAt = revokedAt)
        }
        val undoBySource = mutableMapOf<String, Long>()
        for (entry in byId) {
            val source = entry.sourceKey ?: continue
            val revokedAt = entry.revokedAt ?: continue
            // Only a revocation later than creation can propagate to other IDs.
            if (revokedAt > entry.createdAt) undoBySource.merge(source, revokedAt, ::maxOf)
        }
        val retained = byId.sortedWith(ledgerOutputOrder).take(LEDGER_MAX_ENTRIES)
        val activeSources = mutableSetOf<String>()
        return retained.sortedWith(ledgerOrder).map { entry ->
            val source = entry.sourceKey
            if (source == null) return@map entry
            val undo = undoBySource[source]
            val revokedAt = entry.revokedAt
            when {
                undo != null && entry.createdAt < undo -> entry.copy(revokedAt = undo)
                revokedAt != null && revokedAt != entry.createdAt -> entry
                activeSources.add(source) -> entry.copy(revokedAt = null)
                else -> entry.copy(revokedAt = entry.createdAt)
            }
        }.sortedWith(ledgerOutputOrder)
    }

    fun todoSourceKey(todoId: String, dayKey: String, ruleId: String): String =
        "todo:$todoId:$dayKey:$ruleId"

    fun habitSourceKey(habitId: String, dayKey: String, ruleId: String): String =
        "habit:$habitId:$dayKey:$ruleId"

    fun planSourceKey(planId: String, ruleId: String): String =
        "plan:$planId:$ruleId"

    fun usageSourceKey(dayKey: String, ruleId: String): String =
        "usage:$dayKey:$ruleId"
}

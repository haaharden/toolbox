package com.self.phonetodo.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

const val REWARD_DATA_VERSION = 1

@Serializable
enum class RewardTriggerKind {
    @SerialName("manual_action") MANUAL_ACTION,
    @SerialName("todo_complete") TODO_COMPLETE,
    @SerialName("habit_checkin") HABIT_CHECKIN,
    @SerialName("plan_complete") PLAN_COMPLETE,
    @SerialName("phone_usage") PHONE_USAGE,
}

@Serializable
enum class TodoMatchScope {
    @SerialName("any") ANY,
    @SerialName("top_level") TOP_LEVEL_ONLY,
    @SerialName("subtask") SUBTASK_ONLY,
    @SerialName("pinned") PINNED_ONLY,
}

@Serializable
enum class PlanMatchScope {
    @SerialName("any") ANY,
    @SerialName("top_level") TOP_LEVEL_ONLY,
    @SerialName("subplan") SUBPLAN_ONLY,
}

@Serializable
enum class PhoneUsageMetric {
    @SerialName("unlocks_under") UNLOCKS_UNDER,
    @SerialName("screen_minutes_under") SCREEN_MINUTES_UNDER,
    @SerialName("both_under") BOTH_UNDER,
}

@Serializable
data class RewardRule(
    val id: String,
    val name: String,
    val points: Int,
    val triggerKind: RewardTriggerKind,
    val enabled: Boolean = true,
    /** Max times this rule can award per day (null = unlimited). */
    val dailyLimit: Int? = null,
    val iconKey: String = "bolt",
    // TODO_COMPLETE filters
    val todoScope: TodoMatchScope = TodoMatchScope.ANY,
    val categoryId: String? = null,
    val planId: String? = null,
    /** Comma/space/slash-separated keywords; empty = match any text. */
    val keyword: String = "",
    // HABIT_CHECKIN filter (null = any habit)
    val habitId: String? = null,
    // PLAN_COMPLETE filter
    val planScope: PlanMatchScope = PlanMatchScope.ANY,
    // PHONE_USAGE thresholds
    val usageMetric: PhoneUsageMetric = PhoneUsageMetric.UNLOCKS_UNDER,
    val maxUnlocks: Int = 25,
    val maxScreenMinutes: Int = 120,
    /** When true, only the highest-point matching tier for the same metric is awarded per day. */
    val tierGroup: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = createdAt,
    val deletedAt: Long? = null,
)

@Serializable
data class RewardItem(
    val id: String,
    val name: String,
    val cost: Int,
    val note: String = "",
    val iconKey: String = "gift",
    val enabled: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = createdAt,
    val deletedAt: Long? = null,
)

@Serializable
enum class RewardLedgerKind {
    @SerialName("earn") EARN,
    @SerialName("redeem") REDEEM,
    @SerialName("adjust") ADJUST,
}

@Serializable
data class RewardLedgerEntry(
    val id: String,
    val kind: RewardLedgerKind,
    /** Positive for earned points, negative for redemptions. */
    val pointsDelta: Int,
    val title: String,
    val detail: String = "",
    val ruleId: String? = null,
    val rewardItemId: String? = null,
    /** "YYYY-MM-DD" in local timezone. */
    val dayKey: String,
    /** Deterministic dedup key for linked completions & daily usage settlement. */
    val sourceKey: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val revokedAt: Long? = null,
)

@Serializable
data class RewardData(
    val version: Int = REWARD_DATA_VERSION,
    val rules: List<RewardRule> = emptyList(),
    val rewards: List<RewardItem> = emptyList(),
    val ledger: List<RewardLedgerEntry> = emptyList(),
    /** Day keys ("YYYY-MM-DD") whose phone-discipline rules have already been settled. */
    val settledUsageDays: List<String> = emptyList(),
) {
    fun activeRules(): List<RewardRule> = rules.filter { it.deletedAt == null }
    fun enabledRules(): List<RewardRule> = rules.filter { it.deletedAt == null && it.enabled }
    fun enabledManualRules(): List<RewardRule> = enabledRules().filter { it.triggerKind == RewardTriggerKind.MANUAL_ACTION }
    fun activeRewards(): List<RewardItem> = rewards.filter { it.deletedAt == null && it.enabled }
    fun activeLedger(): List<RewardLedgerEntry> = ledger.filter { it.revokedAt == null }

    fun availableBalance(): Int = activeLedger().sumOf { it.pointsDelta.toLong() }.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()

    fun netPointsOn(dayKey: String): Int = activeLedger().filter { it.dayKey == dayKey }.sumOf { it.pointsDelta }

    fun todayEarned(dayKey: String): Int = activeLedger()
        .filter { it.dayKey == dayKey && it.pointsDelta > 0 }
        .sumOf { it.pointsDelta }

    fun todaySpent(dayKey: String): Int = activeLedger()
        .filter { it.dayKey == dayKey && it.pointsDelta < 0 }
        .sumOf { -it.pointsDelta }

    fun todayTriggerCount(ruleId: String, dayKey: String): Int = activeLedger()
        .count { it.dayKey == dayKey && it.ruleId == ruleId }
}

data class UsageMetricProgress(
    val metric: PhoneUsageMetric,
    val currentUnlocks: Int,
    val currentScreenMinutes: Int,
    /** Highest-point rule still satisfied right now, or null if all tiers exceeded. */
    val activeBestRule: RewardRule?,
    /** Next stricter target rule (if any) for reference. */
    val strictestRule: RewardRule?,
)

data class TodayUsageRewardPreview(
    val unlocks: Int,
    val screenMinutes: Int,
    val metricProgresses: List<UsageMetricProgress>,
    val projectedPoints: Int,
    val hasActiveRules: Boolean,
)

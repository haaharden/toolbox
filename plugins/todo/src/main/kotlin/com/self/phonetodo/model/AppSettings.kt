package com.self.phonetodo.model

import kotlinx.serialization.Serializable

@Serializable
enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
    AMOLED,
}

@Serializable
data class FocusTracker(
    val dayKey: String = "",
    val todaySeconds: Long = 0,
    val monthKey: String = "",
    val monthSeconds: Long = 0,
    val runningStartedAt: Long? = null,
    val pointsPerMinute: Int = 1,
    val settledDays: List<String> = emptyList(),
)

@Serializable
data class AppSettings(
    val version: Int = 2,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val defaultTimeZone: String = "Asia/Shanghai",
    val showDone: Boolean = false,
    val plansExpandSubplansByDefault: Boolean = false,
    val thoughtsExpandByDefault: Boolean = false,
    val journalsExpandByDefault: Boolean = false,
    // Persistent foreground service
    val keepAliveServiceEnabled: Boolean = true,
    // Top unlock banner settings (default cooldown 0s so every unlock triggers reliably)
    val unlockBannerEnabled: Boolean = true,
    val unlockBannerCooldownSeconds: Int = 0,
    val unlockBannerAutoDismissSeconds: Int = 5,
    val unlockBannerOpacity: Float = 0.96f,
    // Quiet hours for unlock banner
    val quietHoursEnabled: Boolean = false,
    val quietStartMinutes: Int = 23 * 60 + 30,
    val quietEndMinutes: Int = 7 * 60,
    // Digital awareness soft thresholds
    val dailyUnlockWarningThreshold: Int = 40,
    val dailyScreenMinutesWarningThreshold: Int = 180,
    // Memo tidy reminders
    val memoTidyEnabled: Boolean = true,
    val memoTidyThreshold: Int = 20,
    val memoTidyMaxDays: Int = 7,
    val memoLastRemindedDay: String = "",
    // GitHub private repository sync settings ("owner/repo")
    val githubSyncEnabled: Boolean = false,
    val githubSyncRepo: String = "",
    val focusTracker: FocusTracker = FocusTracker(),
    val reflectionReminderTime: String? = null,
    val reflectionRemindedOn: String? = null,
    val habitRemindedOn: Map<String, String> = emptyMap(),
    // Meal reminder & private GitHub meal sync settings (backward compatible with legacy settings.json)
    val mealBreakfastTime: String? = "08:00",
    val mealLunchTime: String? = "12:00",
    val mealDinnerTime: String? = "18:30",
    val mealRemindedOn: Map<String, String> = emptyMap(),
    val mealRepoConfigured: Boolean = false,
    val mealSyncRepo: String = "haaharden/health-meals",
    val mealWebhookUrl: String = "",
    val customPointsMigrated: Boolean = false,
    val lastSyncAt: Long? = null,
    val lastSyncStatus: String = "未配置同步",
) {
    fun mealReminderTime(type: MealType): String? = when (type) {
        MealType.BREAKFAST -> mealBreakfastTime
        MealType.LUNCH -> mealLunchTime
        MealType.DINNER -> mealDinnerTime
        MealType.SNACK -> null
    }

    fun hasAnyMealReminder(): Boolean =
        !mealBreakfastTime.isNullOrBlank() || !mealLunchTime.isNullOrBlank() || !mealDinnerTime.isNullOrBlank()
}

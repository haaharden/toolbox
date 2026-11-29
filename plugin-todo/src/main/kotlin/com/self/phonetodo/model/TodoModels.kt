package com.self.phonetodo.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

const val DATA_VERSION = 5

@Serializable
data class Memo(
    val id: String,
    val content: String,
    val archived: Boolean = false,
    val archivedAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = createdAt,
    val deletedAt: Long? = null,
)

@Serializable
enum class PlanScope {
    @SerialName("backlog") BACKLOG,
    @SerialName("day") DAY,
    @SerialName("week") WEEK,
    @SerialName("month") MONTH,
}

@Serializable
enum class HabitFrequencyKind {
    @SerialName("daily") DAILY,
    @SerialName("weekdays") WEEKDAYS,
    @SerialName("weeklyCount") WEEKLY_COUNT,
}

@Serializable
data class Habit(
    val id: String,
    val name: String,
    val frequencyKind: HabitFrequencyKind = HabitFrequencyKind.DAILY,
    /** 0 = Sunday, 1 = Monday ... 6 = Saturday */
    val weekdays: List<Int> = emptyList(),
    /** Target count per week (1..7) when frequencyKind == WEEKLY_COUNT */
    val weeklyTarget: Int = 3,
    /** Optional daily reminder time "HH:MM" */
    val reminderTime: String? = null,
    val color: String = "pine",
    /** Sorted unique "YYYY-MM-DD" dates when completed */
    val completedDates: List<String> = emptyList(),
    /** Per-date last mutation timestamp for conflict-free cross-device check-in merge */
    val checkUpdatedAt: Map<String, Long> = emptyMap(),
    val archived: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = createdAt,
    val deletedAt: Long? = null,
)

@Serializable
enum class RepeatKind {
    @SerialName("none") NONE,
    @SerialName("daily") DAILY,
    @SerialName("weekly") WEEKLY,
    @SerialName("monthly") MONTHLY,
    @SerialName("yearly") YEARLY,
}

@Serializable
data class Repeat(
    val kind: RepeatKind = RepeatKind.NONE,
    val interval: Int = 1,
    /** 0 = Sunday, 1 = Monday ... 6 = Saturday (matches DeskTodo exactly) */
    val weekdays: List<Int> = emptyList(),
)

@Serializable
data class Reminder(
    /** "YYYY-MM-DD" in [timeZone] */
    val date: String,
    /** "HH:MM" in [timeZone] */
    val time: String,
    /** IANA timezone ID, e.g. "Asia/Shanghai" */
    val timeZone: String = "Asia/Shanghai",
    val repeat: Repeat = Repeat(),
    /** Next trigger time in Unix epoch millis; null if one-time reminder already fired */
    val nextAt: Long? = null,
    /** Set when a reminder fires so the todo stays in place with a red timestamp until checked off */
    val lastFiredAt: Long? = null,
)

@Serializable
data class Category(
    val id: String,
    val name: String,
    val collapsed: Boolean = false,
    val updatedAt: Long = 0L,
    val deletedAt: Long? = null,
)

@Serializable
data class Todo(
    val id: String,
    val text: String,
    val done: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val doneAt: Long? = null,
    val categoryId: String? = null,
    val reminder: Reminder? = null,
    val updatedAt: Long = createdAt,
    val deletedAt: Long? = null,
    /** Mobile strong full-screen alarm toggle; preserved harmlessly by DeskTodo */
    val strongAlert: Boolean = false,
    /** Pin to top of unlock banner & list */
    val pinned: Boolean = false,
    /** Parent todo ID for 2-level subtasks (null = top-level task/goal) */
    val parentId: String? = null,
    /** Planning horizon decoupled from reminder (null = legacy v3 behavior) */
    val planScope: PlanScope? = null,
    /** Period key: "YYYY-MM-DD" (DAY), "YYYY-Www" (WEEK), "YYYY-MM" (MONTH), null (BACKLOG) */
    val planTarget: String? = null,
)

@Serializable
data class TodoData(
    val version: Int = DATA_VERSION,
    val categories: List<Category> = emptyList(),
    val inboxCollapsed: Boolean = false,
    val todos: List<Todo> = emptyList(),
    val habits: List<Habit> = emptyList(),
    val memos: List<Memo> = emptyList(),
    val memoLastTidiedAt: Long? = null,
) {
    fun activeCategories(): List<Category> = categories.filter { it.deletedAt == null }
    fun activeTodos(): List<Todo> = todos.filter { it.deletedAt == null }
    fun activeHabits(): List<Habit> = habits.filter { it.deletedAt == null }
    fun activeMemos(): List<Memo> = memos.filter { it.deletedAt == null && !it.archived }
    fun archivedMemos(): List<Memo> = memos.filter { it.deletedAt == null && it.archived }
}

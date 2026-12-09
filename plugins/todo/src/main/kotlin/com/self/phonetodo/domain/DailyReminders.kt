package com.self.phonetodo.domain

import com.self.phonetodo.model.*
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

internal data class DailyReminder(
    val habitId: String?,
    val title: String,
    val time: String,
    val at: Long,
)

/** A delivery suppresses the rest of its day until a new, still-future time is selected. */
internal fun rearmHabits(
    data: TodoData,
    settings: AppSettings,
    now: java.time.ZonedDateTime,
): AppSettings {
    val today = now.toLocalDate().toString()
    val reminders = data.activeHabits().associateBy { it.id }
    val retained =
        settings.habitRemindedOn.filter { (id, marker) ->
            val time = reminders[id]?.reminderTime
            val future =
                time?.let {
                    runCatching { LocalTime.parse(it) > now.toLocalTime() }.getOrDefault(false)
                } ?: false
            marker.substringBefore('@') == today &&
                !(future && marker.substringAfter('@', "") != time)
        }
    return if (retained == settings.habitRemindedOn) settings
    else settings.copy(habitRemindedOn = retained)
}

internal fun dailyReminders(
    data: TodoData,
    journals: JournalData,
    settings: AppSettings,
    day: LocalDate,
    zone: ZoneId,
): List<DailyReminder> = buildList {
    val key = day.toString()
    fun reminder(id: String?, title: String, time: String?) {
        val clock = time?.let { runCatching { LocalTime.parse(it) }.getOrNull() } ?: return
        add(
            DailyReminder(
                id,
                title,
                time,
                day.atTime(clock).atZone(zone).toInstant().toEpochMilli(),
            )
        )
    }
    for (habit in data.activeHabits()) {
        if (
            habit.archived ||
                key in habit.completedDates ||
                settings.habitRemindedOn[habit.id]?.substringBefore('@') == key
        )
            continue
        val due =
            when (habit.frequencyKind) {
                HabitFrequencyKind.DAILY -> true
                HabitFrequencyKind.WEEKDAYS -> PlannerEngine.isHabitScheduledOnDay(habit, key)
                HabitFrequencyKind.WEEKLY_COUNT ->
                    PlannerEngine.habitWeeklyCompletedCount(
                        habit,
                        PlannerEngine.weekKeyOfDay(key),
                    ) < habit.weeklyTarget.coerceAtLeast(1)
            }
        if (due) reminder(habit.id, habit.name, habit.reminderTime)
    }
    val completed =
        journals
            .activeEntries()
            .filter { it.dateKey == key && it.content.isNotBlank() }
            .mapNotNull { it.topicId }
            .toSet()
    if (
        settings.reflectionRemindedOn != key &&
            journals.reflectionTopics.any {
                !it.archived && it.deletedAt == null && it.id !in completed
            }
    ) {
        reminder(null, "今晚反思", settings.reflectionReminderTime)
    }
}

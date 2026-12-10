package com.self.phonetodo.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

const val JOURNAL_DATA_VERSION = 1

/**
 * Optional lightweight mood/state tag for self-reflection entries.
 */
@Serializable
enum class JournalMood(val label: String) {
    @SerialName("fulfilled") FULFILLED("充实"),
    @SerialName("calm") CALM("平静"),
    @SerialName("happy") HAPPY("开心"),
    @SerialName("tired") TIRED("疲惫"),
    @SerialName("lost") LOST("迷茫"),
}

/**
 * A time-anchored reflection/journal entry ("日记").
 * Anti-anxiety design: only written days exist; title and mood are completely optional.
 */
@Serializable
data class JournalEntry(
    val id: String,
    /** Local date key in "YYYY-MM-DD" format; editable for backfilling yesterday or earlier. */
    val dateKey: String,
    /** Optional short headline / one-line summary. */
    val title: String = "",
    /** Long-form reflection body. */
    val content: String = "",
    /** Optional state tag; null means none selected. */
    val mood: JournalMood? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = createdAt,
    val deletedAt: Long? = null,
    @Serializable(with = JournalEnergyLevelSerializer::class)
    val energyLevel: Int? = null,
    val tomorrowOneThing: String = "",
    val topicId: String? = null,
)

private object JournalEnergyLevelSerializer : NullableIntegralIntSerializer() {
    override fun normalize(value: Long): Int = value.coerceIn(1L, 5L).toInt()
}

@Serializable
data class ReflectionTopic(
    val id: String,
    val name: String,
    val prompt: String = "",
    val points: Int = 0,
    val order: Int = 0,
    val archived: Boolean = false,
    val createdAt: Long = 0,
    val updatedAt: Long = createdAt,
    val deletedAt: Long? = null,
)

@Serializable
data class JournalData(
    val version: Int = JOURNAL_DATA_VERSION,
    val entries: List<JournalEntry> = emptyList(),
    val reflectionTopics: List<ReflectionTopic> = emptyList(),
    /** Daily reflection reminder clock "HH:mm" or null; synced via LWW across devices. */
    val reflectionReminderTime: String? = null,
    val reflectionReminderUpdatedAt: Long = 0L,
) {
    fun activeEntries(): List<JournalEntry> = entries.filter { it.deletedAt == null }
}

package com.self.phonetodo.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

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
)

private object JournalEnergyLevelSerializer : KSerializer<Int?> {
    private val wire = Long.serializer().nullable
    override val descriptor = wire.descriptor

    override fun deserialize(decoder: Decoder): Int? = wire.deserialize(decoder)?.let { value ->
        require(value in -9_007_199_254_740_991L..9_007_199_254_740_991L)
        value.coerceIn(1L, 5L).toInt()
    }

    override fun serialize(encoder: Encoder, value: Int?) = wire.serialize(encoder, value?.coerceIn(1, 5)?.toLong())
}

@Serializable
data class JournalData(
    val version: Int = JOURNAL_DATA_VERSION,
    val entries: List<JournalEntry> = emptyList(),
) {
    fun activeEntries(): List<JournalEntry> = entries.filter { it.deletedAt == null }
}

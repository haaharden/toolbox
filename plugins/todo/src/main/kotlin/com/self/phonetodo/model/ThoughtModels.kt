package com.self.phonetodo.model

import kotlinx.serialization.Serializable

const val THOUGHT_DATA_VERSION = 1

/**
 * A topic-centered long-form thinking note ("思考").
 * Designed to stay lightweight: a topic title, a collapsible body of prose, and optional pin.
 */
@Serializable
data class Thought(
    val id: String,
    val title: String,
    val content: String = "",
    val pinned: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = createdAt,
    val deletedAt: Long? = null,
)

@Serializable
data class ThoughtData(
    val version: Int = THOUGHT_DATA_VERSION,
    val thoughts: List<Thought> = emptyList(),
) {
    fun activeThoughts(): List<Thought> = thoughts.filter { it.deletedAt == null }
}

package com.self.phonetodo.data

import android.content.Context
import com.self.phonetodo.domain.effectiveTs
import com.self.phonetodo.domain.monotonicTs
import com.self.phonetodo.domain.ThoughtEngine
import com.self.phonetodo.model.THOUGHT_DATA_VERSION
import com.self.phonetodo.model.Thought
import com.self.phonetodo.model.ThoughtData
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

class ThoughtRepository internal constructor(private val dataDir: File) {

    constructor(context: Context) : this(File(context.filesDir, "phone-todo-data"))

    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    private val lock = Any()
    private val dataFile = File(dataDir.apply { mkdirs() }, "thoughts.json")
    private val backupFile = File(dataDir, "thoughts.json.bak")

    private val _data = MutableStateFlow(loadInitial())
    val data: StateFlow<ThoughtData> = _data.asStateFlow()

    @Volatile
    var onDataMutated: ((ThoughtData, Boolean) -> Unit)? = null

    private fun loadInitial(): ThoughtData {
        if (!dataFile.exists()) {
            return ThoughtData(version = THOUGHT_DATA_VERSION)
        }
        val primary = runCatching {
            json.decodeFromString<ThoughtData>(dataFile.readText(Charsets.UTF_8))
        }.getOrNull()
        if (primary != null) return primary

        val backup = if (backupFile.isFile) {
            runCatching { json.decodeFromString<ThoughtData>(backupFile.readText(Charsets.UTF_8)) }.getOrNull()
        } else {
            null
        }
        return backup ?: ThoughtData(version = THOUGHT_DATA_VERSION)
    }

    private fun writeAtomically(next: ThoughtData) {
        dataDir.mkdirs()
        if (dataFile.isFile) {
            runCatching { dataFile.copyTo(backupFile, overwrite = true) }
        }
        val tmp = File(dataDir, "thoughts.json.tmp")
        tmp.writeText(json.encodeToString(ThoughtData.serializer(), next), Charsets.UTF_8)
        if (!tmp.renameTo(dataFile)) {
            tmp.copyTo(dataFile, overwrite = true)
            tmp.delete()
        }
    }

    private inline fun mutate(
        triggerSync: Boolean = true,
        transform: (ThoughtData) -> ThoughtData,
    ): ThoughtData {
        val next = synchronized(lock) {
            val current = _data.value
            val updated = transform(current).copy(version = THOUGHT_DATA_VERSION)
            if (updated == current) return current
            writeAtomically(updated)
            _data.value = updated
            updated
        }
        onDataMutated?.invoke(next, triggerSync)
        return next
    }

    fun addThought(
        title: String,
        content: String = "",
        pinned: Boolean = false,
        nowMs: Long = System.currentTimeMillis(),
    ): Thought? {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return null
        val created = Thought(
            id = newId(),
            title = cleanTitle,
            content = content.trimEnd(),
            pinned = pinned,
            createdAt = nowMs,
            updatedAt = nowMs,
            deletedAt = null,
        )
        mutate { cur ->
            cur.copy(thoughts = listOf(created) + cur.thoughts)
        }
        return created
    }

    fun updateThought(
        thoughtId: String,
        title: String,
        content: String,
        pinned: Boolean,
        nowMs: Long = System.currentTimeMillis(),
    ): Thought? {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return null
        return updateThought(thoughtId, nowMs) {
            it.copy(title = cleanTitle, content = content.trimEnd(), pinned = pinned)
        }
    }

    internal fun updateThought(
        thoughtId: String,
        nowMs: Long = System.currentTimeMillis(),
        edit: (Thought) -> Thought,
    ): Thought? {
        var updatedItem: Thought? = null
        mutate { cur ->
            val nextList = cur.thoughts.map { existing ->
                if (existing.id != thoughtId || existing.deletedAt != null) return@map existing
                val draft = edit(existing)
                if (draft.title.isBlank() && draft.title != existing.title) return@map existing
                val updated = if (draft == existing) existing
                else draft.copy(updatedAt = monotonicTs(nowMs, existing.effectiveTs()))
                updated.also { updatedItem = it }
            }
            cur.copy(thoughts = nextList)
        }
        return updatedItem
    }

    fun togglePinned(thoughtId: String, nowMs: Long = System.currentTimeMillis()): Thought? {
        var updatedItem: Thought? = null
        mutate { cur ->
            val nextList = cur.thoughts.map { existing ->
                if (existing.id == thoughtId && existing.deletedAt == null) {
                    existing.copy(
                        pinned = !existing.pinned,
                        updatedAt = monotonicTs(nowMs, existing.effectiveTs()),
                    ).also { updatedItem = it }
                } else {
                    existing
                }
            }
            if (updatedItem == null) cur else cur.copy(thoughts = nextList)
        }
        return updatedItem
    }

    fun deleteThought(thoughtId: String, nowMs: Long = System.currentTimeMillis()): Thought? {
        var previous: Thought? = null
        mutate { cur ->
            val target = cur.thoughts.firstOrNull { it.id == thoughtId && it.deletedAt == null }
                ?: return@mutate cur
            val at = monotonicTs(nowMs, target.effectiveTs())
            previous = target
            cur.copy(
                thoughts = cur.thoughts.map { item ->
                    if (item.id == thoughtId) item.copy(deletedAt = at, updatedAt = at) else item
                },
            )
        }
        return previous
    }

    fun restoreThought(snapshot: Thought, nowMs: Long = System.currentTimeMillis()) {
        mutate { cur ->
            val previous = cur.thoughts.firstOrNull { it.id == snapshot.id }
            val at = monotonicTs(nowMs, maxOf(snapshot.effectiveTs(), previous?.effectiveTs() ?: 0L))
            val restored = snapshot.copy(deletedAt = null, updatedAt = at)
            cur.copy(
                thoughts = if (previous != null) {
                    cur.thoughts.map { if (it.id == snapshot.id) restored else it }
                } else {
                    listOf(restored) + cur.thoughts
                },
            )
        }
    }

    fun mergeFromSync(
        remoteMerged: ThoughtData,
        nowMs: Long = System.currentTimeMillis(),
    ): ThoughtData {
        var changed = false
        val merged = synchronized(lock) {
            val current = _data.value
            val result = ThoughtEngine.merge(current, remoteMerged, nowMs)
            if (!ThoughtEngine.isSemanticallyEqual(current, result)) {
                writeAtomically(result)
                _data.value = result
                changed = true
            }
            result
        }
        if (changed) {
            onDataMutated?.invoke(merged, false)
        }
        return merged
    }

    private fun newId(): String =
        "th_${UUID.randomUUID().toString().replace("-", "").take(10)}"
}

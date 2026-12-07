package com.self.phonetodo.data

import android.content.Context
import com.self.phonetodo.domain.effectiveTs
import com.self.phonetodo.domain.monotonicTs
import com.self.phonetodo.domain.JournalEngine
import com.self.phonetodo.domain.PlannerEngine
import com.self.phonetodo.model.JOURNAL_DATA_VERSION
import com.self.phonetodo.model.JournalData
import com.self.phonetodo.model.JournalEntry
import com.self.phonetodo.model.JournalMood
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

class JournalRepository internal constructor(private val dataDir: File) {

    constructor(context: Context) : this(File(context.filesDir, "phone-todo-data"))

    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    private val lock = Any()
    private val dataFile = File(dataDir.apply { mkdirs() }, "journals.json")
    private val backupFile = File(dataDir, "journals.json.bak")

    private val _data = MutableStateFlow(loadInitial())
    val data: StateFlow<JournalData> = _data.asStateFlow()

    @Volatile
    var onDataMutated: ((JournalData, Boolean) -> Unit)? = null

    private fun loadInitial(): JournalData {
        if (!dataFile.exists()) {
            return JournalData(version = JOURNAL_DATA_VERSION)
        }
        val primary = runCatching {
            json.decodeFromString<JournalData>(dataFile.readText(Charsets.UTF_8))
        }.getOrNull()
        if (primary != null) return primary

        val backup = if (backupFile.isFile) {
            runCatching { json.decodeFromString<JournalData>(backupFile.readText(Charsets.UTF_8)) }.getOrNull()
        } else {
            null
        }
        return backup ?: JournalData(version = JOURNAL_DATA_VERSION)
    }

    private fun writeAtomically(next: JournalData) {
        dataDir.mkdirs()
        if (dataFile.isFile) {
            runCatching { dataFile.copyTo(backupFile, overwrite = true) }
        }
        val tmp = File(dataDir, "journals.json.tmp")
        tmp.writeText(json.encodeToString(JournalData.serializer(), next), Charsets.UTF_8)
        if (!tmp.renameTo(dataFile)) {
            tmp.copyTo(dataFile, overwrite = true)
            tmp.delete()
        }
    }

    private inline fun mutate(
        triggerSync: Boolean = true,
        transform: (JournalData) -> JournalData,
    ): JournalData {
        val next = synchronized(lock) {
            val current = _data.value
            val updated = transform(current).copy(version = JOURNAL_DATA_VERSION)
            if (updated == current) return current
            writeAtomically(updated)
            _data.value = updated
            updated
        }
        onDataMutated?.invoke(next, triggerSync)
        return next
    }

    fun addEntry(
        dateKey: String,
        title: String = "",
        content: String = "",
        mood: JournalMood? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): JournalEntry? {
        val cleanTitle = title.trim()
        val cleanContent = content.trimEnd()
        if (cleanTitle.isEmpty() && cleanContent.trim().isEmpty()) return null
        val safeDate = JournalEngine.normalizeDateKey(dateKey, PlannerEngine.todayDayKey(nowMs))
        val created = JournalEntry(
            id = newId(),
            dateKey = safeDate,
            title = cleanTitle,
            content = cleanContent,
            mood = mood,
            createdAt = nowMs,
            updatedAt = nowMs,
            deletedAt = null,
        )
        mutate { cur ->
            cur.copy(entries = listOf(created) + cur.entries)
        }
        return created
    }

    fun updateEntry(
        entryId: String,
        dateKey: String,
        title: String,
        content: String,
        mood: JournalMood?,
        nowMs: Long = System.currentTimeMillis(),
    ): JournalEntry? = updateEntry(entryId, nowMs) {
        it.copy(
            dateKey = JournalEngine.normalizeDateKey(dateKey, PlannerEngine.todayDayKey(nowMs)),
            title = title.trim(), content = content.trimEnd(), mood = mood,
        )
    }

    internal fun updateEntry(
        entryId: String,
        nowMs: Long = System.currentTimeMillis(),
        edit: (JournalEntry) -> JournalEntry,
    ): JournalEntry? {
        var updatedItem: JournalEntry? = null
        mutate { cur ->
            val nextList = cur.entries.map { existing ->
                if (existing.id != entryId || existing.deletedAt != null) return@map existing
                val draft = edit(existing)
                if (draft.title.isBlank() && draft.content.isBlank()) return@map existing
                val updated = if (draft == existing) existing
                else draft.copy(updatedAt = monotonicTs(nowMs, existing.effectiveTs()))
                updated.also { updatedItem = it }
            }
            cur.copy(entries = nextList)
        }
        return updatedItem
    }

    fun deleteEntry(entryId: String, nowMs: Long = System.currentTimeMillis()): JournalEntry? {
        var previous: JournalEntry? = null
        mutate { cur ->
            val target = cur.entries.firstOrNull { it.id == entryId && it.deletedAt == null }
                ?: return@mutate cur
            val at = monotonicTs(nowMs, target.effectiveTs())
            previous = target
            cur.copy(
                entries = cur.entries.map { item ->
                    if (item.id == entryId) item.copy(deletedAt = at, updatedAt = at) else item
                },
            )
        }
        return previous
    }

    fun restoreEntry(snapshot: JournalEntry, nowMs: Long = System.currentTimeMillis()) {
        mutate { cur ->
            val previous = cur.entries.firstOrNull { it.id == snapshot.id }
            val at = monotonicTs(nowMs, maxOf(snapshot.effectiveTs(), previous?.effectiveTs() ?: 0L))
            val restored = snapshot.copy(deletedAt = null, updatedAt = at)
            cur.copy(
                entries = if (previous != null) {
                    cur.entries.map { if (it.id == snapshot.id) restored else it }
                } else {
                    listOf(restored) + cur.entries
                },
            )
        }
    }

    fun mergeFromSync(
        remoteMerged: JournalData,
        nowMs: Long = System.currentTimeMillis(),
    ): JournalData {
        var changed = false
        val merged = synchronized(lock) {
            val current = _data.value
            val result = JournalEngine.merge(current, remoteMerged, nowMs)
            if (!JournalEngine.isSemanticallyEqual(current, result)) {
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
        "jr_${UUID.randomUUID().toString().replace("-", "").take(10)}"
}

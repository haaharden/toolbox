package com.self.phonetodo.data

import android.content.Context
import com.self.phonetodo.domain.MealEngine
import com.self.phonetodo.model.MealAnalysis
import com.self.phonetodo.model.MealData
import com.self.phonetodo.model.MealRecord
import com.self.phonetodo.model.DotJob
import com.self.phonetodo.model.MealType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import java.io.File
import java.time.ZoneId
import java.util.UUID

class MealRepository internal constructor(private val mealsDir: File) {
    constructor(context: Context) : this(File(File(context.filesDir, "phone-todo-data"), "meals"))

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    private val lock = Any()
    private val imagesDir = File(mealsDir.apply { mkdirs() }, "images").apply { mkdirs() }
    private val store = DurableJsonFile(File(mealsDir, "meals.json"), json, MealData.serializer())

    private val _data = MutableStateFlow(loadInitial())
    val data: StateFlow<MealData> = _data.asStateFlow()

    @Volatile
    var onDataMutated: ((MealRecord?, Boolean) -> Unit)? = null

    private fun loadInitial(): MealData = store.load() ?: MealData()

    internal fun cached(hash: String): File {
        require(hash.matches(Regex("[0-9a-f]{64}")))
        return File(imagesDir, "$hash.jpg")
    }
    internal fun cache(hash: String, bytes: ByteArray) = replaceDurably(cached(hash), bytes)
    internal fun driveReplace(expected: MealData, next: MealData) {
        if (expected == next) return
        synchronized(lock) {
            check(_data.value == expected)
            store.write(next)
            _data.value = next
        }
        onDataMutated?.invoke(null, false)
    }

    fun imageFileFor(record: MealRecord): File? {
        if (record.localImageName.isBlank()) return null
        require(record.localImageName.matches(Regex("[a-zA-Z0-9_-]+[.]jpg")))
        val file = File(imagesDir, record.localImageName)
        return file.takeIf { it.isFile }
    }

    fun addCapturedMeal(
        mealType: MealType,
        jpegBytes: ByteArray,
        capturedAt: Long = System.currentTimeMillis(),
        note: String = "",
        zone: ZoneId = ZoneId.systemDefault(),
        idOverride: String? = null,
    ): MealRecord {
        require(jpegBytes.isNotEmpty()) { "照片数据为空" }
        val id = MealEngine.sanitizeId(idOverride ?: UUID.randomUUID().toString().replace("-", "").take(10))
        val dateKey = MealEngine.dayKeyOf(capturedAt, zone)
        val stem = MealEngine.buildFileStem(mealType, capturedAt, id, zone)
        val localImageName = "$stem.jpg"
        val imageFile = File(imagesDir.apply { mkdirs() }, localImageName)
        replaceDurably(imageFile, jpegBytes)

        val record = MealRecord(
            id = id,
            dateKey = dateKey,
            mealType = mealType.key,
            capturedAt = capturedAt,
            fileStem = stem,
            localImageName = localImageName,
            zone = zone.id,
            note = note.trim(),
            analysis = null,
            updatedAt = capturedAt,
        )
        synchronized(lock) {
            val old = _data.value
            val job = old.dotOwner?.takeIf { it == activeOwner() }?.let { DotJob(it,UUID.randomUUID().toString()) }
            val next = old.copy(records = old.records + record, jobs = if (job == null) old.jobs else old.jobs + (id to job))
            store.write(next)
            _data.value = next
        }
        onDataMutated?.invoke(record, true)
        return record
    }

    fun updateNote(
        mealId: String,
        note: String,
        now: Long = System.currentTimeMillis(),
    ): MealRecord? {
        val trimmed = note.trim()
        val updated = synchronized(lock) {
            val current = _data.value.records.firstOrNull { it.id == mealId && it.deletedAt == null }
                ?: return null
            if (current.note == trimmed) return current
            val nextRecord = current.copy(
                note = trimmed,
                uploaded = false,
                analysis = current.analysis?.takeIf { it.inputVersion == null || it.confirmed },
                updatedAt = maxOf(now, current.updatedAt + 1),
            )
            val next = _data.value.copy(
                jobs = _data.value.jobs.mapValues { (key,job) -> if (key != mealId || job.revoked) job else
                    job.copy(status="待上传",candidates=emptyList(),generation=UUID.randomUUID().toString()) },
                records = _data.value.records.map { if (it.id == mealId) nextRecord else it },
            )
            store.write(next)
            _data.value = next
            nextRecord
        }
        onDataMutated?.invoke(updated, true)
        return updated
    }

    fun deleteMeal(
        mealId: String,
        now: Long = System.currentTimeMillis(),
    ): MealRecord? {
        val deleted = synchronized(lock) {
            val current = _data.value.records.firstOrNull { it.id == mealId && it.deletedAt == null }
                ?: return null
            val stamp = maxOf(now, current.updatedAt + 1)
            val nextRecord = current.copy(deletedAt = stamp, updatedAt = stamp)
            val next = _data.value.copy(
                records = _data.value.records.map { if (it.id == mealId) nextRecord else it },
            )
            store.write(next)
            _data.value = next
            if (current.localImageName.isNotBlank() && !current.localImageName.matches(Regex("[a-f0-9]{64}[.]jpg"))) {
                runCatching { File(imagesDir, current.localImageName).delete() }
            }
            nextRecord
        }
        onDataMutated?.invoke(deleted, false)
        return deleted
    }

    var activeOwner: () -> String? = { null }
    internal fun changeDot(transform: (MealData) -> MealData) {
        synchronized(lock) {
            val next = transform(_data.value)
            if (next == _data.value) return
            store.write(next)
            _data.value = next
        }
    }
    fun consent(owner: String?) {
        require(owner == null || owner == activeOwner())
        changeDot { d -> d.copy(dotOwner = owner, jobs = d.jobs.mapValues { (_,j) ->
            if (owner == j.owner) j else j.copy(revoked = true,status = "已撤回")
        }, handoff = emptyList()) }
    }
    fun importResult(id: String, raw: String) {
        require(raw.length <= 16000)
        val cells = json.parseToJsonElement(raw) as kotlinx.serialization.json.JsonArray
        changeDot { data ->
            val job = data.jobs.getValue(id)
            require(job.owner == activeOwner() && data.dotOwner == job.owner && job.status != "待上传")
            val record = data.records.single { it.id == id }
            val result = requireNotNull(com.self.phonetodo.sync.DotProtocol.result(cells,job,record,System.currentTimeMillis()))
            data.copy(jobs = data.jobs + (id to job.copy(status="待确认", candidates=(job.candidates+result).distinctBy { it.copy(analyzedAt=0) }.take(5))))
        }
    }
    fun decide(id: String, action: String, candidate: MealAnalysis? = null, correction: String = "") {
        changeDot { d ->
            val job = d.jobs[id] ?: return@changeDot d
            val meal = d.records.single { it.id == id && it.deletedAt == null }
            require(job.owner == activeOwner())
            val next = when (action) {
                "cancel" -> job.copy(revoked = true,status = "已撤回")
                "retry" -> { require(d.dotOwner == job.owner); job.copy(generation = UUID.randomUUID().toString(),revoked = false,status = "待上传", candidates = emptyList()) }
                "confirm" -> {
                    require(!job.revoked && candidate in job.candidates && job.owner == d.dotOwner &&
                        job.version == com.self.phonetodo.sync.DotProtocol.version(meal,job))
                    job.copy(status = "已分析", revoked = true)
                }
                else -> error("无效操作")
            }
            val records = if (action != "confirm") d.records else d.records.map { r ->
                if (r != meal) return@map r
                val chosen = requireNotNull(candidate)
                val summary = correction.trim().take(500).ifBlank { chosen.summary }
                val analysis = if (summary == chosen.summary) chosen.copy(confirmed=true) else chosen.copy(
                    confirmed=true, summary=summary, foods=summary.split('、').take(20),
                    detailMarkdown="图片初步识别　" + chosen.summary + "\n" + chosen.detailMarkdown)
                r.copy(updatedAt=maxOf(r.updatedAt + 1,System.currentTimeMillis()),analysis=analysis)
            }
            d.copy(jobs = d.jobs + (id to next), records = records)
        }
    }
}

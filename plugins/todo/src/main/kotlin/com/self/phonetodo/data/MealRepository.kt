package com.self.phonetodo.data

import android.content.Context
import com.self.phonetodo.domain.MealEngine
import com.self.phonetodo.model.MealAnalysis
import com.self.phonetodo.model.MealData
import com.self.phonetodo.model.MealMetaPayload
import com.self.phonetodo.model.MealRecord
import com.self.phonetodo.model.MealSyncStatus
import com.self.phonetodo.model.MealType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import java.io.File
import java.time.ZoneId
import java.util.UUID

/**
 * Crash-safe local persistence & offline upload queue for meal photos and `health-coach` analyses.
 * Stored exclusively under `filesDir/phone-todo-data/meals/` so it never touches `data.json`
 * or `contract/` sync fixtures.
 */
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

    private fun loadInitial(): MealData {
        val loaded = store.load() ?: MealData()
        // Any record interrupted mid-upload before process death returns to PENDING_UPLOAD automatically.
        val recovered = loaded.records.map { record ->
            if (record.syncStatus == MealSyncStatus.UPLOADING) {
                record.copy(syncStatus = MealSyncStatus.PENDING_UPLOAD)
            } else {
                record
            }
        }
        return if (recovered == loaded.records) loaded else loaded.copy(records = recovered)
    }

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
            imagePath = MealEngine.imageRemotePath(dateKey, stem),
            metaPath = MealEngine.metaRemotePath(dateKey, stem),
            analysisPath = MealEngine.analysisRemotePath(dateKey, stem),
            note = note.trim(),
            syncStatus = MealSyncStatus.PENDING_UPLOAD,
            imageUploaded = false,
            metaUploaded = false,
            webhookNotified = false,
            lastSyncError = null,
            analysis = null,
            updatedAt = capturedAt,
        )
        synchronized(lock) {
            val next = _data.value.copy(records = _data.value.records + record)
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
                metaUploaded = false,
                syncStatus = MealSyncStatus.PENDING_UPLOAD,
                lastSyncError = null,
                updatedAt = maxOf(now, current.updatedAt + 1),
            )
            val next = _data.value.copy(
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

    fun markUploading(mealId: String) {
        synchronized(lock) {
            val current = _data.value.records.firstOrNull { it.id == mealId && it.deletedAt == null }
                ?: return
            val nextRecord = current.copy(
                syncStatus = MealSyncStatus.UPLOADING,
                lastSyncError = null,
            )
            val next = _data.value.copy(
                records = _data.value.records.map { if (it.id == mealId) nextRecord else it },
            )
            _data.value = next
        }
    }

    fun markUploadProgress(
        mealId: String,
        imageUploaded: Boolean,
        metaUploaded: Boolean,
        webhookNotified: Boolean,
        status: MealSyncStatus,
        error: String? = null,
    ) {
        synchronized(lock) {
            val current = _data.value.records.firstOrNull { it.id == mealId && it.deletedAt == null }
                ?: return
            val nextRecord = current.copy(
                imageUploaded = imageUploaded,
                metaUploaded = metaUploaded,
                webhookNotified = webhookNotified,
                syncStatus = status,
                lastSyncError = error,
            )
            val next = _data.value.copy(
                records = _data.value.records.map { if (it.id == mealId) nextRecord else it },
            )
            store.write(next)
            _data.value = next
        }
    }

    fun applyAnalysis(mealId: String, analysis: MealAnalysis): Boolean {
        synchronized(lock) {
            val current = _data.value.records.firstOrNull { it.id == mealId && it.deletedAt == null }
                ?: return false
            if (current.analysis == analysis) return false
            val nextRecord = current.copy(analysis = analysis)
            val next = _data.value.copy(
                records = _data.value.records.map { if (it.id == mealId) nextRecord else it },
            )
            store.write(next)
            _data.value = next
            return true
        }
    }

    fun applyAnalysisByPath(analysisPath: String, analysis: MealAnalysis): Boolean {
        synchronized(lock) {
            val current = _data.value.records.firstOrNull {
                it.deletedAt == null && (it.analysisPath == analysisPath || (analysis.mealId.isNotBlank() && it.id == analysis.mealId))
            } ?: return false
            if (current.analysis == analysis) return false
            val nextRecord = current.copy(analysis = analysis)
            val next = _data.value.copy(
                records = _data.value.records.map { if (it.id == current.id) nextRecord else it },
            )
            store.write(next)
            _data.value = next
            return true
        }
    }

    /**
     * Hydrates a remote meal metadata record (for viewing historical dates across devices)
     * without clobbering any locally-captured or deleted record.
     */
    fun upsertRemoteMeta(meta: MealMetaPayload, fileStem: String, analysis: MealAnalysis? = null) {
        synchronized(lock) {
            val existing = _data.value.records.firstOrNull { it.id == meta.id }
            if (existing != null) {
                if (existing.deletedAt == null && analysis != null && existing.analysis != analysis) {
                    val patched = existing.copy(analysis = analysis)
                    val next = _data.value.copy(
                        records = _data.value.records.map { if (it.id == existing.id) patched else it },
                    )
                    store.write(next)
                    _data.value = next
                }
                return
            }
            val record = MealRecord(
                id = meta.id,
                dateKey = meta.dateKey,
                mealType = meta.mealType,
                capturedAt = meta.capturedAt,
                fileStem = fileStem,
                localImageName = "",
                imagePath = meta.imagePath.ifBlank { MealEngine.imageRemotePath(meta.dateKey, fileStem) },
                metaPath = MealEngine.metaRemotePath(meta.dateKey, fileStem),
                analysisPath = MealEngine.analysisRemotePath(meta.dateKey, fileStem),
                note = meta.note,
                syncStatus = MealSyncStatus.UPLOADED,
                imageUploaded = true,
                metaUploaded = true,
                webhookNotified = true,
                analysis = analysis,
                updatedAt = meta.capturedAt,
            )
            val next = _data.value.copy(records = _data.value.records + record)
            store.write(next)
            _data.value = next
        }
    }

    fun pendingUploadRecords(): List<MealRecord> =
        _data.value.activeRecords()
            .filter { !it.imageUploaded || !it.metaUploaded || it.syncStatus == MealSyncStatus.PENDING_UPLOAD || it.syncStatus == MealSyncStatus.FAILED }
            .sortedBy { it.capturedAt }

    fun hasPendingUploads(): Boolean = pendingUploadRecords().isNotEmpty()
}

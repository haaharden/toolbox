package com.self.phonetodo.sync

import com.self.phonetodo.data.MealRepository
import com.self.phonetodo.domain.MealEngine
import com.self.phonetodo.model.*
import com.self.toolbox.pluginapi.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

private val photoCodec = Json { encodeDefaults = true }
@Serializable internal data class Photo(
    val id: String, val dateKey: String, val mealType: String, val capturedAt: Long, val fileStem: String,
    val hash: String?, val note: String, val analysis: MealAnalysis?, val updatedAt: Long, val deletedAt: Long?, val zone: String = "未知",
) {
    fun record(): MealRecord {
        require(MealEngine.sanitizeId(id) == id && fileStem.matches(Regex("[a-zA-Z0-9_-]+")))
        require(java.time.LocalDate.parse(dateKey).toString() == dateKey && MealType.fromKey(mealType) != null)
        require(analysis == null || (analysis.version == 1 && (analysis.mealId.isEmpty() || analysis.mealId == id)))
        require(deletedAt != null || hash?.matches(Regex("[a-f0-9]{64}")) == true)
        return MealRecord(id, dateKey, mealType, capturedAt, fileStem,
            if (deletedAt == null) "$hash.jpg" else "", zone, note, true, analysis, updatedAt, deletedAt)
    }
}
private fun MealRepository.keep(bytes: ByteArray): String {
    require(bytes.size in 4..24 * 1024 * 1024 && bytes[0] == (-1).toByte() && bytes[1] == (-40).toByte() &&
        bytes[bytes.lastIndex - 1] == (-1).toByte() && bytes.last() == (-39).toByte())
    val key = cloudHash(bytes)
    if (!cached(key).isFile || cloudHash(cached(key).readBytes()) != key) cache(key, bytes)
    return key
}
internal fun readOldPhotos(repo: MealRepository, transport: MealSyncManager.MealTransport, source: String, token: String,
    guard: () -> Unit, get: (String) -> ByteArray): List<Photo> = buildList {
    for (day in transport.listDirectory(source, token, "meals")) {
        if (!day.name.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}"))) continue
        guard()
        val dir = "meals/${day.name}"
        val paths = transport.listDirectory(source, token, dir).map { it.name }.toSet()
        for (name in paths.filter { it.endsWith(".json") && !it.endsWith(".analysis.json") }) {
            guard()
            val stem = name.removeSuffix(".json")
            require(stem.matches(Regex("[a-zA-Z0-9_-]+")))
            fun text(key: String) = requireNotNull(transport.fetchTextFile(source, token, "$dir/$key"))
            val meta = requireNotNull(MealEngine.parseMetaPayloadJson(text(name)))
            require(meta.version == 1 && meta.dateKey == day.name && meta.imagePath == "$dir/$stem.jpg")
            val analysis = if ("$stem.analysis.json" in paths) requireNotNull(MealEngine.parseAnalysisJson(text("$stem.analysis.json"))) else null
            val key = try { repo.keep(get(meta.imagePath)) } catch (_: Exception) {
                guard()
                throw MigrationIssue("旧库照片缺失或损坏。请补齐 ${day.name} 的 JPG 原图并检查读取权限，再重试或仅合并本机与 Drive。")
            }
            add(Photo(meta.id, day.name, meta.mealType, meta.capturedAt, stem, key, meta.note, analysis, meta.capturedAt, null))
        }
        for (name in paths.filter { it.endsWith(".jpg") || it.endsWith(".analysis.json") })
            require(name.substringBeforeLast(".jpg").removeSuffix(".analysis.json") + ".json" in paths)
    }
}
internal class MealCloud(store: () -> MealRepository, private val legacyPhotos: (CloudFiles) -> List<Photo>) : CloudScope {
    private val repo by lazy(store)
    override val id = "meals"
    override val optionalImport = true
    override val title = "饮食与照片"
    private fun encode(rows: List<Photo>) = buildJsonObject {
        put("version", 1); put("records", photoCodec.encodeToJsonElement(rows.sortedBy { it.id }))
    }
    private fun decode(doc: JsonObject): List<Photo> {
        require(doc.getValue("version").jsonPrimitive.int == 1)
        return photoCodec.decodeFromJsonElement(doc.getValue("records"))
    }
    override fun snapshot(): JsonObject {
        return encode(repo.data.value.records.map { r ->
            val hash = if (r.deletedAt != null) null else repo.imageFileFor(r)?.let { repo.keep(it.readBytes()) }
            Photo(r.id, r.dateKey, r.mealType, r.capturedAt, r.fileStem, hash, r.note, r.analysis, r.updatedAt, r.deletedAt,r.zone)
        })
    }
    override fun details(data: JsonObject) = decode(data).groupBy { it.dateKey }.map { (day,rows) ->
        CloudDetail(listOf("饮食",day.take(7)),"meal.$day","$day.txt",
            "按餐次 ID 读取，未记录不等于未进餐。旧资料可能缺少时区。\n" + rows.filter { it.deletedAt == null }
                .joinToString("\n") { photoCodec.encodeToJsonElement(it).toString() })
    }
    override fun exchange(files: CloudFiles) {
        files.handoff?.let { DotExchange(repo,it).run() }
    }
    override fun describe(data: JsonObject) = "${decode(data).count { it.deletedAt == null }} 条饮食记录与照片"
    override fun reconcile(local: JsonObject, heads: List<JsonObject>, first: Boolean, files: CloudFiles, restore: JsonObject?): JsonObject {
        val include = files.importMode == ImportMode.INCLUDE
        val legacy = try {
            if (include && restore == null) legacyPhotos(files) else emptyList()
        } catch (e: MigrationIssue) { throw e } catch (_: Exception) {
            files.checkActive()
            throw MigrationIssue("旧饮食库未读完。请核对 GitHub 仓库、读取权限和照片文件后重试，或先仅合并本机与 Drive。")
        }
        if (first || include || restore != null) {
            for (photo in (decode(local) + legacy).distinctBy { it.hash }) {
                if (photo.deletedAt != null || photo.hash == null) continue
                files.checkActive()
                val bytes = repo.cached(photo.hash).readBytes()
                require(cloudHash(bytes) == photo.hash)
                files.protect("b-" + photo.hash,bytes)
            }
            if (include && restore == null) {
                if (legacy.isEmpty()) throw MigrationIssue("未找到可读的旧餐次，请核对旧库后重试。")
                files.archive("github",encode(legacy))
            }
        }
        val rows = if (restore != null) decode(restore) else decode(local) + legacy + heads.flatMap(::decode)
        val names = files.names()
        return encode(rows.groupBy { it.id }.values.map { versions ->
            val latest = versions.maxWith(compareBy<Photo>({ it.updatedAt }, { it.deletedAt != null }, { it.toString() }))
            val best = latest.copy(analysis = versions.filter { it.note == latest.note && it.hash == latest.hash }.mapNotNull { it.analysis }
                .maxWithOrNull(compareBy({ it.confirmed },{ it.analyzedAt },{ it.toString() })),
                hash = if (latest.deletedAt != null) null else latest.hash ?: versions.mapNotNull { it.hash }.maxOrNull())
            if (best.deletedAt == null && best.hash == null) throw MigrationIssue("本机照片缺失。请找回原图或从旧饮食库补导入，再重试。")
            best.record()
            best.hash?.let { key ->
                files.checkActive()
                val cached = repo.cached(key)
                try {
                    if (!cached.isFile || cloudHash(cached.readBytes()) != key) require(repo.keep(files.recover("b-$key") ?: files.read("b-$key")) == key)
                    else if ((first || include) && "b-$key" in names) files.read("b-$key")
                    if (first || include || restore != null) files.protect("b-$key",cached.readBytes())
                    if ("b-$key" !in names) files.put("b-$key", cached.readBytes())
                } catch (_: Exception) {
                    files.checkActive()
                    throw MigrationIssue("照片传输或校验失败。请检查网络、原图和可用空间后重试。")
                }
            }
            best
        })
    }
    override fun apply(before: JsonObject, result: JsonObject, checkActive: () -> Unit): JsonObject {
        val current = repo.data.value
        check(before == snapshot())
        val next = current.copy(records = decode(result).map { it.record() })
        checkActive()
        repo.driveReplace(current, next)
        return result
    }
}

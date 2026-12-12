package com.self.phonetodo.sync

import com.self.phonetodo.data.JournalRepository
import com.self.phonetodo.data.RewardRepository
import com.self.phonetodo.data.SettingsRepository
import com.self.phonetodo.data.ThoughtRepository
import com.self.phonetodo.data.TodoRepository
import com.self.phonetodo.domain.JournalEngine
import com.self.phonetodo.domain.RewardEngine
import com.self.phonetodo.domain.SyncMerger
import com.self.phonetodo.domain.ThoughtEngine
import com.self.phonetodo.model.JournalData
import com.self.phonetodo.model.RewardData
import com.self.phonetodo.model.ThoughtData
import com.self.phonetodo.model.TodoData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Two-way private sync via a GitHub repository Contents API (`sync-data.json`).
 * - Strictly enforces that the target repository is private (`private == true`) before connecting or uploading.
 * - Re-merges against the latest local state inside TodoRepository's lock after every upload and loops if
 *   the user edited a todo while the HTTP request was in flight (zero lost updates).
 * - Syncs the four cloud documents independently when one contains undecodable data.
 */
class GithubSyncManager internal constructor(
    private val todoRepository: TodoRepository,
    private val settingsRepository: SettingsRepository,
    private val rewardRepository: RewardRepository? = null,
    private val thoughtRepository: ThoughtRepository? = null,
    private val journalRepository: JournalRepository? = null,
    private val runtime: com.self.phonetodo.domain.TodoRuntimeGate = com.self.phonetodo.domain.TodoRuntimeGate().apply { activate() },
) {
    internal data class RemoteFile(val sha: String, val rawText: String)

    internal class ShaConflictException(msg: String) : Exception(msg)

    internal interface SyncTransport {
        fun verifyPrivateRepo(repo: String, token: String)
        fun fetchRemoteFile(repo: String, token: String, path: String): RemoteFile?
        fun putRemoteFile(repo: String, token: String, path: String, content: String, sha: String?)
    }

    internal data class SyncReport(
        val uploaded: Boolean,
        val skippedFiles: List<String>,
        val pendingFiles: List<String>,
    )

    companion object {
        const val SYNC_FILE_PATH = "sync-data.json"
        const val REWARDS_SYNC_FILE_PATH = "rewards.json"
        const val THOUGHTS_SYNC_FILE_PATH = "thoughts.json"
        const val JOURNALS_SYNC_FILE_PATH = "journals.json"
        private val REPO_REGEX = Regex("^[A-Za-z0-9._-]+/[A-Za-z0-9._-]+$")
        private val json = Json {
            isLenient = false
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
        private val timestampedCollections = setOf("todos", "habits", "memos", "plans", "thoughts", "entries", "reflectionTopics", "rules", "rewards", "ledger")

        fun normalizeRepo(raw: String): String? {
            val cleaned = raw.trim()
                .removePrefix("https://github.com/")
                .removePrefix("http://github.com/")
                .removePrefix("github.com/")
                .removeSuffix(".git")
                .trim('/')
            return cleaned.takeIf { REPO_REGEX.matches(it) }
        }

        fun isSemanticallyEqual(a: TodoData, b: TodoData): Boolean =
            SyncMerger.isSemanticallyEqual(a, b)

        /** Parses GitHub `/repos/{owner}/{repo}` JSON body and returns whether `"private"` is true. */
        fun parseRepoIsPrivate(responseBody: String): Boolean? = runCatching {
            json.parseToJsonElement(responseBody).jsonObject["private"]?.jsonPrimitive?.booleanOrNull
        }.getOrNull()

        internal fun syncFiles(
            repo: String,
            token: String,
            todoRepository: TodoRepository,
            transport: SyncTransport,
            rewardRepository: RewardRepository? = null,
            thoughtRepository: ThoughtRepository? = null,
            journalRepository: JournalRepository? = null,
            checkActive: () -> Unit = {},
        ): SyncReport {
            val run = SyncRun(repo, token, transport, checkActive)
            run.sync(
                SYNC_FILE_PATH, TodoData.serializer(), TodoData(), { todoRepository.data.value },
                SyncMerger::merge, todoRepository::mergeFromSync, SyncMerger::isSemanticallyEqual, createEmpty = true,
            )
            thoughtRepository?.let {
                run.sync(
                    THOUGHTS_SYNC_FILE_PATH, ThoughtData.serializer(), ThoughtData(), { it.data.value },
                    ThoughtEngine::merge, it::mergeFromSync, ThoughtEngine::isSemanticallyEqual,
                )
            }
            journalRepository?.let {
                run.sync(
                    JOURNALS_SYNC_FILE_PATH, JournalData.serializer(), JournalData(), { it.data.value },
                    JournalEngine::merge, it::mergeFromSync, JournalEngine::isSemanticallyEqual,
                )
            }
            rewardRepository?.let {
                run.sync(
                    REWARDS_SYNC_FILE_PATH, RewardData.serializer(), RewardData(), { it.data.value },
                    RewardEngine::mergeForSync, it::mergeFromSync, RewardEngine::isSemanticallyEqual, createEmpty = true,
                )
            }
            return run.report()
        }

        private fun parseCloudJson(text: String): JsonObject {
            com.self.phonetodo.domain.validateJsonDocument(text)
            return json.parseToJsonElement(text).jsonObject
        }

        @OptIn(ExperimentalSerializationApi::class)
        private fun checkKnownTypes(value: JsonElement, schema: SerialDescriptor) {
            if (value == JsonNull) {
                require(schema.isNullable)
                return
            }
            when (schema.kind) {
                PrimitiveKind.STRING, PrimitiveKind.CHAR, SerialKind.ENUM -> require(value.jsonPrimitive.isString)
                is PrimitiveKind -> require(!value.jsonPrimitive.isString)
                StructureKind.CLASS, StructureKind.OBJECT -> value.jsonObject.forEach { (name, child) ->
                    val index = schema.getElementIndex(name)
                    if (index >= 0) checkKnownTypes(child, schema.getElementDescriptor(index))
                }
                StructureKind.LIST -> value.jsonArray.forEach { checkKnownTypes(it, schema.getElementDescriptor(0)) }
                StructureKind.MAP -> value.jsonObject.values.forEach { checkKnownTypes(it, schema.getElementDescriptor(1)) }
                else -> error("Unsupported cloud schema ${schema.kind}")
            }
        }

        internal fun <T> decodeRemote(raw: JsonObject, serializer: KSerializer<T>, empty: T): T {
            checkKnownTypes(raw, serializer.descriptor)
            val maxVersion = json.encodeToJsonElement(serializer, empty).jsonObject.getValue("version").jsonPrimitive.intOrNull!!
            raw["version"]?.let {
                val version = it.jsonPrimitive
                require(!version.isString && (version.intOrNull ?: 0) in 1..maxVersion) { "Unsupported document version" }
            }
            // Older writers can omit createdAt. Never assign the current time during a cloud read.
            val normalized = raw.mapValues { (key, value) ->
                if (key !in timestampedCollections || value !is JsonArray) return@mapValues value
                JsonArray(value.map { entry ->
                    if (entry is JsonObject && "createdAt" !in entry) JsonObject(entry + ("createdAt" to JsonPrimitive(0)))
                    else entry
                })
            }
            return json.decodeFromJsonElement(serializer, JsonObject(normalized))
        }

        internal fun preserveRemoteFields(
            encoded: JsonElement,
            remote: JsonElement?,
            path: List<String> = emptyList(),
        ): JsonElement = when (encoded) {
            is JsonObject -> {
                val fields = (remote as? JsonObject).orEmpty()
                val orderedRecord = path.size == 2 && path[1] == "[]" && path[0] in setOf("todos", "habits", "plans")
                val original = if (orderedRecord && "sortOrder" !in encoded) fields - "sortOrder" else fields
                JsonObject(original + encoded.mapValues { (key, value) ->
                    when {
                        path == listOf("habits", "[]") && key == "checkUpdatedAt" -> value
                        path.isEmpty() && key == "inboxCollapsed" -> original[key] ?: JsonPrimitive(false)
                        path == listOf("categories", "[]") && key == "collapsed" -> original[key] ?: JsonPrimitive(false)
                        else -> preserveRemoteFields(value, original[key], path + key)
                    }
                })
            }
            is JsonArray -> {
                val byId = (remote as? JsonArray).orEmpty().filterIsInstance<JsonObject>().associateBy { it["id"] }
                JsonArray(encoded.map { item ->
                    if (item is JsonObject) preserveRemoteFields(item, byId[item["id"]], path + "[]") else item
                })
            }
            else -> encoded
        }

        private fun baseRequest(url: String, token: String, noCache: Boolean = true): Request.Builder =
            Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", "PhoneToDo-Sync")
                .apply {
                    if (noCache) {
                        header("Cache-Control", "no-cache")
                        header("Pragma", "no-cache")
                    }
                }

        internal fun fetchRemoteRawFile(
            http: OkHttpClient,
            repo: String,
            token: String,
            path: String,
            verifyMissing: () -> Unit,
        ): RemoteFile? {
            val req = baseRequest("https://api.github.com/repos/$repo/contents/$path", token)
                .get()
                .build()
            http.newCall(req).execute().use { resp ->
                when (resp.code) {
                    404 -> {
                        verifyMissing()
                        return null
                    }
                    401 -> error("Token 无效或已过期")
                    403 -> error("Token 缺少 Contents 读取权限")
                    !in 200..299 -> error("读取云端数据失败 (${resp.code})")
                }

                val body = resp.body?.string().orEmpty()
                val obj = json.parseToJsonElement(body).jsonObject
                val sha = obj["sha"]?.jsonPrimitive?.content.orEmpty()
                val rawBase64 = obj["content"]?.jsonPrimitive?.content.orEmpty()
                val rawJson = if (rawBase64.isNotBlank()) {
                    decodeCloudUtf8(Base64.getMimeDecoder().decode(rawBase64))
                } else {
                    require(sha.isNotBlank()) { "Missing cloud document SHA" }
                    downloadBlob(http, repo, token, sha)
                }
                return RemoteFile(sha = sha, rawText = rawJson)
            }
        }

        private fun downloadBlob(http: OkHttpClient, repo: String, token: String, sha: String): String {
            val req = baseRequest("https://api.github.com/repos/$repo/git/blobs/$sha", token).get().build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("下载云端大文件失败 (${resp.code})")
                val blob = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                require(blob["encoding"]?.jsonPrimitive?.content == "base64") { "Unsupported blob encoding" }
                val content = requireNotNull(blob["content"]).jsonPrimitive.content
                return decodeCloudUtf8(Base64.getMimeDecoder().decode(content))
            }
        }

        private fun decodeCloudUtf8(bytes: ByteArray): String = try {
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
        } catch (e: CharacterCodingException) {
            throw IllegalArgumentException("Invalid cloud UTF-8", e)
        }
    }

    private class SyncRun(private val repo: String, private val token: String, private val transport: SyncTransport, private val checkActive: () -> Unit) {
        private var uploaded = false
        private val skippedFiles = mutableListOf<String>()
        private val pendingFiles = mutableListOf<String>()

        fun report(): SyncReport = SyncReport(uploaded, skippedFiles.toList(), pendingFiles.toList())

        fun <T> sync(
            path: String,
            serializer: KSerializer<T>,
            empty: T,
            snapshot: () -> T,
            merge: (T, T, Long) -> T,
            applyRemote: (T, Long) -> T,
            equal: (T, T) -> Boolean,
            createEmpty: Boolean = false,
        ) {
            var unappliedPull: Pair<T, Long>? = null
            try {
                repeat(3) { round ->
                    val file: RemoteFile?
                    val raw: JsonObject?
                    val remote: T
                    try {
                        checkActive()
                        file = transport.fetchRemoteFile(repo, token, path)
                        raw = file?.let {
                            require(it.sha.isNotBlank()) { "Missing cloud document SHA" }
                            parseCloudJson(it.rawText)
                        }
                        remote = if (raw == null) empty else decodeRemote(raw, serializer, empty)
                    } catch (_: IllegalArgumentException) {
                        skippedFiles.add(path)
                        return
                    }
                    val now = System.currentTimeMillis()
                    if (file != null) unappliedPull = remote to now
                    val merged = merge(snapshot(), remote, now)
                    if ((file == null && createEmpty) || !equal(merged, remote)) {
                        transport.verifyPrivateRepo(repo, token)
                        val encoded = json.encodeToJsonElement(serializer, merged)
                        val content = preserveRemoteFields(encoded, raw).toString()
                        try {
                            checkActive()
                            transport.putRemoteFile(repo, token, path, content, file?.sha)
                            uploaded = true
                        } catch (_: ShaConflictException) {
                            if (round == 2) pendingFiles.add(path)
                            return@repeat
                        }
                    }
                    // Use the original remote snapshot to retain cancellation evidence even when the merge prunes its log.
                    unappliedPull = null
                    checkActive()
                    if (equal(applyRemote(remote, now), merged)) return
                    if (round == 2) pendingFiles.add(path)
                }
            } finally {
                // Upload failure must not hide remote completions, reschedules, or deletions from reminder replay.
                unappliedPull?.let { (remote, now) -> checkActive(); applyRemote(remote, now) }
            }
        }
    }

    internal var managed: () -> Boolean = { false }
    internal fun legacy(habits: Boolean): JsonObject? {
        if (!settingsRepository.settings.value.githubSyncEnabled) return null
        cancelNetwork()
        return kotlinx.coroutines.runBlocking { syncMutex.withLock {
            val repo = requireNotNull(normalizeRepo(settingsRepository.settings.value.githubSyncRepo))
            val token = settingsRepository.loadGithubToken()
            check(token.isNotBlank())
            httpTransport.verifyPrivateRepo(repo, token)
            fun pull(path: String) = httpTransport.fetchRemoteFile(repo, token, path)?.let { parseCloudJson(it.rawText) } ?: JsonObject(emptyMap())
            val todo = pull(SYNC_FILE_PATH)
            buildJsonObject {
                put("todos", JsonObject(todo.filterKeys { if (habits) it in setOf("version", "habits") else it != "habits" }))
                if (habits) put("journals", pull(JOURNALS_SYNC_FILE_PATH)) else {
                    put("thoughts", pull(THOUGHTS_SYNC_FILE_PATH))
                    put("rewards", pull(REWARDS_SYNC_FILE_PATH))
                }
            }
        } }
    }
    private val syncMutex = Mutex()
    private val _syncing = MutableStateFlow(false)
    val syncing: StateFlow<Boolean> = _syncing.asStateFlow()
    private val http = OkHttpClient.Builder()
        .addInterceptor { chain ->
            if (!runtime.active) throw IOException("待办已停用")
            if (managed() && chain.request().method != "GET") throw IOException("旧版 GitHub 写入已暂停")
            chain.proceed(chain.request())
        }
        .protocols(listOf(Protocol.HTTP_1_1))
        .retryOnConnectionFailure(true)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    private val httpTransport = object : SyncTransport {
        override fun verifyPrivateRepo(repo: String, token: String) = verifyRepoAccess(repo, token)
        override fun fetchRemoteFile(repo: String, token: String, path: String): RemoteFile? =
            fetchRemoteRawFile(http, repo, token, path) { verifyRepoAccess(repo, token) }
        override fun putRemoteFile(repo: String, token: String, path: String, content: String, sha: String?) =
            putRemoteFileAtPath(repo, token, path, content, sha)
    }

    fun cancelNetwork() = http.dispatcher.cancelAll()

    suspend fun connectAndSync(rawRepo: String, rawToken: String): Result<String> = runtime.runSync { connect(rawRepo, rawToken) }

    private suspend fun connect(rawRepo: String, rawToken: String): Result<String> {
        val repo = normalizeRepo(rawRepo)
            ?: return Result.failure(IllegalArgumentException("仓库格式应为 用户名/仓库名（例如 haaharden/todo-sync）"))
        val token = rawToken.trim().ifBlank { settingsRepository.loadGithubToken() }
        if (token.isBlank()) {
            return Result.failure(IllegalArgumentException("请填写 GitHub Personal Access Token"))
        }

        val verifyResult = withContext(Dispatchers.IO) {
            runCatching { verifyRepoAccess(repo, token) }
        }
        if (verifyResult.isFailure) {
            val err = verifyResult.exceptionOrNull()!!
            settingsRepository.update {
                it.copy(lastSyncStatus = "连接被拒绝：${err.message?.take(80) ?: "校验失败"}")
            }
            return Result.failure(err)
        }

        settingsRepository.saveGithubToken(token)
        settingsRepository.update {
            it.copy(
                githubSyncRepo = repo,
                githubSyncEnabled = true,
                lastSyncStatus = "私有仓库已验证，正在首次同步…",
            )
        }
        return syncNow()
    }

    fun disconnect() {
        settingsRepository.clearGithubToken()
        settingsRepository.update {
            it.copy(
                githubSyncEnabled = false,
                lastSyncStatus = "已断开同步",
            )
        }
    }

    suspend fun syncNow(): Result<String> = runtime.runSync { synchronizeFiles() }

    private suspend fun synchronizeFiles(): Result<String> = syncMutex.withLock {
        if (managed()) return@withLock Result.success("旧版同步已暂停，请前往全局云同步")
        _syncing.value = true
        try {
            withContext(Dispatchers.IO) {
                runCatching {
                    val settings = settingsRepository.settings.value
                    val repo = normalizeRepo(settings.githubSyncRepo)
                    val token = settingsRepository.loadGithubToken()
                    if (!settings.githubSyncEnabled || repo == null || token.isBlank()) {
                        return@runCatching "未启用 GitHub 同步"
                    }

                    val job = kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]!!
                    val report = syncFiles(
                        repo, token, todoRepository, httpTransport, rewardRepository, thoughtRepository, journalRepository, { job.ensureActive(); check(!managed()) },
                    )
                    val timeStr = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
                    val warnings = buildList {
                        if (report.skippedFiles.isNotEmpty()) add("已跳过无法解码的云文件 ${report.skippedFiles.joinToString()}")
                        if (report.pendingFiles.isNotEmpty()) add("仍有本地改动待上传 ${report.pendingFiles.joinToString()}")
                    }
                    val statusMsg = when {
                        warnings.isNotEmpty() -> "同步警告：${warnings.joinToString("；")} ($timeStr)"
                        report.uploaded -> "同步成功 ($timeStr)"
                        else -> "已是最新 ($timeStr)"
                    }
                    val now = System.currentTimeMillis()
                    settingsRepository.update {
                        it.copy(
                            lastSyncAt = if (warnings.isEmpty()) now else it.lastSyncAt,
                            lastSyncStatus = statusMsg,
                        )
                    }
                    statusMsg
                }.onFailure { err ->
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    settingsRepository.update {
                        it.copy(lastSyncStatus = "同步暂停：${err.message?.take(80) ?: "网络不可达"}")
                    }
                }
            }
        } finally {
            _syncing.value = false
        }
    }

    private fun verifyRepoAccess(repo: String, token: String) {
        val req = baseRequest("https://api.github.com/repos/$repo", token).get().build()
        http.newCall(req).execute().use { resp ->
            when (resp.code) {
                in 200..299 -> {
                    val body = resp.body?.string().orEmpty()
                    val isPrivate = parseRepoIsPrivate(body)
                    if (isPrivate != true) {
                        error("安全拦截：仓库 $repo 不是私有仓库，已禁止上传待办数据。请在 GitHub 将其改为 Private 后重试")
                    }
                }
                401 -> error("Token 无效或已过期")
                403 -> error("Token 权限不足，请勾选该仓库 Contents 读写权限")
                404 -> error("找不到仓库 $repo，请先在 GitHub 创建该私有仓库并授权 Token")
                else -> error("校验仓库失败 (${resp.code})")
            }
        }
    }

    private fun putRemoteFileAtPath(repo: String, token: String, path: String, content: String, sha: String?) {
        val encoded = Base64.getEncoder().encodeToString(content.toByteArray(Charsets.UTF_8))
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val payload = buildJsonObject {
            put("message", "sync(phone): $stamp")
            put("content", encoded)
            if (!sha.isNullOrBlank()) {
                put("sha", sha)
            }
        }.toString()

        val req = baseRequest("https://api.github.com/repos/$repo/contents/$path", token, noCache = false)
            .put(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        http.newCall(req).execute().use { resp ->
            when (resp.code) {
                in 200..299 -> Unit
                409, 422 -> throw ShaConflictException("远端已更新 (${resp.code})")
                401 -> error("Token 无效或已过期")
                403 -> error("Token 缺少 Contents 写入权限")
                404 -> error("无法写入仓库 $repo，请检查 Token 权限")
                else -> error("上传云端数据失败 (${resp.code})")
            }
        }
    }
}

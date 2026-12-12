package com.self.phonetodo.sync

import com.self.phonetodo.data.MealRepository
import com.self.phonetodo.data.SettingsRepository
import com.self.phonetodo.domain.MealEngine
import com.self.phonetodo.domain.TodoRuntimeGate
import com.self.phonetodo.model.MealSyncStatus
import com.self.toolbox.pluginapi.CloudFiles
import com.self.toolbox.pluginapi.ImportMode
import com.self.toolbox.pluginapi.MigrationIssue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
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
import java.util.Base64
import java.util.concurrent.TimeUnit

/**
 * Isolated private GitHub sync & webhook notifier for the Meals module (`haaharden/health-meals`).
 * Never touches `sync-data.json` or `plugins/todo/contract/`.
 */
class MealSyncManager internal constructor(
    private val mealRepository: MealRepository,
    private val settingsRepository: SettingsRepository,
    private val runtime: TodoRuntimeGate = TodoRuntimeGate().apply { activate() },
    private val transportOverride: MealTransport? = null,
) {
    internal data class RemoteDirEntry(
        val name: String,
        val path: String,
        val sha: String,
    )

    internal data class MealSyncOutcome(
        val uploadedCount: Int = 0,
        val failedCount: Int = 0,
        val analysesUpdated: Int = 0,
        val webhookSentCount: Int = 0,
        val message: String = "",
    )

    internal interface MealTransport {
        fun verifyPrivateRepo(repo: String, token: String)
        fun getFileSha(repo: String, token: String, path: String): String?
        fun putBinaryFile(repo: String, token: String, path: String, bytes: ByteArray, message: String, sha: String?)
        fun listDirectory(repo: String, token: String, dirPath: String): List<RemoteDirEntry>
        fun fetchTextFile(repo: String, token: String, path: String): String?
        fun postWebhook(url: String, payloadJson: String)
    }

    internal var managed: () -> Boolean = { false }
    internal fun awaitOldWriter() {
        if (!managed()) return
        cancelNetwork()
        // A local-only migration never enters legacy(), but must still drain a previous upload.
        kotlinx.coroutines.runBlocking { syncMutex.withLock { } }
    }
    internal fun hasLegacySource(): Boolean {
        val config = settingsRepository.settings.value
        // The default repo is serialized on every install. A Drive cache name is not a GitHub receipt.
        return config.mealRepoConfigured || config.mealSyncRepo != MealEngine.DEFAULT_MEAL_SYNC_REPO ||
            settingsRepository.hasMealWebhookUrl() || mealRepository.data.value.records.any {
                (it.imageUploaded || it.metaUploaded || it.webhookNotified) && !it.localImageName.matches(Regex("[a-f0-9]{64}\\.jpg"))
            }
    }
    internal fun legacy(files: CloudFiles): List<Photo> {
        val guard = files::checkActive
        if (files.importMode != ImportMode.INCLUDE && !hasLegacySource()) {
            if (settingsRepository.hasGithubToken()) throw MigrationIssue("仅检测到待办凭据，未访问饮食仓库。用过旧饮食库可选择读取，否则仅合并本机与 Drive。")
            return emptyList()
        }
        guard()
        check(settingsRepository.hasGithubToken())
        cancelNetwork()
        return kotlinx.coroutines.runBlocking { syncMutex.withLock {
            val repo = requireNotNull(GithubSyncManager.normalizeRepo(settingsRepository.settings.value.mealSyncRepo))
            val token = settingsRepository.loadGithubToken()
            val transport = transportOverride ?: httpTransport
            transport.verifyPrivateRepo(repo, token)
            readOldPhotos(mealRepository, transport, repo, token, guard) { path ->
                val request = githubRequest("https://api.github.com/repos/$repo/contents/$path", token)
                    .header("Accept", "application/vnd.github.raw+json").build()
                http.newCall(request).execute().use { response ->
                    check(response.isSuccessful)
                    requireNotNull(response.body).bytes()
                }
            }
        } }
    }
    private val syncMutex = Mutex()
    private val _syncing = MutableStateFlow(false)
    val syncing: StateFlow<Boolean> = _syncing.asStateFlow()

    private val _lastStatus = MutableStateFlow("")
    val lastStatus: StateFlow<String> = _lastStatus.asStateFlow()

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val http = OkHttpClient.Builder()
        .addInterceptor { chain ->
            if (!runtime.active) throw IOException("待办已停用")
            if (managed() && chain.request().method != "GET") throw IOException("旧版饮食写入已暂停")
            chain.proceed(chain.request())
        }
        .protocols(listOf(Protocol.HTTP_1_1))
        .retryOnConnectionFailure(true)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private val httpTransport = object : MealTransport {
        override fun verifyPrivateRepo(repo: String, token: String) {
            val req = githubRequest("https://api.github.com/repos/$repo", token).get().build()
            http.newCall(req).execute().use { resp ->
                when (resp.code) {
                    in 200..299 -> {
                        val isPrivate = GithubSyncManager.parseRepoIsPrivate(resp.body?.string().orEmpty())
                        if (isPrivate != true) {
                            error("安全拦截：饮食仓库 $repo 不是私有仓库，已禁止上传照片")
                        }
                    }
                    401 -> error("GitHub Token 无效或已过期")
                    403 -> error("GitHub Token 缺少 $repo 的 Contents 权限")
                    404 -> error("找不到私有仓库 $repo")
                    else -> error("校验饮食仓库失败 (${resp.code})")
                }
            }
        }

        override fun getFileSha(repo: String, token: String, path: String): String? {
            val req = githubRequest("https://api.github.com/repos/$repo/contents/$path", token).get().build()
            http.newCall(req).execute().use { resp ->
                if (resp.code == 404) return null
                if (!resp.isSuccessful) error("查询远端文件失败 (${resp.code})")
                val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                return obj["sha"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
            }
        }

        override fun putBinaryFile(
            repo: String,
            token: String,
            path: String,
            bytes: ByteArray,
            message: String,
            sha: String?,
        ) {
            val encoded = Base64.getEncoder().encodeToString(bytes)
            val payload = buildJsonObject {
                put("message", message)
                put("content", encoded)
                if (!sha.isNullOrBlank()) put("sha", sha)
            }.toString()
            val req = githubRequest("https://api.github.com/repos/$repo/contents/$path", token, noCache = false)
                .put(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            http.newCall(req).execute().use { resp ->
                when (resp.code) {
                    in 200..299 -> Unit
                    409, 422 -> throw GithubSyncManager.ShaConflictException("远端文件已存在 (${resp.code})")
                    401 -> error("GitHub Token 无效或已过期")
                    403 -> error("GitHub Token 缺少写入权限")
                    404 -> error("无法写入 $repo/$path")
                    else -> error("上传失败 (${resp.code})")
                }
            }
        }

        override fun listDirectory(repo: String, token: String, dirPath: String): List<RemoteDirEntry> {
            val req = githubRequest("https://api.github.com/repos/$repo/contents/$dirPath", token).get().build()
            http.newCall(req).execute().use { resp ->
                if (resp.code == 404 && !managed()) return emptyList()
                if (!resp.isSuccessful) error("拉取饮食目录失败 (${resp.code})")
                val root = json.parseToJsonElement(resp.body?.string().orEmpty())
                val arr = root.jsonArray
                check(arr.size < 1000) { "目录过大，未能核实全部图片" }
                return arr.mapNotNull { el ->
                    val obj = el.jsonObject
                    val name = obj["name"]?.jsonPrimitive?.content.orEmpty()
                    val path = obj["path"]?.jsonPrimitive?.content.orEmpty()
                    val sha = obj["sha"]?.jsonPrimitive?.content.orEmpty()
                    if (managed()) require(name.isNotBlank() && path == "$dirPath/$name")
                    if (name.isBlank() || path.isBlank()) null else RemoteDirEntry(name, path, sha)
                }
            }
        }

        override fun fetchTextFile(repo: String, token: String, path: String): String? {
            val remote = GithubSyncManager.fetchRemoteRawFile(http, repo, token, path) {}
            return remote?.rawText
        }

        override fun postWebhook(url: String, payloadJson: String) {
            val req = Request.Builder()
                .url(url)
                .header("Content-Type", "application/json; charset=utf-8")
                .header("User-Agent", "ToolboxMobile-Meals")
                .post(payloadJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("Webhook 返回 HTTP ${resp.code}")
                }
            }
        }
    }

    private fun githubRequest(url: String, token: String, noCache: Boolean = true): Request.Builder =
        Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "ToolboxMobile-Meals")
            .apply {
                if (noCache) {
                    header("Cache-Control", "no-cache")
                    header("Pragma", "no-cache")
                }
            }

    fun cancelNetwork() {
        http.dispatcher.cancelAll()
    }

    suspend fun syncPendingAndRefresh(dateKey: String): Result<String> = runtime.runSync {
        syncMutex.withLock {
            if (managed()) return@withLock Result.success("旧版饮食同步已暂停，请前往全局云同步")
            if (!hasLegacySource()) return@withLock Result.success("未配置旧饮食仓库")
            _syncing.value = true
            try {
                withContext(Dispatchers.IO) {
                    runCatching {
                        val settings = settingsRepository.settings.value
                        val repo = GithubSyncManager.normalizeRepo(settings.mealSyncRepo)
                            ?: error("饮食同步仓库格式无效（应为 owner/repo）")
                        val token = settingsRepository.loadGithubToken()
                        if (token.isBlank()) {
                            val msg = "请先在「设置 → GitHub 同步」配置 Token"
                            _lastStatus.value = msg
                            return@runCatching msg
                        }
                        val webhookRaw = settingsRepository.loadMealWebhookUrl()
                        val validatedWebhook = MealEngine.validateWebhookUrl(webhookRaw).getOrDefault("")
                        val transport = transportOverride ?: httpTransport
                        val job = kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]!!
                        val outcome = runSyncInternal(
                            repo = repo,
                            token = token,
                            dateKey = dateKey,
                            webhookUrl = validatedWebhook,
                            mealRepository = mealRepository,
                            transport = transport,
                            checkActive = { job.ensureActive(); check(!managed()) },
                        )
                        _lastStatus.value = outcome.message
                        outcome.message
                    }.onFailure { err ->
                        kotlinx.coroutines.currentCoroutineContext().ensureActive()
                        _lastStatus.value = err.message?.take(80) ?: "饮食同步失败"
                    }
                }
            } finally {
                _syncing.value = false
            }
        }
    }

    internal companion object {
        internal fun runSyncInternal(
            repo: String,
            token: String,
            dateKey: String,
            webhookUrl: String,
            mealRepository: MealRepository,
            transport: MealTransport,
            checkActive: () -> Unit = {},
        ): MealSyncOutcome {
            var repoVerified = false
            var uploadedCount = 0
            var failedCount = 0
            var webhookSent = 0
            var analysesUpdated = 0

            val pending = mealRepository.pendingUploadRecords()
            for (record in pending) {
                checkActive()
                mealRepository.markUploading(record.id)
                var imageUploaded = record.imageUploaded
                var metaUploaded = record.metaUploaded
                var webhookNotified = record.webhookNotified
                try {
                    if (!repoVerified) {
                        transport.verifyPrivateRepo(repo, token)
                        repoVerified = true
                    }

                    if (!imageUploaded) {
                        checkActive()
                        val file = mealRepository.imageFileFor(record)
                            ?: error("本地照片文件不存在")
                        val bytes = file.readBytes()
                        putWithConflictRetry(
                            transport = transport,
                            repo = repo,
                            token = token,
                            path = record.imagePath,
                            bytes = bytes,
                            commitMsg = "meal(${record.mealType}): photo ${record.dateKey}",
                        )
                        imageUploaded = true
                    }

                    if (!metaUploaded) {
                        checkActive()
                        val metaJson = MealEngine.encodeMetaPayloadJson(MealEngine.toMetaPayload(record))
                        putWithConflictRetry(
                            transport = transport,
                            repo = repo,
                            token = token,
                            path = record.metaPath,
                            bytes = metaJson.toByteArray(Charsets.UTF_8),
                            commitMsg = "meal(${record.mealType}): meta ${record.dateKey}",
                        )
                        metaUploaded = true
                    }

                    if (imageUploaded && metaUploaded && !webhookNotified && webhookUrl.isNotBlank()) {
                        checkActive()
                        val validUrl = MealEngine.validateWebhookUrl(webhookUrl).getOrNull()
                        if (!validUrl.isNullOrBlank()) {
                            val webhookBody = MealEngine.encodeWebhookPayloadJson(
                                MealEngine.toWebhookPayload(record, repo),
                            )
                            val ok = runCatching { transport.postWebhook(validUrl, webhookBody) }.isSuccess
                            if (ok) {
                                webhookNotified = true
                                webhookSent++
                            }
                        }
                    }

                    mealRepository.markUploadProgress(
                        mealId = record.id,
                        imageUploaded = imageUploaded,
                        metaUploaded = metaUploaded,
                        webhookNotified = webhookNotified,
                        status = MealSyncStatus.UPLOADED,
                        error = null,
                    )
                    uploadedCount++
                } catch (err: Exception) {
                    checkActive()
                    failedCount++
                    mealRepository.markUploadProgress(
                        mealId = record.id,
                        imageUploaded = imageUploaded,
                        metaUploaded = metaUploaded,
                        webhookNotified = webhookNotified,
                        status = MealSyncStatus.FAILED,
                        error = err.message?.take(120) ?: "上传失败",
                    )
                }
            }

            // Pull analyses (and hydrate remote metadata if viewing history) for the selected date
            checkActive()
            val dirPath = "meals/$dateKey"
            val entries = runCatching { transport.listDirectory(repo, token, dirPath) }.getOrDefault(emptyList())
            val analysisByStem = mutableMapOf<String, com.self.phonetodo.model.MealAnalysis>()

            for (entry in entries) {
                checkActive()
                if (entry.name.endsWith(".analysis.json")) {
                    val raw = runCatching { transport.fetchTextFile(repo, token, entry.path) }.getOrNull() ?: continue
                    val parsed = MealEngine.parseAnalysisJson(raw) ?: continue
                    val stem = entry.name.removeSuffix(".analysis.json")
                    analysisByStem[stem] = parsed
                    if (mealRepository.applyAnalysisByPath(entry.path, parsed)) {
                        analysesUpdated++
                    }
                }
            }

            // Hydrate remote-only meal metadata files for history viewing
            for (entry in entries) {
                checkActive()
                if (entry.name.endsWith(".json") && !entry.name.endsWith(".analysis.json")) {
                    val stem = entry.name.removeSuffix(".json")
                    val existing = mealRepository.data.value.records.any { it.fileStem == stem || it.metaPath == entry.path }
                    if (!existing) {
                        val raw = runCatching { transport.fetchTextFile(repo, token, entry.path) }.getOrNull() ?: continue
                        val meta = MealEngine.parseMetaPayloadJson(raw) ?: continue
                        mealRepository.upsertRemoteMeta(meta, stem, analysisByStem[stem])
                    } else if (stem in analysisByStem) {
                        val target = mealRepository.data.value.activeRecords().firstOrNull { it.fileStem == stem }
                        if (target != null && mealRepository.applyAnalysis(target.id, analysisByStem.getValue(stem))) {
                            analysesUpdated++
                        }
                    }
                }
            }

            val msg = when {
                failedCount > 0 -> "已上传 $uploadedCount 条，$failedCount 条失败待重试"
                uploadedCount > 0 && analysesUpdated > 0 -> "已上传 $uploadedCount 条，更新 $analysesUpdated 条分析"
                uploadedCount > 0 -> "已同步 $uploadedCount 条饮食记录"
                analysesUpdated > 0 -> "已更新 $analysesUpdated 条饮食分析"
                else -> "饮食记录已是最新"
            }
            return MealSyncOutcome(
                uploadedCount = uploadedCount,
                failedCount = failedCount,
                analysesUpdated = analysesUpdated,
                webhookSentCount = webhookSent,
                message = msg,
            )
        }

        private fun putWithConflictRetry(
            transport: MealTransport,
            repo: String,
            token: String,
            path: String,
            bytes: ByteArray,
            commitMsg: String,
        ) {
            try {
                transport.putBinaryFile(repo, token, path, bytes, commitMsg, sha = null)
            } catch (_: GithubSyncManager.ShaConflictException) {
                val existingSha = transport.getFileSha(repo, token, path)
                transport.putBinaryFile(repo, token, path, bytes, commitMsg, sha = existingSha)
            }
        }
    }
}

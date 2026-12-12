package com.self.phonetodo.sync

import com.self.phonetodo.data.MealRepository
import com.self.phonetodo.data.SettingsRepository
import com.self.phonetodo.domain.MealEngine
import com.self.phonetodo.domain.TodoRuntimeGate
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

/** Explicit read-only import from the previously configured private meal repository. */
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

    internal interface MealTransport {
        fun verifyPrivateRepo(repo: String, token: String)
        fun listDirectory(repo: String, token: String, dirPath: String): List<RemoteDirEntry>
        fun fetchTextFile(repo: String, token: String, path: String): String?
    }

    internal fun legacy(files: CloudFiles): List<Photo> {
        val guard = files::checkActive
        require(files.importMode == ImportMode.INCLUDE)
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
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val http = OkHttpClient.Builder()
        .addInterceptor { chain ->
            if (!runtime.active) throw IOException("待办已停用")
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
                            error("请核对原饮食私库的只读授权")
                        }
                    }
                    401 -> error("GitHub Token 无效或已过期")
                    403 -> error("GitHub Token 缺少 $repo 的 Contents 权限")
                    404 -> error("找不到私有仓库 $repo")
                    else -> error("校验饮食仓库失败 (${resp.code})")
                }
            }
        }

        override fun listDirectory(repo: String, token: String, dirPath: String): List<RemoteDirEntry> {
            val req = githubRequest("https://api.github.com/repos/$repo/contents/$dirPath", token).get().build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("拉取饮食目录失败 (${resp.code})")
                val root = json.parseToJsonElement(resp.body?.string().orEmpty())
                val arr = root.jsonArray
                check(arr.size < 1000) { "目录过大，未能核实全部图片" }
                return arr.mapNotNull { el ->
                    val obj = el.jsonObject
                    val name = obj["name"]?.jsonPrimitive?.content.orEmpty()
                    val path = obj["path"]?.jsonPrimitive?.content.orEmpty()
                    val sha = obj["sha"]?.jsonPrimitive?.content.orEmpty()
                    require(name.isNotBlank() && path == "$dirPath/$name")
                    if (name.isBlank() || path.isBlank()) null else RemoteDirEntry(name, path, sha)
                }
            }
        }

        override fun fetchTextFile(repo: String, token: String, path: String): String? {
            val remote = GithubSyncManager.fetchRemoteRawFile(http, repo, token, path) {}
            return remote?.rawText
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

}

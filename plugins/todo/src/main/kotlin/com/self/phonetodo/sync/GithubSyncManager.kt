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

/** Read-only importer for the original private repository. */
class GithubSyncManager internal constructor(
    private val settingsRepository: SettingsRepository,
    private val runtime: com.self.phonetodo.domain.TodoRuntimeGate = com.self.phonetodo.domain.TodoRuntimeGate().apply { activate() },
) {
    internal data class RemoteFile(val sha: String, val rawText: String)

    internal interface SyncTransport {
        fun verifyPrivateRepo(repo: String, token: String)
        fun fetchRemoteFile(repo: String, token: String, path: String): RemoteFile?
    }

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

    internal fun legacy(habits: Boolean): JsonObject? {
        check(settingsRepository.settings.value.githubSyncRepo.isNotBlank()) { "未找到旧仓库地址" }
        cancelNetwork()
        return kotlinx.coroutines.runBlocking { syncMutex.withLock {
            val repo = requireNotNull(normalizeRepo(settingsRepository.settings.value.githubSyncRepo))
            val token = settingsRepository.loadGithubToken()
            check(token.isNotBlank())
            httpTransport.verifyPrivateRepo(repo, token)
            var found = false
            fun pull(path: String) = httpTransport.fetchRemoteFile(repo, token, path)?.let {
                found = true
                parseCloudJson(it.rawText)
            } ?: JsonObject(emptyMap())
            val todo = pull(SYNC_FILE_PATH)
            buildJsonObject {
                put("todos", JsonObject(todo.filterKeys { if (habits) it in setOf("version", "habits") else it != "habits" }))
                if (habits) put("journals", pull(JOURNALS_SYNC_FILE_PATH)) else {
                    put("thoughts", pull(THOUGHTS_SYNC_FILE_PATH))
                    put("rewards", pull(REWARDS_SYNC_FILE_PATH))
                }
            }.also { require(found) { "未找到可读的旧数据文件" } }
        } }
    }
    private val syncMutex = Mutex()
    private val http = OkHttpClient.Builder()
        .addInterceptor { chain ->
            if (!runtime.active) throw IOException("待办已停用")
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
    }

    fun cancelNetwork() = http.dispatcher.cancelAll()

    private fun verifyRepoAccess(repo: String, token: String) {
        val req = baseRequest("https://api.github.com/repos/$repo", token).get().build()
        http.newCall(req).execute().use { resp ->
            when (resp.code) {
                in 200..299 -> {
                    val body = resp.body?.string().orEmpty()
                    val isPrivate = parseRepoIsPrivate(body)
                    if (isPrivate != true) {
                        error("只允许从原私有仓库读取")
                    }
                }
                401 -> error("Token 无效或已过期")
                403 -> error("无法读取旧库，请核对只读权限")
                404 -> error("未找到原私有仓库，请核对旧授权")
                else -> error("校验仓库失败 (${resp.code})")
            }
        }
    }

}

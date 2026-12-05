package com.self.toolbox

import com.self.toolbox.pluginapi.SignedBundleVerifier
import com.self.toolbox.pluginapi.ToolboxPlugin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

/**
 * Manages independently packaged dynamic mini-app plugins (`.zip` / `.tbx`) stored under
 * `filesDir/dynamic_plugins/<pluginId>/`.
 *
 * Remote installs and updates ALWAYS verify the ECDSA P-256 + SHA-256 signature via
 * [SignedBundleVerifier]. Each plugin supports atomic swap, previous-version rollback, and
 * hot-reload into Toolbox's live plugin rail without rebuilding or reinstalling the host APK.
 */
class DynamicPluginManager(
    private val baseDir: File,
    private val publicKeySpkiBase64: String = SignedBundleVerifier.DEFAULT_PUBLIC_KEY_SPKI_B64,
    private val pluginFactory: (InstalledDynamicPluginRecord) -> ToolboxPlugin = { record ->
        DynamicWebPlugin(record)
    },
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build(),
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = false
    }

    private val _records = MutableStateFlow<List<InstalledDynamicPluginRecord>>(emptyList())
    val records: StateFlow<List<InstalledDynamicPluginRecord>> = _records.asStateFlow()

    private val _plugins = MutableStateFlow<List<ToolboxPlugin>>(emptyList())
    val plugins: StateFlow<List<ToolboxPlugin>> = _plugins.asStateFlow()

    init {
        refreshFromDisk()
    }

    fun refreshFromDisk(): List<InstalledDynamicPluginRecord> {
        val loaded = scanInstalledRecords()
        _records.value = loaded
        _plugins.value = loaded.map(pluginFactory)
        return loaded
    }

    fun normalizeRegistryUrl(input: String): String {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            return trimmed
        }
        // Convenience shorthand: "owner/repo" -> raw GitHub plugins.json on main branch
        val slug = trimmed.trim('/')
        if (slug.count { it == '/' } == 1 && !slug.contains(' ')) {
            return "https://raw.githubusercontent.com/$slug/main/plugins.json"
        }
        return trimmed
    }

    suspend fun fetchRegistry(registryUrl: String): Result<List<DynamicPluginRegistryEntry>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val resolved = normalizeRegistryUrl(registryUrl)
                require(resolved.startsWith("https://") || resolved.startsWith("http://")) {
                    "插件源地址格式无效，请填写 HTTPS 链接或 owner/repo"
                }
                val body = downloadText(resolved)
                val trimmed = body.trim()
                if (trimmed.startsWith("[")) {
                    json.decodeFromString<List<DynamicPluginRegistryEntry>>(trimmed)
                } else {
                    json.decodeFromString<DynamicPluginRegistry>(trimmed).plugins
                }
            }
        }

    suspend fun installFromRegistryEntry(
        entry: DynamicPluginRegistryEntry,
        registryUrl: String = "",
        onProgress: (Float) -> Unit = {},
    ): Result<InstalledDynamicPluginRecord> = withContext(Dispatchers.IO) {
        runCatching {
            require(entry.packageUrl.isNotBlank()) { "插件条目缺少安装包地址" }
            require(entry.manifestUrl.isNotBlank()) { "插件条目缺少签名清单地址，拒绝未签名远程插件" }

            val manifestJson = downloadText(entry.manifestUrl)
            onProgress(0.15f)
            val zipBytes = downloadBytes(entry.packageUrl) { p ->
                onProgress(0.15f + p * 0.75f)
            }
            val installed = installFromZipBytes(
                zipBytes = zipBytes,
                signedManifestJson = manifestJson,
                expectedId = entry.id,
                expectedVersion = entry.version,
                requireSignature = true,
                sourceRegistryUrl = registryUrl,
            ).getOrThrow()
            onProgress(1f)
            installed
        }
    }

    /**
     * Installs or updates a dynamic plugin from raw `.zip` bytes.
     *
     * When [requireSignature] is true (mandatory for all remote downloads), [signedManifestJson]
     * MUST pass ECDSA P-256 + SHA-256 verification before any archive entry is unpacked.
     */
    fun installFromZipBytes(
        zipBytes: ByteArray,
        signedManifestJson: String? = null,
        expectedId: String = "",
        expectedVersion: String = "",
        requireSignature: Boolean = true,
        sourceRegistryUrl: String = "",
    ): Result<InstalledDynamicPluginRecord> = runCatching {
        require(zipBytes.isNotEmpty()) { "插件包为空" }
        require(zipBytes.size <= MAX_ARCHIVE_BYTES) { "插件包超过体积上限 (16 MB)" }

        var verifiedSha = SignedBundleVerifier.sha256Hex(zipBytes)
        var wasSigned = false

        if (requireSignature || !signedManifestJson.isNullOrBlank()) {
            val verified = SignedBundleVerifier.verifyBundle(
                manifestJson = signedManifestJson.orEmpty(),
                bundleBytes = zipBytes,
                expectedTag = expectedVersion,
                expectedId = expectedId,
                minSizeBytes = 22L,
                publicKeySpkiBase64 = publicKeySpkiBase64,
            ).getOrThrow()
            verifiedSha = verified.sha256Hex
            wasSigned = true
        }

        baseDir.mkdirs()
        val stageDir = File(baseDir, ".stage_${System.nanoTime()}").apply { mkdirs() }
        try {
            extractZipSafely(zipBytes, stageDir)

            val manifestFile = File(stageDir, MANIFEST_FILE_NAME)
            require(manifestFile.isFile) { "插件包缺少 $MANIFEST_FILE_NAME" }
            val manifest = json.decodeFromString<DynamicPluginManifest>(
                manifestFile.readText(Charsets.UTF_8),
            )
            validateManifest(manifest, stageDir, expectedId, expectedVersion)

            val pluginRoot = File(baseDir, manifest.id)
            val currentDir = File(pluginRoot, CURRENT_DIR_NAME)
            val prevDir = File(pluginRoot, PREVIOUS_DIR_NAME)
            pluginRoot.mkdirs()

            if (currentDir.isDirectory && File(currentDir, MANIFEST_FILE_NAME).isFile) {
                prevDir.deleteRecursively()
                currentDir.copyRecursively(prevDir, overwrite = true)
            }

            currentDir.deleteRecursively()
            if (!stageDir.renameTo(currentDir)) {
                stageDir.copyRecursively(currentDir, overwrite = true)
                stageDir.deleteRecursively()
            }

            val meta = DynamicPluginMeta(
                installedAtMs = System.currentTimeMillis(),
                sourceRegistryUrl = sourceRegistryUrl,
                verifiedSha256 = verifiedSha,
                signed = wasSigned,
            )
            File(pluginRoot, META_FILE_NAME).writeText(json.encodeToString(meta), Charsets.UTF_8)

            refreshFromDisk()
            _records.value.firstOrNull { it.manifest.id == manifest.id }
                ?: error("插件安装完成但未能加载记录")
        } finally {
            runCatching {
                if (stageDir.exists()) stageDir.deleteRecursively()
            }
        }
    }

    fun rollback(pluginId: String): Result<InstalledDynamicPluginRecord> = runCatching {
        val pluginRoot = File(baseDir, pluginId)
        val currentDir = File(pluginRoot, CURRENT_DIR_NAME)
        val prevDir = File(pluginRoot, PREVIOUS_DIR_NAME)
        require(prevDir.isDirectory && File(prevDir, MANIFEST_FILE_NAME).isFile) {
            "没有可回退的旧版本"
        }

        currentDir.deleteRecursively()
        if (!prevDir.renameTo(currentDir)) {
            prevDir.copyRecursively(currentDir, overwrite = true)
            prevDir.deleteRecursively()
        }

        refreshFromDisk()
        _records.value.firstOrNull { it.manifest.id == pluginId }
            ?: error("回退后未能读取插件清单")
    }

    fun uninstall(pluginId: String): Result<Unit> = runCatching {
        val pluginRoot = File(baseDir, pluginId)
        if (pluginRoot.exists()) {
            require(pluginRoot.deleteRecursively()) { "删除插件目录失败" }
        }
        refreshFromDisk()
    }

    private fun scanInstalledRecords(): List<InstalledDynamicPluginRecord> {
        if (!baseDir.isDirectory) return emptyList()
        val children = baseDir.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }
            .orEmpty()
        return children.mapNotNull { pluginRoot ->
            runCatching {
                val currentDir = File(pluginRoot, CURRENT_DIR_NAME)
                val manifestFile = File(currentDir, MANIFEST_FILE_NAME)
                if (!manifestFile.isFile) return@mapNotNull null
                val manifest = json.decodeFromString<DynamicPluginManifest>(
                    manifestFile.readText(Charsets.UTF_8),
                )
                validateManifest(manifest, currentDir, expectedId = pluginRoot.name, expectedVersion = "")
                val prevDir = File(pluginRoot, PREVIOUS_DIR_NAME)
                val canRollback = prevDir.isDirectory && File(prevDir, MANIFEST_FILE_NAME).isFile
                val metaFile = File(pluginRoot, META_FILE_NAME)
                val meta = if (metaFile.isFile) {
                    runCatching { json.decodeFromString<DynamicPluginMeta>(metaFile.readText(Charsets.UTF_8)) }
                        .getOrDefault(DynamicPluginMeta())
                } else {
                    DynamicPluginMeta()
                }
                InstalledDynamicPluginRecord(
                    manifest = manifest,
                    contentDir = currentDir,
                    canRollback = canRollback,
                    meta = meta,
                )
            }.getOrNull()
        }.sortedWith(compareBy<InstalledDynamicPluginRecord> { it.manifest.name }.thenBy { it.manifest.id })
    }

    private fun validateManifest(
        manifest: DynamicPluginManifest,
        contentDir: File,
        expectedId: String,
        expectedVersion: String,
    ) {
        val id = manifest.id.trim()
        require(PLUGIN_ID_REGEX.matches(id)) {
            "插件 ID 格式无效：$id（仅支持小写字母开头，2-32位字母/数字/-/_）"
        }
        require(id !in RESERVED_PLUGIN_IDS) {
            "插件 ID `$id` 与内置保留标识冲突"
        }
        if (expectedId.isNotBlank()) {
            require(id == expectedId.trim()) { "插件包 ID ($id) 与目标 ($expectedId) 不匹配" }
        }
        require(manifest.name.isNotBlank()) { "插件清单缺少名称 (name)" }
        require(manifest.version.isNotBlank()) { "插件清单缺少版本号 (version)" }
        if (expectedVersion.isNotBlank()) {
            val normExp = expectedVersion.trim().removePrefix("v").removePrefix("V")
            val normGot = manifest.version.trim().removePrefix("v").removePrefix("V")
            require(normExp.equals(normGot, ignoreCase = true)) {
                "插件清单版本 (${manifest.version}) 与目标版本 ($expectedVersion) 不一致"
            }
        }
        val entryRel = manifest.entry.trim().ifBlank { "index.html" }
        val canonicalRoot = contentDir.canonicalFile
        val entryFile = File(canonicalRoot, entryRel).canonicalFile
        require(entryFile.path.startsWith(canonicalRoot.path + File.separator)) {
            "入口文件路径非法：$entryRel"
        }
        require(entryFile.isFile) { "插件包缺少入口文件：$entryRel" }

        val seenActionIds = hashSetOf<String>()
        manifest.actions.forEach { action ->
            val aid = action.id.trim()
            require(ACTION_ID_REGEX.matches(aid)) {
                "插件动作 ID 格式无效：$aid（需小写字母开头，2-64位字母/数字/_/-/.）"
            }
            require(seenActionIds.add(aid)) { "插件清单包含重复的动作 ID：$aid" }
            require(action.title.isNotBlank()) { "插件动作「$aid」缺少标题 (title)" }
        }
    }

    private fun extractZipSafely(zipBytes: ByteArray, targetDir: File) {
        val canonicalTarget = targetDir.canonicalFile
        val canonicalPrefix = canonicalTarget.path + File.separator
        var entryCount = 0
        var totalUncompressed = 0L
        val buffer = ByteArray(16 * 1024)

        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                entryCount++
                require(entryCount <= MAX_ZIP_ENTRIES) { "插件包文件数量过多（上限 $MAX_ZIP_ENTRIES）" }

                val outFile = File(canonicalTarget, entry.name).canonicalFile
                require(outFile.path == canonicalTarget.path || outFile.path.startsWith(canonicalPrefix)) {
                    "检测到非法压缩路径（Zip-Slip）：${entry.name}"
                }

                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { fos ->
                        while (true) {
                            val read = zis.read(buffer)
                            if (read == -1) break
                            totalUncompressed += read
                            require(totalUncompressed <= MAX_UNCOMPRESSED_BYTES) {
                                "插件包解压体积超过上限 (16 MB)"
                            }
                            fos.write(buffer, 0, read)
                        }
                    }
                }
                zis.closeEntry()
            }
        }
    }

    private fun downloadText(url: String): String {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Toolbox/${BuildConfig.VERSION_NAME}")
            .get()
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("请求失败 (HTTP ${resp.code})")
            return resp.body?.string().orEmpty()
        }
    }

    private fun downloadBytes(url: String, onProgress: (Float) -> Unit): ByteArray {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Toolbox/${BuildConfig.VERSION_NAME}")
            .get()
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("下载失败 (HTTP ${resp.code})")
            val body = resp.body ?: error("响应内容为空")
            val total = body.contentLength()
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var downloaded = 0L
            body.byteStream().use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read == -1) break
                    downloaded += read
                    require(downloaded <= MAX_ARCHIVE_BYTES) { "插件包超过体积上限 (16 MB)" }
                    out.write(buffer, 0, read)
                    if (total > 0) {
                        onProgress((downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                    }
                }
            }
            return out.toByteArray()
        }
    }

    companion object {
        const val MANIFEST_FILE_NAME = "manifest.json"
        const val META_FILE_NAME = "meta.json"
        const val CURRENT_DIR_NAME = "current"
        const val PREVIOUS_DIR_NAME = "previous"
        private const val MAX_ZIP_ENTRIES = 256
        private const val MAX_ARCHIVE_BYTES = 16 * 1024 * 1024
        private const val MAX_UNCOMPRESSED_BYTES = 16L * 1024L * 1024L
        private val PLUGIN_ID_REGEX = Regex("^[a-z][a-z0-9_-]{1,31}$")
        private val ACTION_ID_REGEX = Regex("^[a-z][a-z0-9_.-]{1,63}$")
        private val RESERVED_PLUGIN_IDS = setOf("zai", "todo", "hub", "toolbox", "settings", "updates")
    }
}

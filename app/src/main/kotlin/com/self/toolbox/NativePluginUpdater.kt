package com.self.toolbox

import com.self.toolbox.pluginapi.SignedBundleVerifier
import com.self.toolbox.pluginapi.ToolboxPlugin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

@Serializable
data class OfficialNativePluginEntry(
    val id: String,
    val name: String,
    val type: String = "native",
    val repo: String,
    val minHostApi: Int = 1,
)

@Serializable
private data class OfficialRegistryFile(
    val schemaVersion: Int = 1,
    val plugins: List<OfficialNativePluginEntry> = emptyList(),
)

@Serializable
private data class NativeGhReleaseDto(
    @SerialName("tag_name") val tagName: String = "",
    val body: String? = null,
    @SerialName("html_url") val htmlUrl: String = "",
    val assets: List<NativeGhAssetDto> = emptyList(),
)

@Serializable
private data class NativeGhAssetDto(
    val name: String = "",
    @SerialName("browser_download_url") val downloadUrl: String = "",
)

data class NativePluginTarget(
    val id: String,
    val displayName: String,
    val githubRepo: String,
    val installedVersion: String,
    val isInstalled: Boolean = true,
    val isDynamicallyManaged: Boolean,
    val isSigned: Boolean = true,
    val canRollback: Boolean,
    val canUninstall: Boolean = false,
    val stagedVersion: String? = null,
)

data class NativePluginUpdateInfo(
    val pluginId: String,
    val displayName: String,
    val githubRepo: String,
    val installedVersion: String,
    val latestTag: String,
    val latestVersion: String,
    val isNewer: Boolean,
    val releaseNotes: String,
    val tbxDownloadUrl: String?,
    val manifestDownloadUrl: String?,
    val htmlUrl: String,
)

/**
 * Checks and downloads independent native `.tbx` plugin releases from each plugin's dedicated
 * GitHub repository (`haaharden/toolbox-plugin-zai`, `haaharden/toolbox-plugin-todo`, etc.).
 */
object NativePluginUpdater {
    private val json = Json { ignoreUnknownKeys = true }
    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    val DEFAULT_OFFICIAL_PLUGINS: List<OfficialNativePluginEntry> = listOf(
        OfficialNativePluginEntry(
            id = "zai",
            name = "Zai 助手",
            repo = "haaharden/toolbox-plugin-zai",
            minHostApi = 1,
        ),
        OfficialNativePluginEntry(
            id = "todo",
            name = "待办与规划",
            repo = "haaharden/toolbox-plugin-todo",
            minHostApi = 1,
        ),
        OfficialNativePluginEntry(
            id = "gkd",
            name = "跳广告",
            repo = "haaharden/toolbox-plugin-gkd",
            minHostApi = 2,
        ),
    )

    /**
     * Resolves all native plugins eligible for independent `.tbx` updates by combining installed
     * [NativePluginManager] records, live loaded plugins (e.g., Debug static builds), and the
     * official registry defaults.
     */
    fun resolveTargets(
        installedRecords: List<InstalledNativePluginRecord>,
        loadedPlugins: List<ToolboxPlugin>,
        registryEntries: List<OfficialNativePluginEntry> = DEFAULT_OFFICIAL_PLUGINS,
    ): List<NativePluginTarget> {
        val byId = linkedMapOf<String, NativePluginTarget>()

        // 1. Dynamically managed native .tbx plugins (including locally side-loaded ones without a repo)
        installedRecords.forEach { rec ->
            val repo = rec.manifest.githubRepo.ifBlank {
                registryEntries.firstOrNull { it.id == rec.manifest.id }?.repo.orEmpty()
            }
            byId[rec.manifest.id] = NativePluginTarget(
                id = rec.manifest.id,
                displayName = rec.manifest.name,
                githubRepo = repo,
                installedVersion = rec.manifest.version,
                isInstalled = true,
                isDynamicallyManaged = true,
                isSigned = rec.meta.signed,
                canRollback = rec.canRollback,
                canUninstall = true,
                stagedVersion = rec.stagedVersion,
            )
        }

        // 2. Official registry plugins currently loaded statically (e.g. Debug build) or not yet installed
        registryEntries.filter { it.type.equals("native", ignoreCase = true) && it.repo.isNotBlank() }
            .forEach { entry ->
                if (entry.id !in byId) {
                    val live = loadedPlugins.firstOrNull { it.id == entry.id }
                    val installed = live != null
                    val ver = if (installed) live?.versionName?.ifBlank { "1.0.0" }.orEmpty() else ""
                    byId[entry.id] = NativePluginTarget(
                        id = entry.id,
                        displayName = live?.displayName ?: entry.name,
                        githubRepo = entry.repo,
                        installedVersion = ver,
                        isInstalled = installed,
                        isDynamicallyManaged = false,
                        isSigned = true,
                        canRollback = false,
                        canUninstall = false,
                    )
                }
            }

        return byId.values.toList()
    }

    suspend fun fetchOfficialRegistry(hostRepoSlug: String): Result<List<OfficialNativePluginEntry>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val clean = hostRepoSlug.trim().removePrefix("https://github.com/").trim('/')
                require(clean.contains('/')) { "无效的宿主仓库地址" }
                val url = "https://raw.githubusercontent.com/$clean/main/registry/plugins.json"
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", "Toolbox/${BuildConfig.VERSION_NAME}")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("HTTP ${resp.code}")
                    val body = resp.body?.string().orEmpty()
                    val parsed = json.decodeFromString<OfficialRegistryFile>(body)
                    parsed.plugins.ifEmpty { DEFAULT_OFFICIAL_PLUGINS }
                }
            }
        }

    suspend fun checkLatestRelease(target: NativePluginTarget): Result<NativePluginUpdateInfo> =
        withContext(Dispatchers.IO) {
            runCatching {
                val cleanRepo = target.githubRepo.trim().removePrefix("https://github.com/").trim('/')
                require(cleanRepo.contains('/')) { "插件仓库格式无效：${target.githubRepo}" }
                val req = Request.Builder()
                    .url("https://api.github.com/repos/$cleanRepo/releases/latest")
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", "Toolbox/${BuildConfig.VERSION_NAME}")
                    .get()
                    .build()

                client.newCall(req).execute().use { resp ->
                    if (resp.code == 404) error("插件仓库尚未发布 Release（$cleanRepo）")
                    if (!resp.isSuccessful) error("检查 ${target.displayName} 更新失败：HTTP ${resp.code}")
                    val body = resp.body?.string().orEmpty()
                    val dto = json.decodeFromString<NativeGhReleaseDto>(body)
                    val cleanVer = dto.tagName.trim().removePrefix("v").removePrefix("V")

                    val tbxAsset = dto.assets.firstOrNull {
                        it.name.endsWith(".tbx", ignoreCase = true) &&
                            it.name.startsWith(target.id, ignoreCase = true)
                    } ?: dto.assets.firstOrNull { it.name.endsWith(".tbx", ignoreCase = true) }

                    val manifestAsset = dto.assets.firstOrNull {
                        it.name.endsWith(".tbx.manifest.json", ignoreCase = true) &&
                            it.name.startsWith(target.id, ignoreCase = true)
                    } ?: dto.assets.firstOrNull { it.name.endsWith(".tbx.manifest.json", ignoreCase = true) }

                    val hasAssets = tbxAsset != null && manifestAsset != null
                    val newer = hasAssets && (
                        !target.isInstalled ||
                            SignedBundleVerifier.isRemoteVersionNewer(target.installedVersion, cleanVer)
                        )

                    NativePluginUpdateInfo(
                        pluginId = target.id,
                        displayName = target.displayName,
                        githubRepo = cleanRepo,
                        installedVersion = target.installedVersion,
                        latestTag = dto.tagName,
                        latestVersion = cleanVer,
                        isNewer = newer,
                        releaseNotes = dto.body.orEmpty().trim(),
                        tbxDownloadUrl = tbxAsset?.downloadUrl,
                        manifestDownloadUrl = manifestAsset?.downloadUrl,
                        htmlUrl = dto.htmlUrl.ifBlank { "https://github.com/$cleanRepo/releases" },
                    )
                }
            }
        }

    suspend fun checkAllNativePlugins(
        targets: List<NativePluginTarget>,
    ): Map<String, Result<NativePluginUpdateInfo>> = coroutineScope {
        targets
            .filter { it.githubRepo.isNotBlank() }
            .map { target ->
                async { target.id to checkLatestRelease(target) }
            }.awaitAll().toMap()
    }

    /**
     * Fetches the latest signed `.tbx` release from any GitHub repository (`owner/repo`) and
     * verifies + installs it directly, allowing users to install brand-new native plugins without
     * waiting for `registry/plugins.json` or a Host APK release.
     */
    suspend fun installFromRepo(
        manager: NativePluginManager,
        repoSlug: String,
        onProgress: (Float) -> Unit = {},
    ): Result<InstalledNativePluginRecord> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanRepo = repoSlug.trim().removePrefix("https://github.com/").trim('/')
            require(cleanRepo.count { it == '/' } == 1 && !cleanRepo.contains(' ')) {
                "仓库地址格式无效，请输入 owner/repo"
            }
            val syntheticTarget = NativePluginTarget(
                id = "",
                displayName = cleanRepo.substringAfter('/'),
                githubRepo = cleanRepo,
                installedVersion = "",
                isInstalled = false,
                isDynamicallyManaged = false,
                canRollback = false,
            )
            onProgress(0.05f)
            val info = checkLatestRelease(syntheticTarget).getOrThrow()
            downloadAndInstall(
                manager = manager,
                info = info,
                stageOnly = false,
                onProgress = onProgress,
            ).getOrThrow()
        }
    }

    suspend fun downloadAndInstall(
        manager: NativePluginManager,
        info: NativePluginUpdateInfo,
        stageOnly: Boolean = false,
        onProgress: (Float) -> Unit = {},
    ): Result<InstalledNativePluginRecord> = withContext(Dispatchers.IO) {
        runCatching {
            val tbxUrl = requireNotNull(info.tbxDownloadUrl?.takeIf { it.isNotBlank() }) {
                "Release 缺少 .tbx 插件包"
            }
            val manifestUrl = requireNotNull(info.manifestDownloadUrl?.takeIf { it.isNotBlank() }) {
                "Release 缺少 .tbx.manifest.json 签名清单"
            }

            onProgress(0.05f)
            val manifestJson = downloadText(manifestUrl)
            onProgress(0.15f)
            val tbxBytes = downloadBytes(tbxUrl) { p ->
                onProgress(0.15f + p * 0.75f)
            }
            val record = manager.installTbxBytes(
                tbxBytes = tbxBytes,
                signedManifestJson = manifestJson,
                expectedId = info.pluginId,
                expectedVersion = info.latestVersion,
                stageOnly = stageOnly,
                source = NativePluginMeta.SOURCE_REMOTE,
            ).getOrThrow()
            onProgress(1f)
            record
        }
    }

    private fun downloadText(url: String): String {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Toolbox/${BuildConfig.VERSION_NAME}")
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("下载清单失败 (HTTP ${resp.code})")
            return resp.body?.string().orEmpty()
        }
    }

    private fun downloadBytes(url: String, onProgress: (Float) -> Unit): ByteArray {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Toolbox/${BuildConfig.VERSION_NAME}")
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("下载插件包失败 (HTTP ${resp.code})")
            val body = resp.body ?: error("插件包响应为空")
            val total = body.contentLength()
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var downloaded = 0L
            body.byteStream().use { input ->
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    downloaded += n
                    if (total > 0L) {
                        onProgress((downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                    }
                }
            }
            return out.toByteArray()
        }
    }
}

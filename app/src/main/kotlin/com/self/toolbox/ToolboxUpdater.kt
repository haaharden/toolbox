package com.self.toolbox

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.self.toolbox.pluginapi.HostShellBridge
import com.self.toolbox.pluginapi.ToolboxServiceRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.net.SocketTimeoutException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import java.util.concurrent.TimeUnit

data class ToolboxReleaseInfo(
    val versionName: String,
    val releaseNotes: String,
    val apkDownloadUrl: String?,
    val htmlUrl: String,
    val isNewer: Boolean,
)

@Serializable
private data class GhReleaseDto(
    @SerialName("tag_name") val tagName: String = "",
    val body: String? = null,
    @SerialName("html_url") val htmlUrl: String = "",
    val assets: List<GhAssetDto> = emptyList(),
)

@Serializable
private data class GhAssetDto(
    val name: String = "",
    @SerialName("browser_download_url") val downloadUrl: String = "",
)

object ToolboxUpdater {
    private val json = Json { ignoreUnknownKeys = true }
    internal val client = OkHttpClient.Builder()
        .protocols(listOf(Protocol.HTTP_1_1))
        .retryOnConnectionFailure(true)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val repoPattern = Regex("[A-Za-z0-9-]+/[A-Za-z0-9_.-]+")

    fun normalizeUpdateRepo(input: String): String? =
        input.trim().removePrefix("https://github.com/").trim('/').takeIf {
            repoPattern.matches(it) && it.substringAfter('/') !in listOf(".", "..")
        }

    suspend fun checkLatestRelease(
        repoSlug: String,
        currentVersionName: String = BuildConfig.VERSION_NAME,
    ): Result<ToolboxReleaseInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = normalizeUpdateRepo(repoSlug)
            require(clean != null) { "请输入 owner/repo，例如 ${ToolboxSettings.DEFAULT_UPDATE_REPO}" }

            val req = Request.Builder()
                .url("https://api.github.com/repos/$clean/releases/latest")
                .header("Accept", "application/vnd.github+json")
                .header("Cache-Control", "no-cache")
                .header("User-Agent", "Toolbox/$currentVersionName")
                .get()
                .build()

            retryNetwork {
                client.newCall(req).execute().use { resp ->
                    if (resp.code == 404) error("尚未发布任何 Release（$clean）")
                    if (!resp.isSuccessful) error("检查更新失败：HTTP ${resp.code}")
                    val body = resp.body?.string().orEmpty()
                    val dto = json.decodeFromString<GhReleaseDto>(body)
                    val cleanVer = dto.tagName.trim().removePrefix("v").removePrefix("V")
                    check(cleanVer.isNotBlank()) { "Release 缺少版本号" }
                    val apkAsset = dto.assets.firstOrNull { it.name.endsWith(".apk", ignoreCase = true) }
                    ToolboxReleaseInfo(
                        versionName = cleanVer,
                        releaseNotes = dto.body.orEmpty().trim(),
                        apkDownloadUrl = apkAsset?.downloadUrl,
                        htmlUrl = dto.htmlUrl.ifBlank { "https://github.com/$clean/releases" },
                        isNewer = isRemoteVersionNewer(currentVersionName, cleanVer),
                    )
                }
            }
        }.onFailure { if (it is CancellationException) throw it }
    }

    suspend fun downloadApk(
        context: Context,
        url: String,
        onProgress: (Float) -> Unit,
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "Toolbox/${BuildConfig.VERSION_NAME}")
                .get()
                .build()

            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            retryNetwork {
                onProgress(0f)
                val outFile = File.createTempFile("toolbox-update-", ".apk", dir)

                try {
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) error("下载失败：HTTP ${resp.code}")
                        val body = resp.body ?: error("响应为空")
                        val total = body.contentLength()
                        body.byteStream().use { input ->
                            outFile.outputStream().use { output ->
                                val buf = ByteArray(16 * 1024)
                                var copied = 0L
                                var n: Int
                                while (input.read(buf).also { n = it } >= 0) {
                                    ensureActive()
                                    output.write(buf, 0, n)
                                    copied += n
                                    if (total > 0L) {
                                        onProgress((copied.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                                    }
                                }
                            }
                        }
                    }
                    onProgress(1f)
                    outFile
                } catch (e: Exception) {
                    outFile.delete()
                    throw e
                }
            }
        }.onFailure { if (it is CancellationException) throw it }
    }

    internal suspend fun <T> retryNetwork(operation: () -> T): T {
        try {
            return operation()
        } catch (first: IOException) {
            if (first is FileNotFoundException) throw first
            if (first is SSLHandshakeException || first is SSLPeerUnverifiedException) throw networkError(first)
            delay(500L)
            try {
                return operation()
            } catch (last: IOException) {
                if (last is FileNotFoundException) throw last
                throw networkError(last)
            }
        }
    }

    internal fun networkError(error: IOException): IOException {
        val hint = when (error) {
            is SocketTimeoutException -> "连接或读取超时，请检查网络或代理设置"
            is SSLHandshakeException, is SSLPeerUnverifiedException -> "安全连接失败，请检查网络或代理设置"
            else -> "网络连接失败，请检查网络或代理设置"
        }
        val detail = error.message.orEmpty().lineSequence().firstOrNull().orEmpty().take(100)
        return IOException(if (detail.isBlank()) hint else "$hint（$detail）", error)
    }

    enum class ApkInstallOutcome {
        SHIZUKU_SILENT_SUCCESS,
        SYSTEM_INSTALLER_LAUNCHED,
        PERMISSION_REQUIRED,
    }

    /**
     * Attempts silent APK installation via Shizuku when [HostShellBridge] is authorized and ready,
     * falling back cleanly to Android's standard package installer otherwise.
     */
    suspend fun installApkSmart(
        context: Context,
        services: ToolboxServiceRegistry,
        apkFile: File,
    ): Result<ApkInstallOutcome> {
        val archive = context.packageManager.getPackageArchiveInfo(apkFile.absolutePath, 0)
        if (archive?.packageName != context.packageName) {
            return Result.failure(IllegalArgumentException("下载的 APK 不是 Toolbox 更新包"))
        }
        val shell = services.find(HostShellBridge::class.java)
        if (shell?.installApk(apkFile)?.isSuccess == true) {
            return Result.success(ApkInstallOutcome.SHIZUKU_SILENT_SUCCESS)
        }
        return installApk(context, apkFile).map { launched ->
            if (launched) ApkInstallOutcome.SYSTEM_INSTALLER_LAUNCHED
            else ApkInstallOutcome.PERMISSION_REQUIRED
        }
    }

    fun installApk(context: Context, apkFile: File): Result<Boolean> = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            val permIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(permIntent)
            return@runCatching false
        }

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile,
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    }

    fun isRemoteVersionNewer(localVer: String, remoteVer: String): Boolean {
        val localParts = parseSemver(localVer)
        val remoteParts = parseSemver(remoteVer)
        val maxLen = maxOf(localParts.size, remoteParts.size)
        for (i in 0 until maxLen) {
            val l = localParts.getOrElse(i) { 0 }
            val r = remoteParts.getOrElse(i) { 0 }
            if (r != l) return r > l
        }
        return false
    }

    private fun parseSemver(raw: String): List<Int> {
        val core = raw.trim().removePrefix("v").removePrefix("V").substringBefore("-")
        return core.split(".").map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
    }
}

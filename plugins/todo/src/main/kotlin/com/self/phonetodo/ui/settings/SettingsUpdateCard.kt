package com.self.phonetodo.ui.settings

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.self.phonetodo.BuildConfig
import com.self.phonetodo.update.AppUpdater
import com.self.phonetodo.update.ReleaseUpdateInfo
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
internal fun SettingsUpdateCard(
    githubUpdateRepo: String,
    latestRelease: ReleaseUpdateInfo?,
    onReleaseChecked: (ReleaseUpdateInfo?) -> Unit,
    onUpdateRepoSlug: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var repoInput by remember(githubUpdateRepo) { mutableStateOf(githubUpdateRepo) }
    var updateChecking by remember { mutableStateOf(false) }
    var updateDownloading by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableFloatStateOf(0f) }
    var updateStatusText by remember(latestRelease) {
        mutableStateOf(
            when {
                latestRelease == null -> "当前版本 v${BuildConfig.VERSION_NAME}"
                latestRelease.isNewer && latestRelease.apkDownloadUrl.isBlank() ->
                    "发现新版本 ${latestRelease.tagName}（安装包准备中）"
                latestRelease.isNewer -> "发现新版本 ${latestRelease.tagName}"
                else -> "已是最新版本 v${BuildConfig.VERSION_NAME}"
            },
        )
    }

    LaunchedEffect(latestRelease?.tagName, latestRelease?.apkDownloadUrl) {
        val cached = latestRelease
        if (cached != null && cached.isNewer && cached.apkDownloadUrl.isBlank() && !updateChecking && repoInput.isNotBlank()) {
            updateChecking = true
            AppUpdater.checkLatestRelease(repoInput).onSuccess { refreshed ->
                onReleaseChecked(refreshed)
            }
            updateChecking = false
        }
    }

    SettingsGroup(title = "应用更新（GitHub Releases）") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = updateStatusText,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = if (latestRelease?.isNewer == true) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                )
                Text(
                    text = "本地版本 v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OutlinedButton(
                onClick = {
                    if (!updateChecking) {
                        updateChecking = true
                        updateStatusText = "正在检查 GitHub 最新版本…"
                        scope.launch {
                            AppUpdater.checkLatestRelease(repoInput)
                                .onSuccess { info ->
                                    onReleaseChecked(info)
                                    updateStatusText = when {
                                        info.isNewer && info.apkDownloadUrl.isBlank() ->
                                            "发现新版本 ${info.tagName}（安装包准备中）"
                                        info.isNewer -> "发现新版本 ${info.tagName}"
                                        else -> "当前已是最新版 (${info.tagName})"
                                    }
                                }
                                .onFailure { err ->
                                    updateStatusText = err.message ?: "检查更新失败"
                                }
                            updateChecking = false
                        }
                    }
                },
                enabled = !updateChecking && !updateDownloading,
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(if (updateChecking) "检查中…" else "检查更新")
            }
        }

        OutlinedTextField(
            value = repoInput,
            onValueChange = {
                repoInput = it
                onUpdateRepoSlug(it.trim())
            },
            label = { Text("GitHub 仓库 (owner/repo)") },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
        )

        latestRelease?.takeIf { it.isNewer }?.let { rel ->
            if (rel.releaseNotes.isNotBlank()) {
                Text(
                    text = rel.releaseNotes.take(240),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (rel.apkDownloadUrl.isBlank()) {
                Text(
                    text = "该版本安装包仍在上传中或暂未附带 APK，请稍候点击刷新。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = {
                            if (!updateChecking) {
                                updateChecking = true
                                updateStatusText = "正在重新获取安装包…"
                                scope.launch {
                                    AppUpdater.checkLatestRelease(repoInput)
                                        .onSuccess { info ->
                                            onReleaseChecked(info)
                                            updateStatusText = when {
                                                info.isNewer && info.apkDownloadUrl.isBlank() ->
                                                    "发现新版本 ${info.tagName}（安装包准备中）"
                                                info.isNewer -> "发现新版本 ${info.tagName}"
                                                else -> "当前已是最新版 (${info.tagName})"
                                            }
                                        }
                                        .onFailure { err ->
                                            updateStatusText = err.message ?: "刷新失败"
                                        }
                                    updateChecking = false
                                }
                            }
                        },
                        enabled = !updateChecking,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(if (updateChecking) "刷新中…" else "刷新安装包")
                    }
                    if (rel.htmlUrl.isNotBlank()) {
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(rel.htmlUrl))
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                    )
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text("浏览器查看")
                        }
                    }
                }
            } else if (updateDownloading) {
                LinearProgressIndicator(
                    progress = { downloadProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp)),
                )
                Text(
                    text = "正在下载安装包 ${(downloadProgress * 100).roundToInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            } else {
                val sizeMb = if (rel.apkSizeBytes > 0) {
                    " (%.1f MB)".format(rel.apkSizeBytes / 1024f / 1024f)
                } else {
                    ""
                }
                Button(
                    onClick = {
                        updateDownloading = true
                        downloadProgress = 0f
                        scope.launch {
                            AppUpdater.downloadApk(context, rel.apkDownloadUrl) { p ->
                                downloadProgress = p
                            }.onSuccess { apkFile ->
                                AppUpdater.installApk(context, apkFile)
                                    .onSuccess { launched ->
                                        if (!launched) {
                                            Toast.makeText(
                                                context,
                                                "请先允许 Phone ToDo 安装未知来源应用，返回后再点一次安装",
                                                Toast.LENGTH_LONG,
                                            ).show()
                                        }
                                    }
                                    .onFailure { err ->
                                        Toast.makeText(context, err.message ?: "启动安装失败", Toast.LENGTH_LONG).show()
                                    }
                            }.onFailure { err ->
                                Toast.makeText(context, err.message ?: "下载失败", Toast.LENGTH_LONG).show()
                            }
                            updateDownloading = false
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("下载并更新到 ${rel.tagName}$sizeMb")
                }
            }
        }
    }
}

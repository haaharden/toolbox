package com.self.toolbox

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.self.toolbox.pluginapi.ToolboxServiceRegistry
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun ToolboxUpdateCenterScreen(
    services: ToolboxServiceRegistry,
    repo: String,
    release: ToolboxReleaseInfo?,
    checking: Boolean,
    checkError: String?,
    onCheck: () -> Unit,
    onSaveRepo: (String) -> Unit,
    onToast: (String) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val newer = release?.takeIf { it.isNewer }
    val downloadUrl = newer?.apkDownloadUrl
    var downloaded by remember(downloadUrl) { mutableStateOf<File?>(null) }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<Float?>(null) }
    var installing by remember { mutableStateOf(false) }
    var installError by remember(repo, downloadUrl) { mutableStateOf<String?>(null) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var draft by rememberSaveable(repo) { mutableStateOf(repo) }
    val normalizedRepo = ToolboxUpdater.normalizeUpdateRepo(draft)

    BackHandler(onBack = onBack)
    Surface(color = colors.background, modifier = Modifier.fillMaxSize()) {
        Box(Modifier.safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(8.dp)) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                    Text("应用更新", style = type.titleLarge)
                }
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()).padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("当前版本", style = type.labelLarge, color = colors.onSurfaceVariant)
                        Text("Toolbox v${BuildConfig.VERSION_NAME}", style = type.headlineMedium)
                        Text(
                            text = when {
                                checking -> "正在检查更新…"
                                newer != null -> "发现新版本 v${newer.versionName}"
                                checkError != null -> "未能检查更新"
                                release != null -> "已是最新"
                                else -> "尚未检查更新"
                            },
                            style = type.bodyLarge,
                            color = if (newer != null) colors.primary else colors.onSurfaceVariant,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }

                    if (newer != null && newer.releaseNotes.isNotBlank()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("版本说明", style = type.titleSmall)
                            Text(
                                newer.releaseNotes.take(2_000), style = type.bodyMedium,
                                color = colors.onSurfaceVariant, maxLines = 10, overflow = TextOverflow.Ellipsis,
                            )
                            TextButton(onClick = { uriHandler.openUri(newer.htmlUrl) }) { Text("查看完整说明") }
                        }
                    }

                    if (newer != null && downloadUrl != null) {
                        Button(
                            enabled = !busy && !checking,
                            onClick = {
                                if (busy) return@Button
                                busy = true
                                progress = null
                                installError = null
                                scope.launch {
                                    try {
                                        val file = downloaded?.takeIf { it.isFile } ?: ToolboxUpdater.downloadApk(
                                            context, downloadUrl,
                                        ) { progress = it }.getOrElse {
                                            installError = it.message ?: "下载失败，请重试"
                                            return@launch
                                        }.also { downloaded = it }
                                        installing = true
                                        ToolboxUpdater.installApkSmart(context, services, file).onSuccess { outcome ->
                                            when (outcome) {
                                                ToolboxUpdater.ApkInstallOutcome.SHIZUKU_SILENT_SUCCESS -> onToast("更新已安装")
                                                ToolboxUpdater.ApkInstallOutcome.SYSTEM_INSTALLER_LAUNCHED -> Unit
                                                ToolboxUpdater.ApkInstallOutcome.PERMISSION_REQUIRED ->
                                                    installError = "允许安装未知应用后，返回此页再次点击安装。"
                                            }
                                        }.onFailure { installError = it.message ?: "安装失败，请重试" }
                                    } finally {
                                        installing = false
                                        busy = false
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("安装 v${newer.versionName}") }
                    } else if (newer != null) {
                        Text("该版本尚未提供 APK。", color = colors.onSurfaceVariant, style = type.bodyMedium)
                    }

                    if (busy) {
                        val pct = progress
                        if (pct == null || installing) LinearProgressIndicator(Modifier.fillMaxWidth())
                        else LinearProgressIndicator(progress = { pct }, modifier = Modifier.fillMaxWidth())
                        Text(
                            if (installing) "正在安装…" else pct?.let { "正在下载 ${(it * 100).toInt()}%" }
                                ?: "正在下载…",
                            style = type.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    (installError ?: checkError)?.let { Text(it, color = colors.error, style = type.bodyMedium) }
                    OutlinedButton(onClick = onCheck, enabled = !checking && !busy) { Text("检查更新") }

                    HorizontalDivider(color = colors.outlineVariant)
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("更新源设置", style = type.titleSmall)
                            Text(repo, style = type.bodySmall, color = colors.onSurfaceVariant)
                        }
                        Icon(
                            if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = if (expanded) "收起更新源设置" else "展开更新源设置",
                        )
                    }
                    if (expanded) {
                        OutlinedTextField(
                            value = draft,
                            onValueChange = { draft = it },
                            enabled = !busy,
                            label = { Text("GitHub 仓库") },
                            placeholder = { Text("owner/repo") },
                            supportingText = { Text("默认 ${ToolboxSettings.DEFAULT_UPDATE_REPO}") },
                            singleLine = true,
                            isError = draft.isNotBlank() && normalizedRepo == null,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedButton(
                            onClick = { normalizedRepo?.let(onSaveRepo) },
                            enabled = normalizedRepo != null && normalizedRepo != repo && !busy,
                        ) { Text("保存更新源") }
                    }
                }
            }
        }
    }
}

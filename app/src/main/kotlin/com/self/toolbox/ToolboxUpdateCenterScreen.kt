package com.self.toolbox

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.self.toolbox.coreui.ToolboxSettingsGroup
import com.self.toolbox.pluginapi.PluginComponentUpdateInfo
import com.self.toolbox.pluginapi.PluginUpdatableUnit
import com.self.toolbox.pluginapi.SignedBundleVerifier
import com.self.toolbox.pluginapi.ToolboxPlugin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Unified Update Center for the entire Toolbox platform:
 * 1. Host APK version (GitHub Releases)
 * 2. Independently hot-updatable components exposed by native plugins (e.g. Zai Pi JS engine)
 * 3. Decoupled Dynamic Mini-App plugins (signed registry install/update/rollback or local `.zip`)
 */
@Composable
fun ToolboxUpdateCenterScreen(
    app: ToolboxApplication,
    settings: ToolboxSettings,
    allPlugins: List<ToolboxPlugin>,
    latestHostRelease: ToolboxReleaseInfo?,
    onHostReleaseChecked: (ToolboxReleaseInfo?) -> Unit,
    onComponentUpdateStatusChanged: (Boolean) -> Unit,
    onUpdateSettings: ((ToolboxSettings) -> ToolboxSettings) -> Unit,
    onOpenPlugin: (String) -> Unit,
    onToast: (String) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val updatableUnits = remember(allPlugins) {
        allPlugins.flatMap { it.updatableUnits }
    }
    val dynamicRecords by app.dynamicPluginManager.records.collectAsState()

    // Host APK states
    var checkingHost by remember { mutableStateOf(false) }
    var downloadingHostApk by remember { mutableStateOf(false) }
    var hostDownloadProgress by remember { mutableFloatStateOf(0f) }
    var showHostRepoEditor by remember { mutableStateOf(false) }
    var hostRepoInput by remember(settings.githubUpdateRepo) { mutableStateOf(settings.githubUpdateRepo) }

    // Plugin hot-update unit states
    val unitUpdates = remember { mutableStateMapOf<String, PluginComponentUpdateInfo>() }
    val unitChecking = remember { mutableStateMapOf<String, Boolean>() }
    val unitApplying = remember { mutableStateMapOf<String, Float>() }
    var unitVersionNonce by remember { mutableStateOf(0) }

    // Dynamic plugin registry states
    var registryUrlInput by remember(settings.dynamicPluginRegistryUrl) {
        mutableStateOf(settings.dynamicPluginRegistryUrl)
    }
    var loadingRegistry by remember { mutableStateOf(false) }
    var registryEntries by remember { mutableStateOf<List<DynamicPluginRegistryEntry>>(emptyList()) }
    var registryFetchedOnce by remember { mutableStateOf(false) }
    val installingDynamicIds = remember { mutableStateMapOf<String, Float>() }
    var confirmUninstallRecord by remember { mutableStateOf<InstalledDynamicPluginRecord?>(null) }

    // Local .zip side-load picker
    val localZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error("无法读取所选文件")
                    app.dynamicPluginManager.installFromZipBytes(
                        zipBytes = bytes,
                        signedManifestJson = null,
                        requireSignature = false,
                    ).getOrThrow()
                }
            }
            res.onSuccess { record ->
                onToast("已导入插件「${record.manifest.name}」v${record.manifest.version}")
            }.onFailure { err ->
                onToast(err.message ?: "导入插件包失败")
            }
        }
    }

    fun syncComponentAlertDot() {
        val anyComponentNewer = unitUpdates.values.any { it.isNewer } ||
            registryEntries.any { entry ->
                val installed = dynamicRecords.firstOrNull { it.manifest.id == entry.id }
                installed != null && SignedBundleVerifier.isRemoteVersionNewer(installed.manifest.version, entry.version)
            }
        onComponentUpdateStatusChanged(anyComponentNewer)
    }

    fun checkAll() {
        // 1. Host APK
        val slug = hostRepoInput.trim().ifBlank { ToolboxSettings.DEFAULT_UPDATE_REPO }
        onUpdateSettings { it.copy(githubUpdateRepo = slug) }
        checkingHost = true
        scope.launch {
            ToolboxUpdater.checkLatestRelease(slug).onSuccess { info ->
                onHostReleaseChecked(info)
            }.onFailure { err ->
                onToast(err.message ?: "宿主更新检查失败")
            }
            checkingHost = false
        }

        // 2. Native plugin hot-update units
        updatableUnits.forEach { unit ->
            unitChecking[unit.id] = true
            scope.launch {
                unit.checkUpdate(app).onSuccess { info ->
                    unitUpdates[unit.id] = info
                    syncComponentAlertDot()
                }
                unitChecking[unit.id] = false
            }
        }

        // 3. Dynamic plugin registry (if configured)
        val regUrl = registryUrlInput.trim()
        if (regUrl.isNotBlank()) {
            loadingRegistry = true
            scope.launch {
                app.dynamicPluginManager.fetchRegistry(regUrl).onSuccess { list ->
                    registryEntries = list
                    registryFetchedOnce = true
                    syncComponentAlertDot()
                }.onFailure { err ->
                    onToast(err.message ?: "拉取插件源失败")
                }
                loadingRegistry = false
            }
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "返回",
                    )
                }
                Text(
                    text = "更新中心",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    enabled = !checkingHost && !loadingRegistry,
                    onClick = { checkAll() },
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("全部检查")
                }
            }

            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                // ── 1. Host APK ──────────────────────────────────────────
                ToolboxSettingsGroup(title = "Toolbox 宿主") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                )
                                val statusLine = when {
                                    latestHostRelease?.isNewer == true -> "发现新版本 ${latestHostRelease.tagName}"
                                    latestHostRelease != null -> "已是最新 (${latestHostRelease.tagName})"
                                    else -> settings.githubUpdateRepo
                                }
                                Text(
                                    text = statusLine,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (latestHostRelease?.isNewer == true) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }

                            OutlinedButton(
                                enabled = !checkingHost && !downloadingHostApk,
                                onClick = {
                                    val slug = hostRepoInput.trim().ifBlank { ToolboxSettings.DEFAULT_UPDATE_REPO }
                                    onUpdateSettings { it.copy(githubUpdateRepo = slug) }
                                    checkingHost = true
                                    scope.launch {
                                        val res = ToolboxUpdater.checkLatestRelease(slug)
                                        checkingHost = false
                                        res.onSuccess { info ->
                                            onHostReleaseChecked(info)
                                            onToast(
                                                if (info.isNewer) "发现新版本 ${info.tagName}"
                                                else "宿主已是最新版本",
                                            )
                                        }.onFailure { err ->
                                            onToast(err.message ?: "检查更新失败")
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                if (checkingHost) {
                                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                } else {
                                    Text("检查", style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }

                        if (latestHostRelease?.isNewer == true) {
                            if (latestHostRelease.releaseNotes.isNotBlank()) {
                                Text(
                                    text = latestHostRelease.releaseNotes,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 4,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (downloadingHostApk) {
                                LinearProgressIndicator(
                                    progress = { hostDownloadProgress },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(5.dp)
                                        .clip(CircleShape),
                                )
                            }
                            Button(
                                enabled = !downloadingHostApk,
                                onClick = {
                                    val apkUrl = latestHostRelease.apkDownloadUrl
                                    if (apkUrl.isNullOrBlank()) {
                                        runCatching {
                                            context.startActivity(
                                                Intent(Intent.ACTION_VIEW, Uri.parse(latestHostRelease.htmlUrl))
                                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                            )
                                        }
                                        return@Button
                                    }
                                    downloadingHostApk = true
                                    hostDownloadProgress = 0f
                                    scope.launch {
                                        val dl = ToolboxUpdater.downloadApk(context, apkUrl) { p ->
                                            hostDownloadProgress = p
                                        }
                                        downloadingHostApk = false
                                        dl.onSuccess { file ->
                                            ToolboxUpdater.installApk(context, file).onSuccess { launched ->
                                                if (!launched) onToast("请先允许「安装未知应用」权限后重试")
                                            }.onFailure { err ->
                                                onToast(err.message ?: "无法启动安装程序")
                                            }
                                        }.onFailure { err ->
                                            onToast(err.message ?: "下载安装包失败")
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(11.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    if (downloadingHostApk) "下载中 ${(hostDownloadProgress * 100).toInt()}%"
                                    else "安装 ${latestHostRelease.tagName}",
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            TextButton(
                                onClick = { showHostRepoEditor = !showHostRepoEditor },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = if (showHostRepoEditor) "收起更新源" else "更新源设置",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                        if (showHostRepoEditor) {
                            OutlinedTextField(
                                value = hostRepoInput,
                                onValueChange = {
                                    hostRepoInput = it
                                    onUpdateSettings { s -> s.copy(githubUpdateRepo = it.trim()) }
                                },
                                singleLine = true,
                                label = { Text("GitHub 仓库 (owner/repo)") },
                                placeholder = { Text(ToolboxSettings.DEFAULT_UPDATE_REPO) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }

                // ── 2. Native Plugin Hot-Updatable Units ─────────────────
                if (updatableUnits.isNotEmpty()) {
                    ToolboxSettingsGroup(title = "插件独立热更新") {
                        updatableUnits.forEachIndexed { idx, unit ->
                            if (idx > 0) {
                                HorizontalDivider(
                                    thickness = 0.5.dp,
                                    color = MaterialTheme.colorScheme.outlineVariant,
                                    modifier = Modifier.padding(horizontal = 14.dp),
                                )
                            }
                            PluginUnitRow(
                                app = app,
                                unit = unit,
                                versionNonce = unitVersionNonce,
                                info = unitUpdates[unit.id],
                                isChecking = unitChecking[unit.id] == true,
                                applyProgress = unitApplying[unit.id],
                                onCheck = {
                                    unitChecking[unit.id] = true
                                    scope.launch {
                                        val res = unit.checkUpdate(app)
                                        unitChecking[unit.id] = false
                                        res.onSuccess { info ->
                                            unitUpdates[unit.id] = info
                                            syncComponentAlertDot()
                                            onToast(
                                                if (info.isNewer) "${unit.displayName} 发现更新 ${info.latestVersion}"
                                                else "${unit.displayName} 已是最新",
                                            )
                                        }.onFailure { err ->
                                            onToast(err.message ?: "检查失败")
                                        }
                                    }
                                },
                                onApply = { info ->
                                    unitApplying[unit.id] = 0f
                                    scope.launch {
                                        val res = unit.applyUpdate(app, info) { p ->
                                            unitApplying[unit.id] = p
                                        }
                                        unitApplying.remove(unit.id)
                                        res.onSuccess { tag ->
                                            unitUpdates[unit.id] = info.copy(
                                                currentVersion = tag,
                                                isNewer = false,
                                            )
                                            unitVersionNonce++
                                            syncComponentAlertDot()
                                            onToast("${unit.displayName} 已热更新至 $tag")
                                        }.onFailure { err ->
                                            onToast(err.message ?: "热更新失败")
                                        }
                                    }
                                },
                                onRollback = {
                                    scope.launch {
                                        unit.rollback(app).onSuccess {
                                            unitVersionNonce++
                                            unitUpdates.remove(unit.id)
                                            syncComponentAlertDot()
                                            onToast("已回退 ${unit.displayName}")
                                        }.onFailure { err ->
                                            onToast(err.message ?: "回退失败")
                                        }
                                    }
                                },
                            )
                        }
                    }
                }

                // ── 3. Dynamic Independent Plugins ───────────────────────
                ToolboxSettingsGroup(title = "独立动态插件") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        // Installed dynamic plugins
                        if (dynamicRecords.isNotEmpty()) {
                            dynamicRecords.forEachIndexed { idx, record ->
                                if (idx > 0) {
                                    HorizontalDivider(
                                        thickness = 0.5.dp,
                                        color = MaterialTheme.colorScheme.outlineVariant,
                                    )
                                }
                                val remoteEntry = registryEntries.firstOrNull { it.id == record.manifest.id }
                                val hasRemoteNewer = remoteEntry != null &&
                                    SignedBundleVerifier.isRemoteVersionNewer(record.manifest.version, remoteEntry.version)
                                val installProg = installingDynamicIds[record.manifest.id]

                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        val tint = DynamicPluginStyleResolver.resolveColor(record.manifest.accentHex)
                                        Box(
                                            modifier = Modifier
                                                .size(36.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(tint.copy(alpha = 0.14f)),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                imageVector = DynamicPluginStyleResolver.resolveIcon(record.manifest.icon),
                                                contentDescription = null,
                                                tint = tint,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                        Spacer(Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                            ) {
                                                Text(
                                                    text = record.manifest.name,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.Medium,
                                                )
                                                if (record.meta.signed) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Verified,
                                                        contentDescription = "已签名",
                                                        tint = MaterialTheme.colorScheme.primary,
                                                        modifier = Modifier.size(14.dp),
                                                    )
                                                }
                                            }
                                            Text(
                                                text = if (hasRemoteNewer && remoteEntry != null) {
                                                    "v${record.manifest.version} → v${remoteEntry.version}"
                                                } else {
                                                    "v${record.manifest.version} · ${record.manifest.id}"
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = if (hasRemoteNewer) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                            )
                                        }
                                        TextButton(
                                            onClick = { onOpenPlugin(record.manifest.id) },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                        ) {
                                            Text("打开", style = MaterialTheme.typography.labelLarge)
                                        }
                                    }

                                    if (installProg != null) {
                                        LinearProgressIndicator(
                                            progress = { installProg },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(4.dp)
                                                .clip(CircleShape),
                                        )
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        if (hasRemoteNewer && remoteEntry != null) {
                                            Button(
                                                enabled = installProg == null,
                                                onClick = {
                                                    installingDynamicIds[remoteEntry.id] = 0f
                                                    scope.launch {
                                                        val res = app.dynamicPluginManager.installFromRegistryEntry(
                                                            entry = remoteEntry,
                                                            registryUrl = registryUrlInput.trim(),
                                                        ) { p -> installingDynamicIds[remoteEntry.id] = p }
                                                        installingDynamicIds.remove(remoteEntry.id)
                                                        res.onSuccess {
                                                            syncComponentAlertDot()
                                                            onToast("${remoteEntry.name} 已更新至 v${remoteEntry.version}")
                                                        }.onFailure { err ->
                                                            onToast(err.message ?: "更新失败")
                                                        }
                                                    }
                                                },
                                                shape = RoundedCornerShape(10.dp),
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                            ) {
                                                Text("更新 v${remoteEntry.version}", style = MaterialTheme.typography.labelLarge)
                                            }
                                        }
                                        if (record.canRollback) {
                                            OutlinedButton(
                                                enabled = installProg == null,
                                                onClick = {
                                                    app.dynamicPluginManager.rollback(record.manifest.id).onSuccess {
                                                        onToast("已回退至 v${it.manifest.version}")
                                                    }.onFailure { err ->
                                                        onToast(err.message ?: "回退失败")
                                                    }
                                                },
                                                shape = RoundedCornerShape(10.dp),
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                            ) {
                                                Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(15.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("回退", style = MaterialTheme.typography.labelLarge)
                                            }
                                        }
                                        Spacer(Modifier.weight(1f))
                                        IconButton(
                                            enabled = installProg == null,
                                            onClick = { confirmUninstallRecord = record },
                                            modifier = Modifier.size(34.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.DeleteOutline,
                                                contentDescription = "卸载",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                }
                            }
                            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                        }

                        // Registry source input & fetch
                        OutlinedTextField(
                            value = registryUrlInput,
                            onValueChange = {
                                registryUrlInput = it
                                onUpdateSettings { s -> s.copy(dynamicPluginRegistryUrl = it.trim()) }
                            },
                            singleLine = true,
                            label = { Text("插件源 (owner/repo 或 JSON 链接)") },
                            placeholder = { Text("例如 haaharden/toolbox-plugins") },
                            modifier = Modifier.fillMaxWidth(),
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                enabled = !loadingRegistry && registryUrlInput.isNotBlank(),
                                onClick = {
                                    val url = registryUrlInput.trim()
                                    onUpdateSettings { it.copy(dynamicPluginRegistryUrl = url) }
                                    loadingRegistry = true
                                    scope.launch {
                                        val res = app.dynamicPluginManager.fetchRegistry(url)
                                        loadingRegistry = false
                                        res.onSuccess { list ->
                                            registryEntries = list
                                            registryFetchedOnce = true
                                            syncComponentAlertDot()
                                            onToast("已获取 ${list.size} 个远程插件")
                                        }.onFailure { err ->
                                            onToast(err.message ?: "获取插件源失败")
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                if (loadingRegistry) {
                                    CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("拉取远程插件")
                                }
                            }

                            OutlinedButton(
                                onClick = {
                                    localZipLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
                                },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("导入本地包")
                            }
                        }

                        // Remote registry catalog (uninstalled items)
                        val availableRemote = remember(registryEntries, dynamicRecords) {
                            val installedIds = dynamicRecords.map { it.manifest.id }.toSet()
                            registryEntries.filter { it.id !in installedIds }
                        }
                        if (availableRemote.isNotEmpty()) {
                            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                            availableRemote.forEach { entry ->
                                val prog = installingDynamicIds[entry.id]
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${entry.name} · v${entry.version}",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                        )
                                        if (entry.subtitle.isNotBlank()) {
                                            Text(
                                                text = entry.subtitle,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    Button(
                                        enabled = prog == null,
                                        onClick = {
                                            installingDynamicIds[entry.id] = 0f
                                            scope.launch {
                                                val res = app.dynamicPluginManager.installFromRegistryEntry(
                                                    entry = entry,
                                                    registryUrl = registryUrlInput.trim(),
                                                ) { p -> installingDynamicIds[entry.id] = p }
                                                installingDynamicIds.remove(entry.id)
                                                res.onSuccess {
                                                    syncComponentAlertDot()
                                                    onToast("已安装「${entry.name}」")
                                                }.onFailure { err ->
                                                    onToast(err.message ?: "安装失败")
                                                }
                                            }
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    ) {
                                        if (prog != null) {
                                            Text("${(prog * 100).toInt()}%", style = MaterialTheme.typography.labelLarge)
                                        } else {
                                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("安装", style = MaterialTheme.typography.labelLarge)
                                        }
                                    }
                                }
                            }
                        } else if (registryFetchedOnce && dynamicRecords.isEmpty()) {
                            Text(
                                text = "插件源中暂无可安装插件",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))
            }
        }
    }

    confirmUninstallRecord?.let { target ->
        AlertDialog(
            onDismissRequest = { confirmUninstallRecord = null },
            title = { Text("卸载「${target.manifest.name}」？") },
            text = { Text("卸载后将从插件栏移除，如需使用可重新安装。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmUninstallRecord = null
                        app.dynamicPluginManager.uninstall(target.manifest.id).onSuccess {
                            onToast("已卸载「${target.manifest.name}」")
                        }.onFailure { err ->
                            onToast(err.message ?: "卸载失败")
                        }
                    },
                ) {
                    Text("卸载", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmUninstallRecord = null }) {
                    Text("取消")
                }
            },
        )
    }
}

@Composable
private fun PluginUnitRow(
    app: ToolboxApplication,
    unit: PluginUpdatableUnit,
    versionNonce: Int,
    info: PluginComponentUpdateInfo?,
    isChecking: Boolean,
    applyProgress: Float?,
    onCheck: () -> Unit,
    onApply: (PluginComponentUpdateInfo) -> Unit,
    onRollback: () -> Unit,
) {
    val currentVer = remember(unit, versionNonce) { unit.currentVersion(app) }
    val canRollback = remember(unit, versionNonce) { unit.canRollback(app) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = unit.displayName,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Text(
                            text = unit.kindLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
                val status = when {
                    info?.isNewer == true -> "当前 $currentVer → 可热更新 ${info.latestVersion}"
                    info != null -> "当前 $currentVer · 已是最新"
                    else -> "当前 $currentVer"
                }
                Text(
                    text = status,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (info?.isNewer == true) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }

            if (canRollback && applyProgress == null) {
                IconButton(
                    onClick = onRollback,
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RestartAlt,
                        contentDescription = "回退版本",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            OutlinedButton(
                enabled = !isChecking && applyProgress == null,
                onClick = onCheck,
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                if (isChecking) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                } else {
                    Text("检查", style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        if (applyProgress != null) {
            LinearProgressIndicator(
                progress = { applyProgress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(CircleShape),
            )
        }

        if (info?.isNewer == true) {
            Button(
                enabled = applyProgress == null,
                onClick = { onApply(info) },
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    if (applyProgress != null) "热更新中 ${(applyProgress * 100).toInt()}%"
                    else "立即热更新 ${info.latestVersion}",
                )
            }
        }
    }
}

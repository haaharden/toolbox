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
import androidx.compose.material.icons.rounded.SystemUpdate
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
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Unified Update Center for the entire Toolbox ecosystem:
 * 0. One-click "全部更新" (concurrent download, ECDSA verification, hostApiLevel-ordered staging,
 *    Shizuku silent APK install fallback, and ~1s auto-restart for native `.tbx` updates)
 * 1. Host APK version (`haaharden/toolbox`)
 * 2. Native `.tbx` plugins (`haaharden/toolbox-plugin-zai`, `haaharden/toolbox-plugin-todo`)
 * 3. Independently hot-updatable runtime kernels (e.g. Zai Pi JS engine)
 * 4. Decoupled Dynamic Mini-App plugins (signed registry or local `.zip`)
 */
@Composable
fun ToolboxUpdateCenterScreen(
    app: ToolboxApplication,
    settings: ToolboxSettings,
    allPlugins: List<ToolboxPlugin>,
    latestHostRelease: ToolboxReleaseInfo?,
    nativePluginUpdates: Map<String, NativePluginUpdateInfo>,
    officialNativeRegistry: List<OfficialNativePluginEntry>,
    onHostReleaseChecked: (ToolboxReleaseInfo?) -> Unit,
    onNativePluginUpdatesChanged: (Map<String, NativePluginUpdateInfo>) -> Unit,
    onOfficialNativeRegistryChanged: (List<OfficialNativePluginEntry>) -> Unit,
    onComponentUpdateStatusChanged: (Boolean) -> Unit,
    onUpdateSettings: ((ToolboxSettings) -> ToolboxSettings) -> Unit,
    onOpenPlugin: (String) -> Unit,
    onToast: (String) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val nativeRecords by app.nativePluginManager.records.collectAsState()
    val nativeTargets = remember(nativeRecords, allPlugins, officialNativeRegistry) {
        NativePluginUpdater.resolveTargets(
            installedRecords = nativeRecords,
            loadedPlugins = allPlugins,
            registryEntries = officialNativeRegistry,
        )
    }
    val updatableUnits = remember(allPlugins) {
        allPlugins.flatMap { it.updatableUnits }
    }
    val dynamicRecords by app.dynamicPluginManager.records.collectAsState()

    // One-click Update All states
    var updatingAll by remember { mutableStateOf(false) }
    var updateAllProgress by remember { mutableFloatStateOf(0f) }
    var updateAllStatus by remember { mutableStateOf<String?>(null) }

    // Host APK states
    var checkingHost by remember { mutableStateOf(false) }
    var downloadingHostApk by remember { mutableStateOf(false) }
    var hostDownloadProgress by remember { mutableFloatStateOf(0f) }
    var showHostRepoEditor by remember { mutableStateOf(false) }
    var hostRepoInput by remember(settings.githubUpdateRepo) { mutableStateOf(settings.githubUpdateRepo) }

    // Native `.tbx` plugin states
    val nativeChecking = remember { mutableStateMapOf<String, Boolean>() }
    val nativeApplying = remember { mutableStateMapOf<String, Float>() }
    var confirmUninstallNative by remember { mutableStateOf<NativePluginTarget?>(null) }
    var showAddNativeRepoDialog by remember { mutableStateOf(false) }
    var addNativeRepoInput by remember { mutableStateOf("") }
    var installingNativeRepoProgress by remember { mutableStateOf<Float?>(null) }

    // Plugin hot-update unit states
    val unitUpdates = remember { mutableStateMapOf<String, PluginComponentUpdateInfo>() }
    val unitChecking = remember { mutableStateMapOf<String, Boolean>() }
    val unitApplying = remember { mutableStateMapOf<String, Float>() }
    var unitVersionNonce by remember { mutableStateOf(0) }

    // Dynamic mini-app plugin registry states
    var registryUrlInput by remember(settings.dynamicPluginRegistryUrl) {
        mutableStateOf(settings.dynamicPluginRegistryUrl)
    }
    var loadingRegistry by remember { mutableStateOf(false) }
    var registryEntries by remember { mutableStateOf<List<DynamicPluginRegistryEntry>>(emptyList()) }
    var registryFetchedOnce by remember { mutableStateOf(false) }
    val installingDynamicIds = remember { mutableStateMapOf<String, Float>() }
    var confirmUninstallRecord by remember { mutableStateOf<InstalledDynamicPluginRecord?>(null) }

    // Pending updates across all layers for One-Click "全部更新" (excludes uninstalled catalog plugins)
    val pendingHostApk = latestHostRelease?.takeIf { it.isNewer && !it.apkDownloadUrl.isNullOrBlank() }
    val pendingNativePlugins = remember(nativeTargets, nativePluginUpdates) {
        nativeTargets
            .filter { it.isInstalled }
            .mapNotNull { target ->
                nativePluginUpdates[target.id]?.takeIf {
                    it.isNewer && !it.tbxDownloadUrl.isNullOrBlank() && !it.manifestDownloadUrl.isNullOrBlank()
                }
            }
    }
    val pendingUnits = remember(updatableUnits, unitUpdates.toMap()) {
        updatableUnits.mapNotNull { unit ->
            val info = unitUpdates[unit.id]?.takeIf { it.isNewer } ?: return@mapNotNull null
            unit to info
        }
    }
    val pendingDynamicPlugins = remember(registryEntries, dynamicRecords) {
        registryEntries.filter { entry ->
            val installed = dynamicRecords.firstOrNull { it.manifest.id == entry.id }
            installed != null && SignedBundleVerifier.isRemoteVersionNewer(installed.manifest.version, entry.version)
        }
    }
    val totalPendingUpdates = (if (pendingHostApk != null) 1 else 0) +
        pendingNativePlugins.size +
        pendingUnits.size +
        pendingDynamicPlugins.size

    // Local .tbx native plugin side-load picker
    val localTbxLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error("无法读取所选 .tbx 文件")
                    app.nativePluginManager.installTbxBytes(
                        tbxBytes = bytes,
                        signedManifestJson = null,
                        stageOnly = false,
                        source = NativePluginMeta.SOURCE_LOCAL,
                        markBootGuard = true,
                        requireSignature = false,
                    ).getOrThrow()
                }
            }
            res.onSuccess { record ->
                onToast("已导入原生插件「${record.manifest.name}」v${record.manifest.version}，正在重启生效…")
                NativePluginManager.triggerAutoRestart(context)
            }.onFailure { err ->
                onToast(err.message ?: "导入 .tbx 原生插件失败")
            }
        }
    }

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
        val slug = hostRepoInput.trim().ifBlank { ToolboxSettings.DEFAULT_UPDATE_REPO }
        onUpdateSettings { it.copy(githubUpdateRepo = slug) }

        // 1. Host APK + Official registry + Native `.tbx` plugins concurrently
        checkingHost = true
        nativeTargets.filter { it.githubRepo.isNotBlank() }.forEach { nativeChecking[it.id] = true }
        scope.launch {
            coroutineScope {
                val hostTask = async { ToolboxUpdater.checkLatestRelease(slug) }
                val regTask = async {
                    NativePluginUpdater.fetchOfficialRegistry(slug)
                        .getOrDefault(officialNativeRegistry)
                }

                hostTask.await().onSuccess { info ->
                    onHostReleaseChecked(info)
                }.onFailure { err ->
                    onToast(err.message ?: "宿主更新检查失败")
                }
                checkingHost = false

                val refreshedReg = regTask.await()
                onOfficialNativeRegistryChanged(refreshedReg)
                val resolvedTargets = NativePluginUpdater.resolveTargets(
                    installedRecords = app.nativePluginManager.records.value,
                    loadedPlugins = allPlugins,
                    registryEntries = refreshedReg,
                )
                resolvedTargets.filter { it.githubRepo.isNotBlank() }.forEach { nativeChecking[it.id] = true }
                val nativeResults = NativePluginUpdater.checkAllNativePlugins(resolvedTargets)
                val merged = nativePluginUpdates.toMutableMap()
                nativeResults.forEach { (id, res) ->
                    nativeChecking[id] = false
                    res.getOrNull()?.let { merged[id] = it }
                }
                onNativePluginUpdatesChanged(merged)
            }
        }

        // 2. Plugin hot-update units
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

    fun runUpdateAll() {
        if (updatingAll || totalPendingUpdates == 0) return
        val hostToInstall = pendingHostApk
        val nativeList = pendingNativePlugins.toList()
        val unitList = pendingUnits.toList()
        val dynList = pendingDynamicPlugins.toList()
        val totalItems = (if (hostToInstall != null) 1 else 0) +
            nativeList.size + unitList.size + dynList.size
        if (totalItems == 0) return

        updatingAll = true
        updateAllProgress = 0f
        updateAllStatus = "正在并行下载并校验 $totalItems 项更新…"

        scope.launch {
            val itemProgress = ConcurrentHashMap<String, Float>()
            fun reportProgress(key: String, value: Float) {
                itemProgress[key] = value.coerceIn(0f, 1f)
                val sum = itemProgress.values.sum()
                updateAllProgress = (sum / totalItems.toFloat()).coerceIn(0f, 1f)
            }

            val succeededNames = mutableListOf<String>()
            val failedMessages = mutableListOf<String>()
            var hostApkFile: File? = null
            var nativeUpdatedCount = 0

            // When Host APK is also updating, stage `.tbx` plugins so they activate cleanly on the
            // new Host APK launch (guaranteeing hostApiLevel ordering).
            val stageNativeOnly = hostToInstall != null

            coroutineScope {
                val hostDeferred = hostToInstall?.let { rel ->
                    async {
                        downloadingHostApk = true
                        val dl = ToolboxUpdater.downloadApk(context, rel.apkDownloadUrl.orEmpty()) { p ->
                            hostDownloadProgress = p
                            reportProgress("host", p)
                        }
                        downloadingHostApk = false
                        dl.onSuccess { file ->
                            hostApkFile = file
                            reportProgress("host", 1f)
                        }.onFailure { err ->
                            failedMessages += "宿主：${err.message ?: "下载失败"}"
                            reportProgress("host", 1f)
                        }
                    }
                }

                val nativeDeferreds = nativeList.map { info ->
                    async {
                        nativeApplying[info.pluginId] = 0f
                        val res = NativePluginUpdater.downloadAndInstall(
                            manager = app.nativePluginManager,
                            info = info,
                            stageOnly = stageNativeOnly,
                        ) { p ->
                            nativeApplying[info.pluginId] = p
                            reportProgress("native:${info.pluginId}", p)
                        }
                        nativeApplying.remove(info.pluginId)
                        res.onSuccess {
                            nativeUpdatedCount++
                            succeededNames += "${info.displayName} v${info.latestVersion}"
                            reportProgress("native:${info.pluginId}", 1f)
                        }.onFailure { err ->
                            failedMessages += "${info.displayName}：${err.message ?: "更新失败"}"
                            reportProgress("native:${info.pluginId}", 1f)
                        }
                    }
                }

                val unitDeferreds = unitList.map { (unit, info) ->
                    async {
                        unitApplying[unit.id] = 0f
                        val res = unit.applyUpdate(app, info) { p ->
                            unitApplying[unit.id] = p
                            reportProgress("unit:${unit.id}", p)
                        }
                        unitApplying.remove(unit.id)
                        res.onSuccess { tag ->
                            unitUpdates[unit.id] = info.copy(currentVersion = tag, isNewer = false)
                            unitVersionNonce++
                            succeededNames += "${unit.displayName} $tag"
                            reportProgress("unit:${unit.id}", 1f)
                        }.onFailure { err ->
                            failedMessages += "${unit.displayName}：${err.message ?: "热更新失败"}"
                            reportProgress("unit:${unit.id}", 1f)
                        }
                    }
                }

                val dynDeferreds = dynList.map { entry ->
                    async {
                        installingDynamicIds[entry.id] = 0f
                        val res = app.dynamicPluginManager.installFromRegistryEntry(
                            entry = entry,
                            registryUrl = registryUrlInput.trim(),
                        ) { p ->
                            installingDynamicIds[entry.id] = p
                            reportProgress("dyn:${entry.id}", p)
                        }
                        installingDynamicIds.remove(entry.id)
                        res.onSuccess {
                            succeededNames += "${entry.name} v${entry.version}"
                            reportProgress("dyn:${entry.id}", 1f)
                        }.onFailure { err ->
                            failedMessages += "${entry.name}：${err.message ?: "更新失败"}"
                            reportProgress("dyn:${entry.id}", 1f)
                        }
                    }
                }

                hostDeferred?.await()
                nativeDeferreds.awaitAll()
                unitDeferreds.awaitAll()
                dynDeferreds.awaitAll()
            }

            // Refresh native plugin update statuses after swap/stage
            if (nativeUpdatedCount > 0) {
                val updatedMap = nativePluginUpdates.toMutableMap()
                nativeList.forEach { info ->
                    val rec = app.nativePluginManager.recordFor(info.pluginId)
                    if (rec != null && !SignedBundleVerifier.isRemoteVersionNewer(rec.manifest.version, info.latestVersion)) {
                        updatedMap[info.pluginId] = info.copy(
                            installedVersion = rec.manifest.version,
                            isNewer = false,
                        )
                    }
                }
                onNativePluginUpdatesChanged(updatedMap)
            }
            syncComponentAlertDot()

            val apkFile = hostApkFile
            if (apkFile != null && hostToInstall != null) {
                updateAllStatus = "正在安装宿主 ${hostToInstall.tagName}…"
                val installRes = ToolboxUpdater.installApkSmart(context, app.services, apkFile)
                updatingAll = false
                installRes.onSuccess { outcome ->
                    when (outcome) {
                        ToolboxUpdater.ApkInstallOutcome.SHIZUKU_SILENT_SUCCESS -> {
                            updateAllStatus = "宿主与插件已全部更新完成，正在重启…"
                            onToast("全部更新完成，正在重启生效")
                            NativePluginManager.triggerAutoRestart(context)
                        }
                        ToolboxUpdater.ApkInstallOutcome.SYSTEM_INSTALLER_LAUNCHED -> {
                            updateAllStatus = if (nativeUpdatedCount > 0) {
                                "已暂存 $nativeUpdatedCount 个插件更新，完成宿主安装后自动生效"
                            } else {
                                "已拉起系统安装程序"
                            }
                        }
                        ToolboxUpdater.ApkInstallOutcome.PERMISSION_REQUIRED -> {
                            updateAllStatus = "请先允许「安装未知应用」权限后重试"
                            onToast("请先允许「安装未知应用」权限后重试")
                        }
                    }
                }.onFailure { err ->
                    failedMessages += "宿主安装：${err.message ?: "无法启动安装程序"}"
                    updateAllStatus = "更新完成，但有 ${failedMessages.size} 项失败：${failedMessages.joinToString("；")}"
                }
                return@launch
            }

            updatingAll = false
            if (failedMessages.isEmpty()) {
                if (nativeUpdatedCount > 0) {
                    updateAllStatus = "已完成 ${succeededNames.size} 项更新，正在重启生效…"
                    onToast("已更新 ${succeededNames.size} 项，正在重启生效")
                    NativePluginManager.triggerAutoRestart(context)
                } else {
                    updateAllStatus = "已完成 ${succeededNames.size} 项热更新"
                    onToast("已全部热更新完成")
                }
            } else {
                val summary = buildString {
                    if (succeededNames.isNotEmpty()) append("成功 ${succeededNames.size} 项；")
                    append("失败 ${failedMessages.size} 项：${failedMessages.joinToString("；")}")
                }
                updateAllStatus = summary
                onToast(summary)
                if (nativeUpdatedCount > 0) {
                    NativePluginManager.triggerAutoRestart(context)
                }
            }
        }
    }

    val isCheckingAnything = checkingHost || loadingRegistry ||
        nativeChecking.values.any { it } || unitChecking.values.any { it }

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
                    enabled = !isCheckingAnything && !updatingAll,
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
                // ── 0. Unified One-Click "全部更新" Banner ─────────────────
                if (totalPendingUpdates > 0 || updatingAll || !updateAllStatus.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.32f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (totalPendingUpdates > 0 || updatingAll) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.SystemUpdate,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(19.dp),
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = if (updatingAll) "正在执行一键更新" else "有 $totalPendingUpdates 项可用更新",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        val detailLine = updateAllStatus ?: buildList {
                                            if (pendingHostApk != null) add("宿主 ${pendingHostApk.tagName}")
                                            pendingNativePlugins.forEach { add("${it.displayName} v${it.latestVersion}") }
                                            pendingUnits.forEach { (u, i) -> add("${u.displayName} ${i.latestVersion}") }
                                            pendingDynamicPlugins.forEach { add("${it.name} v${it.version}") }
                                        }.joinToString(" · ")
                                        Text(
                                            text = detailLine,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            } else if (!updateAllStatus.isNullOrBlank()) {
                                Text(
                                    text = updateAllStatus.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            if (updatingAll) {
                                LinearProgressIndicator(
                                    progress = { updateAllProgress },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(5.dp)
                                        .clip(CircleShape),
                                )
                            }

                            if (totalPendingUpdates > 0) {
                                Button(
                                    enabled = !updatingAll,
                                    onClick = { runUpdateAll() },
                                    shape = RoundedCornerShape(11.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        if (updatingAll) "更新中 ${(updateAllProgress * 100).toInt()}%"
                                        else "全部更新（$totalPendingUpdates 项）",
                                    )
                                }
                            }
                        }
                    }
                }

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
                                enabled = !checkingHost && !downloadingHostApk && !updatingAll,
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
                                enabled = !downloadingHostApk && !updatingAll,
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
                                            ToolboxUpdater.installApkSmart(context, app.services, file)
                                                .onSuccess { outcome ->
                                                    when (outcome) {
                                                        ToolboxUpdater.ApkInstallOutcome.SHIZUKU_SILENT_SUCCESS -> {
                                                            onToast("宿主更新成功，正在重启…")
                                                            NativePluginManager.triggerAutoRestart(context)
                                                        }
                                                        ToolboxUpdater.ApkInstallOutcome.PERMISSION_REQUIRED -> {
                                                            onToast("请先允许「安装未知应用」权限后重试")
                                                        }
                                                        ToolboxUpdater.ApkInstallOutcome.SYSTEM_INSTALLER_LAUNCHED -> Unit
                                                    }
                                                }
                                                .onFailure { err ->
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

                // ── 2. Native `.tbx` Plugins (Independent Repos & Local Side-Load) ──
                ToolboxSettingsGroup(title = "原生插件（独立 .tbx 扩展）") {
                    nativeTargets.forEachIndexed { idx, target ->
                        if (idx > 0) {
                            HorizontalDivider(
                                thickness = 0.5.dp,
                                color = MaterialTheme.colorScheme.outlineVariant,
                                modifier = Modifier.padding(horizontal = 14.dp),
                            )
                        }
                        NativePluginRow(
                            target = target,
                            info = nativePluginUpdates[target.id],
                            isChecking = nativeChecking[target.id] == true,
                            applyProgress = nativeApplying[target.id],
                            controlsEnabled = !updatingAll && installingNativeRepoProgress == null,
                            onCheck = {
                                if (target.githubRepo.isBlank()) {
                                    onToast("该本地导入插件未配置远程仓库")
                                    return@NativePluginRow
                                }
                                nativeChecking[target.id] = true
                                scope.launch {
                                    val res = NativePluginUpdater.checkLatestRelease(target)
                                    nativeChecking[target.id] = false
                                    res.onSuccess { info ->
                                        onNativePluginUpdatesChanged(nativePluginUpdates + (target.id to info))
                                        onToast(
                                            when {
                                                !target.isInstalled && info.isNewer -> "${target.displayName} 可安装 v${info.latestVersion}"
                                                info.isNewer -> "${target.displayName} 发现新版本 v${info.latestVersion}"
                                                else -> "${target.displayName} 已是最新"
                                            },
                                        )
                                    }.onFailure { err ->
                                        onToast(err.message ?: "检查失败")
                                    }
                                }
                            },
                            onUpdate = { info ->
                                nativeApplying[target.id] = 0f
                                scope.launch {
                                    val res = NativePluginUpdater.downloadAndInstall(
                                        manager = app.nativePluginManager,
                                        info = info,
                                        stageOnly = false,
                                    ) { p -> nativeApplying[target.id] = p }
                                    nativeApplying.remove(target.id)
                                    res.onSuccess { rec ->
                                        onNativePluginUpdatesChanged(
                                            nativePluginUpdates + (
                                                target.id to info.copy(
                                                    installedVersion = rec.manifest.version,
                                                    isNewer = false,
                                                )
                                                ),
                                        )
                                        val verb = if (target.isInstalled) "已更新至" else "已安装"
                                        onToast("${target.displayName} $verb v${rec.manifest.version}，正在重启生效…")
                                        NativePluginManager.triggerAutoRestart(context)
                                    }.onFailure { err ->
                                        onToast(err.message ?: "插件安装失败")
                                    }
                                }
                            },
                            onRollback = {
                                app.nativePluginManager.rollback(target.id).onSuccess { rec ->
                                    onToast("已回退 ${target.displayName} 至 v${rec.manifest.version}，正在重启生效…")
                                    NativePluginManager.triggerAutoRestart(context)
                                }.onFailure { err ->
                                    onToast(err.message ?: "回退失败")
                                }
                            },
                            onUninstall = {
                                confirmUninstallNative = target
                            },
                        )
                    }

                    if (nativeTargets.isNotEmpty()) {
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant,
                            modifier = Modifier.padding(horizontal = 14.dp),
                        )
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val repoProg = installingNativeRepoProgress
                        if (repoProg != null) {
                            LinearProgressIndicator(
                                progress = { repoProg },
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
                            OutlinedButton(
                                enabled = !updatingAll && installingNativeRepoProgress == null,
                                onClick = { showAddNativeRepoDialog = true },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("从仓库安装")
                            }
                            OutlinedButton(
                                enabled = !updatingAll && installingNativeRepoProgress == null,
                                onClick = {
                                    localTbxLauncher.launch(arrayOf("application/octet-stream", "application/zip", "*/*"))
                                },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("导入本地 .tbx")
                            }
                        }
                    }
                }

                // ── 3. Plugin Hot-Updatable Runtime Units ────────────────
                if (updatableUnits.isNotEmpty()) {
                    ToolboxSettingsGroup(title = "插件热更新内核") {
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

                // ── 4. Dynamic Mini-App Plugins ──────────────────────────
                ToolboxSettingsGroup(title = "独立动态插件") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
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
                                                enabled = installProg == null && !updatingAll,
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
                                                enabled = installProg == null && !updatingAll,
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
                                            enabled = installProg == null && !updatingAll,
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
                                enabled = !loadingRegistry && registryUrlInput.isNotBlank() && !updatingAll,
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
                                enabled = !updatingAll,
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
                                        enabled = prog == null && !updatingAll,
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

    confirmUninstallNative?.let { target ->
        AlertDialog(
            onDismissRequest = { confirmUninstallNative = null },
            title = { Text("卸载原生插件「${target.displayName}」？") },
            text = { Text("卸载后将自动重启并从插件栏移除，插件本地数据不会被删除，后续可随时在此重新安装。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmUninstallNative = null
                        app.nativePluginManager.uninstall(target.id).onSuccess {
                            onToast("已卸载「${target.displayName}」，正在重启生效…")
                            NativePluginManager.triggerAutoRestart(context)
                        }.onFailure { err ->
                            onToast(err.message ?: "卸载失败")
                        }
                    },
                ) {
                    Text("卸载", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmUninstallNative = null }) {
                    Text("取消")
                }
            },
        )
    }

    if (showAddNativeRepoDialog) {
        AlertDialog(
            onDismissRequest = { showAddNativeRepoDialog = false },
            title = { Text("从 GitHub 仓库安装原生插件") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "输入包含签名 .tbx 与 .tbx.manifest.json 的 GitHub 仓库地址：",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = addNativeRepoInput,
                        onValueChange = { addNativeRepoInput = it },
                        singleLine = true,
                        label = { Text("GitHub 仓库 (owner/repo)") },
                        placeholder = { Text("例如 haaharden/toolbox-plugin-xxx") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = addNativeRepoInput.trim().contains('/'),
                    onClick = {
                        val slug = addNativeRepoInput.trim()
                        showAddNativeRepoDialog = false
                        installingNativeRepoProgress = 0f
                        scope.launch {
                            val res = NativePluginUpdater.installFromRepo(
                                manager = app.nativePluginManager,
                                repoSlug = slug,
                            ) { p -> installingNativeRepoProgress = p }
                            installingNativeRepoProgress = null
                            res.onSuccess { rec ->
                                addNativeRepoInput = ""
                                onToast("已安装「${rec.manifest.name}」v${rec.manifest.version}，正在重启生效…")
                                NativePluginManager.triggerAutoRestart(context)
                            }.onFailure { err ->
                                onToast(err.message ?: "安装原生插件失败")
                            }
                        }
                    },
                ) {
                    Text("校验并安装")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddNativeRepoDialog = false }) {
                    Text("取消")
                }
            },
        )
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
private fun NativePluginRow(
    target: NativePluginTarget,
    info: NativePluginUpdateInfo?,
    isChecking: Boolean,
    applyProgress: Float?,
    controlsEnabled: Boolean,
    onCheck: () -> Unit,
    onUpdate: (NativePluginUpdateInfo) -> Unit,
    onRollback: () -> Unit,
    onUninstall: () -> Unit,
) {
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
                        text = target.displayName,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    if (target.isDynamicallyManaged && target.isSigned) {
                        Icon(
                            imageVector = Icons.Rounded.Verified,
                            contentDescription = "已签名 .tbx",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Text(
                            text = when {
                                !target.isInstalled -> "未安装"
                                !target.isSigned -> "本地 v${target.installedVersion}"
                                else -> "v${target.installedVersion}"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
                val repoLabel = target.githubRepo.ifBlank { "本地导入插件" }
                val statusText = when {
                    target.stagedVersion != null -> "已暂存 v${target.stagedVersion} · 重启后生效"
                    !target.isInstalled && info?.isNewer == true -> "可安装 v${info.latestVersion} · $repoLabel"
                    !target.isInstalled -> "未安装 · $repoLabel"
                    info?.isNewer == true -> "发现新版本 v${info.latestVersion} · $repoLabel"
                    info != null -> "已是最新 · $repoLabel"
                    else -> repoLabel
                }
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (info?.isNewer == true || target.stagedVersion != null) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (target.canRollback && applyProgress == null) {
                IconButton(
                    enabled = controlsEnabled,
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

            if (target.canUninstall && applyProgress == null) {
                IconButton(
                    enabled = controlsEnabled,
                    onClick = onUninstall,
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "卸载插件",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            if (target.githubRepo.isNotBlank()) {
                OutlinedButton(
                    enabled = controlsEnabled && !isChecking && applyProgress == null,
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
            if (info.releaseNotes.isNotBlank()) {
                Text(
                    text = info.releaseNotes,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Button(
                enabled = controlsEnabled && applyProgress == null,
                onClick = { onUpdate(info) },
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = if (target.isInstalled) Icons.Rounded.Download else Icons.Rounded.Add,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    when {
                        applyProgress != null && target.isInstalled -> "更新中 ${(applyProgress * 100).toInt()}%"
                        applyProgress != null -> "安装中 ${(applyProgress * 100).toInt()}%"
                        target.isInstalled -> "更新至 v${info.latestVersion}"
                        else -> "安装 v${info.latestVersion}"
                    },
                )
            }
        }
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

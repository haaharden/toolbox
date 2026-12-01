package com.self.toolbox

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Log
import com.self.toolbox.pluginapi.PluginRuntimePaths
import com.self.toolbox.pluginapi.SignedBundleVerifier
import com.self.toolbox.pluginapi.ToolboxPlugin
import com.self.toolbox.pluginapi.ToolboxSdkVersion
import dalvik.system.DexClassLoader
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream

@Serializable
data class NativePluginManifest(
    val id: String,
    val name: String,
    val version: String,
    val entryClass: String,
    val minHostApi: Int = ToolboxSdkVersion.HOST_API_LEVEL,
    val githubRepo: String = "",
    val dexSha256: String = "",
)

@Serializable
data class NativePluginMeta(
    val installedAtMs: Long = 0L,
    val verifiedSha256: String = "",
    val source: String = SOURCE_BASELINE,
    val signed: Boolean = true,
) {
    companion object {
        const val SOURCE_BASELINE = "baseline"
        const val SOURCE_REMOTE = "remote"
        const val SOURCE_LOCAL = "local"
    }
}

@Serializable
private data class BootGuardState(
    val pendingPluginIds: Set<String> = emptySet(),
    val consecutiveFailures: Int = 0,
)

data class InstalledNativePluginRecord(
    val manifest: NativePluginManifest,
    val tbxFile: File,
    val assetsDir: File?,
    val canRollback: Boolean,
    val hasStagedUpdate: Boolean,
    val stagedVersion: String? = null,
    val meta: NativePluginMeta = NativePluginMeta(),
)

/**
 * Manages independently packaged native DEX plugins (`.tbx`) stored under
 * `filesDir/native_plugins/<pluginId>/`.
 *
 * Security & reliability guarantees:
 * 1. Mandatory ECDSA P-256 + SHA-256 verification via [SignedBundleVerifier] before extraction.
 * 2. Inner `classes*.dex` SHA-256 verification against `plugin.json#dexSha256` and zip-slip checks.
 * 3. `minHostApi <= ToolboxSdkVersion.HOST_API_LEVEL` enforcement before activation (with staging
 *    support when a host APK update is pending simultaneously).
 * 4. Android 14+ (API 34+) compliant read-only `.tbx` file enforcement (`setWritable(false, false)`)
 *    before passing to [DexClassLoader].
 * 5. Automatic 2-boot crash-loop watchdog: if newly updated plugins fail to reach first-frame render
 *    twice in a row, automatically rolls back to `previous/`.
 */
class NativePluginManager(
    private val baseDir: File,
    private val hostApiLevel: Int = ToolboxSdkVersion.HOST_API_LEVEL,
    private val publicKeySpkiBase64: String = SignedBundleVerifier.DEFAULT_PUBLIC_KEY_SPKI_B64,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = false
    }

    private val _records = MutableStateFlow<List<InstalledNativePluginRecord>>(emptyList())
    val records: StateFlow<List<InstalledNativePluginRecord>> = _records.asStateFlow()

    @Volatile
    var lastAutoRollbackNotice: String? = null
        private set

    init {
        refreshFromDisk()
    }

    fun refreshFromDisk(): List<InstalledNativePluginRecord> {
        val loaded = scanInstalledRecords()
        _records.value = loaded
        return loaded
    }

    /**
     * Promotes any staged plugin updates whose `minHostApi` is now satisfied by [hostApiLevel].
     * Must be invoked in `Application.onCreate()` BEFORE any [DexClassLoader] is created.
     */
    fun applyStagedUpdatesIfAny(): List<String> {
        if (!baseDir.isDirectory) return emptyList()
        val promoted = mutableListOf<String>()
        val children = baseDir.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }.orEmpty()
        for (pluginRoot in children) {
            val stagedDir = File(pluginRoot, STAGED_DIR_NAME)
            val stagedManifestFile = File(stagedDir, PLUGIN_JSON_NAME)
            if (!stagedManifestFile.isFile) continue

            runCatching {
                val manifest = json.decodeFromString<NativePluginManifest>(
                    stagedManifestFile.readText(Charsets.UTF_8),
                )
                if (manifest.minHostApi > hostApiLevel) {
                    return@runCatching
                }
                val currentDir = File(pluginRoot, CURRENT_DIR_NAME)
                val prevDir = File(pluginRoot, PREVIOUS_DIR_NAME)
                if (currentDir.isDirectory && File(currentDir, PLUGIN_JSON_NAME).isFile) {
                    deleteTreeForce(prevDir)
                    copyTreeWritable(currentDir, prevDir)
                }
                deleteTreeForce(currentDir)
                moveTree(stagedDir, currentDir)
                val tbx = File(currentDir, "${manifest.id}.tbx")
                if (tbx.isFile) {
                    tbx.setWritable(false, false)
                }
                clearOptCache(manifest.id)
                recordPendingBootPlugin(manifest.id)
                promoted += manifest.id
            }.onFailure { err ->
                Log.w(TAG, "Failed to promote staged update for ${pluginRoot.name}", err)
            }
        }
        if (promoted.isNotEmpty()) {
            refreshFromDisk()
        }
        return promoted
    }

    /**
     * Evaluates the crash-loop watchdog on cold start before loading `.tbx` DEX files.
     * If two consecutive starts fail before [confirmBootSuccess], rolls back pending plugins.
     */
    fun evaluateBootWatchdog(): List<String> {
        val guard = readBootGuard()
        if (guard.pendingPluginIds.isEmpty()) return emptyList()

        val nextAttempts = guard.consecutiveFailures + 1
        if (nextAttempts <= MAX_BOOT_FAILURES_BEFORE_ROLLBACK) {
            writeBootGuard(guard.copy(consecutiveFailures = nextAttempts))
            return emptyList()
        }

        val rolledBack = mutableListOf<String>()
        guard.pendingPluginIds.forEach { pluginId ->
            if (rollback(pluginId).isSuccess) {
                rolledBack += pluginId
            }
        }
        clearBootGuard()
        if (rolledBack.isNotEmpty()) {
            lastAutoRollbackNotice = "检测到插件启动异常，已自动回退：${rolledBack.joinToString("、")}"
        }
        return rolledBack
    }

    /**
     * Marks the current boot as healthy (called after the first UI frame renders).
     */
    fun confirmBootSuccess() {
        val guard = readBootGuard()
        if (guard.pendingPluginIds.isNotEmpty() || guard.consecutiveFailures > 0) {
            clearBootGuard()
        }
    }

    fun consumeAutoRollbackNotice(): String? {
        val msg = lastAutoRollbackNotice
        lastAutoRollbackNotice = null
        return msg
    }

    /**
     * Seeds signed baseline `.tbx` packages bundled in APK `assets/baseline_plugins/` on first
     * install or whenever the host APK ships a newer baseline version than what is currently installed.
     */
    fun seedBaselinesIfNeeded(context: Context): List<String> {
        val assetFiles = runCatching {
            context.assets.list(BASELINE_ASSETS_DIR).orEmpty().toList()
        }.getOrDefault(emptyList())
        if (assetFiles.isEmpty()) return emptyList()

        val tbxNames = assetFiles.filter { it.endsWith(".tbx", ignoreCase = true) }.sorted()
        val installedById = refreshFromDisk().associateBy { it.manifest.id }
        val uninstalledIds = readUninstalledIds()
        val seeded = mutableListOf<String>()

        for (tbxName in tbxNames) {
            val manifestName = "$tbxName.manifest.json"
            if (manifestName !in assetFiles) continue
            runCatching {
                val manifestJson = context.assets.open("$BASELINE_ASSETS_DIR/$manifestName")
                    .bufferedReader(Charsets.UTF_8).use { it.readText() }
                val tbxBytes = context.assets.open("$BASELINE_ASSETS_DIR/$tbxName")
                    .use { it.readBytes() }

                val verified = SignedBundleVerifier.verifyBundle(
                    manifestJson = manifestJson,
                    bundleBytes = tbxBytes,
                    minSizeBytes = 22L,
                    publicKeySpkiBase64 = publicKeySpkiBase64,
                ).getOrThrow()

                // Respect explicit user uninstall so baseline plugins don't resurrect on restart
                if (verified.id in uninstalledIds) return@runCatching

                val existing = installedById[verified.id]
                val shouldInstall = existing == null ||
                    SignedBundleVerifier.isRemoteVersionNewer(existing.manifest.version, verified.tag)
                if (shouldInstall) {
                    installTbxBytes(
                        tbxBytes = tbxBytes,
                        signedManifestJson = manifestJson,
                        expectedId = verified.id,
                        expectedVersion = verified.tag,
                        stageOnly = false,
                        source = NativePluginMeta.SOURCE_BASELINE,
                        markBootGuard = false,
                    ).getOrThrow()
                    seeded += verified.id
                }
            }.onFailure { err ->
                Log.w(TAG, "Failed to seed baseline plugin $tbxName", err)
            }
        }
        return seeded
    }

    /**
     * Loads all compatible installed native `.tbx` plugins via [DexClassLoader].
     * Any individual plugin failure is isolated and automatically rolled back if a backup exists.
     */
    fun loadAllNativePlugins(
        context: Context,
        parentClassLoader: ClassLoader,
    ): List<ToolboxPlugin> {
        val currentRecords = refreshFromDisk()
        val loaded = mutableListOf<ToolboxPlugin>()
        for (record in currentRecords) {
            val plugin = loadSingleRecordWithFallback(record, parentClassLoader)
            if (plugin != null) {
                loaded += plugin
            }
        }
        return loaded.sortedWith(compareBy<ToolboxPlugin> { it.order }.thenBy { it.id })
    }

    private fun loadSingleRecordWithFallback(
        record: InstalledNativePluginRecord,
        parentClassLoader: ClassLoader,
    ): ToolboxPlugin? {
        val firstAttempt = runCatching { instantiateRecord(record, parentClassLoader) }
        if (firstAttempt.isSuccess) return firstAttempt.getOrNull()

        Log.e(TAG, "Failed to load native plugin ${record.manifest.id} v${record.manifest.version}", firstAttempt.exceptionOrNull())

        if (record.canRollback) {
            val rolled = rollback(record.manifest.id).getOrNull()
            if (rolled != null) {
                lastAutoRollbackNotice = "${record.manifest.name} 加载异常，已自动回退至 v${rolled.manifest.version}"
                return runCatching { instantiateRecord(rolled, parentClassLoader) }.getOrNull()
            }
        }
        return null
    }

    private fun instantiateRecord(
        record: InstalledNativePluginRecord,
        parentClassLoader: ClassLoader,
    ): ToolboxPlugin {
        require(record.manifest.minHostApi <= hostApiLevel) {
            "插件 ${record.manifest.name} 需要宿主 API ${record.manifest.minHostApi}（当前 $hostApiLevel）"
        }
        val tbx = record.tbxFile
        require(tbx.isFile) { "缺少插件 DEX 包：${tbx.name}" }
        // Android 14+ (API 34+) requires dynamically loaded DEX/JAR/ZIP files to be read-only.
        tbx.setWritable(false, false)

        val assetsDir = record.assetsDir
        if (assetsDir != null && assetsDir.isDirectory) {
            PluginRuntimePaths.registerAssetsDir(record.manifest.id, assetsDir)
        } else {
            PluginRuntimePaths.clearAssetsDir(record.manifest.id)
        }

        val optDir = File(baseDir, "$OPT_DIR_NAME/${record.manifest.id}").apply { mkdirs() }
        val dexLoader = DexClassLoader(
            tbx.absolutePath,
            optDir.absolutePath,
            null,
            parentClassLoader,
        )
        val cls = dexLoader.loadClass(record.manifest.entryClass)
        val instance = cls.getDeclaredConstructor().newInstance()
        require(instance is ToolboxPlugin) {
            "插件入口类 ${record.manifest.entryClass} 未实现 ToolboxPlugin"
        }
        return instance
    }

    /**
     * Verifies and installs (or stages) a signed `.tbx` native plugin package.
     *
     * When [stageOnly] is true (used when a Host APK update is installing concurrently), the bundle
     * is verified and unpacked into `<id>/staged/` without touching `current/`, so the next host
     * launch promotes it cleanly via [applyStagedUpdatesIfAny].
     */
    fun installTbxBytes(
        tbxBytes: ByteArray,
        signedManifestJson: String?,
        expectedId: String = "",
        expectedVersion: String = "",
        stageOnly: Boolean = false,
        source: String = NativePluginMeta.SOURCE_REMOTE,
        markBootGuard: Boolean = true,
        requireSignature: Boolean = true,
    ): Result<InstalledNativePluginRecord> = runCatching {
        require(tbxBytes.isNotEmpty()) { "插件包为空" }
        require(tbxBytes.size <= MAX_TBX_BYTES) { "插件包超过体积上限 (24 MB)" }

        var verifiedId = expectedId
        var verifiedVersion = expectedVersion
        var verifiedSha = SignedBundleVerifier.sha256Hex(tbxBytes)
        var wasSigned = false

        if (requireSignature || !signedManifestJson.isNullOrBlank()) {
            val verified = SignedBundleVerifier.verifyBundle(
                manifestJson = signedManifestJson.orEmpty(),
                bundleBytes = tbxBytes,
                expectedTag = expectedVersion,
                expectedId = expectedId,
                minSizeBytes = 22L,
                publicKeySpkiBase64 = publicKeySpkiBase64,
            ).getOrThrow()
            if (!stageOnly) {
                require(verified.minHostApi <= hostApiLevel) {
                    "该插件版本需要更新 Toolbox 宿主（需要 API ${verified.minHostApi}，当前 $hostApiLevel）"
                }
            }
            verifiedId = expectedId.ifBlank { verified.id }
            verifiedVersion = expectedVersion.ifBlank { verified.tag }
            verifiedSha = verified.sha256Hex
            wasSigned = true
        }

        baseDir.mkdirs()
        val workDir = File(baseDir, ".work_${System.nanoTime()}").apply { mkdirs() }
        try {
            val parsedManifest = inspectAndExtractTbx(
                tbxBytes = tbxBytes,
                targetDir = workDir,
                expectedId = verifiedId,
                expectedVersion = verifiedVersion,
            )
            if (!stageOnly) {
                require(parsedManifest.minHostApi <= hostApiLevel) {
                    "插件 ${parsedManifest.name} 需要更新 Toolbox 宿主（需要 API ${parsedManifest.minHostApi}，当前 $hostApiLevel）"
                }
            }

            val tbxOut = File(workDir, "${parsedManifest.id}.tbx")
            tbxOut.writeBytes(tbxBytes)
            tbxOut.setWritable(false, false)

            val pluginRoot = File(baseDir, parsedManifest.id).apply { mkdirs() }
            if (stageOnly) {
                val stagedDir = File(pluginRoot, STAGED_DIR_NAME)
                deleteTreeForce(stagedDir)
                moveTree(workDir, stagedDir)
                if (source != NativePluginMeta.SOURCE_BASELINE) {
                    clearUninstalledId(parsedManifest.id)
                }
                refreshFromDisk()
                return@runCatching _records.value.firstOrNull { it.manifest.id == parsedManifest.id }
                    ?: InstalledNativePluginRecord(
                        manifest = parsedManifest,
                        tbxFile = File(stagedDir, "${parsedManifest.id}.tbx"),
                        assetsDir = File(stagedDir, ASSETS_DIR_NAME).takeIf { it.isDirectory },
                        canRollback = false,
                        hasStagedUpdate = true,
                        stagedVersion = parsedManifest.version,
                        meta = NativePluginMeta(
                            installedAtMs = System.currentTimeMillis(),
                            verifiedSha256 = verifiedSha,
                            source = source,
                            signed = wasSigned,
                        ),
                    )
            }

            val currentDir = File(pluginRoot, CURRENT_DIR_NAME)
            val prevDir = File(pluginRoot, PREVIOUS_DIR_NAME)
            if (currentDir.isDirectory && File(currentDir, PLUGIN_JSON_NAME).isFile) {
                deleteTreeForce(prevDir)
                copyTreeWritable(currentDir, prevDir)
            }
            deleteTreeForce(currentDir)
            moveTree(workDir, currentDir)
            // Ensure the final live .tbx is strictly read-only for Android 14+ DCL
            File(currentDir, "${parsedManifest.id}.tbx").setWritable(false, false)

            // Any previous staged version is now superseded
            deleteTreeForce(File(pluginRoot, STAGED_DIR_NAME))
            clearOptCache(parsedManifest.id)

            val meta = NativePluginMeta(
                installedAtMs = System.currentTimeMillis(),
                verifiedSha256 = verifiedSha,
                source = source,
                signed = wasSigned,
            )
            File(pluginRoot, META_FILE_NAME).writeText(json.encodeToString(meta), Charsets.UTF_8)
            if (source != NativePluginMeta.SOURCE_BASELINE) {
                clearUninstalledId(parsedManifest.id)
            }

            if (markBootGuard) {
                recordPendingBootPlugin(parsedManifest.id)
            }

            refreshFromDisk()
            _records.value.firstOrNull { it.manifest.id == parsedManifest.id }
                ?: error("原生插件安装完成但未能读取记录")
        } finally {
            runCatching { deleteTreeForce(workDir) }
        }
    }

    /**
     * Uninstalls a dynamically installed native `.tbx` plugin and records a tombstone so APK
     * baseline seeding will not silently reinstall it on the next cold start.
     */
    fun uninstall(pluginId: String): Result<Unit> = runCatching {
        val cleanId = pluginId.trim()
        require(PLUGIN_ID_REGEX.matches(cleanId)) { "插件 ID 格式无效：$pluginId" }
        val pluginRoot = File(baseDir, cleanId)
        deleteTreeForce(pluginRoot)
        clearOptCache(cleanId)
        PluginRuntimePaths.clearAssetsDir(cleanId)
        recordUninstalledId(cleanId)
        val curGuard = readBootGuard()
        if (cleanId in curGuard.pendingPluginIds) {
            writeBootGuard(curGuard.copy(pendingPluginIds = curGuard.pendingPluginIds - cleanId))
        }
        refreshFromDisk()
    }

    fun rollback(pluginId: String): Result<InstalledNativePluginRecord> = runCatching {
        val pluginRoot = File(baseDir, pluginId)
        val currentDir = File(pluginRoot, CURRENT_DIR_NAME)
        val prevDir = File(pluginRoot, PREVIOUS_DIR_NAME)
        require(prevDir.isDirectory && File(prevDir, PLUGIN_JSON_NAME).isFile) {
            "没有可回退的旧版本"
        }

        deleteTreeForce(currentDir)
        moveTree(prevDir, currentDir)
        File(currentDir, "$pluginId.tbx").takeIf { it.isFile }?.setWritable(false, false)
        clearOptCache(pluginId)
        refreshFromDisk()
        _records.value.firstOrNull { it.manifest.id == pluginId }
            ?: error("回退后未能读取插件记录")
    }

    fun recordFor(pluginId: String): InstalledNativePluginRecord? =
        _records.value.firstOrNull { it.manifest.id == pluginId }

    private fun inspectAndExtractTbx(
        tbxBytes: ByteArray,
        targetDir: File,
        expectedId: String,
        expectedVersion: String,
    ): NativePluginManifest {
        val canonicalTarget = targetDir.canonicalFile
        val assetsRoot = File(canonicalTarget, ASSETS_DIR_NAME)
        val canonicalAssetsPrefix = assetsRoot.canonicalFile.path + File.separator
        val dexBytesByName = sortedMapOf<String, ByteArray>()
        var pluginJsonRaw: String? = null
        var entryCount = 0
        var totalUncompressed = 0L

        ZipInputStream(ByteArrayInputStream(tbxBytes)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                entryCount++
                require(entryCount <= MAX_ZIP_ENTRIES) { "插件包内文件过多" }

                val name = entry.name.replace('\\', '/')
                require(!name.startsWith("/") && !name.contains("..")) {
                    "检测到非法压缩路径（Zip-Slip）：$name"
                }

                if (!entry.isDirectory) {
                    val bytes = zis.readBytes()
                    totalUncompressed += bytes.size
                    require(totalUncompressed <= MAX_UNCOMPRESSED_BYTES) {
                        "插件包解压体积超过上限 (32 MB)"
                    }

                    when {
                        name == PLUGIN_JSON_NAME -> {
                            pluginJsonRaw = bytes.toString(Charsets.UTF_8)
                        }
                        name.matches(DEX_ENTRY_REGEX) -> {
                            dexBytesByName[name] = bytes
                        }
                        name.startsWith("$ASSETS_DIR_NAME/") -> {
                            val rel = name.removePrefix("$ASSETS_DIR_NAME/")
                            if (rel.isNotEmpty()) {
                                val outFile = File(assetsRoot, rel).canonicalFile
                                require(outFile.path.startsWith(canonicalAssetsPrefix)) {
                                    "检测到非法资源路径：$name"
                                }
                                outFile.parentFile?.mkdirs()
                                FileOutputStream(outFile).use { it.write(bytes) }
                            }
                        }
                    }
                }
                zis.closeEntry()
            }
        }

        val rawJson = requireNotNull(pluginJsonRaw) { "插件包缺少 $PLUGIN_JSON_NAME" }
        val manifest = json.decodeFromString<NativePluginManifest>(rawJson)
        require(PLUGIN_ID_REGEX.matches(manifest.id)) { "插件 ID 格式无效：${manifest.id}" }
        require(manifest.name.isNotBlank()) { "插件清单缺少名称" }
        require(manifest.version.isNotBlank()) { "插件清单缺少版本号" }
        require(manifest.entryClass.isNotBlank() && manifest.entryClass.contains('.')) {
            "插件清单入口类名无效：${manifest.entryClass}"
        }
        if (expectedId.isNotBlank()) {
            require(manifest.id.equals(expectedId.trim(), ignoreCase = true)) {
                "插件包 ID (${manifest.id}) 与目标 ($expectedId) 不匹配"
            }
        }
        if (expectedVersion.isNotBlank()) {
            val normExp = expectedVersion.trim().removePrefix("v").removePrefix("V")
            val normGot = manifest.version.trim().removePrefix("v").removePrefix("V")
            require(normExp.equals(normGot, ignoreCase = true)) {
                "插件包版本 (${manifest.version}) 与签名版本 ($expectedVersion) 不一致"
            }
        }
        require(dexBytesByName.isNotEmpty()) { "插件包缺少 classes.dex" }

        if (manifest.dexSha256.isNotBlank()) {
            val md = MessageDigest.getInstance("SHA-256")
            dexBytesByName.values.forEach { md.update(it) }
            val actualDexSha = md.digest().joinToString("") { "%02x".format(it) }
            require(
                MessageDigest.isEqual(
                    actualDexSha.toByteArray(Charsets.US_ASCII),
                    manifest.dexSha256.trim().lowercase().toByteArray(Charsets.US_ASCII),
                ),
            ) {
                "插件 DEX 完整性校验失败"
            }
        }

        File(canonicalTarget, PLUGIN_JSON_NAME).writeText(rawJson, Charsets.UTF_8)
        return manifest
    }

    private fun scanInstalledRecords(): List<InstalledNativePluginRecord> {
        if (!baseDir.isDirectory) return emptyList()
        val children = baseDir.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") && it.name != OPT_DIR_NAME }.orEmpty()
        return children.mapNotNull { pluginRoot ->
            runCatching {
                val currentDir = File(pluginRoot, CURRENT_DIR_NAME)
                val manifestFile = File(currentDir, PLUGIN_JSON_NAME)
                if (!manifestFile.isFile) return@mapNotNull null
                val manifest = json.decodeFromString<NativePluginManifest>(
                    manifestFile.readText(Charsets.UTF_8),
                )
                val tbxFile = File(currentDir, "${manifest.id}.tbx")
                if (!tbxFile.isFile) return@mapNotNull null
                val assetsDir = File(currentDir, ASSETS_DIR_NAME).takeIf { it.isDirectory }
                val prevDir = File(pluginRoot, PREVIOUS_DIR_NAME)
                val canRollback = prevDir.isDirectory && File(prevDir, PLUGIN_JSON_NAME).isFile
                val stagedDir = File(pluginRoot, STAGED_DIR_NAME)
                val stagedManifestFile = File(stagedDir, PLUGIN_JSON_NAME)
                val stagedVersion = if (stagedManifestFile.isFile) {
                    runCatching {
                        json.decodeFromString<NativePluginManifest>(stagedManifestFile.readText(Charsets.UTF_8)).version
                    }.getOrNull()
                } else {
                    null
                }
                val metaFile = File(pluginRoot, META_FILE_NAME)
                val meta = if (metaFile.isFile) {
                    runCatching { json.decodeFromString<NativePluginMeta>(metaFile.readText(Charsets.UTF_8)) }
                        .getOrDefault(NativePluginMeta())
                } else {
                    NativePluginMeta()
                }
                InstalledNativePluginRecord(
                    manifest = manifest,
                    tbxFile = tbxFile,
                    assetsDir = assetsDir,
                    canRollback = canRollback,
                    hasStagedUpdate = stagedVersion != null,
                    stagedVersion = stagedVersion,
                    meta = meta,
                )
            }.getOrNull()
        }.sortedBy { it.manifest.id }
    }

    private fun recordPendingBootPlugin(pluginId: String) {
        val cur = readBootGuard()
        writeBootGuard(
            BootGuardState(
                pendingPluginIds = cur.pendingPluginIds + pluginId,
                consecutiveFailures = 0,
            ),
        )
    }

    private fun readBootGuard(): BootGuardState {
        val f = File(baseDir, BOOT_GUARD_FILE)
        if (!f.isFile) return BootGuardState()
        return runCatching { json.decodeFromString<BootGuardState>(f.readText(Charsets.UTF_8)) }
            .getOrDefault(BootGuardState())
    }

    private fun writeBootGuard(state: BootGuardState) {
        baseDir.mkdirs()
        File(baseDir, BOOT_GUARD_FILE).writeText(json.encodeToString(state), Charsets.UTF_8)
    }

    private fun clearBootGuard() {
        val f = File(baseDir, BOOT_GUARD_FILE)
        if (f.exists()) f.delete()
    }

    fun readUninstalledIds(): Set<String> {
        val f = File(baseDir, UNINSTALLED_IDS_FILE)
        if (!f.isFile) return emptySet()
        return runCatching { json.decodeFromString<Set<String>>(f.readText(Charsets.UTF_8)) }
            .getOrDefault(emptySet())
    }

    private fun recordUninstalledId(pluginId: String) {
        val next = readUninstalledIds() + pluginId
        baseDir.mkdirs()
        File(baseDir, UNINSTALLED_IDS_FILE).writeText(json.encodeToString(next), Charsets.UTF_8)
    }

    private fun clearUninstalledId(pluginId: String) {
        val cur = readUninstalledIds()
        if (pluginId !in cur) return
        val next = cur - pluginId
        val f = File(baseDir, UNINSTALLED_IDS_FILE)
        if (next.isEmpty()) {
            if (f.exists()) f.delete()
        } else {
            f.writeText(json.encodeToString(next), Charsets.UTF_8)
        }
    }

    private fun clearOptCache(pluginId: String) {
        deleteTreeForce(File(baseDir, "$OPT_DIR_NAME/$pluginId"))
    }

    private fun deleteTreeForce(target: File) {
        if (!target.exists()) return
        target.walkBottomUp().forEach { f ->
            f.setWritable(true)
            f.delete()
        }
    }

    private fun copyTreeWritable(src: File, dst: File) {
        dst.mkdirs()
        src.walkTopDown().forEach { f ->
            val rel = f.relativeTo(src)
            val out = if (rel.path.isEmpty()) dst else File(dst, rel.path)
            if (f.isDirectory) {
                out.mkdirs()
            } else {
                out.parentFile?.mkdirs()
                out.setWritable(true)
                f.copyTo(out, overwrite = true)
            }
        }
    }

    private fun moveTree(src: File, dst: File) {
        if (src.renameTo(dst)) return
        copyTreeWritable(src, dst)
        deleteTreeForce(src)
    }

    companion object {
        private const val TAG = "NativePluginManager"
        const val BASELINE_ASSETS_DIR = "baseline_plugins"
        const val PLUGIN_JSON_NAME = "plugin.json"
        const val META_FILE_NAME = "meta.json"
        const val CURRENT_DIR_NAME = "current"
        const val PREVIOUS_DIR_NAME = "previous"
        const val STAGED_DIR_NAME = "staged"
        const val ASSETS_DIR_NAME = "assets"
        private const val OPT_DIR_NAME = "opt"
        private const val BOOT_GUARD_FILE = ".boot_guard.json"
        private const val UNINSTALLED_IDS_FILE = ".uninstalled_plugins.json"
        private const val MAX_BOOT_FAILURES_BEFORE_ROLLBACK = 1
        private const val MAX_ZIP_ENTRIES = 512
        private const val MAX_TBX_BYTES = 24 * 1024 * 1024
        private const val MAX_UNCOMPRESSED_BYTES = 32L * 1024L * 1024L
        private val PLUGIN_ID_REGEX = Regex("^[a-z][a-z0-9_-]{1,31}$")
        private val DEX_ENTRY_REGEX = Regex("^classes\\d*\\.dex$")

        /**
         * Cleanly restarts Toolbox in ~1 second so updated native `.tbx` DEX classes take effect
         * immediately without requiring the user to force-stop or reopen the app manually.
         */
        fun triggerAutoRestart(context: Context) {
            val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)
                ?.apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP,
                    )
                }
            Handler(Looper.getMainLooper()).postDelayed({
                runCatching {
                    if (launchIntent != null) {
                        context.startActivity(launchIntent)
                    }
                }
                Handler(Looper.getMainLooper()).postDelayed({
                    Process.killProcess(Process.myPid())
                }, 140L)
            }, 220L)
        }
    }
}

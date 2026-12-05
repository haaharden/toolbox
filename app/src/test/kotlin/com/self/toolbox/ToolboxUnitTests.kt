package com.self.toolbox

import androidx.activity.ComponentActivity
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.self.toolbox.pluginapi.PluginAction
import com.self.toolbox.pluginapi.PluginActionResult
import com.self.toolbox.pluginapi.SignedBundleVerifier
import com.self.toolbox.pluginapi.ToolboxHostContext
import com.self.toolbox.pluginapi.ToolboxPlugin
import com.self.toolbox.pluginapi.ToolboxStartDestination
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import java.util.ServiceLoader
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ToolboxUnitTests {

    @Test
    fun `router defaults to last opened plugin`() {
        val settings = ToolboxSettings(lastPluginId = "todo")
        assertEquals(ToolboxStartDestination.LAST_PLUGIN, settings.startDestination)

        val route = ToolboxRouter.resolveInitialRoute(
            settings = settings,
            enabledPluginIds = listOf("zai", "todo"),
        )
        assertEquals(ResolvedRoute.Plugin("todo"), route)
    }

    @Test
    fun `router falls back to first enabled plugin when last plugin is disabled`() {
        val settings = ToolboxSettings(
            startDestination = ToolboxStartDestination.LAST_PLUGIN,
            lastPluginId = "todo",
            disabledPluginIds = setOf("todo"),
        )
        val route = ToolboxRouter.resolveInitialRoute(
            settings = settings,
            enabledPluginIds = listOf("zai"),
        )
        assertEquals(ResolvedRoute.Plugin("zai"), route)
    }

    @Test
    fun `router honors explicit intent claim over start preference`() {
        val settings = ToolboxSettings(
            startDestination = ToolboxStartDestination.HUB,
            lastPluginId = "zai",
        )
        val route = ToolboxRouter.resolveInitialRoute(
            settings = settings,
            enabledPluginIds = listOf("zai", "todo"),
            claimedPluginId = "todo",
        )
        assertEquals(ResolvedRoute.Plugin("todo"), route)
    }

    @Test
    fun `router falls back to Hub when all plugins are disabled`() {
        val settings = ToolboxSettings(
            startDestination = ToolboxStartDestination.FIXED_PLUGIN,
            fixedStartPluginId = "zai",
            disabledPluginIds = setOf("zai", "todo"),
        )
        val route = ToolboxRouter.resolveInitialRoute(
            settings = settings,
            enabledPluginIds = emptyList(),
        )
        assertEquals(ResolvedRoute.Hub, route)
    }

    @Test
    fun `updater semver comparison handles v-prefix and multi-digit versions`() {
        assertTrue(ToolboxUpdater.isRemoteVersionNewer("1.0.0", "1.1.0"))
        assertTrue(ToolboxUpdater.isRemoteVersionNewer("1.0.0", "v1.1.0"))
        assertTrue(ToolboxUpdater.isRemoteVersionNewer("1.9.0", "1.10.0"))
        assertFalse(ToolboxUpdater.isRemoteVersionNewer("1.1.0", "1.1.0"))
        assertFalse(ToolboxUpdater.isRemoteVersionNewer("1.2.0", "1.1.9"))
    }

    @Test
    fun `ServiceLoader auto-discovers Zai, Todo, and Gkd plugins in deterministic order`() {
        val discovered = ServiceLoader.load(ToolboxPlugin::class.java)
            .toList()
            .sortedWith(compareBy<ToolboxPlugin> { it.order }.thenBy { it.id })
        val ids = discovered.map { it.id }
        assertEquals(listOf("zai", "todo", "gkd"), ids)
        assertEquals(listOf("Zai", "待办", "去广告"), discovered.map { it.shortLabel })
        assertTrue(discovered.all { !it.isActivated })
        val zaiPlugin = discovered.first { it.id == "zai" }
        assertTrue("Zai should expose Pi hot-update unit", zaiPlugin.updatableUnits.any { it.id == "zai_pi_engine" })
    }

    @Test
    fun `service registry initializes lazily and respects plugin enablement`() {
        var enabled = true
        var factoryCalls = 0
        val registry = DefaultToolboxServiceRegistry(isPluginEnabled = { enabled })

        registry.registerLazy(CharSequence::class.java, ownerPluginId = "demo") {
            factoryCalls++
            "lazy-service"
        }

        // Not invoked until first lookup
        assertEquals(0, factoryCalls)
        assertEquals("lazy-service", registry.find(CharSequence::class.java))
        assertEquals(1, factoryCalls)
        // Cached on subsequent lookup
        assertEquals("lazy-service", registry.find(CharSequence::class.java))
        assertEquals(1, factoryCalls)

        // Hidden immediately when owning plugin is disabled
        enabled = false
        assertNull(registry.find(CharSequence::class.java))

        // Unregister cleans up cleanly
        enabled = true
        registry.unregisterOwnedBy("demo")
        assertNull(registry.find(CharSequence::class.java))
    }

    @Test
    fun `action bus exposes enabled actions, executes them, and hides them when plugin disabled`() = runTest {
        var enabled = true
        val fakePlugin = object : ToolboxPlugin {
            override val id = "fake"
            override val displayName = "Fake"
            override val subtitle = "Fake"
            override val icon = Icons.Rounded.Build
            override val accentColor = Color.Cyan
            override val actions = listOf(
                object : PluginAction {
                    override val id = "fake_echo"
                    override val title = "Echo"
                    override val description = "Echoes input"
                    override suspend fun execute(argsJson: String) =
                        PluginActionResult(ok = true, summary = "echo:$argsJson")
                },
            )
            @Composable
            override fun Content(host: ToolboxHostContext, activity: ComponentActivity) = Unit
        }

        val bus = DefaultPluginActionBus(
            appProvider = { null },
            pluginsProvider = { listOf(fakePlugin) },
            isPluginEnabled = { enabled },
        )

        assertEquals(listOf("fake_echo"), bus.listEnabledActions().map { it.id })
        val fpEnabled = bus.actionsFingerprint()
        val res = bus.execute("fake_echo", """{"x":1}""")
        assertTrue(res.ok)
        assertEquals("""echo:{"x":1}""", res.summary)

        enabled = false
        assertTrue(bus.listEnabledActions().isEmpty())
        assertNotEquals(fpEnabled, bus.actionsFingerprint())
        val blocked = bus.execute("fake_echo", "{}")
        assertFalse(blocked.ok)
    }

    @Test
    fun `architecture guardrail - zero cross-plugin imports and zero plugin imports in app host`() {
        val projectRoot = findProjectRoot()
        val appSrc = File(projectRoot, "app/src/main/kotlin")
        val zaiSrc = File(projectRoot, "plugins/zai/src/main/kotlin")
        val todoSrc = File(projectRoot, "plugins/todo/src/main/kotlin")
        assertTrue("app source root exists", appSrc.isDirectory)
        assertTrue("plugins/zai source root exists", zaiSrc.isDirectory)
        assertTrue("plugins/todo source root exists", todoSrc.isDirectory)

        // 1. :app host must NOT import ANY concrete plugin!
        appSrc.walkTopDown().filter { it.extension == "kt" }.forEach { file ->
            val text = file.readText()
            assertFalse("${file.name} in :app must not import plugin-zai", text.contains("import com.self.zai"))
            assertFalse("${file.name} in :app must not import plugin-todo", text.contains("import com.self.phonetodo"))
        }

        // 2. :plugins:zai must NOT import sibling plugins, :app host, or Android R.* resources
        zaiSrc.walkTopDown().filter { it.extension == "kt" }.forEach { file ->
            val text = file.readText()
            assertFalse("${file.name} must not import plugin-todo", text.contains("import com.self.phonetodo"))
            assertFalse("${file.name} must not import ToolboxActivity", text.contains("import com.self.toolbox.ToolboxActivity"))
            assertFalse("${file.name} must not import ToolboxApplication", text.contains("import com.self.toolbox.ToolboxApplication"))
            assertFalse("${file.name} must not import R", text.contains("import com.self.zai.R"))
        }

        // 3. :plugins:todo must NOT import sibling plugins, :app host, or Android R.* resources
        todoSrc.walkTopDown().filter { it.extension == "kt" }.forEach { file ->
            val text = file.readText()
            assertFalse("${file.name} must not import plugin-zai", text.contains("import com.self.zai"))
            assertFalse("${file.name} must not import ToolboxActivity", text.contains("import com.self.toolbox.ToolboxActivity"))
            assertFalse("${file.name} must not import ToolboxApplication", text.contains("import com.self.toolbox.ToolboxApplication"))
            assertFalse("${file.name} must not import R", text.contains("import com.self.phonetodo.R"))
        }

        // 4. Every plugin owns its own consumer-rules.pro and ServiceLoader descriptor
        listOf("plugins/zai", "plugins/todo").forEach { moduleName ->
            assertTrue(
                "$moduleName must own consumer-rules.pro",
                File(projectRoot, "$moduleName/consumer-rules.pro").isFile,
            )
            assertTrue(
                "$moduleName must expose META-INF/services descriptor",
                File(projectRoot, "$moduleName/src/main/resources/META-INF/services/com.self.toolbox.pluginapi.ToolboxPlugin").isFile,
            )
        }
    }

    @Test
    fun `signed bundle verifier accepts valid ECDSA P-256 signature and rejects tamper or mismatch`() {
        val kp = generateEcKeyPair()
        val pubB64 = Base64.getEncoder().encodeToString(kp.public.encoded)
        val bundle = "console.log('hello toolbox');".toByteArray(Charsets.UTF_8)
        val manifestJson = buildSignedManifestJson(
            keyPair = kp,
            id = "calc",
            tag = "v1.0.0",
            bytes = bundle,
        )

        val ok = SignedBundleVerifier.verifyBundle(
            manifestJson = manifestJson,
            bundleBytes = bundle,
            expectedTag = "1.0.0",
            expectedId = "calc",
            publicKeySpkiBase64 = pubB64,
        )
        assertTrue("Valid signature must verify", ok.isSuccess)
        assertEquals("v1.0.0", ok.getOrThrow().tag)

        // Tampered payload bytes must fail
        val tampered = "console.log('tampered!');".toByteArray(Charsets.UTF_8)
        assertTrue(
            SignedBundleVerifier.verifyBundle(
                manifestJson = manifestJson,
                bundleBytes = tampered,
                expectedTag = "1.0.0",
                expectedId = "calc",
                publicKeySpkiBase64 = pubB64,
            ).isFailure,
        )

        // Mismatched expected plugin id must fail
        assertTrue(
            SignedBundleVerifier.verifyBundle(
                manifestJson = manifestJson,
                bundleBytes = bundle,
                expectedTag = "1.0.0",
                expectedId = "other",
                publicKeySpkiBase64 = pubB64,
            ).isFailure,
        )
    }

    @Test
    fun `dynamic plugin manager supports signed install, independent update, rollback, uninstall, and security blocks`() {
        val kp = generateEcKeyPair()
        val pubB64 = Base64.getEncoder().encodeToString(kp.public.encoded)
        val tempDir = Files.createTempDirectory("toolbox_dyn_test").toFile()
        try {
            val mgr = DynamicPluginManager(
                baseDir = tempDir,
                publicKeySpkiBase64 = pubB64,
            )

            // 1. Signed v1.0.0 install
            val zipV1 = buildTestPluginZip(id = "pomodoro", name = "番茄钟", version = "1.0.0")
            val sigV1 = buildSignedManifestJson(kp, id = "pomodoro", tag = "1.0.0", bytes = zipV1)
            val recV1 = mgr.installFromZipBytes(
                zipBytes = zipV1,
                signedManifestJson = sigV1,
                expectedId = "pomodoro",
                expectedVersion = "1.0.0",
                requireSignature = true,
            ).getOrThrow()
            assertEquals("1.0.0", recV1.manifest.version)
            assertFalse(recV1.canRollback)
            assertEquals(listOf("pomodoro"), mgr.plugins.value.map { it.id })
            assertTrue(mgr.plugins.value.first().isDynamic)

            // 2. Independent hot-update to v1.1.0 creates rollback backup
            val zipV2 = buildTestPluginZip(id = "pomodoro", name = "番茄钟", version = "1.1.0")
            val sigV2 = buildSignedManifestJson(kp, id = "pomodoro", tag = "1.1.0", bytes = zipV2)
            val recV2 = mgr.installFromZipBytes(
                zipBytes = zipV2,
                signedManifestJson = sigV2,
                expectedId = "pomodoro",
                expectedVersion = "1.1.0",
                requireSignature = true,
            ).getOrThrow()
            assertEquals("1.1.0", recV2.manifest.version)
            assertTrue(recV2.canRollback)

            // 3. Rollback restores v1.0.0 cleanly
            val rolledBack = mgr.rollback("pomodoro").getOrThrow()
            assertEquals("1.0.0", rolledBack.manifest.version)

            // 4. Reject unsigned when requireSignature = true
            assertTrue(
                mgr.installFromZipBytes(zipBytes = zipV2, signedManifestJson = null, requireSignature = true).isFailure,
            )

            // 5. Reject reserved built-in ID collision
            val reservedZip = buildTestPluginZip(id = "zai", name = "Fake Zai", version = "1.0.0")
            assertTrue(
                mgr.installFromZipBytes(zipBytes = reservedZip, signedManifestJson = null, requireSignature = false).isFailure,
            )

            // 6. Reject Zip-Slip path traversal
            val slipZip = buildZipBytes(
                mapOf(
                    "manifest.json" to """{"id":"evil","name":"Evil","version":"1.0.0","entry":"index.html"}""",
                    "index.html" to "<h1>ok</h1>",
                    "../escaped.txt" to "pwned",
                ),
            )
            assertTrue(
                mgr.installFromZipBytes(zipBytes = slipZip, signedManifestJson = null, requireSignature = false).isFailure,
            )

            // 7. Uninstall removes live plugin
            mgr.uninstall("pomodoro").getOrThrow()
            assertTrue(mgr.records.value.isEmpty())
            assertTrue(mgr.plugins.value.isEmpty())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `native plugin manager enforces ECDSA signature, dex integrity, hostApi staging, rollback and crash-loop guard`() {
        val kp = generateEcKeyPair()
        val pubB64 = Base64.getEncoder().encodeToString(kp.public.encoded)
        val tempDir = Files.createTempDirectory("toolbox_native_test").toFile()
        try {
            val mgr = NativePluginManager(
                baseDir = tempDir,
                hostApiLevel = 1,
                publicKeySpkiBase64 = pubB64,
            )

            // 1. Signed v1.0.0 native .tbx install extracts assets and marks .tbx read-only
            val tbxV1 = buildTestNativeTbx(
                id = "zai",
                name = "Zai 助手",
                version = "1.0.0",
                minHostApi = 1,
                dexPayload = "dex-v1-bytes",
                assetEntries = mapOf("assets/pi/index.js" to "console.log('v1');"),
            )
            val sigV1 = buildSignedManifestJson(kp, id = "zai", tag = "1.0.0", bytes = tbxV1, minHostApi = 1)
            val recV1 = mgr.installTbxBytes(
                tbxBytes = tbxV1,
                signedManifestJson = sigV1,
                expectedId = "zai",
                expectedVersion = "1.0.0",
                markBootGuard = false,
            ).getOrThrow()
            assertEquals("1.0.0", recV1.manifest.version)
            assertFalse(recV1.canRollback)
            assertFalse("Live .tbx must be read-only for Android 14+ DCL", recV1.tbxFile.canWrite())
            assertEquals("console.log('v1');", File(recV1.assetsDir!!, "pi/index.js").readText())

            // 2. Reject tampered .tbx bytes
            val tampered = tbxV1.copyOf().also { it[it.lastIndex] = (it[it.lastIndex].toInt() xor 0xFF).toByte() }
            assertTrue(mgr.installTbxBytes(tampered, sigV1, expectedId = "zai", expectedVersion = "1.0.0").isFailure)

            // 3. Reject incompatible minHostApi when activating immediately
            val tbxApi2 = buildTestNativeTbx(id = "zai", name = "Zai 助手", version = "2.0.0", minHostApi = 2, dexPayload = "dex-v2")
            val sigApi2 = buildSignedManifestJson(kp, id = "zai", tag = "2.0.0", bytes = tbxApi2, minHostApi = 2)
            assertTrue(mgr.installTbxBytes(tbxApi2, sigApi2, stageOnly = false).isFailure)

            // 4. Stage incompatible v2.0.0 while Host APK update is pending, then promote on hostApiLevel=2
            val stagedRec = mgr.installTbxBytes(tbxApi2, sigApi2, stageOnly = true).getOrThrow()
            assertTrue(stagedRec.hasStagedUpdate)
            assertEquals("2.0.0", stagedRec.stagedVersion)
            assertEquals("1.0.0", mgr.recordFor("zai")!!.manifest.version)
            assertTrue(mgr.applyStagedUpdatesIfAny().isEmpty())

            val upgradedMgr = NativePluginManager(baseDir = tempDir, hostApiLevel = 2, publicKeySpkiBase64 = pubB64)
            assertEquals(listOf("zai"), upgradedMgr.applyStagedUpdatesIfAny())
            assertEquals("2.0.0", upgradedMgr.recordFor("zai")!!.manifest.version)
            assertTrue(upgradedMgr.recordFor("zai")!!.canRollback)

            // 5. Crash-loop watchdog: 1st start keeps v2.0.0; 2nd consecutive failed start rolls back to v1.0.0
            assertTrue(upgradedMgr.evaluateBootWatchdog().isEmpty())
            assertEquals("2.0.0", upgradedMgr.recordFor("zai")!!.manifest.version)

            val rolledBackIds = upgradedMgr.evaluateBootWatchdog()
            assertEquals(listOf("zai"), rolledBackIds)
            assertEquals("1.0.0", upgradedMgr.recordFor("zai")!!.manifest.version)
            assertTrue(upgradedMgr.consumeAutoRollbackNotice()?.contains("zai") == true)

            // 6. Install v1.1.0, confirm healthy boot, then manual rollback restores v1.0.0
            val tbxV11 = buildTestNativeTbx(id = "zai", name = "Zai 助手", version = "1.1.0", minHostApi = 1, dexPayload = "dex-v11")
            val sigV11 = buildSignedManifestJson(kp, id = "zai", tag = "1.1.0", bytes = tbxV11, minHostApi = 1)
            upgradedMgr.installTbxBytes(tbxV11, sigV11).getOrThrow()
            assertEquals("1.1.0", upgradedMgr.recordFor("zai")!!.manifest.version)
            upgradedMgr.confirmBootSuccess()
            assertTrue(upgradedMgr.evaluateBootWatchdog().isEmpty())
            assertEquals("1.1.0", upgradedMgr.recordFor("zai")!!.manifest.version)

            val manualRollback = upgradedMgr.rollback("zai").getOrThrow()
            assertEquals("1.0.0", manualRollback.manifest.version)

            // 7. Local unsigned .tbx side-load still verifies dexSha256 and sets read-only + signed=false
            val localTbx = buildTestNativeTbx(
                id = "ledger",
                name = "记账本",
                version = "0.5.0",
                minHostApi = 1,
                dexPayload = "local-dex",
                githubRepo = "",
            )
            val localRec = upgradedMgr.installTbxBytes(
                tbxBytes = localTbx,
                signedManifestJson = null,
                source = NativePluginMeta.SOURCE_LOCAL,
                requireSignature = false,
            ).getOrThrow()
            assertEquals("0.5.0", localRec.manifest.version)
            assertFalse(localRec.meta.signed)
            assertFalse(localRec.tbxFile.canWrite())

            // 8. Uninstall removes plugin and writes tombstone; re-installing clears tombstone
            upgradedMgr.uninstall("zai").getOrThrow()
            assertNull(upgradedMgr.recordFor("zai"))
            assertTrue("zai" in upgradedMgr.readUninstalledIds())

            // resolveTargets distinguishes installed local plugin vs uninstalled official catalog plugin
            val targets = NativePluginUpdater.resolveTargets(
                installedRecords = upgradedMgr.records.value,
                loadedPlugins = emptyList(),
                registryEntries = NativePluginUpdater.DEFAULT_OFFICIAL_PLUGINS,
            )
            val ledgerTarget = targets.first { it.id == "ledger" }
            assertTrue(ledgerTarget.isInstalled)
            assertTrue(ledgerTarget.canUninstall)
            assertFalse(ledgerTarget.isSigned)
            assertEquals("", ledgerTarget.githubRepo)

            val zaiTarget = targets.first { it.id == "zai" }
            assertFalse(zaiTarget.isInstalled)
            assertFalse(zaiTarget.canUninstall)
            assertEquals("", zaiTarget.installedVersion)

            // Re-installing clears the tombstone
            upgradedMgr.installTbxBytes(tbxV1, sigV1, expectedId = "zai", expectedVersion = "1.0.0").getOrThrow()
            assertFalse("zai" in upgradedMgr.readUninstalledIds())
            assertEquals("1.0.0", upgradedMgr.recordFor("zai")!!.manifest.version)
        } finally {
            tempDir.walkBottomUp().forEach {
                it.setWritable(true)
                it.delete()
            }
        }
    }

    @Test
    fun `dynamic web plugin exposes manifest actions onto action bus and validates manifest action ids`() = runTest {
        val tempDir = Files.createTempDirectory("toolbox_dyn_actions_test").toFile()
        try {
            val mgr = DynamicPluginManager(
                baseDir = tempDir,
                pluginFactory = { record ->
                    DynamicWebPlugin(record) { actionId, argsJson ->
                        PluginActionResult(
                            ok = true,
                            summary = "ran:$actionId",
                            payloadJson = argsJson,
                        )
                    }
                },
            )

            // 1. Valid manifest with declared actions & expanded icon
            val zip = buildZipBytes(
                mapOf(
                    "manifest.json" to """
                        {
                          "id": "ledger",
                          "name": "轻记账",
                          "version": "1.0.0",
                          "entry": "index.html",
                          "icon": "wallet",
                          "actions": [
                            {
                              "id": "ledger_add_expense",
                              "title": "记一笔支出",
                              "description": "记录金额与分类",
                              "paramsSchemaJson": "{\"type\":\"object\",\"properties\":{\"amount\":{\"type\":\"number\"}}}"
                            }
                          ]
                        }
                    """.trimIndent(),
                    "index.html" to "<!doctype html><html><body>ledger</body></html>",
                ),
            )
            mgr.installFromZipBytes(zipBytes = zip, signedManifestJson = null, requireSignature = false).getOrThrow()

            val bus = DefaultPluginActionBus(
                appProvider = { null },
                pluginsProvider = { mgr.plugins.value },
                isPluginEnabled = { true },
            )
            val specs = bus.listEnabledActions()
            assertEquals(listOf("ledger_add_expense"), specs.map { it.id })
            assertEquals("ledger", specs.first().pluginId)

            val result = bus.execute("ledger_add_expense", """{"amount":42}""")
            assertTrue(result.ok)
            assertEquals("ran:ledger_add_expense", result.summary)
            assertEquals("""{"amount":42}""", result.payloadJson)

            // 2. Reject invalid / duplicate action IDs in manifest
            val badActionZip = buildZipBytes(
                mapOf(
                    "manifest.json" to """
                        {
                          "id": "badact",
                          "name": "Bad",
                          "version": "1.0.0",
                          "entry": "index.html",
                          "actions": [
                            {"id": "dup_act", "title": "A"},
                            {"id": "dup_act", "title": "B"}
                          ]
                        }
                    """.trimIndent(),
                    "index.html" to "<h1>hi</h1>",
                ),
            )
            assertTrue(
                mgr.installFromZipBytes(zipBytes = badActionZip, signedManifestJson = null, requireSignature = false).isFailure,
            )
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private fun generateEcKeyPair(): KeyPair {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"))
        return kpg.generateKeyPair()
    }

    private fun buildSignedManifestJson(
        keyPair: KeyPair,
        id: String,
        tag: String,
        bytes: ByteArray,
        minHostApi: Int = 1,
    ): String {
        val payload = JsonObject(
            mapOf(
                "id" to JsonPrimitive(id),
                "tag" to JsonPrimitive(tag),
                "sha256" to JsonPrimitive(SignedBundleVerifier.sha256Hex(bytes)),
                "size" to JsonPrimitive(bytes.size.toLong()),
                "minHostApi" to JsonPrimitive(minHostApi),
                "issuedAt" to JsonPrimitive("2026-11-30T00:00:00Z"),
            ),
        ).toString()
        val sig = SignedBundleVerifier.signPayload(payload, keyPair.private)
        return JsonObject(
            mapOf(
                "payload" to JsonPrimitive(payload),
                "signature" to JsonPrimitive(sig),
            ),
        ).toString()
    }

    private fun buildTestNativeTbx(
        id: String,
        name: String,
        version: String,
        minHostApi: Int = 1,
        dexPayload: String = "fake-dex-bytes",
        assetEntries: Map<String, String> = emptyMap(),
        githubRepo: String = "haaharden/toolbox-plugin-$id",
    ): ByteArray {
        val dexBytes = dexPayload.toByteArray(Charsets.UTF_8)
        val dexSha = SignedBundleVerifier.sha256Hex(dexBytes)
        val pluginJson = """{"id":"$id","name":"$name","version":"$version","entryClass":"com.example.TestPlugin","minHostApi":$minHostApi,"githubRepo":"$githubRepo","dexSha256":"$dexSha"}"""
        val entries = linkedMapOf(
            "plugin.json" to pluginJson,
            "classes.dex" to dexPayload,
        )
        entries.putAll(assetEntries)
        return buildZipBytes(entries)
    }

    private fun buildTestPluginZip(id: String, name: String, version: String): ByteArray = buildZipBytes(
        mapOf(
            "manifest.json" to """{"id":"$id","name":"$name","shortLabel":"番茄","version":"$version","entry":"index.html"}""",
            "index.html" to "<!doctype html><html><body><h1>$name $version</h1></body></html>",
        ),
    )

    private fun buildZipBytes(entries: Map<String, String>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            entries.forEach { (path, content) ->
                zos.putNextEntry(ZipEntry(path))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
        return baos.toByteArray()
    }

    private fun findProjectRoot(): File {
        var dir = File(System.getProperty("user.dir") ?: ".").canonicalFile
        repeat(4) {
            if (File(dir, "settings.gradle.kts").exists()) return dir
            dir = dir.parentFile ?: return dir
        }
        return dir
    }
}

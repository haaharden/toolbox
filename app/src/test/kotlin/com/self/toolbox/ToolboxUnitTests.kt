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
    fun `ServiceLoader auto-discovers Zai and Todo plugins in deterministic order`() {
        val discovered = ServiceLoader.load(ToolboxPlugin::class.java)
            .toList()
            .sortedWith(compareBy<ToolboxPlugin> { it.order }.thenBy { it.id })
        val ids = discovered.map { it.id }
        assertEquals(listOf("zai", "todo"), ids)
        assertEquals(listOf("Zai", "待办"), discovered.map { it.shortLabel })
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
    ): String {
        val payload = JsonObject(
            mapOf(
                "id" to JsonPrimitive(id),
                "tag" to JsonPrimitive(tag),
                "sha256" to JsonPrimitive(SignedBundleVerifier.sha256Hex(bytes)),
                "size" to JsonPrimitive(bytes.size.toLong()),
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

package com.self.toolbox

import androidx.activity.ComponentActivity
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.self.toolbox.pluginapi.PluginAction
import com.self.toolbox.pluginapi.PluginActionResult
import com.self.toolbox.pluginapi.ToolboxHostContext
import com.self.toolbox.pluginapi.ToolboxPlugin
import com.self.toolbox.pluginapi.ToolboxStartDestination
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import okhttp3.Protocol
import java.io.File
import java.net.ProtocolException
import java.net.SocketTimeoutException

class ToolboxUnitTests {

    @Test
    fun `updater uses HTTP 1_1 and retries transient failures once`() = runTest {
        assertEquals(listOf(Protocol.HTTP_1_1), ToolboxUpdater.client.protocols)
        assertTrue(ToolboxUpdater.client.retryOnConnectionFailure)
        assertEquals(15_000, ToolboxUpdater.client.connectTimeoutMillis)
        assertEquals(35_000, ToolboxUpdater.client.readTimeoutMillis)
        var attempts = 0
        val result = ToolboxUpdater.retryNetwork {
            if (++attempts == 1) throw SocketTimeoutException("read timed out")
            "success"
        }
        assertEquals("success", result)
        assertEquals(2, attempts)

        attempts = 0
        val error = runCatching {
            ToolboxUpdater.retryNetwork {
                attempts++
                throw ProtocolException("Required SETTINGS preface not received\nextra detail")
            }
        }.exceptionOrNull()!!
        assertEquals(2, attempts)
        assertEquals("网络连接失败，请检查网络或代理设置（Required SETTINGS preface not received）", error.message)
        assertTrue(error.cause is ProtocolException)
    }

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

    @Test fun removedPluginFallsBackWithoutEnablingDisabledPlugins() {
        val old = decodeToolboxSettings("""{"lastPluginId":"gkd","fixedStartPluginId":"gkd","disabledPluginIds":["todo","reader","zai"]}""").first
        for (mode in listOf(ToolboxStartDestination.LAST_PLUGIN, ToolboxStartDestination.FIXED_PLUGIN)) {
            val settings = old.copy(startDestination = mode)
            assertEquals(ResolvedRoute.Hub, ToolboxRouter.resolveInitialRoute(settings, emptyList(), "gkd"))
            assertEquals(ResolvedRoute.Plugin("reader"), ToolboxRouter.resolveInitialRoute(settings.copy(disabledPluginIds = emptySet()), listOf("reader")))
        }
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
    fun `legacy settings migrate only the former default update source`() {
        val (migrated, didMigrate) = decodeToolboxSettings(
            """{"githubUpdateRepo":"haaharden/toolbox","dynamicPluginRegistryUrl":"legacy","lastPluginId":"todo","disabledPluginIds":["zai"]}""",
        )
        assertTrue(didMigrate)
        assertEquals("haaharden/toolbox-mobile", migrated.githubUpdateRepo)
        assertEquals("todo", migrated.lastPluginId)
        assertFalse(migrated.isPluginEnabled("zai"))

        val (custom, didMigrateCustom) = decodeToolboxSettings("""{"githubUpdateRepo":"example/toolbox"}""")
        assertFalse(didMigrateCustom)
        assertEquals("example/toolbox", custom.githubUpdateRepo)
        assertEquals("haaharden/toolbox-mobile", decodeToolboxSettings("{}").first.githubUpdateRepo)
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
    fun `ServiceLoader discovers all built-in plugins in deterministic order`() {
        val discovered = discoverBuiltInPlugins(javaClass.classLoader!!)
        val ids = discovered.map { it.id }
        assertEquals(listOf("zai", "todo", "reader"), ids)
        assertEquals(listOf("Zai", "待办", "阅读"), discovered.map { it.shortLabel })
        assertTrue(discovered.all { !it.isActivated })
        assertEquals(listOf("1.0.2", "1.3.2", "1.0.0"), discovered.map { it.versionName })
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

    private fun findProjectRoot(): File {
        var dir = File(System.getProperty("user.dir") ?: ".").canonicalFile
        repeat(4) {
            if (File(dir, "settings.gradle.kts").exists()) return dir
            dir = dir.parentFile ?: return dir
        }
        return dir
    }
}

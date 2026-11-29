package com.self.toolbox

import com.self.toolbox.pluginapi.ToolboxStartDestination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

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
        assertTrue(ToolboxUpdater.isRemoteVersionNewer("1.0.0", "1.0.1"))
        assertTrue(ToolboxUpdater.isRemoteVersionNewer("1.0.0", "v1.1.0"))
        assertTrue(ToolboxUpdater.isRemoteVersionNewer("1.9.0", "1.10.0"))
        assertFalse(ToolboxUpdater.isRemoteVersionNewer("1.0.0", "1.0.0"))
        assertFalse(ToolboxUpdater.isRemoteVersionNewer("1.2.0", "1.1.9"))
    }

    @Test
    fun `plugins are strictly decoupled from each other and from app host`() {
        val projectRoot = findProjectRoot()
        val zaiSrc = File(projectRoot, "plugin-zai/src/main/kotlin")
        val todoSrc = File(projectRoot, "plugin-todo/src/main/kotlin")
        assertTrue("plugin-zai source root exists", zaiSrc.isDirectory)
        assertTrue("plugin-todo source root exists", todoSrc.isDirectory)

        zaiSrc.walkTopDown().filter { it.extension == "kt" }.forEach { file ->
            val text = file.readText()
            assertFalse("${file.name} must not import plugin-todo", text.contains("import com.self.phonetodo"))
            assertFalse("${file.name} must not import ToolboxActivity", text.contains("import com.self.toolbox.ToolboxActivity"))
            assertFalse("${file.name} must not import ToolboxApplication", text.contains("import com.self.toolbox.ToolboxApplication"))
        }

        todoSrc.walkTopDown().filter { it.extension == "kt" }.forEach { file ->
            val text = file.readText()
            assertFalse("${file.name} must not import plugin-zai", text.contains("import com.self.zai"))
            assertFalse("${file.name} must not import ToolboxActivity", text.contains("import com.self.toolbox.ToolboxActivity"))
            assertFalse("${file.name} must not import ToolboxApplication", text.contains("import com.self.toolbox.ToolboxApplication"))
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

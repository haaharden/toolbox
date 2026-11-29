package com.self.toolbox

import android.app.Application
import com.self.toolbox.pluginapi.PluginActionBus
import com.self.toolbox.pluginapi.PluginStorageSandbox
import com.self.toolbox.pluginapi.ToolboxHostApp
import com.self.toolbox.pluginapi.ToolboxPlugin
import com.self.toolbox.pluginapi.ToolboxServiceRegistry
import java.util.ServiceLoader
import java.util.concurrent.ConcurrentHashMap

/**
 * Pure zero-coupling Toolbox Application shell.
 *
 * Notice what is NOT here:
 * - ZERO imports of any concrete plugin (`:plugin-zai`, `:plugin-todo`, etc.)
 * - ZERO plugin-specific interface delegations
 * - ZERO eager heavy initialization (each plugin registers lazy service providers in < 0.1 ms)
 *
 * Plugins are auto-discovered via `ServiceLoader<ToolboxPlugin>` (`META-INF/services`).
 */
class ToolboxApplication : Application(), ToolboxHostApp {

    lateinit var settingsStore: ToolboxSettingsStore
        private set

    lateinit var plugins: List<ToolboxPlugin>
        private set

    private val sandboxes = ConcurrentHashMap<String, PluginStorageSandbox>()

    override val services: ToolboxServiceRegistry by lazy {
        DefaultToolboxServiceRegistry(
            isPluginEnabled = { pluginId -> settingsStore.settings.value.isPluginEnabled(pluginId) },
        )
    }

    override val actionBus: PluginActionBus by lazy {
        DefaultPluginActionBus(
            appProvider = { this },
            pluginsProvider = { plugins },
            isPluginEnabled = { pluginId -> settingsStore.settings.value.isPluginEnabled(pluginId) },
        )
    }

    override fun onCreate() {
        super.onCreate()
        settingsStore = ToolboxSettingsStore(this)
        plugins = discoverPlugins()

        val settings = settingsStore.settings.value
        plugins.forEach { plugin ->
            if (settings.isPluginEnabled(plugin.id)) {
                // Lightweight lazy registration only — heavy runtimes boot on first use!
                plugin.onRegisterServices(this, services)
            }
        }
        DynamicShortcutSync.publish(this, enabledPlugins())
    }

    private fun discoverPlugins(): List<ToolboxPlugin> =
        ServiceLoader.load(ToolboxPlugin::class.java, classLoader)
            .toList()
            .distinctBy { it.id }
            .sortedWith(compareBy<ToolboxPlugin> { it.order }.thenBy { it.id })

    fun enabledPlugins(): List<ToolboxPlugin> {
        val settings = settingsStore.settings.value
        return plugins.filter { settings.isPluginEnabled(it.id) }
    }

    fun findPlugin(pluginId: String): ToolboxPlugin? = plugins.firstOrNull { it.id == pluginId }

    fun setPluginEnabled(pluginId: String, enabled: Boolean) {
        val plugin = findPlugin(pluginId) ?: return
        settingsStore.update { cur ->
            val nextDisabled = if (enabled) cur.disabledPluginIds - pluginId else cur.disabledPluginIds + pluginId
            cur.copy(disabledPluginIds = nextDisabled)
        }
        plugin.onEnabledChanged(this, enabled, services)
        DynamicShortcutSync.publish(this, enabledPlugins())
    }

    override fun storageFor(pluginId: String): PluginStorageSandbox =
        sandboxes.getOrPut(pluginId) { DefaultPluginStorageSandbox(this, pluginId) }
}

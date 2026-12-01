package com.self.toolbox

import android.app.Application
import com.self.toolbox.pluginapi.PluginActionBus
import com.self.toolbox.pluginapi.PluginStorageSandbox
import com.self.toolbox.pluginapi.ToolboxHostApp
import com.self.toolbox.pluginapi.ToolboxPlugin
import com.self.toolbox.pluginapi.ToolboxServiceRegistry
import com.self.toolbox.shellcomponents.ToolboxShellComponents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.ServiceLoader
import java.util.concurrent.ConcurrentHashMap

/**
 * Pure zero-coupling Toolbox Application shell.
 *
 * Notice what is NOT here:
 * - ZERO imports of any concrete plugin (`zai`, `todo`, etc.)
 * - ZERO plugin-specific interface delegations
 * - ZERO eager heavy initialization (each plugin registers lazy service providers in < 0.1 ms)
 *
 * Plugin loading order:
 * 1. Native `.tbx` DEX plugins managed by [NativePluginManager] (seeded from Release APK baseline
 *    assets and updated independently from each plugin's GitHub Release).
 * 2. Static `ServiceLoader<ToolboxPlugin>` fallback (active in Debug builds for fast iteration).
 * 3. Dynamic WebView mini-app plugins loaded live from [DynamicPluginManager].
 */
class ToolboxApplication : Application(), ToolboxHostApp {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    lateinit var settingsStore: ToolboxSettingsStore
        private set

    lateinit var nativePluginManager: NativePluginManager
        private set

    lateinit var dynamicPluginManager: DynamicPluginManager
        private set

    private var nativePlugins: List<ToolboxPlugin> = emptyList()

    private val _pluginsFlow = MutableStateFlow<List<ToolboxPlugin>>(emptyList())
    val pluginsFlow: StateFlow<List<ToolboxPlugin>> = _pluginsFlow.asStateFlow()

    val plugins: List<ToolboxPlugin>
        get() = _pluginsFlow.value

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
        if (ToolboxRestartActivity.isRestartHelperProcess()) {
            return
        }
        settingsStore = ToolboxSettingsStore(this)
        ToolboxShellComponents.init(this, services)

        // 1. Native `.tbx` DEX plugin runtime: promote staged updates -> watchdog -> seed baselines -> load
        nativePluginManager = NativePluginManager(File(filesDir, "native_plugins"))
        nativePluginManager.applyStagedUpdatesIfAny()
        nativePluginManager.evaluateBootWatchdog()
        nativePluginManager.seedBaselinesIfNeeded(this)
        val loadedTbxPlugins = nativePluginManager.loadAllNativePlugins(this, classLoader)

        // 2. Static Debug fallback (empty in Release builds; overridden by `.tbx` if both exist)
        val staticPlugins = discoverStaticPlugins()
        nativePlugins = mergeNativePlugins(loadedTbxPlugins, staticPlugins)

        // 3. Dynamic WebView mini-app plugins
        dynamicPluginManager = DynamicPluginManager(File(filesDir, "dynamic_plugins"))

        rebuildPluginList(dynamicPluginManager.plugins.value)

        val settings = settingsStore.settings.value
        nativePlugins.forEach { plugin ->
            if (settings.isPluginEnabled(plugin.id)) {
                // Lightweight lazy registration only — heavy runtimes boot on first use!
                plugin.onRegisterServices(this, services)
            }
        }
        DynamicShortcutSync.publish(this, enabledPlugins())

        appScope.launch {
            dynamicPluginManager.plugins.collect { dynamicList ->
                rebuildPluginList(dynamicList)
                DynamicShortcutSync.publish(this@ToolboxApplication, enabledPlugins())
            }
        }
    }

    private fun discoverStaticPlugins(): List<ToolboxPlugin> =
        ServiceLoader.load(ToolboxPlugin::class.java, classLoader)
            .toList()
            .distinctBy { it.id }
            .sortedWith(compareBy<ToolboxPlugin> { it.order }.thenBy { it.id })

    private fun mergeNativePlugins(
        dynamicNative: List<ToolboxPlugin>,
        staticFallback: List<ToolboxPlugin>,
    ): List<ToolboxPlugin> {
        val byId = linkedMapOf<String, ToolboxPlugin>()
        dynamicNative.forEach { byId[it.id] = it }
        staticFallback.forEach { if (it.id !in byId) byId[it.id] = it }
        return byId.values.sortedWith(compareBy<ToolboxPlugin> { it.order }.thenBy { it.id })
    }

    private fun rebuildPluginList(dynamicList: List<ToolboxPlugin>) {
        val nativeIds = nativePlugins.map { it.id }.toSet()
        val filteredDynamic = dynamicList.filter { it.id !in nativeIds }
        _pluginsFlow.value = (nativePlugins + filteredDynamic)
            .sortedWith(compareBy<ToolboxPlugin> { it.order }.thenBy { it.id })
    }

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

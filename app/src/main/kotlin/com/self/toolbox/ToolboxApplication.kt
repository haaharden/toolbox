package com.self.toolbox

import android.app.Application
import com.self.phonetodo.TodoPlugin
import com.self.phonetodo.model.PhoneTodoRuntimeHost
import com.self.phonetodo.model.Todo
import com.self.phonetodo.model.UsageOverview
import com.self.toolbox.pluginapi.ToolboxPlugin
import com.self.zai.ZaiPlugin
import com.self.zai.di.AppContainer
import com.self.zai.di.ZaiContainerProvider
import com.self.zai.model.AgentStopHandler

/**
 * Unified Toolbox Application shell.
 *
 * Adding a new decoupled plugin in the future requires ONLY:
 * 1. Creating a `:plugin-xxx` Gradle module implementing `ToolboxPlugin`
 * 2. Adding one line to `plugins` below.
 */
class ToolboxApplication :
    Application(),
    ZaiContainerProvider,
    AgentStopHandler,
    PhoneTodoRuntimeHost {

    lateinit var settingsStore: ToolboxSettingsStore
        private set

    val zaiPlugin: ZaiPlugin = ZaiPlugin()
    val todoPlugin: TodoPlugin = TodoPlugin()

    /** Ordered plugin registry — single source of truth for Hub, Switcher, and Settings. */
    val plugins: List<ToolboxPlugin> = listOf(
        zaiPlugin,
        todoPlugin,
    )

    override fun onCreate() {
        super.onCreate()
        settingsStore = ToolboxSettingsStore(this)
        val settings = settingsStore.settings.value
        plugins.forEach { plugin ->
            if (settings.isPluginEnabled(plugin.id)) {
                plugin.onApplicationCreate(this)
            }
        }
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
        plugin.onEnabledChanged(this, enabled)
    }

    // --- ZaiContainerProvider & AgentStopHandler delegation ---

    override val container: AppContainer
        get() {
            zaiPlugin.ensureInitialized(this)
            return zaiPlugin.container
        }

    override fun stopActiveRun() {
        zaiPlugin.stopActiveRun()
    }

    // --- PhoneTodoRuntimeHost delegation ---

    private fun readyTodo(): TodoPlugin {
        todoPlugin.ensureInitialized(this)
        return todoPlugin
    }

    override fun findActiveTodo(todoId: String): Todo? = readyTodo().findActiveTodo(todoId)
    override fun toggleTodoDone(todoId: String) = readyTodo().toggleTodoDone(todoId)
    override fun snoozeReminder(todoId: String, minutes: Long) = readyTodo().snoozeReminder(todoId, minutes)
    override fun advanceReminderAfterFired(todoId: String, firedAt: Long) =
        readyTodo().advanceReminderAfterFired(todoId, firedAt)

    override fun syncReminders(fireMissed: Boolean) = readyTodo().syncReminders(fireMissed)
    override fun isKeepAliveServiceEnabled(): Boolean = readyTodo().isKeepAliveServiceEnabled()
    override fun onScreenOff() = readyTodo().onScreenOff()
    override fun onPhoneUnlocked(nowMs: Long) = readyTodo().onPhoneUnlocked(nowMs)
    override fun ensureUsageActiveIfInteractive(interactiveAndUnlocked: Boolean) =
        readyTodo().ensureUsageActiveIfInteractive(interactiveAndUnlocked)

    override fun onPeriodicTick() = readyTodo().onPeriodicTick()
    override fun refreshUsageOverview(nowMs: Long): UsageOverview = readyTodo().refreshUsageOverview(nowMs)
    override fun activePendingTodos(): List<Todo> = readyTodo().activePendingTodos()
}

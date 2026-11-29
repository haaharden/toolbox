package com.self.toolbox.pluginapi

import android.app.Application
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import kotlinx.coroutines.flow.StateFlow

enum class ToolboxThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
    AMOLED,
}

enum class ToolboxStartDestination {
    LAST_PLUGIN,
    HUB,
    FIXED_PLUGIN,
}

/**
 * Live 1-line status shown on the Toolbox Hub card and in the Quick-Switcher drawer.
 */
data class PluginSummary(
    val statusText: String,
    val badgeCount: Int = 0,
    val hasAlertDot: Boolean = false,
)

/**
 * Host capabilities exposed to every decoupled plugin.
 * Plugins depend ONLY on `:core-plugin-api` and never import `:app` or sibling plugins.
 */
interface ToolboxHostContext {
    val application: Application
    val themeMode: StateFlow<ToolboxThemeMode>
    val appVersionName: String
    val appVersionCode: Int

    /** Opens the minimalist plugin quick-switcher sheet. */
    fun openPluginSwitcher()

    /** Returns to the Toolbox Hub screen. */
    fun openHub()

    /** Switches directly to another enabled plugin by ID. */
    fun openPlugin(pluginId: String)

    /** Opens global Toolbox settings (plugin manager, theme, launch mode, unified updater). */
    fun openToolboxSettings()

    /** Displays a short user toast. */
    fun showToast(message: String)
}

/**
 * Standard contract for any decoupled Toolbox plugin (:plugin-zai, :plugin-todo, :plugin-xxx).
 */
interface ToolboxPlugin {
    val id: String
    val displayName: String
    val subtitle: String
    val icon: ImageVector
    val accentColor: Color
    val defaultEnabled: Boolean get() = true

    /** Called once during Application.onCreate if enabled. */
    fun onApplicationCreate(app: Application) {}

    /** Called when user toggles this plugin ON/OFF in Toolbox Plugin Manager. */
    fun onEnabledChanged(app: Application, enabled: Boolean) {}

    /**
     * Called during host Activity.onCreate (before STARTED) so plugins can register
     * ActivityResultContracts cleanly.
     */
    fun onActivityCreate(activity: ComponentActivity, savedInstanceStateMissing: Boolean) {}

    fun onActivityResume(activity: ComponentActivity) {}

    fun onActivityPause(activity: ComponentActivity) {}

    fun onActivityDestroy(activity: ComponentActivity) {}

    /**
     * Inspects an incoming Intent (notification tap, widget tap, share sheet, shortcut).
     * Returns true if this plugin handles the Intent and should become active.
     */
    fun handleIntent(intent: Intent): Boolean = false

    /** Composable 1-line summary for Toolbox Hub & Quick-Switcher. */
    @Composable
    fun rememberSummary(): PluginSummary = PluginSummary(statusText = subtitle)

    /** Full-screen UI for this plugin when active. */
    @Composable
    fun Content(host: ToolboxHostContext, activity: ComponentActivity)
}

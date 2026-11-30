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
 * Live 1-line status shown on the Toolbox Hub card and in the Quick-Switcher sheet.
 */
data class PluginSummary(
    val statusText: String,
    val badgeCount: Int = 0,
    val hasAlertDot: Boolean = false,
)

/**
 * Host capabilities exposed to every decoupled plugin.
 * Plugins depend ONLY on `:core-plugin-api` (+ optionally `:core-ui`) and never import `:app` or sibling plugins.
 */
interface ToolboxHostContext {
    val application: Application
    val themeMode: StateFlow<ToolboxThemeMode>
    val appVersionName: String
    val appVersionCode: Int
    val services: ToolboxServiceRegistry
    val actionBus: PluginActionBus

    /** Returns an isolated storage sandbox scoped to [pluginId]. */
    fun storageFor(pluginId: String): PluginStorageSandbox

    /** Opens the minimalist plugin quick-switcher sheet. */
    fun openPluginSwitcher()

    /** Returns to the Toolbox Hub screen. */
    fun openHub()

    /** Switches directly to another enabled plugin by ID. */
    fun openPlugin(pluginId: String)

    /** Opens global Toolbox settings (plugin manager, theme, launch mode). */
    fun openToolboxSettings()

    /** Opens the unified Update Center (host APK, plugin hot-updates, and dynamic plugins). */
    fun openUpdateCenter() {}

    /** Displays a short user toast. */
    fun showToast(message: String)
}

/**
 * Standard contract for any decoupled Toolbox plugin (`:plugin-zai`, `:plugin-todo`, dynamic plugins).
 *
 * Built-in plugins are auto-discovered by `:app` via `ServiceLoader` (`META-INF/services/com.self.toolbox.pluginapi.ToolboxPlugin`)
 * and lazily activated on first use — zero host code changes needed to add new plugins.
 */
interface ToolboxPlugin {
    val id: String
    val displayName: String
    val subtitle: String
    val icon: ImageVector
    val accentColor: Color

    /** Short 2-4 char label shown inside the compact left vertical rail. */
    val shortLabel: String get() = displayName.take(4)

    /** True for dynamically installed web/mini-app plugins that update independently of the APK. */
    val isDynamic: Boolean get() = false

    /** Independent version string (primarily used by dynamic plugins; empty for built-in plugins). */
    val versionName: String get() = ""

    /** Minimum host SDK API level required by this plugin. */
    val minHostApi: Int get() = ToolboxSdkVersion.HOST_API_LEVEL

    /** Display order in Rail / Plugin Manager (lower appears earlier). */
    val order: Int get() = 100
    val defaultEnabled: Boolean get() = true

    /** Dynamic launcher shortcuts published automatically while this plugin is enabled. */
    val shortcuts: List<PluginShortcut> get() = emptyList()

    /** Cross-plugin actions exposed onto [PluginActionBus] (auto-discovered by AI / automations). */
    val actions: List<PluginAction> get() = emptyList()

    /** Independently hot-updatable components exposed into Toolbox's unified Update Center. */
    val updatableUnits: List<PluginUpdatableUnit> get() = emptyList()

    /** True once [onActivate] has completed. */
    val isActivated: Boolean get() = false

    /**
     * Lightweight registration hook called during `Application.onCreate` for enabled plugins.
     * Should ONLY register lazy service providers into [registry] (avoid heavy I/O or WebView init).
     */
    fun onRegisterServices(app: Application, registry: ToolboxServiceRegistry) {}

    /**
     * Heavy runtime activation called LAZILY on first open, first intent match,
     * first [PluginAction] execution, or first lazy service lookup. Must be idempotent.
     */
    fun onActivate(app: Application) {}

    /** Called when the user toggles this plugin ON/OFF in Toolbox Plugin Manager. */
    fun onEnabledChanged(app: Application, enabled: Boolean, registry: ToolboxServiceRegistry) {}

    /**
     * Called when the host Activity creates/resumes/pauses/destroys.
     * Note: [onActivityResume] and [onActivityPause] are only delivered to active/activated plugins
     * so unopened plugins stay completely asleep.
     */
    fun onActivityResume(activity: ComponentActivity) {}
    fun onActivityPause(activity: ComponentActivity) {}
    fun onActivityDestroy(activity: ComponentActivity) {}

    /**
     * Inspects an incoming Intent (notification tap, widget tap, share sheet, dynamic shortcut).
     * Returns true if this plugin claims the Intent and should become active.
     */
    fun handleIntent(app: Application, intent: Intent): Boolean = false

    /** Composable 1-line summary for Toolbox Hub & Quick-Switcher. Safe to call before activation! */
    @Composable
    fun rememberSummary(): PluginSummary = PluginSummary(statusText = subtitle)

    /** Full-screen UI for this plugin when active. */
    @Composable
    fun Content(host: ToolboxHostContext, activity: ComponentActivity)
}

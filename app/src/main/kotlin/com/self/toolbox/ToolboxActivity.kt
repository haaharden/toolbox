package com.self.toolbox

import android.app.Application
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import com.self.toolbox.coreui.ToolboxTheme
import com.self.toolbox.coreui.isToolboxDarkTheme
import com.self.toolbox.pluginapi.PluginActionBus
import com.self.toolbox.pluginapi.PluginStorageSandbox
import com.self.toolbox.pluginapi.ToolboxHostContext
import com.self.toolbox.pluginapi.ToolboxServiceRegistry
import com.self.toolbox.pluginapi.ToolboxThemeMode
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.StateFlow

class ToolboxActivity : ComponentActivity() {

    private var currentRoute by mutableStateOf<ResolvedRoute>(ResolvedRoute.Hub)
    private var showVerticalRail by mutableStateOf(false)
    private var showToolboxSettings by mutableStateOf(false)
    private var showUpdateCenter by mutableStateOf(false)

    private val toolboxApp: ToolboxApplication
        get() = application as ToolboxApplication

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val app = toolboxApp
        val claimedId = dispatchIntentToPlugins(intent)
        val enabledIds = app.enabledPlugins().map { it.id }
        val resolved = ToolboxRouter.resolveInitialRoute(
            settings = app.settingsStore.settings.value,
            enabledPluginIds = enabledIds,
            claimedPluginId = claimedId,
        )
        currentRoute = resolved
        if (resolved is ResolvedRoute.Plugin) {
            app.settingsStore.recordLastPlugin(resolved.pluginId)
        }

        val hostContext = object : ToolboxHostContext {
            override val application: Application = app
            override val themeMode: StateFlow<ToolboxThemeMode> = app.settingsStore.themeMode
            override val appVersionName: String = BuildConfig.VERSION_NAME
            override val appVersionCode: Int = BuildConfig.VERSION_CODE
            override val services: ToolboxServiceRegistry = app.services
            override val actionBus: PluginActionBus = app.actionBus

            override fun storageFor(pluginId: String): PluginStorageSandbox = app.storageFor(pluginId)

            override fun openPluginSwitcher() {
                showVerticalRail = true
            }

            override fun openHub() {
                showVerticalRail = false
                showToolboxSettings = false
                showUpdateCenter = false
                currentRoute = ResolvedRoute.Hub
            }

            override fun openPlugin(pluginId: String) {
                if (!app.settingsStore.settings.value.isPluginEnabled(pluginId)) return
                showVerticalRail = false
                showToolboxSettings = false
                showUpdateCenter = false
                currentRoute = ResolvedRoute.Plugin(pluginId)
                app.settingsStore.recordLastPlugin(pluginId)
            }

            override fun openToolboxSettings() {
                showVerticalRail = false
                showUpdateCenter = false
                showToolboxSettings = true
            }

            override fun openUpdateCenter() {
                showVerticalRail = false
                showToolboxSettings = false
                showUpdateCenter = true
            }

            override fun showToast(message: String) {
                Toast.makeText(this@ToolboxActivity, message, Toast.LENGTH_SHORT).show()
            }
        }

        setContent {
            ToolboxAppHost(
                app = app,
                activity = this,
                host = hostContext,
                route = currentRoute,
                showRail = showVerticalRail,
                showSettings = showToolboxSettings,
                showUpdateCenter = showUpdateCenter,
                onDismissRail = { showVerticalRail = false },
                onDismissSettings = { showToolboxSettings = false },
                onDismissUpdateCenter = { showUpdateCenter = false },
                onSelectPlugin = { pluginId -> hostContext.openPlugin(pluginId) },
                onOpenHub = { hostContext.openHub() },
                onOpenSettings = { hostContext.openToolboxSettings() },
                onOpenUpdateCenter = { hostContext.openUpdateCenter() },
            )
        }
    }

    override fun onResume() {
        super.onResume()
        toolboxApp.enabledPlugins().forEach { plugin ->
            if (plugin.isActivated) {
                plugin.onActivityResume(this)
            }
        }
    }

    override fun onPause() {
        super.onPause()
        toolboxApp.enabledPlugins().forEach { plugin ->
            if (plugin.isActivated) {
                plugin.onActivityPause(this)
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        toolboxApp.plugins.forEach { plugin ->
            if (plugin.isActivated) {
                plugin.onActivityDestroy(this)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val claimedId = dispatchIntentToPlugins(intent)
        if (claimedId != null && toolboxApp.settingsStore.settings.value.isPluginEnabled(claimedId)) {
            showVerticalRail = false
            showToolboxSettings = false
            showUpdateCenter = false
            currentRoute = ResolvedRoute.Plugin(claimedId)
            toolboxApp.settingsStore.recordLastPlugin(claimedId)
        }
    }

    private fun dispatchIntentToPlugins(intent: Intent?): String? {
        if (intent == null) return null
        val app = toolboxApp
        for (plugin in app.enabledPlugins()) {
            if (plugin.handleIntent(app, intent)) {
                return plugin.id
            }
        }
        return null
    }
}

@Composable
private fun ToolboxAppHost(
    app: ToolboxApplication,
    activity: ComponentActivity,
    host: ToolboxHostContext,
    route: ResolvedRoute,
    showRail: Boolean,
    showSettings: Boolean,
    showUpdateCenter: Boolean,
    onDismissRail: () -> Unit,
    onDismissSettings: () -> Unit,
    onDismissUpdateCenter: () -> Unit,
    onSelectPlugin: (String) -> Unit,
    onOpenHub: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenUpdateCenter: () -> Unit,
) {
    val settings by app.settingsStore.settings.collectAsState()
    val allPlugins by app.pluginsFlow.collectAsState()
    val nativeRecords by app.nativePluginManager.records.collectAsState()
    val enabledPlugins = remember(allPlugins, settings.disabledPluginIds) {
        allPlugins.filter { settings.isPluginEnabled(it.id) }
    }
    var latestHostRelease by remember { mutableStateOf<ToolboxReleaseInfo?>(null) }
    var nativePluginUpdates by remember { mutableStateOf<Map<String, NativePluginUpdateInfo>>(emptyMap()) }
    var officialNativeRegistry by remember { mutableStateOf(NativePluginUpdater.DEFAULT_OFFICIAL_PLUGINS) }
    var hasComponentUpdate by remember { mutableStateOf(false) }
    val hasAnyUpdate = (latestHostRelease?.isNewer == true) ||
        nativePluginUpdates.values.any { it.isNewer && it.installedVersion.isNotBlank() } ||
        hasComponentUpdate

    // Confirm healthy first-frame render for the 2-boot crash-loop watchdog
    LaunchedEffect(Unit) {
        app.nativePluginManager.confirmBootSuccess()
        app.nativePluginManager.consumeAutoRollbackNotice()?.let { notice ->
            host.showToast(notice)
        }
    }

    // Centralized concurrent startup check across Host APK + native `.tbx` plugins
    LaunchedEffect(settings.githubUpdateRepo) {
        val repo = settings.githubUpdateRepo.trim()
        if (repo.isNotBlank()) {
            coroutineScope {
                val hostDeferred = async { ToolboxUpdater.checkLatestRelease(repo) }
                val registryDeferred = async {
                    NativePluginUpdater.fetchOfficialRegistry(repo)
                        .getOrDefault(NativePluginUpdater.DEFAULT_OFFICIAL_PLUGINS)
                }
                hostDeferred.await().onSuccess { latestHostRelease = it }
                val entries = registryDeferred.await()
                officialNativeRegistry = entries
                val targets = NativePluginUpdater.resolveTargets(
                    installedRecords = nativeRecords,
                    loadedPlugins = allPlugins,
                    registryEntries = entries,
                )
                val results = NativePluginUpdater.checkAllNativePlugins(targets)
                val okMap = buildMap<String, NativePluginUpdateInfo> {
                    results.forEach { (id, res) -> res.getOrNull()?.let { put(id, it) } }
                }
                if (okMap.isNotEmpty()) {
                    nativePluginUpdates = nativePluginUpdates + okMap
                }
            }
        }
    }

    // If current plugin was disabled or uninstalled, switch cleanly to another enabled plugin or Hub
    LaunchedEffect(route, enabledPlugins) {
        if (route is ResolvedRoute.Plugin && enabledPlugins.none { it.id == route.pluginId }) {
            val fallback = enabledPlugins.firstOrNull()
            if (fallback != null) {
                onSelectPlugin(fallback.id)
            } else {
                onOpenHub()
            }
        }
    }

    val isDark = isToolboxDarkTheme(settings.themeMode)
    SideEffect {
        val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        controller.isAppearanceLightStatusBars = !isDark
        controller.isAppearanceLightNavigationBars = !isDark
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = route,
            transitionSpec = {
                fadeIn(tween(170)) togetherWith fadeOut(tween(130))
            },
            label = "toolboxRoute",
        ) { target ->
            val activePlugin = (target as? ResolvedRoute.Plugin)
                ?.let { r -> enabledPlugins.firstOrNull { it.id == r.pluginId } }

            if (activePlugin != null) {
                activePlugin.Content(host = host, activity = activity)
            } else {
                ToolboxTheme(themeMode = settings.themeMode) {
                    ToolboxHubScreen(
                        enabledPlugins = enabledPlugins,
                        hasAnyUpdate = hasAnyUpdate,
                        onOpenPlugin = onSelectPlugin,
                        onOpenUpdateCenter = onOpenUpdateCenter,
                        onOpenSettings = onOpenSettings,
                    )
                }
            }
        }

        ToolboxTheme(themeMode = settings.themeMode) {
            PluginVerticalRail(
                visible = showRail,
                enabledPlugins = enabledPlugins,
                activePluginId = (route as? ResolvedRoute.Plugin)?.pluginId,
                hasAnyUpdate = hasAnyUpdate,
                onDismiss = onDismissRail,
                onSelectPlugin = onSelectPlugin,
                onOpenUpdateCenter = onOpenUpdateCenter,
                onOpenSettings = onOpenSettings,
            )

            AnimatedVisibility(
                visible = showSettings,
                enter = slideInHorizontally(tween(210)) { it } + fadeIn(tween(150)),
                exit = slideOutHorizontally(tween(170)) { it } + fadeOut(tween(130)),
                modifier = Modifier.fillMaxSize(),
            ) {
                ToolboxSettingsScreen(
                    settings = settings,
                    allPlugins = allPlugins,
                    hasAnyUpdate = hasAnyUpdate,
                    onTogglePlugin = { id, enabled -> app.setPluginEnabled(id, enabled) },
                    onUpdateSettings = { app.settingsStore.update(it) },
                    onOpenUpdateCenter = onOpenUpdateCenter,
                    onBack = onDismissSettings,
                )
            }

            AnimatedVisibility(
                visible = showUpdateCenter,
                enter = slideInHorizontally(tween(210)) { it } + fadeIn(tween(150)),
                exit = slideOutHorizontally(tween(170)) { it } + fadeOut(tween(130)),
                modifier = Modifier.fillMaxSize(),
            ) {
                ToolboxUpdateCenterScreen(
                    app = app,
                    settings = settings,
                    allPlugins = allPlugins,
                    latestHostRelease = latestHostRelease,
                    nativePluginUpdates = nativePluginUpdates,
                    officialNativeRegistry = officialNativeRegistry,
                    onHostReleaseChecked = { latestHostRelease = it },
                    onNativePluginUpdatesChanged = { nativePluginUpdates = it },
                    onOfficialNativeRegistryChanged = { officialNativeRegistry = it },
                    onComponentUpdateStatusChanged = { hasComponentUpdate = it },
                    onUpdateSettings = { app.settingsStore.update(it) },
                    onOpenPlugin = onSelectPlugin,
                    onToast = { host.showToast(it) },
                    onBack = onDismissUpdateCenter,
                )
            }
        }
    }
}

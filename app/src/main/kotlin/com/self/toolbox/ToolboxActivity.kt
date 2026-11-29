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
import kotlinx.coroutines.flow.StateFlow

class ToolboxActivity : ComponentActivity() {

    private var currentRoute by mutableStateOf<ResolvedRoute>(ResolvedRoute.Hub)
    private var showSwitcherSheet by mutableStateOf(false)
    private var showToolboxSettings by mutableStateOf(false)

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
                showSwitcherSheet = true
            }

            override fun openHub() {
                showSwitcherSheet = false
                showToolboxSettings = false
                currentRoute = ResolvedRoute.Hub
            }

            override fun openPlugin(pluginId: String) {
                if (!app.settingsStore.settings.value.isPluginEnabled(pluginId)) return
                showSwitcherSheet = false
                showToolboxSettings = false
                currentRoute = ResolvedRoute.Plugin(pluginId)
                app.settingsStore.recordLastPlugin(pluginId)
            }

            override fun openToolboxSettings() {
                showSwitcherSheet = false
                showToolboxSettings = true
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
                showSwitcher = showSwitcherSheet,
                showSettings = showToolboxSettings,
                onDismissSwitcher = { showSwitcherSheet = false },
                onDismissSettings = { showToolboxSettings = false },
                onSelectPlugin = { pluginId -> hostContext.openPlugin(pluginId) },
                onOpenHub = { hostContext.openHub() },
                onOpenSettings = { hostContext.openToolboxSettings() },
            )
        }
    }

    override fun onResume() {
        super.onResume()
        // Only resume already-activated plugins — unopened plugins stay asleep!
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
            showSwitcherSheet = false
            showToolboxSettings = false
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
    showSwitcher: Boolean,
    showSettings: Boolean,
    onDismissSwitcher: () -> Unit,
    onDismissSettings: () -> Unit,
    onSelectPlugin: (String) -> Unit,
    onOpenHub: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val settings by app.settingsStore.settings.collectAsState()
    val enabledPlugins = remember(settings.disabledPluginIds) {
        app.plugins.filter { settings.isPluginEnabled(it.id) }
    }
    var latestRelease by remember { mutableStateOf<ToolboxReleaseInfo?>(null) }

    LaunchedEffect(settings.githubUpdateRepo) {
        if (settings.githubUpdateRepo.isNotBlank()) {
            ToolboxUpdater.checkLatestRelease(settings.githubUpdateRepo).onSuccess {
                latestRelease = it
            }
        }
    }

    LaunchedEffect(route, settings.disabledPluginIds) {
        if (route is ResolvedRoute.Plugin && !settings.isPluginEnabled(route.pluginId)) {
            onOpenHub()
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
                fadeIn(tween(180)) togetherWith fadeOut(tween(140))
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
                        hasToolboxUpdate = latestRelease?.isNewer == true,
                        onOpenPlugin = onSelectPlugin,
                        onOpenSettings = onOpenSettings,
                    )
                }
            }
        }

        ToolboxTheme(themeMode = settings.themeMode) {
            PluginSwitcherSheet(
                visible = showSwitcher,
                enabledPlugins = enabledPlugins,
                activePluginId = (route as? ResolvedRoute.Plugin)?.pluginId,
                hasToolboxUpdate = latestRelease?.isNewer == true,
                onDismiss = onDismissSwitcher,
                onSelectPlugin = onSelectPlugin,
                onOpenHub = onOpenHub,
                onOpenSettings = onOpenSettings,
            )

            AnimatedVisibility(
                visible = showSettings,
                enter = slideInHorizontally(tween(220)) { it } + fadeIn(tween(160)),
                exit = slideOutHorizontally(tween(180)) { it } + fadeOut(tween(140)),
                modifier = Modifier.fillMaxSize(),
            ) {
                ToolboxSettingsScreen(
                    settings = settings,
                    allPlugins = app.plugins,
                    latestRelease = latestRelease,
                    onReleaseChecked = { latestRelease = it },
                    onTogglePlugin = { id, enabled -> app.setPluginEnabled(id, enabled) },
                    onUpdateSettings = { app.settingsStore.update(it) },
                    onToast = { host.showToast(it) },
                    onBack = onDismissSettings,
                )
            }
        }
    }
}

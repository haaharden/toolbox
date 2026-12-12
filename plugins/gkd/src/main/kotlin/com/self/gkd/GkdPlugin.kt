package com.self.gkd

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import com.self.gkd.data.GkdRepository
import com.self.gkd.model.GkdSubscriptionMeta
import com.self.gkd.runtime.GkdRuleEngine
import com.self.gkd.ui.GkdScreens
import com.self.toolbox.coreui.ToolboxTheme
import com.self.toolbox.pluginapi.HostAccessibilityBridge
import com.self.toolbox.pluginapi.PluginAction
import com.self.toolbox.pluginapi.PluginShortcut
import com.self.toolbox.pluginapi.PluginSummary
import com.self.toolbox.pluginapi.ToolboxHostContext
import com.self.toolbox.pluginapi.ToolboxPlugin
import com.self.toolbox.pluginapi.ToolboxServiceRegistry
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class GkdPlugin : ToolboxPlugin {
    override fun cloudScopes(app: Application, storage: com.self.toolbox.pluginapi.PluginStorageSandbox): List<com.self.toolbox.pluginapi.CloudScope> =
        listOf(com.self.gkd.data.RulesCloud(repository) { engine.stop() })
    override val id: String = PLUGIN_ID
    override val displayName: String = "跳广告"
    override val shortLabel: String = "去广告"
    override val subtitle: String = "自动跳过有明确关闭按钮的广告"
    override val icon = Icons.Rounded.Bolt
    override val accentColor: Color = Color(0xFFA45C17)
    override val versionName: String = BuildConfig.PLUGIN_VERSION
    override val order: Int = 30
    override val shortcuts: List<PluginShortcut> = listOf(
        PluginShortcut(
            id = "open_gkd_home",
            shortLabel = "跳广告",
            longLabel = "跳广告",
            extras = mapOf("toolbox_plugin" to PLUGIN_ID),
        ),
    )
    override val actions: List<PluginAction> by lazy { createGkdPluginActions(this) }
    override val isActivated: Boolean get() = activatedFlag

    private data class Runtime(val repository: GkdRepository, val engine: GkdRuleEngine)

    private val runtime = MutableStateFlow<Runtime?>(null)
    private val openHome = MutableStateFlow(false)
    private val pluginScope = CoroutineScope(SupervisorJob())
    private val enableGeneration = AtomicLong(0L)
    private val startupMutex = Mutex()
    private val refreshMutex = Mutex()
    private val activeRefreshJobs = mutableSetOf<Job>()
    private var startupJob: Job? = null
    private var autoUpdateJob: Job? = null

    @Volatile
    private var lastAutoUpdateFailureMs = 0L

    @Volatile
    private var enabledFlag = false

    @Volatile
    private var activatedFlag = false

    internal val repository: GkdRepository get() = checkNotNull(runtime.value).repository
    internal val engine: GkdRuleEngine get() = checkNotNull(runtime.value).engine

    @Synchronized
    override fun onRegisterServices(app: Application, registry: ToolboxServiceRegistry) {
        runCatching {
            val generation = enableGeneration.incrementAndGet()
            enabledFlag = true
            startLoading(initialize(app), generation)
        }.onFailure { Log.w(id, "Unable to register GKD services", it) }
    }

    @Synchronized
    override fun onActivate(app: Application) {
        val currentRuntime = initialize(app)
        activatedFlag = true
        if (!currentRuntime.repository.isLoaded.value && startupJob?.isActive != true) {
            startLoading(currentRuntime, enableGeneration.get())
        }
    }

    @Synchronized
    override fun onEnabledChanged(app: Application, enabled: Boolean, registry: ToolboxServiceRegistry) {
        val generation = enableGeneration.incrementAndGet()
        enabledFlag = enabled
        if (enabled) {
            runCatching { startLoading(initialize(app), generation) }
                .onFailure { Log.w(id, "Unable to enable GKD services", it) }
        } else {
            startupJob?.cancel()
            autoUpdateJob?.cancel()
            activeRefreshJobs.toList().forEach { it.cancel() }
            val currentRuntime = runtime.value
            runCatching {
                try {
                    currentRuntime?.repository?.cancelActiveNetworkCalls()
                } finally {
                    try {
                        currentRuntime?.engine?.stop()
                    } finally {
                        HostAccessibilityBridge.unregisterOwnedBy(id)
                    }
                }
            }.onFailure { Log.w(id, "Unable to stop GKD services", it) }
        }
    }

    override fun onActivityResume(activity: ComponentActivity) {
        scheduleAutoUpdate()
    }

    override fun handleIntent(app: Application, intent: Intent): Boolean {
        if (intent.getStringExtra("toolbox_plugin") != PLUGIN_ID) return false
        onActivate(app)
        openHome.value = true
        return true
    }

    private fun initialize(app: Application): Runtime {
        runtime.value?.let { return it }
        val repository = GkdRepository(app, deferLoad = true)
        repository.cloudEdited = { (app as? com.self.toolbox.pluginapi.CloudOwner)?.cloud?.edited() }
        return Runtime(repository, GkdRuleEngine(app, repository)).also { runtime.value = it }
    }

    private fun startLoading(currentRuntime: Runtime, generation: Long) {
        startupJob?.cancel()
        startupJob = pluginScope.launch(Dispatchers.IO) {
            runGkdOperation {
                startupMutex.withLock {
                    val (repository, engine) = currentRuntime
                    repository.ensureLoaded()
                    synchronized(this@GkdPlugin) {
                        if (enableGeneration.get() == generation && enabledFlag && repository.isLoaded.value) {
                            if (repository.settings.value.enabled) engine.start()
                            scheduleAutoUpdate()
                        }
                    }
                }
            }.onFailure { Log.w(id, "Unable to start GKD services", it) }
        }
    }

    internal fun setAdSkippingEnabled(enabled: Boolean) {
        repository.setEnabled(enabled).getOrThrow()
        synchronized(this) {
            if (enabledFlag && repository.settings.value.enabled) engine.start() else engine.stop()
        }
    }

    internal fun disableRule(subscriptionId: Long, appId: String?, groupKey: Int, isGlobal: Boolean): Boolean {
        if ((!isGlobal && appId == null) || appId?.isBlank() == true) return false
        val subscription = repository.subscriptions.value[subscriptionId] ?: return false
        val groups = if (isGlobal) subscription.globalGroups else {
            subscription.apps.firstOrNull { it.id == appId }?.groups.orEmpty()
        }
        if (groups.none { it.key == groupKey }) return false
        if (isGlobal && appId != null) {
            repository.setGlobalGroupEnabledForApp(subscriptionId, groupKey, appId, false).getOrThrow()
        } else {
            repository.setGroupEnabled(subscriptionId, appId, groupKey, false).getOrThrow()
        }
        return true
    }

    internal suspend fun refreshSubscriptions(): Result<String> = refresh { refreshAllRemoteSubscriptions() }

    private suspend fun refreshSubscription(subId: Long): Result<GkdSubscriptionMeta> =
        refresh { refreshSubscriptionById(subId) }

    private suspend fun <T> refresh(operation: suspend GkdRepository.() -> Result<T>): Result<T> =
        withContext(Dispatchers.IO) {
            val job = currentCoroutineContext().job
            synchronized(this@GkdPlugin) {
                if (!enabledFlag) {
                    return@withContext Result.failure(IllegalStateException("跳广告插件已停用"))
                }
                activeRefreshJobs.add(job)
            }
            try {
                runGkdOperation {
                    refreshMutex.withLock {
                        repository.ensureLoaded()
                        check(repository.isLoaded.value) { repository.loadError.value ?: "无法加载跳广告数据" }
                        ensureActive()
                        repository.operation().getOrThrow()
                    }
                }
            } finally {
                synchronized(this@GkdPlugin) { activeRefreshJobs.remove(job) }
            }
        }

    @Synchronized
    private fun scheduleAutoUpdate() {
        val repository = runtime.value?.repository ?: return
        if (!enabledFlag || autoUpdateJob?.isActive == true || !isAutoUpdateDue(repository)) return
        autoUpdateJob = pluginScope.launch(Dispatchers.IO) {
            runGkdOperation {
                refreshMutex.withLock {
                    if (!enabledFlag || !isAutoUpdateDue(repository)) return@withLock
                    ensureActive()
                    val summary = repository.refreshAllRemoteSubscriptionsDetailed().getOrThrow()
                    ensureActive()
                    if (summary.failedCount > 0) {
                        lastAutoUpdateFailureMs = SystemClock.elapsedRealtime()
                        return@withLock
                    }
                    repository.updateSettings { it.copy(lastAutoUpdateMs = System.currentTimeMillis()) }.getOrThrow()
                    lastAutoUpdateFailureMs = 0L
                }
            }.onFailure {
                if (isActive) lastAutoUpdateFailureMs = SystemClock.elapsedRealtime()
            }
        }
    }

    private fun isAutoUpdateDue(repository: GkdRepository): Boolean {
        if (!repository.isLoaded.value) return false
        val lastFailureMs = lastAutoUpdateFailureMs
        if (lastFailureMs != 0L && SystemClock.elapsedRealtime() - lastFailureMs < AUTO_UPDATE_RETRY_MS) return false
        val settings = repository.settings.value
        return !settings.reviewRestoredRules && settings.autoUpdateSubscriptions &&
            System.currentTimeMillis() - settings.lastAutoUpdateMs >= AUTO_UPDATE_INTERVAL_MS &&
            repository.subscriptionMetas.value.any { !it.isBuiltIn && !it.url.isNullOrBlank() }
    }

    @Composable
    override fun rememberSummary(): PluginSummary {
        val currentRuntime = runtime.collectAsState().value ?: return PluginSummary(statusText = subtitle)
        val repository = currentRuntime.repository
        val loaded by repository.isLoaded.collectAsState()
        val settings by repository.settings.collectAsState()
        val connected by HostAccessibilityBridge.isConnected.collectAsState()
        val engineStatus by currentRuntime.engine.status.collectAsState()
        if (!loaded) return PluginSummary(statusText = subtitle)
        val status = when {
            settings.reviewRestoredRules -> "规则已恢复，请核对后再开启"
            !settings.enabled -> "自动跳过已暂停"
            !connected -> "请开启 Zai 手机操控"
            engineStatus.compiledRuleCount == 0 -> "尚未启用规则"
            engineStatus.running -> "自动跳过已开启"
            else -> "正在准备"
        }
        return PluginSummary(
            statusText = status,
            hasAlertDot = settings.enabled && !connected,
        )
    }

    @Composable
    override fun Content(host: ToolboxHostContext, activity: ComponentActivity) {
        if (!isActivated) onActivate(activity.application)
        val repository = repository
        val hostTheme by host.themeMode.collectAsState()
        val requested by openHome.collectAsState()
        ToolboxTheme(themeMode = hostTheme) {
            GkdScreens(
                repository = repository,
                engine = engine,
                homeRequested = requested,
                onHomeHandled = { openHome.value = false },
                onOpenSwitcher = host::openPluginSwitcher,
                message = host::showToast,
                setEnabled = { enabled ->
                    repository.launchMutation(pluginScope, host::showToast, "无法更改跳广告开关") {
                        setAdSkippingEnabled(enabled)
                        null
                    }
                },
                openAccessibility = {
                    try {
                        activity.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    } catch (_: ActivityNotFoundException) {
                        host.showToast("请在系统设置中搜索无障碍服务")
                    }
                },
                refreshAll = ::refreshSubscriptions,
                refreshOne = ::refreshSubscription,
            )
        }
    }

    private companion object {
        const val PLUGIN_ID = "gkd"
        const val AUTO_UPDATE_INTERVAL_MS = 24 * 60 * 60 * 1000L
        const val AUTO_UPDATE_RETRY_MS = 30 * 60 * 1000L
    }
}

internal inline fun <T> runGkdOperation(block: () -> T): Result<T> =
    runCatching(block).onFailure { if (it is CancellationException) throw it }

internal fun GkdRepository.launchMutation(
    scope: CoroutineScope,
    onMessage: (String) -> Unit,
    failureMessage: String,
    mutation: () -> String?,
) {
    scope.launch(Dispatchers.IO) {
        val message = runGkdOperation {
            ensureLoaded()
            check(isLoaded.value) { loadError.value ?: "无法加载跳广告数据" }
            ensureActive()
            mutation()
        }.getOrElse { it.message ?: failureMessage }
        if (message != null) withContext(Dispatchers.Main) { onMessage(message) }
    }
}
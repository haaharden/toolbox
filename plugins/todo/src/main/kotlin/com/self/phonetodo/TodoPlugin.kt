package com.self.phonetodo

import android.Manifest
import android.app.Application
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.UnfoldLess
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.self.phonetodo.data.JournalRepository
import com.self.phonetodo.data.RewardRepository
import com.self.phonetodo.data.SettingsRepository
import com.self.phonetodo.data.ThoughtRepository
import com.self.phonetodo.data.TodoRepository
import com.self.phonetodo.data.UsageRepository
import com.self.phonetodo.domain.PlannerEngine
import com.self.phonetodo.domain.editedField
import com.self.phonetodo.domain.ReminderCalculator
import com.self.phonetodo.model.JournalEntry
import com.self.phonetodo.model.PhoneTodoComponentNames
import com.self.phonetodo.model.PhoneTodoRuntimeHost
import com.self.phonetodo.model.Plan
import com.self.phonetodo.model.PlanScope
import com.self.phonetodo.model.PlanStatus
import com.self.phonetodo.model.RewardItem
import com.self.phonetodo.model.RewardTriggerKind
import com.self.phonetodo.model.ThemeMode
import com.self.phonetodo.model.Thought
import com.self.phonetodo.model.Todo
import com.self.phonetodo.model.UsageOverview
import com.self.phonetodo.overlay.UnlockBannerController
import com.self.phonetodo.permission.XiaomiPermissionHelper
import com.self.phonetodo.reminder.NotificationHelper
import com.self.phonetodo.reminder.ReminderBroadcastDelegate
import com.self.phonetodo.reminder.ReminderIntentConstants
import com.self.phonetodo.reminder.ReminderScheduler
import com.self.phonetodo.reminder.StrongAlertActivityDelegate
import com.self.phonetodo.service.TodoBackgroundServiceController
import com.self.phonetodo.service.TodoBootBroadcastDelegate
import com.self.phonetodo.sync.GithubSyncManager
import com.self.phonetodo.ui.components.EditorDraftFlushRegistry
import com.self.phonetodo.ui.components.LocalEditorDraftFlushRegistry
import com.self.phonetodo.ui.components.TodoHaptics
import com.self.phonetodo.ui.components.TodoMotion
import com.self.phonetodo.ui.components.applePress
import com.self.phonetodo.ui.importer.ImportScreen
import com.self.phonetodo.ui.journal.JournalEditorSheet
import com.self.phonetodo.ui.plan.PlanEditorSheet
import com.self.phonetodo.ui.plan.PlanScreen
import com.self.phonetodo.ui.reward.RewardItemEditorSheet
import com.self.phonetodo.ui.reward.RewardLedgerScreen
import com.self.phonetodo.ui.reward.RewardRulesScreen
import com.self.phonetodo.ui.reward.RewardScreen
import com.self.phonetodo.ui.settings.SettingsActions
import com.self.phonetodo.ui.settings.SettingsScreen
import com.self.phonetodo.ui.settings.SettingsUiState
import com.self.phonetodo.ui.stats.StatsScreen
import com.self.phonetodo.ui.theme.PhoneToDoTheme
import com.self.phonetodo.ui.theme.studioColors
import com.self.phonetodo.ui.thought.ThoughtEditorSheet
import com.self.phonetodo.ui.thought.ThoughtJournalHubScreen
import com.self.phonetodo.ui.todo.HabitManagerScreen
import com.self.phonetodo.ui.todo.QuickPlanDialog
import com.self.phonetodo.ui.todo.TodoEditorSheet
import com.self.phonetodo.ui.todo.TodoScreen
import com.self.phonetodo.widget.TodoWidgetDataProvider
import com.self.toolbox.coreui.ToolboxSettingsButton
import com.self.toolbox.coreui.ToolboxSwitcherButton
import com.self.toolbox.pluginapi.HostComponentBridge
import com.self.toolbox.pluginapi.PluginAction
import com.self.toolbox.pluginapi.PluginActivityDelegate
import com.self.toolbox.pluginapi.PluginShortcut
import com.self.toolbox.pluginapi.PluginSummary
import com.self.toolbox.pluginapi.TodoBackgroundServiceDelegate
import com.self.toolbox.pluginapi.TodoBootBroadcastHandler
import com.self.toolbox.pluginapi.TodoReminderBroadcastHandler
import com.self.toolbox.pluginapi.TodoStrongAlertDelegateFactory
import com.self.toolbox.pluginapi.TodoWidgetSnapshotProvider
import com.self.toolbox.pluginapi.ToolboxHostContext
import com.self.toolbox.pluginapi.ToolboxPlugin
import com.self.toolbox.pluginapi.ToolboxServiceRegistry
import com.self.toolbox.pluginapi.ToolboxThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId

private enum class MainTab { TODOS, PLANS, THOUGHTS, REWARDS }
private enum class OverlayPage { NONE, STATS, IMPORT, SETTINGS, HABITS, REWARD_RULES, REWARD_LEDGER }

private data class ActionBannerState(
    val id: Long,
    val message: String,
    val actionLabel: String = "撤销",
    val onAction: () -> Unit,
)

/**
 * Fully self-contained, lazily-activated Toolbox plugin for decoupled Todos (Today/All),
 * Personal Plans (Goals/Projects), Habits, Memos with tidy reminders, Usage Rhythm,
 * GitHub sync & Glance widget.
 *
 * Discovered automatically via `META-INF/services/com.self.toolbox.pluginapi.ToolboxPlugin`.
 */
class TodoPlugin : ToolboxPlugin, PhoneTodoRuntimeHost {

    override val id: String = PLUGIN_ID
    override val displayName: String = "待办与规划"
    override val shortLabel: String = "待办"
    override val subtitle: String = "待办、规划、思考日记与积分"
    override val icon = Icons.Rounded.CheckCircleOutline
    override val accentColor: Color = Color(0xFF227854)
    override val versionName: String = BuildConfig.PLUGIN_VERSION
    override val order: Int = 20

    override val shortcuts: List<PluginShortcut> = listOf(
        PluginShortcut(
            id = "open_todo_today",
            shortLabel = "今日待办",
            longLabel = "查看今日待办与习惯",
            extras = mapOf(
                "toolbox_plugin" to PLUGIN_ID,
                PhoneTodoComponentNames.EXTRA_OPEN_TAB to "today",
            ),
        ),
        PluginShortcut(
            id = "open_todo_plans",
            shortLabel = "我的规划",
            longLabel = "查看个人规划与进度",
            extras = mapOf(
                "toolbox_plugin" to PLUGIN_ID,
                PhoneTodoComponentNames.EXTRA_OPEN_TAB to "plans",
            ),
        ),
        PluginShortcut(
            id = "open_todo_thoughts",
            shortLabel = "我的思考",
            longLabel = "查看与记录主题思考",
            extras = mapOf(
                "toolbox_plugin" to PLUGIN_ID,
                PhoneTodoComponentNames.EXTRA_OPEN_TAB to "thoughts",
            ),
        ),
        PluginShortcut(
            id = "open_todo_journals",
            shortLabel = "我的日记",
            longLabel = "写日记与阶段复盘",
            extras = mapOf(
                "toolbox_plugin" to PLUGIN_ID,
                PhoneTodoComponentNames.EXTRA_OPEN_TAB to "journals",
            ),
        ),
        PluginShortcut(
            id = "open_todo_rewards",
            shortLabel = "我的积分",
            longLabel = "查看积分、快捷加分与兑换",
            extras = mapOf(
                "toolbox_plugin" to PLUGIN_ID,
                PhoneTodoComponentNames.EXTRA_OPEN_TAB to "rewards",
            ),
        ),
    )

    override val actions: List<PluginAction> by lazy { createTodoPluginActions(this) }

    private val pluginScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    private var appRef: Application? = null

    @Volatile
    private var activatedFlag: Boolean = false

    @Volatile
    private var enabledFlag: Boolean = true

    override val isActivated: Boolean
        get() = activatedFlag

    lateinit var settingsRepository: SettingsRepository
        private set
    lateinit var todoRepository: TodoRepository
        private set
    lateinit var rewardRepository: RewardRepository
        private set
    lateinit var thoughtRepository: ThoughtRepository
        private set
    lateinit var journalRepository: JournalRepository
        private set
    lateinit var usageRepository: UsageRepository
        private set
    lateinit var reminderScheduler: ReminderScheduler
        private set
    lateinit var unlockBannerController: UnlockBannerController
        private set
    lateinit var githubSyncManager: GithubSyncManager
        private set

    private var syncDebounceJob: Job? = null
    private var reminderSyncJob: Job? = null

    private var hasOverlayPermState by mutableStateOf(false)
    private var requestedTabState by mutableStateOf<MainTab?>(null)
    private var requestedThoughtSubPageState by mutableStateOf<Int?>(null)
    private var requestedOpenStatsState by mutableStateOf(false)
    private var requestedTodoIdState by mutableStateOf<String?>(null)
    private var resumeTickState by mutableIntStateOf(0)

    internal fun requireTodoRepository(): TodoRepository {
        val app = appRef ?: error("TodoPlugin has no Application bound")
        onActivate(app)
        return todoRepository
    }

    internal fun requireRewardRepository(): RewardRepository {
        val app = appRef ?: error("TodoPlugin has no Application bound")
        onActivate(app)
        return rewardRepository
    }

    internal fun requireThoughtRepository(): ThoughtRepository {
        val app = appRef ?: error("TodoPlugin has no Application bound")
        onActivate(app)
        return thoughtRepository
    }

    internal fun requireJournalRepository(): JournalRepository {
        val app = appRef ?: error("TodoPlugin has no Application bound")
        onActivate(app)
        return journalRepository
    }

    internal fun requireUsageRepository(): UsageRepository {
        val app = appRef ?: error("TodoPlugin has no Application bound")
        onActivate(app)
        return usageRepository
    }

    internal fun requireSettingsRepository(): SettingsRepository {
        val app = appRef ?: error("TodoPlugin has no Application bound")
        onActivate(app)
        return settingsRepository
    }

    override fun onRegisterServices(app: Application, registry: ToolboxServiceRegistry) {
        appRef = app
        enabledFlag = true
        // Zero-cost lazy registration: host system component stubs activate Todo ONLY when triggered
        registry.registerLazy(PhoneTodoRuntimeHost::class.java, id) {
            onActivate(app)
            this
        }
        registry.registerLazy(TodoReminderBroadcastHandler::class.java, id) {
            onActivate(app)
            ReminderBroadcastDelegate()
        }
        registry.registerLazy(TodoBootBroadcastHandler::class.java, id) {
            onActivate(app)
            TodoBootBroadcastDelegate()
        }
        registry.registerLazy(TodoStrongAlertDelegateFactory::class.java, id) {
            onActivate(app)
            object : TodoStrongAlertDelegateFactory {
                override fun create(): PluginActivityDelegate = StrongAlertActivityDelegate()
            }
        }
        registry.registerLazy(TodoBackgroundServiceDelegate::class.java, id) {
            onActivate(app)
            TodoBackgroundServiceController()
        }
        registry.registerLazy(TodoWidgetSnapshotProvider::class.java, id) {
            TodoWidgetDataProvider {
                onActivate(app)
                this
            }
        }
    }

    @Synchronized
    override fun onActivate(app: Application) {
        appRef = app
        if (activatedFlag) return
        NotificationHelper.ensureChannels(app)

        settingsRepository = SettingsRepository(app)
        todoRepository = TodoRepository(app)
        rewardRepository = RewardRepository(app)
        thoughtRepository = ThoughtRepository(app)
        journalRepository = JournalRepository(app)
        usageRepository = UsageRepository(app)
        reminderScheduler = ReminderScheduler(app, todoRepository)
        unlockBannerController = UnlockBannerController(
            context = app,
            usageRepository = usageRepository,
            settingsRepository = settingsRepository,
        )
        githubSyncManager = GithubSyncManager(
            todoRepository = todoRepository,
            settingsRepository = settingsRepository,
            rewardRepository = rewardRepository,
            thoughtRepository = thoughtRepository,
            journalRepository = journalRepository,
        )

        todoRepository.onDataMutated = { data, triggerSync ->
            reminderScheduler.syncAll(data, fireMissed = false)
            refreshWidgetAsync()
            if (triggerSync && settingsRepository.settings.value.githubSyncEnabled) {
                scheduleDebouncedSync()
            }
        }
        rewardRepository.onDataMutated = { _, triggerSync ->
            if (triggerSync && settingsRepository.settings.value.githubSyncEnabled) {
                scheduleDebouncedSync()
            }
        }
        thoughtRepository.onDataMutated = { _, triggerSync ->
            if (triggerSync && settingsRepository.settings.value.githubSyncEnabled) {
                scheduleDebouncedSync()
            }
        }
        journalRepository.onDataMutated = { _, triggerSync ->
            if (triggerSync && settingsRepository.settings.value.githubSyncEnabled) {
                scheduleDebouncedSync()
            }
        }


        usageRepository.refresh()
        activatedFlag = true
        syncIfStale(minIntervalMs = 0L)
        settleYesterdayPhoneRewards(force = false)
    }

    override fun onEnabledChanged(app: Application, enabled: Boolean, registry: ToolboxServiceRegistry) {
        appRef = app
        enabledFlag = enabled
        if (enabled) {
            onRegisterServices(app, registry)
            onActivate(app)
            reminderScheduler.syncAll(fireMissed = false)
            if (settingsRepository.settings.value.keepAliveServiceEnabled) {
                HostComponentBridge.getOrNull()?.startTodoService(app)
            }
        } else {
            registry.unregisterOwnedBy(id)
            HostComponentBridge.getOrNull()?.stopTodoService(app)
        }
    }

    override fun onActivityResume(activity: ComponentActivity) {
        if (!activatedFlag || !enabledFlag) return
        hasOverlayPermState = XiaomiPermissionHelper.hasOverlayPermission(activity)
        resumeTickState++
        usageRepository.refresh()
        syncIfStale(minIntervalMs = 10_000L)
        settleYesterdayPhoneRewards(force = false)
        ensureMonitorServiceRunning(activity)
    }

    private fun ensureMonitorServiceRunning(activity: ComponentActivity) {
        if (!activatedFlag || !enabledFlag) return
        if (settingsRepository.settings.value.keepAliveServiceEnabled) {
            HostComponentBridge.getOrNull()?.startTodoService(activity)
        }
    }

    override fun handleIntent(app: Application, intent: Intent): Boolean {
        var matched = false
        val tabExtra = intent.getStringExtra(PhoneTodoComponentNames.EXTRA_OPEN_TAB)
            ?: intent.getStringExtra(LEGACY_EXTRA_OPEN_TAB)
        when (tabExtra) {
            "stats" -> {
                requestedOpenStatsState = true
                matched = true
            }
            "plans" -> {
                requestedTabState = MainTab.PLANS
                matched = true
            }
            "thoughts" -> {
                requestedTabState = MainTab.THOUGHTS
                requestedThoughtSubPageState = 0
                matched = true
            }
            "journals", "diary" -> {
                requestedTabState = MainTab.THOUGHTS
                requestedThoughtSubPageState = 1
                matched = true
            }
            "rewards", "memos" -> {
                requestedTabState = MainTab.REWARDS
                matched = true
            }
            "today", "todos" -> {
                requestedTabState = MainTab.TODOS
                matched = true
            }
        }
        val todoId = intent.getStringExtra(PhoneTodoComponentNames.EXTRA_TODO_ID)
            ?: intent.getStringExtra(LEGACY_EXTRA_TODO_ID)
            ?: intent.getStringExtra(ReminderIntentConstants.EXTRA_TODO_ID)
        if (!todoId.isNullOrBlank()) {
            requestedTodoIdState = todoId
            matched = true
        }
        if (intent.getStringExtra("toolbox_plugin") == id) {
            matched = true
        }
        if (matched) {
            onActivate(app)
        }
        return matched
    }

    // --- PhoneTodoRuntimeHost delegation ---

    override fun findActiveTodo(todoId: String): Todo? =
        if (activatedFlag) todoRepository.data.value.activeTodos().firstOrNull { it.id == todoId } else null

    override fun toggleTodoDone(todoId: String) {
        if (!activatedFlag) return
        val res = todoRepository.toggleTodoDone(todoId) ?: return
        rewardRepository.applyTodoToggle(res, PlannerEngine.todayDayKey())
    }

    override fun snoozeReminder(todoId: String, minutes: Long) {
        if (activatedFlag) todoRepository.snoozeReminder(todoId, minutes)
    }

    override fun advanceReminderAfterFired(todoId: String, firedAt: Long): Todo? =
        if (activatedFlag) todoRepository.advanceReminderAfterFired(todoId, firedAt) else null

    override fun syncReminders(fireMissed: Boolean) {
        if (!activatedFlag || !enabledFlag) return
        if (fireMissed) syncIfStale(minIntervalMs = 10_000L, onlyIfMissed = true)
        else reminderScheduler.syncAll(fireMissed = false)
    }

    override fun isKeepAliveServiceEnabled(): Boolean =
        activatedFlag && enabledFlag && settingsRepository.settings.value.keepAliveServiceEnabled

    override fun onScreenOff() {
        if (!activatedFlag || !enabledFlag) return
        usageRepository.recordScreenOff()
        unlockBannerController.dismissAnimated()
        refreshWidgetAsync()
    }

    override fun onPhoneUnlocked(nowMs: Long) {
        if (!activatedFlag || !enabledFlag) return
        usageRepository.recordUnlock(nowMs)
        unlockBannerController.onPhoneUnlocked(forcePreview = false)
        refreshWidgetAsync()
    }

    override fun ensureUsageActiveIfInteractive(interactiveAndUnlocked: Boolean) {
        if (activatedFlag && enabledFlag) {
            usageRepository.ensureActiveSessionIfInteractive(interactiveAndUnlocked)
        }
    }

    override fun onPeriodicTick() {
        if (!activatedFlag || !enabledFlag) return
        usageRepository.refresh()
        syncReminders(fireMissed = true)
        settleYesterdayPhoneRewards(force = false)
    }

    fun settleYesterdayPhoneRewards(force: Boolean = false, nowMs: Long = System.currentTimeMillis()): Int {
        if (!activatedFlag || !enabledFlag) return 0
        val overview = usageRepository.refresh(nowMs)
        val todayKey = PlannerEngine.todayDayKey(nowMs)
        val yesterdayKey = PlannerEngine.shiftDayKey(todayKey, -1L)
        val result = rewardRepository.settlePhoneUsageForDay(
            targetDayKey = yesterdayKey,
            unlocks = overview.yesterdayUnlocks,
            screenMillis = overview.yesterdayScreenMillis,
            force = force,
            nowMs = nowMs,
        )
        return result.totalPoints
    }

    override fun refreshUsageOverview(nowMs: Long): UsageOverview =
        if (activatedFlag) usageRepository.refresh(nowMs) else UsageOverview()

    override fun activePendingTodos(): List<Todo> =
        if (activatedFlag) todoRepository.data.value.activeTodos().filter { !it.done } else emptyList()

    fun scheduleDebouncedSync() {
        if (!activatedFlag) return
        syncDebounceJob?.cancel()
        syncDebounceJob = pluginScope.launch {
            delay(3_000L)
            githubSyncManager.syncNow()
        }
    }

    @Synchronized
    private fun syncIfStale(minIntervalMs: Long, onlyIfMissed: Boolean = false) {
        if (!activatedFlag || !enabledFlag) return
        val settings = settingsRepository.settings.value
        if (!settings.githubSyncEnabled) {
            reminderScheduler.syncAll(fireMissed = true)
            return
        }
        reminderScheduler.syncAll(fireMissed = false)
        if (reminderSyncJob?.isActive == true) return

        val now = System.currentTimeMillis()
        if (onlyIfMissed && todoRepository.data.value.activeTodos().none { todo ->
                !todo.done && todo.reminder?.nextAt?.let { it <= now } == true
            }) return

        val last = settings.lastSyncAt
        if (minIntervalMs > 0L && last != null && now - last in 0L until minIntervalMs) {
            reminderScheduler.syncAll(fireMissed = true)
            return
        }
        reminderSyncJob = pluginScope.launch {
            try {
                githubSyncManager.syncNow()
            } finally {
                if (enabledFlag) reminderScheduler.syncAll(fireMissed = true)
            }
        }
    }

    fun refreshWidgetAsync() {
        val app = appRef ?: return
        pluginScope.launch {
            HostComponentBridge.getOrNull()?.updateTodoWidgets(app)
        }
    }

    @Composable
    override fun rememberSummary(): PluginSummary {
        if (!activatedFlag) return PluginSummary(statusText = subtitle)
        val data by todoRepository.data.collectAsState()
        val rewardData by rewardRepository.data.collectAsState()
        val nowMs = System.currentTimeMillis()
        val todayKey = PlannerEngine.todayDayKey(nowMs)
        val todayPending = remember(data, todayKey) {
            data.activeTodos().count { todo ->
                !todo.done && todo.parentId == null && PlannerEngine.matchesDayView(todo, todayKey, nowMs)
            }
        }
        val activePlansCount = remember(data) {
            data.activePlans().count { it.parentId == null && !it.isCompleted() }
        }
        val balance = remember(rewardData) { rewardData.availableBalance() }
        val statusText = when {
            todayPending > 0 -> "今日 $todayPending 项待办 · 可用 $balance 积分"
            activePlansCount > 0 -> "今日待办已清零 · 可用 $balance 积分"
            else -> "可用 $balance 积分 · 轻松状态"
        }
        return PluginSummary(
            statusText = statusText,
            badgeCount = todayPending,
            hasAlertDot = false,
        )
    }

    @Composable
    override fun Content(host: ToolboxHostContext, activity: ComponentActivity) {
        onActivate(activity.application)

        val notifPermLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission(),
        ) {
            if (enabledFlag) ensureMonitorServiceRunning(activity)
        }

        LaunchedEffect(Unit) {
            hasOverlayPermState = XiaomiPermissionHelper.hasOverlayPermission(activity)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                !XiaomiPermissionHelper.hasNotificationPermission(activity)
            ) {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            if (enabledFlag) {
                ensureMonitorServiceRunning(activity)
            }
        }

        val hostTheme by host.themeMode.collectAsState()
        val mappedTheme = remember(hostTheme) {
            when (hostTheme) {
                ToolboxThemeMode.SYSTEM -> ThemeMode.SYSTEM
                ToolboxThemeMode.LIGHT -> ThemeMode.LIGHT
                ToolboxThemeMode.DARK -> ThemeMode.DARK
                ToolboxThemeMode.AMOLED -> ThemeMode.AMOLED
            }
        }

        PhoneToDoTheme(themeMode = mappedTheme) {
            TodoPluginRoot(
                plugin = this,
                host = host,
                activity = activity,
                hasOverlayPermission = hasOverlayPermState,
                resumeTick = resumeTickState,
                requestedTab = requestedTabState,
                onRequestedTabConsumed = { requestedTabState = null },
                requestedThoughtSubPage = requestedThoughtSubPageState,
                onRequestedThoughtSubPageConsumed = { requestedThoughtSubPageState = null },
                requestedOpenStats = requestedOpenStatsState,
                onRequestedOpenStatsConsumed = { requestedOpenStatsState = false },
                requestedTodoId = requestedTodoIdState,
                onRequestedTodoIdConsumed = { requestedTodoIdState = null },
            )
        }
    }

    companion object {
        const val PLUGIN_ID = "todo"
        private const val LEGACY_EXTRA_OPEN_TAB = "extra_open_tab"
        private const val LEGACY_EXTRA_TODO_ID = "todoId"
    }
}

@Composable
private fun TodoPluginRoot(
    plugin: TodoPlugin,
    host: ToolboxHostContext,
    activity: ComponentActivity,
    hasOverlayPermission: Boolean,
    resumeTick: Int,
    requestedTab: MainTab?,
    onRequestedTabConsumed: () -> Unit,
    requestedThoughtSubPage: Int?,
    onRequestedThoughtSubPageConsumed: () -> Unit,
    requestedOpenStats: Boolean,
    onRequestedOpenStatsConsumed: () -> Unit,
    requestedTodoId: String?,
    onRequestedTodoIdConsumed: () -> Unit,
) {
    val todoData by plugin.todoRepository.data.collectAsState()
    val rewardData by plugin.rewardRepository.data.collectAsState()
    val thoughtData by plugin.thoughtRepository.data.collectAsState()
    val journalData by plugin.journalRepository.data.collectAsState()
    val recoveryNotice by plugin.todoRepository.recoveryNotice.collectAsState()
    val usageOverview by plugin.usageRepository.overview.collectAsState()
    val settings by plugin.settingsRepository.settings.collectAsState()
    val isMonitorRunning = HostComponentBridge.getOrNull()?.todoServiceRunning?.collectAsState()?.value ?: false
    val scope = rememberCoroutineScope()

    val view = LocalView.current
    val editorFlushRegistry = remember { EditorDraftFlushRegistry() }
    var currentTab by remember { mutableStateOf(MainTab.TODOS) }
    var overlayPage by remember { mutableStateOf(OverlayPage.NONE) }
    var lastOverlayPage by remember { mutableStateOf(OverlayPage.SETTINGS) }
    var pendingRuleCreateKind by remember { mutableStateOf<RewardTriggerKind?>(null) }
    if (overlayPage != OverlayPage.NONE) {
        lastOverlayPage = overlayPage
    }
    var selectedCategoryFilter by remember { mutableStateOf<String?>(null) }
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var actionBanner by remember { mutableStateOf<ActionBannerState?>(null) }

    var showTodoEditor by remember { mutableStateOf(false) }
    var editingTodo by remember { mutableStateOf<Todo?>(null) }
    var returnToParentTodoId by remember { mutableStateOf<String?>(null) }
    var todoEditorDefaultPlanId by remember { mutableStateOf<String?>(null) }
    var reschedulingTodo by remember { mutableStateOf<Todo?>(null) }

    var showPlanEditor by remember { mutableStateOf(false) }
    var editingPlan by remember { mutableStateOf<Plan?>(null) }
    var returnToParentPlanId by remember { mutableStateOf<String?>(null) }

    var showThoughtEditor by remember { mutableStateOf(false) }
    var editingThought by remember { mutableStateOf<Thought?>(null) }

    var showJournalEditor by remember { mutableStateOf(false) }
    var editingJournal by remember { mutableStateOf<JournalEntry?>(null) }
    var activeThoughtSubPage by remember { mutableIntStateOf(0) }

    var showRewardEditor by remember { mutableStateOf(false) }
    var editingRewardItem by remember { mutableStateOf<RewardItem?>(null) }

    var isAllTodoView by remember { mutableStateOf(false) }
    var activeViewedDay by remember { mutableStateOf(PlannerEngine.todayDayKey()) }
    var activeIsToday by remember { mutableStateOf(true) }

    val todayKey = remember(nowMillis) { PlannerEngine.todayDayKey(nowMillis) }
    val yesterdayKey = remember(todayKey) { PlannerEngine.shiftDayKey(todayKey, -1L) }

    fun handleSendPlanToToday(plan: Plan) {
        val res = plugin.todoRepository.sendPlanToTodayTodo(
            planId = plan.id,
            todayKey = todayKey,
            timeZone = settings.defaultTimeZone,
        )
        val msg = when {
            res.alreadyExists -> "今日待办中已有此项"
            res.todo != null -> "已发到今日待办（${res.reminderSummary ?: "19:00"} 提醒）"
            else -> "操作失败"
        }
        Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show()
    }

    fun openStatsOverlay() {
        plugin.usageRepository.refresh()
        overlayPage = OverlayPage.STATS
    }

    fun handleToggleTodo(id: String) {
        val res = plugin.todoRepository.toggleTodoDone(id)
        if (res != null) {
            val prev = res.previous
            val award = plugin.rewardRepository.applyTodoToggle(res, todayKey)
            val awardedIds = award.entries.map { it.id }
            val ptsSuffix = if (award.awarded) " · +${award.totalPoints} 分" else ""
            val undoBoth: () -> Unit = {
                if (plugin.todoRepository.undoTodoToggle(res) && awardedIds.isNotEmpty()) {
                    plugin.rewardRepository.revokeEntries(awardedIds)
                }
            }
            if (res.advancedNextAt != null) {
                val tz = res.advancedTodo?.reminder?.timeZone ?: settings.defaultTimeZone
                val nextLabel = ReminderCalculator.formatIn(res.advancedNextAt, tz)
                actionBanner = ActionBannerState(
                    id = System.nanoTime(),
                    message = "已完成本次$ptsSuffix · 下次 $nextLabel",
                    actionLabel = "撤销",
                    onAction = undoBoth,
                )
            } else if (res.autoCompletedParentTitle != null) {
                val pTitle = res.autoCompletedParentTitle.take(12)
                actionBanner = ActionBannerState(
                    id = System.nanoTime(),
                    message = "子任务全清 · 已完成「$pTitle」$ptsSuffix",
                    actionLabel = "撤销",
                    onAction = undoBoth,
                )
            } else if (!prev.done) {
                val label = prev.text.take(14) + if (prev.text.length > 14) "…" else ""
                actionBanner = ActionBannerState(
                    id = System.nanoTime(),
                    message = "已完成「$label」$ptsSuffix",
                    actionLabel = "撤销",
                    onAction = undoBoth,
                )
            }
        }
    }

    fun handleToggleHabit(habitId: String, dayKey: String) {
        val before = todoData.activeHabits().firstOrNull { it.id == habitId } ?: return
        val wasDone = dayKey in before.completedDates
        plugin.todoRepository.toggleHabitCheck(habitId, dayKey)
        if (!wasDone) {
            val award = plugin.rewardRepository.awardForHabitChecked(before, dayKey)
            if (award.awarded) {
                val awardedIds = award.entries.map { it.id }
                val label = before.name.take(12)
                actionBanner = ActionBannerState(
                    id = System.nanoTime(),
                    message = "已打卡「$label」 · +${award.totalPoints} 分",
                    actionLabel = "撤销",
                    onAction = {
                        plugin.todoRepository.toggleHabitCheck(habitId, dayKey)
                        plugin.rewardRepository.revokeEntries(awardedIds)
                    },
                )
            }
        } else {
            plugin.rewardRepository.revokeForHabitUnchecked(habitId, dayKey)
        }
    }

    fun handleTogglePlan(id: String) {
        val res = plugin.todoRepository.togglePlanDone(id)
        if (res != null) {
            val prev = res.previous
            val completedNow = !prev.isCompleted()
            val award = if (completedNow) {
                plugin.rewardRepository.awardForPlanCompleted(prev, todayKey)
            } else {
                plugin.rewardRepository.revokeForPlanUncompleted(prev.id)
                null
            }
            val awardedIds = award?.entries?.map { it.id }.orEmpty()
            val ptsSuffix = if (award != null && award.awarded) " · +${award.totalPoints} 分" else ""
            val undoBoth: () -> Unit = {
                plugin.todoRepository.restorePlan(prev)
                if (awardedIds.isNotEmpty()) {
                    plugin.rewardRepository.revokeEntries(awardedIds)
                }
            }
            if (res.autoCompletedParentTitle != null) {
                val pTitle = res.autoCompletedParentTitle.take(12)
                actionBanner = ActionBannerState(
                    id = System.nanoTime(),
                    message = "子规划全清 · 已完成「$pTitle」$ptsSuffix",
                    actionLabel = "撤销",
                    onAction = undoBoth,
                )
            } else if (completedNow) {
                val label = prev.title.take(14) + if (prev.title.length > 14) "…" else ""
                actionBanner = ActionBannerState(
                    id = System.nanoTime(),
                    message = "已完成「$label」$ptsSuffix",
                    actionLabel = "撤销",
                    onAction = undoBoth,
                )
            }
        }
    }

    LaunchedEffect(resumeTick) {
        nowMillis = System.currentTimeMillis()
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            nowMillis = System.currentTimeMillis()
        }
    }

    LaunchedEffect(actionBanner?.id) {
        if (actionBanner != null) {
            delay(3_500L)
            actionBanner = null
        }
    }

    fun flushAndDismissEditors(keepTodoId: String? = null) {
        val keepActiveTodo = keepTodoId != null && showTodoEditor && editingTodo?.id == keepTodoId
        // Strict invariant: every flushed editor is immediately dismissed/unmounted below;
        // any editor intentionally kept mounted (keepActiveTodo) is excluded from flushing.
        editorFlushRegistry.flushAll(excludeKey = if (keepActiveTodo) keepTodoId else null)
        showPlanEditor = false
        editingPlan = null
        returnToParentPlanId = null
        showThoughtEditor = false
        editingThought = null
        showJournalEditor = false
        editingJournal = null
        showRewardEditor = false
        editingRewardItem = null
        reschedulingTodo = null
        if (!keepActiveTodo) {
            showTodoEditor = false
            editingTodo = null
            returnToParentTodoId = null
        }
    }

    LaunchedEffect(requestedTab) {
        if (requestedTab != null) {
            flushAndDismissEditors()
            currentTab = requestedTab
            overlayPage = OverlayPage.NONE
            onRequestedTabConsumed()
        }
    }

    LaunchedEffect(requestedOpenStats) {
        if (requestedOpenStats) {
            flushAndDismissEditors()
            openStatsOverlay()
            onRequestedOpenStatsConsumed()
        }
    }

    LaunchedEffect(requestedTodoId, todoData) {
        if (requestedTodoId != null) {
            val alreadyEditingTarget = showTodoEditor && editingTodo?.id == requestedTodoId
            flushAndDismissEditors(keepTodoId = if (alreadyEditingTarget) requestedTodoId else null)
            val latestTodos = plugin.todoRepository.data.value.activeTodos()
            val target = latestTodos.firstOrNull { it.id == requestedTodoId }
                ?: todoData.activeTodos().firstOrNull { it.id == requestedTodoId }
            currentTab = MainTab.TODOS
            overlayPage = OverlayPage.NONE
            if (!alreadyEditingTarget && target != null) {
                editingTodo = target
                todoEditorDefaultPlanId = target.planId
                showTodoEditor = true
            }
            onRequestedTodoIdConsumed()
        }
    }

    LaunchedEffect(recoveryNotice) {
        val msg = recoveryNotice
        if (!msg.isNullOrBlank()) {
            Toast.makeText(activity, msg, Toast.LENGTH_LONG).show()
            plugin.todoRepository.consumeRecoveryNotice()
        }
    }

    val anyEditorOpen = showTodoEditor || showPlanEditor || showThoughtEditor || showJournalEditor || showRewardEditor
    BackHandler(enabled = overlayPage == OverlayPage.NONE && !anyEditorOpen && currentTab != MainTab.TODOS) {
        currentTab = MainTab.TODOS
    }

    val currentLocalDate = remember(nowMillis) {
        Instant.ofEpochMilli(nowMillis).atZone(ZoneId.systemDefault()).toLocalDate()
    }
    val todayFormatted = remember(currentLocalDate) {
        val wd = when (currentLocalDate.dayOfWeek) {
            DayOfWeek.MONDAY -> "星期一"
            DayOfWeek.TUESDAY -> "星期二"
            DayOfWeek.WEDNESDAY -> "星期三"
            DayOfWeek.THURSDAY -> "星期四"
            DayOfWeek.FRIDAY -> "星期五"
            DayOfWeek.SATURDAY -> "星期六"
            DayOfWeek.SUNDAY -> "星期日"
        }
        "${currentLocalDate.monthValue}月${currentLocalDate.dayOfMonth}日  $wd"
    }

    val activePlans = remember(todoData) { todoData.activePlans() }
    val activePlanCount = remember(activePlans) { activePlans.count { it.parentId == null && !it.isCompleted() } }
    val activeThoughts = remember(thoughtData) { thoughtData.activeThoughts() }
    val activeJournals = remember(journalData) { journalData.activeEntries() }
    val allPendingCount = remember(todoData) { todoData.activeTodos().count { !it.done && it.parentId == null } }
    val rewardBalance = remember(rewardData) { rewardData.availableBalance() }
    val rewardTodayEarned = remember(rewardData, todayKey) { rewardData.todayEarned(todayKey) }

    val overlayVisible = overlayPage != OverlayPage.NONE
    val mainScale by animateFloatAsState(
        targetValue = if (overlayVisible) 0.955f else 1f,
        animationSpec = TodoMotion.SpringSmooth,
        label = "todoMainScale",
    )
    val scrimAlpha by animateFloatAsState(
        targetValue = if (overlayVisible) 0.24f else 0f,
        animationSpec = tween(220),
        label = "todoScrimAlpha",
    )

    CompositionLocalProvider(LocalEditorDraftFlushRegistry provides editorFlushRegistry) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = mainScale
                    scaleY = mainScale
                }
                .statusBarsPadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 10.dp, top = 14.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ToolboxSwitcherButton(
                    onClick = {
                        TodoHaptics.tap(view)
                        host.openPluginSwitcher()
                    },
                )

                Spacer(Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    val (topTitle, topSub, warnSub) = when (currentTab) {
                        MainTab.TODOS -> if (isAllTodoView) {
                            Triple("所有待办", if (allPendingCount > 0) "$allPendingCount 项待办" else "全部待办", false)
                        } else {
                            Triple(
                                if (activeIsToday) "今日待办" else "日待办",
                                todayFormatted,
                                false,
                            )
                        }

                        MainTab.PLANS -> Triple(
                            "规划",
                            if (activePlanCount > 0) "$activePlanCount 项进行中" else "个人规划",
                            false,
                        )

                        MainTab.THOUGHTS -> if (activeThoughtSubPage == 1) {
                            Triple(
                                "日记",
                                if (activeJournals.isNotEmpty()) "${activeJournals.size} 篇记录" else "日记与复盘",
                                false,
                            )
                        } else {
                            Triple(
                                "思考",
                                if (activeThoughts.isNotEmpty()) "${activeThoughts.size} 个主题" else "主题思考",
                                false,
                            )
                        }

                        MainTab.REWARDS -> Triple(
                            "积分",
                            "可用 $rewardBalance · 今日 +$rewardTodayEarned",
                            false,
                        )
                    }
                    Text(
                        text = topTitle,
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = topSub,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = if (warnSub) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (warnSub) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (currentTab == MainTab.PLANS && activePlans.any { it.parentId != null }) {
                    IconButton(
                        onClick = {
                            TodoHaptics.tick(view)
                            val next = !settings.plansExpandSubplansByDefault
                            plugin.settingsRepository.update { it.copy(plansExpandSubplansByDefault = next) }
                            Toast.makeText(
                                activity,
                                if (next) "子规划默认展开" else "子规划默认折叠",
                                Toast.LENGTH_SHORT,
                            ).show()
                        },
                    ) {
                        Icon(
                            imageVector = if (settings.plansExpandSubplansByDefault) Icons.Rounded.UnfoldLess else Icons.Rounded.UnfoldMore,
                            contentDescription = if (settings.plansExpandSubplansByDefault) "子规划默认折叠" else "子规划默认展开",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else if (currentTab == MainTab.THOUGHTS && activeThoughtSubPage == 0 && activeThoughts.isNotEmpty()) {
                    IconButton(
                        onClick = {
                            TodoHaptics.tick(view)
                            val next = !settings.thoughtsExpandByDefault
                            plugin.settingsRepository.update { it.copy(thoughtsExpandByDefault = next) }
                            Toast.makeText(
                                activity,
                                if (next) "思考默认展开" else "思考默认折叠",
                                Toast.LENGTH_SHORT,
                            ).show()
                        },
                    ) {
                        Icon(
                            imageVector = if (settings.thoughtsExpandByDefault) Icons.Rounded.UnfoldLess else Icons.Rounded.UnfoldMore,
                            contentDescription = if (settings.thoughtsExpandByDefault) "思考默认折叠" else "思考默认展开",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else if (currentTab == MainTab.THOUGHTS && activeThoughtSubPage == 1 && activeJournals.isNotEmpty()) {
                    IconButton(
                        onClick = {
                            TodoHaptics.tick(view)
                            val next = !settings.journalsExpandByDefault
                            plugin.settingsRepository.update { it.copy(journalsExpandByDefault = next) }
                            Toast.makeText(
                                activity,
                                if (next) "日记默认展开" else "日记默认折叠",
                                Toast.LENGTH_SHORT,
                            ).show()
                        },
                    ) {
                        Icon(
                            imageVector = if (settings.journalsExpandByDefault) Icons.Rounded.UnfoldLess else Icons.Rounded.UnfoldMore,
                            contentDescription = if (settings.journalsExpandByDefault) "日记默认折叠" else "日记默认展开",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                IconButton(
                    onClick = {
                        TodoHaptics.tap(view)
                        openStatsOverlay()
                    },
                ) {
                    Icon(
                        Icons.Rounded.BarChart,
                        contentDescription = "用机节律统计",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (settings.githubSyncEnabled) {
                    IconButton(
                        onClick = {
                            TodoHaptics.tap(view)
                            scope.launch {
                                val res = plugin.githubSyncManager.syncNow()
                                val msg = res.getOrElse { it.message ?: "同步失败" }
                                Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show()
                            }
                        },
                    ) {
                        Icon(
                            Icons.Rounded.Sync,
                            contentDescription = "同步",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                ToolboxSettingsButton(
                    onClick = {
                        TodoHaptics.tap(view)
                        overlayPage = OverlayPage.SETTINGS
                    },
                )
            }

            Box(modifier = Modifier.weight(1f)) {
                Crossfade(
                    targetState = currentTab,
                    animationSpec = tween(160),
                    label = "mainTabCrossfade",
                ) { tab ->
                    when (tab) {
                        MainTab.TODOS -> TodoScreen(
                            todoData = todoData,
                            usageOverview = usageOverview,
                            settings = settings,
                            nowMillis = nowMillis,
                            hasOverlayPermission = hasOverlayPermission,
                            isMonitorRunning = isMonitorRunning,
                            isTopScreen = overlayPage == OverlayPage.NONE && !anyEditorOpen && reschedulingTodo == null,
                            initialPage = if (isAllTodoView) 1 else 0,
                            selectedCategoryFilter = selectedCategoryFilter,
                            onSelectCategoryFilter = { selectedCategoryFilter = it },
                            onTodoContextChanged = { allView, viewedDay, isToday ->
                                isAllTodoView = allView
                                activeViewedDay = viewedDay
                                activeIsToday = isToday
                            },
                            onToggleTodo = ::handleToggleTodo,
                            onEditTodo = {
                                returnToParentTodoId = null
                                editingTodo = it
                                todoEditorDefaultPlanId = it.planId
                                showTodoEditor = true
                            },
                            onQuickReschedule = { reschedulingTodo = it },
                            onBatchSetPlan = { ids, sc, tgt, toastMsg ->
                                val n = plugin.todoRepository.batchSetPlan(ids, sc, tgt)
                                if (n > 0) Toast.makeText(activity, "$toastMsg（$n 项）", Toast.LENGTH_SHORT).show()
                            },
                            onAddSubtask = { parentId, subText ->
                                plugin.todoRepository.addSubtask(parentId, subText)
                            },
                            onToggleHabitCheck = ::handleToggleHabit,
                            onOpenHabits = { overlayPage = OverlayPage.HABITS },
                            onOpenPlan = {},
                            onSwitchToPlansTab = { currentTab = MainTab.PLANS },
                            onAddCategory = { plugin.todoRepository.addCategory(it) },
                            onToggleShowDone = {
                                plugin.settingsRepository.update { it.copy(showDone = !it.showDone) }
                            },
                            onOpenStats = ::openStatsOverlay,
                            onRequestOverlayPermission = {
                                XiaomiPermissionHelper.openPermissionPage(activity, "overlay")
                            },
                            onRestartMonitor = {
                                plugin.settingsRepository.update { it.copy(keepAliveServiceEnabled = true) }
                                HostComponentBridge.getOrNull()?.startTodoService(activity)
                            },
                        )

                        MainTab.PLANS -> PlanScreen(
                            plans = activePlans,
                            todos = todoData.activeTodos(),
                            todayKey = todayKey,
                            expandSubPlansByDefault = settings.plansExpandSubplansByDefault,
                            onTogglePlan = ::handleTogglePlan,
                            onEditPlan = { plan ->
                                returnToParentPlanId = null
                                editingPlan = plan
                                showPlanEditor = true
                            },
                            onAddSubPlan = { parentId, title ->
                                plugin.todoRepository.addSubPlan(parentId, title)
                            },
                            onSendToTodayTodo = ::handleSendPlanToToday,
                            onMigrateLegacyTodoToPlan = { legacyId ->
                                val promoted = plugin.todoRepository.migrateLegacyTodoToPlan(legacyId)
                                if (promoted != null) {
                                    Toast.makeText(activity, "已转为规划「${promoted.title}」", Toast.LENGTH_SHORT).show()
                                }
                            },
                            onClearLegacyTodos = { ids ->
                                val n = plugin.todoRepository.clearLegacyWeekMonthScopes(ids)
                                if (n > 0) Toast.makeText(activity, "已将 $n 项留作待办", Toast.LENGTH_SHORT).show()
                            },
                        )

                        MainTab.THOUGHTS -> ThoughtJournalHubScreen(
                            thoughts = activeThoughts,
                            journals = activeJournals,
                            todayKey = todayKey,
                            nowMillis = nowMillis,
                            isTopScreen = overlayPage == OverlayPage.NONE && !anyEditorOpen && reschedulingTodo == null,
                            initialPage = activeThoughtSubPage,
                            requestedSubPage = requestedThoughtSubPage,
                            onRequestedSubPageConsumed = onRequestedThoughtSubPageConsumed,
                            onPageChanged = { activeThoughtSubPage = it },
                            thoughtsExpandByDefault = settings.thoughtsExpandByDefault,
                            journalsExpandByDefault = settings.journalsExpandByDefault,
                            onEditThought = { thought ->
                                editingThought = thought
                                showThoughtEditor = true
                            },
                            onTogglePinThought = { thought ->
                                plugin.thoughtRepository.togglePinned(thought.id)
                            },
                            onCreateThought = {
                                editingThought = null
                                showThoughtEditor = true
                            },
                            onEditJournal = { entry ->
                                editingJournal = entry
                                showJournalEditor = true
                            },
                            onCreateJournal = {
                                editingJournal = null
                                showJournalEditor = true
                            },
                        )

                        MainTab.REWARDS -> RewardScreen(
                            rewardData = rewardData,
                            usageOverview = usageOverview,
                            todayKey = todayKey,
                            yesterdayKey = yesterdayKey,
                            onTriggerManualRule = { rule ->
                                plugin.rewardRepository.triggerManualRule(rule.id, todayKey).onSuccess { entry ->
                                    actionBanner = ActionBannerState(
                                        id = System.nanoTime(),
                                        message = "「${rule.name}」+${entry.pointsDelta} 分",
                                        actionLabel = "撤销",
                                        onAction = { plugin.rewardRepository.revokeEntry(entry.id) },
                                    )
                                }.onFailure { err ->
                                    Toast.makeText(activity, err.message ?: "暂时无法加分", Toast.LENGTH_SHORT).show()
                                }
                            },
                            onRedeemReward = { item ->
                                plugin.rewardRepository.redeemReward(item.id, todayKey).onSuccess { entry ->
                                    actionBanner = ActionBannerState(
                                        id = System.nanoTime(),
                                        message = "已兑换「${item.name}」-${item.cost} 分",
                                        actionLabel = "退回",
                                        onAction = { plugin.rewardRepository.revokeEntry(entry.id) },
                                    )
                                }.onFailure { err ->
                                    Toast.makeText(activity, err.message ?: "积分不足", Toast.LENGTH_SHORT).show()
                                }
                            },
                            onOpenRewardEditor = { item ->
                                editingRewardItem = item
                                showRewardEditor = true
                            },
                            onSettleYesterdayUsage = {
                                val pts = plugin.settleYesterdayPhoneRewards(force = true)
                                val msg = if (pts > 0) "昨日手机克制已结算 +$pts 分" else "昨日用机未达到奖励阈值"
                                Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show()
                            },
                            onOpenRules = {
                                pendingRuleCreateKind = null
                                overlayPage = OverlayPage.REWARD_RULES
                            },
                            onOpenAddManualRule = {
                                pendingRuleCreateKind = RewardTriggerKind.MANUAL_ACTION
                                overlayPage = OverlayPage.REWARD_RULES
                            },
                            onOpenLedger = { overlayPage = OverlayPage.REWARD_LEDGER },
                        )
                    }
                }
            }
        }

        // Bottom Floating 4-Tab Dock + Context-Aware FAB
        BoxWithConstraints(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 16.dp)
                .fillMaxWidth(),
        ) {
            val dockWidth = (maxWidth - 64.dp).coerceIn(216.dp, 268.dp)

            AppleFloatingDock(
                currentTab = currentTab,
                onSelectTab = { next ->
                    if (next != currentTab) {
                        TodoHaptics.tick(view)
                        currentTab = next
                    }
                },
                dockWidth = dockWidth,
                modifier = Modifier.align(Alignment.CenterStart),
            )

            AnimatedVisibility(
                visible = currentTab == MainTab.TODOS || currentTab == MainTab.PLANS || currentTab == MainTab.THOUGHTS,
                enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.82f, animationSpec = TodoMotion.SpringSnappy),
                exit = fadeOut(tween(140)) + scaleOut(targetScale = 0.82f, animationSpec = TodoMotion.SpringSnappy),
                modifier = Modifier.align(Alignment.CenterEnd),
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    shadowElevation = 8.dp,
                    modifier = Modifier
                        .size(52.dp)
                        .applePress(
                            scaleDown = 0.90f,
                            hapticTick = false,
                            onClick = {
                                TodoHaptics.confirm(view)
                                when (currentTab) {
                                    MainTab.PLANS -> {
                                        returnToParentPlanId = null
                                        editingPlan = null
                                        showPlanEditor = true
                                    }
                                    MainTab.THOUGHTS -> {
                                        if (activeThoughtSubPage == 1) {
                                            editingJournal = null
                                            showJournalEditor = true
                                        } else {
                                            editingThought = null
                                            showThoughtEditor = true
                                        }
                                    }
                                    else -> {
                                        returnToParentTodoId = null
                                        editingTodo = null
                                        todoEditorDefaultPlanId = null
                                        showTodoEditor = true
                                    }
                                }
                            },
                        ),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Rounded.Add,
                            contentDescription = when (currentTab) {
                                MainTab.PLANS -> "新建规划"
                                MainTab.THOUGHTS -> if (activeThoughtSubPage == 1) "写日记" else "新建思考"
                                else -> "新建待办"
                            },
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            }
        }

        if (scrimAlpha > 0.005f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = scrimAlpha)),
            )
        }

        if (overlayVisible) {
            BackHandler {
                overlayPage = if (overlayPage == OverlayPage.IMPORT) OverlayPage.SETTINGS else OverlayPage.NONE
            }
        }
        AnimatedVisibility(
            visible = overlayVisible,
            enter = slideInHorizontally(animationSpec = TodoMotion.SpringOffsetPage) { it } + fadeIn(tween(180)),
            exit = slideOutHorizontally(animationSpec = TodoMotion.SpringOffsetPage) { it } + fadeOut(tween(160)),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
            ) {
                AnimatedContent(
                    targetState = if (overlayPage != OverlayPage.NONE) overlayPage else lastOverlayPage,
                    transitionSpec = {
                        fadeIn(tween(180)) togetherWith fadeOut(tween(140))
                    },
                    label = "overlaySubpage",
                ) { targetPage ->
                    when (targetPage) {
                        OverlayPage.STATS -> StatsScreen(
                            overview = usageOverview,
                            settings = settings,
                            subtitle = todayFormatted,
                            onRequestUsagePermission = {
                                XiaomiPermissionHelper.openPermissionPage(activity, "usage_stats")
                            },
                            onBack = { overlayPage = OverlayPage.NONE },
                        )

                        OverlayPage.HABITS -> HabitManagerScreen(
                            habits = todoData.activeHabits(),
                            todayKey = todayKey,
                            onAddHabit = { hName, freq, wds, wTarget, col ->
                                plugin.todoRepository.addHabit(
                                    name = hName,
                                    frequencyKind = freq,
                                    weekdays = wds,
                                    weeklyTarget = wTarget,
                                    color = col,
                                )
                            },
                            onUpdateHabit = { plugin.todoRepository.updateHabit(it) },
                            onToggleHabitCheck = ::handleToggleHabit,
                            onDeleteHabit = { plugin.todoRepository.deleteHabit(it) },
                            onBack = { overlayPage = OverlayPage.NONE },
                        )

                        OverlayPage.REWARD_RULES -> RewardRulesScreen(
                            rules = rewardData.activeRules(),
                            categories = todoData.activeCategories(),
                            plans = activePlans,
                            habits = todoData.activeHabits(),
                            initialCreateKind = pendingRuleCreateKind,
                            onInitialCreateConsumed = { pendingRuleCreateKind = null },
                            onSaveRule = { initial, rule ->
                                val saved = plugin.rewardRepository.saveRule(initial, rule)
                                if (saved != null) {
                                    Toast.makeText(activity, "已保存规则「${saved.name}」", Toast.LENGTH_SHORT).show()
                                }
                            },
                            onToggleRuleEnabled = { id, enabled ->
                                plugin.rewardRepository.toggleRuleEnabled(id, enabled)
                            },
                            onDeleteRule = { id ->
                                plugin.rewardRepository.deleteRule(id)
                                Toast.makeText(activity, "已删除规则", Toast.LENGTH_SHORT).show()
                            },
                            onBack = { overlayPage = OverlayPage.NONE },
                        )

                        OverlayPage.REWARD_LEDGER -> RewardLedgerScreen(
                            entries = rewardData.activeLedger(),
                            todayKey = todayKey,
                            yesterdayKey = yesterdayKey,
                            onAddCustomBonus = { title, pts, detail ->
                                plugin.rewardRepository.addCustomBonus(title, pts, detail, todayKey).onSuccess {
                                    Toast.makeText(activity, "已记录「$title」+$pts 分", Toast.LENGTH_SHORT).show()
                                }
                            },
                            onRecalculateYesterdayUsage = {
                                val pts = plugin.settleYesterdayPhoneRewards(force = true)
                                val msg = if (pts > 0) "已按最新规则重算昨日用机：+$pts 分" else "昨日用机未达到奖励阈值"
                                Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show()
                            },
                            onRevokeEntry = { entryId ->
                                if (plugin.rewardRepository.revokeEntry(entryId)) {
                                    Toast.makeText(activity, "已撤销该笔积分记录", Toast.LENGTH_SHORT).show()
                                }
                            },
                            onBack = { overlayPage = OverlayPage.NONE },
                        )

                        OverlayPage.IMPORT -> ImportScreen(
                            existingTodoIds = todoData.todos.map { it.id }.toSet(),
                            defaultTimeZone = settings.defaultTimeZone,
                            onBack = { overlayPage = OverlayPage.SETTINGS },
                            onConfirmImport = { cats, todos ->
                                plugin.todoRepository.bulkImport(cats, todos)
                            },
                        )

                        OverlayPage.SETTINGS, OverlayPage.NONE -> SettingsScreen(
                            state = SettingsUiState(
                                settings = settings,
                                todoData = todoData,
                                hasSavedGithubToken = plugin.settingsRepository.hasGithubToken(),
                                isMonitorRunning = isMonitorRunning,
                            ),
                            actions = SettingsActions(
                                onUpdateSettings = { transform -> plugin.settingsRepository.update(transform) },
                                onToggleKeepAlive = { enabled ->
                                    plugin.settingsRepository.update { it.copy(keepAliveServiceEnabled = enabled) }
                                    if (enabled) HostComponentBridge.getOrNull()?.startTodoService(activity)
                                    else HostComponentBridge.getOrNull()?.stopTodoService(activity)
                                },
                                onPreviewUnlockBanner = {
                                    if (!XiaomiPermissionHelper.hasOverlayPermission(activity)) {
                                        Toast.makeText(activity, "请先开启「显示悬浮窗」权限", Toast.LENGTH_SHORT).show()
                                        XiaomiPermissionHelper.openPermissionPage(activity, "overlay")
                                    } else {
                                        plugin.unlockBannerController.onPhoneUnlocked(forcePreview = true)
                                    }
                                },
                                onGithubConnectAndSync = { repo, token ->
                                    plugin.githubSyncManager.connectAndSync(repo, token)
                                },
                                onGithubSyncNow = { plugin.githubSyncManager.syncNow() },
                                onGithubDisconnect = { plugin.githubSyncManager.disconnect() },
                                onSendTestNotification = { strong ->
                                    NotificationHelper.sendTestNotification(activity, strong = strong)
                                },
                                onScheduleDelayedStrongTest = {
                                    plugin.reminderScheduler.scheduleDelayedTestStrongAlert(15L)
                                    Toast.makeText(activity, "已安排 15 秒后强提醒，请立即锁屏测试", Toast.LENGTH_LONG).show()
                                },
                                onOpenImport = { overlayPage = OverlayPage.IMPORT },
                                onBack = { overlayPage = OverlayPage.NONE },
                            ),
                        )
                    }
                }
            }
        }

        // Undo / Action Banner (rendered above main content and overlays)
        AnimatedVisibility(
            visible = actionBanner != null && !anyEditorOpen,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 24.dp)
                .padding(bottom = if (overlayVisible) 24.dp else 84.dp),
        ) {
            val activeBanner = actionBanner
            if (activeBanner != null) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.onBackground,
                    contentColor = MaterialTheme.colorScheme.background,
                    shadowElevation = 6.dp,
                ) {
                    Row(
                        modifier = Modifier.padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = activeBanner.message,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Spacer(Modifier.width(8.dp))
                        TextButton(
                            onClick = {
                                activeBanner.onAction()
                                actionBanner = null
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = activeBanner.actionLabel,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.inversePrimary,
                            )
                        }
                    }
                }
            }
        }

        if (showTodoEditor) {
            val defaultCat = when (selectedCategoryFilter) {
                null, "__inbox__" -> null
                else -> selectedCategoryFilter
            }
            val liveEditing = editingTodo?.let { ed ->
                todoData.activeTodos().firstOrNull { it.id == ed.id } ?: ed
            }
            val liveSubtasks = liveEditing?.let { parent ->
                todoData.activeTodos()
                    .filter { it.parentId == parent.id }
                    .sortedWith(compareBy<Todo> { it.done }.thenBy { it.createdAt })
            }.orEmpty()
            val parentTodoObj = liveEditing?.parentId?.let { pid ->
                todoData.activeTodos().firstOrNull { it.id == pid }
            }
            val defaultScope = PlanScope.DAY
            val defaultTarget = if (isAllTodoView) todayKey else activeViewedDay

            TodoEditorSheet(
                editingTodo = liveEditing,
                categories = todoData.activeCategories(),
                plans = activePlans,
                defaultCategoryId = defaultCat,
                defaultPlanId = todoEditorDefaultPlanId,
                defaultTimeZone = settings.defaultTimeZone,
                defaultPlanScope = defaultScope,
                defaultPlanTarget = defaultTarget,
                defaultReminderOn = true,
                parentTodoTitle = parentTodoObj?.text,
                onBackToParent = returnToParentTodoId?.let { pid ->
                    {
                        val parent = todoData.activeTodos().firstOrNull { it.id == pid }
                        returnToParentTodoId = null
                        if (parent != null) {
                            editingTodo = parent
                            todoEditorDefaultPlanId = parent.planId
                        } else {
                            showTodoEditor = false
                        }
                    }
                },
                subtasks = liveSubtasks,
                onToggleSubtask = ::handleToggleTodo,
                onAddSubtask = liveEditing?.let { parent ->
                    { subText -> plugin.todoRepository.addSubtask(parent.id, subText) }
                },
                onEditSubtask = liveEditing?.takeIf { it.parentId == null }?.let { parent ->
                    { sub ->
                        returnToParentTodoId = parent.id
                        editingTodo = sub
                        todoEditorDefaultPlanId = sub.planId
                    }
                },
                onSetSubtaskPlan = { subId, sc, tgt -> plugin.todoRepository.setTodoPlan(subId, sc, tgt) },
                onDeleteSubtask = { subId -> plugin.todoRepository.deleteTodo(subId) },
                onDismiss = {
                    showTodoEditor = false
                    returnToParentTodoId = null
                },
                onSave = { text, catId, reminder, strongAlert, pinned, pScope, pTarget, pId, autoSaved ->
                    plugin.todoRepository.addTodo(
                        text = text,
                        categoryId = catId,
                        reminder = reminder,
                        strongAlert = strongAlert,
                        pinned = pinned,
                        planScope = pScope,
                        planTarget = pTarget,
                        planId = pId,
                    )
                    if (autoSaved) Toast.makeText(activity, "已自动保存", Toast.LENGTH_SHORT).show()
                },
                onEdit = { todoId, autoSaved, edit ->
                    val saved = plugin.todoRepository.updateTodo(todoId, edit = edit)
                    if (!saved) {
                        Toast.makeText(activity, "该待办已删除", Toast.LENGTH_SHORT).show()
                    } else if (autoSaved) {
                        Toast.makeText(activity, "已自动保存", Toast.LENGTH_SHORT).show()
                    }
                },
                onDelete = liveEditing?.let { target ->
                    {
                        val deleted = plugin.todoRepository.deleteTodo(target.id)
                        val backParentId = returnToParentTodoId
                        if (backParentId != null) {
                            returnToParentTodoId = null
                            val parent = todoData.activeTodos().firstOrNull { it.id == backParentId }
                            if (parent != null) {
                                editingTodo = parent
                                todoEditorDefaultPlanId = parent.planId
                            } else {
                                showTodoEditor = false
                            }
                        } else {
                            showTodoEditor = false
                        }
                        if (deleted != null) {
                            val text = deleted.previous.text
                            val label = text.take(14) + if (text.length > 14) "…" else ""
                            actionBanner = ActionBannerState(
                                id = System.nanoTime(),
                                message = "已删除「$label」",
                                actionLabel = "撤销",
                                onAction = { plugin.todoRepository.undoTodoChange(deleted) },
                            )
                        }
                    }
                },
                onFinishPermanently = liveEditing?.let { target ->
                    {
                        val finished = plugin.todoRepository.finishTodoPermanently(target.id)
                        showTodoEditor = false
                        returnToParentTodoId = null
                        if (finished != null) {
                            val text = finished.previous.text
                            val label = text.take(14) + if (text.length > 14) "…" else ""
                            actionBanner = ActionBannerState(
                                id = System.nanoTime(),
                                message = "已结束重复「$label」",
                                actionLabel = "撤销",
                                onAction = { plugin.todoRepository.undoTodoChange(finished) },
                            )
                        }
                    }
                },
            )
        }

        if (showPlanEditor) {
            val livePlan = editingPlan?.let { ep ->
                todoData.activePlans().firstOrNull { it.id == ep.id } ?: ep
            }
            val liveSubPlans = livePlan?.let { parent ->
                todoData.activePlans()
                    .filter { it.parentId == parent.id }
                    .sortedWith(compareBy<Plan> { it.isCompleted() }.thenBy { it.createdAt })
            }.orEmpty()
            val parentPlanObj = livePlan?.parentId?.let { pid ->
                todoData.activePlans().firstOrNull { it.id == pid }
            }
            PlanEditorSheet(
                editingPlan = editingPlan,
                subPlans = liveSubPlans,
                parentPlanTitle = parentPlanObj?.title,
                todayKey = todayKey,
                onBackToParent = returnToParentPlanId?.let { pid ->
                    {
                        val parent = todoData.activePlans().firstOrNull { it.id == pid }
                        returnToParentPlanId = null
                        if (parent != null) {
                            editingPlan = parent
                        } else {
                            showPlanEditor = false
                        }
                    }
                },
                onToggleSubPlan = ::handleTogglePlan,
                onAddSubPlan = livePlan?.takeIf { it.parentId == null }?.let { parent ->
                    { subTitle -> plugin.todoRepository.addSubPlan(parent.id, subTitle) }
                },
                onEditSubPlan = livePlan?.takeIf { it.parentId == null }?.let { parent ->
                    { sub ->
                        returnToParentPlanId = parent.id
                        editingPlan = sub
                    }
                },
                onDeleteSubPlan = { subId -> plugin.todoRepository.deletePlan(subId) },
                onSendToTodayTodo = livePlan?.let { target ->
                    {
                        handleSendPlanToToday(target)
                        if (returnToParentPlanId == null) {
                            showPlanEditor = false
                        }
                    }
                },
                onDelete = livePlan?.let { target ->
                    {
                        val deleted = plugin.todoRepository.deletePlan(target.id)
                        val backParentId = returnToParentPlanId
                        if (backParentId != null) {
                            returnToParentPlanId = null
                            editingPlan = todoData.activePlans().firstOrNull { it.id == backParentId }
                            if (editingPlan == null) showPlanEditor = false
                        } else {
                            showPlanEditor = false
                        }
                        if (deleted != null) {
                            val label = deleted.title.take(14) + if (deleted.title.length > 14) "…" else ""
                            actionBanner = ActionBannerState(
                                id = System.nanoTime(),
                                message = "已删除「$label」",
                                actionLabel = "撤销",
                                onAction = { plugin.todoRepository.restorePlan(deleted) },
                            )
                        }
                    }
                },
                onDismiss = {
                    showPlanEditor = false
                    returnToParentPlanId = null
                },
                onSave = { title, note, horizonType, periodKey, pinned, initialSubPlans, autoSaved, closeSheet ->
                    val initial = editingPlan
                    if (initial == null) {
                        plugin.todoRepository.addPlanWithSubPlans(
                            title = title,
                            note = note,
                            horizonType = horizonType,
                            periodKey = periodKey,
                            pinned = pinned,
                            subPlanTitles = initialSubPlans,
                        )
                    } else {
                        plugin.todoRepository.updatePlan(initial.id) { current ->
                            val periodChanged = horizonType != initial.horizonType || periodKey != initial.periodKey
                            current.copy(
                                title = editedField(initial.title.trim(), title, current.title),
                                note = editedField(initial.note.trim(), note, current.note),
                                horizonType = if (periodChanged) horizonType else current.horizonType,
                                periodKey = if (periodChanged) periodKey else current.periodKey,
                                pinned = editedField(initial.pinned, pinned, current.pinned),
                            )
                        }
                    }
                    if (closeSheet) {
                        showPlanEditor = false
                        returnToParentPlanId = null
                    }
                    if (autoSaved) {
                        Toast.makeText(activity, "已自动保存", Toast.LENGTH_SHORT).show()
                    }
                },
            )
        }

        if (showThoughtEditor) {
            val liveThought = editingThought?.let { et ->
                thoughtData.activeThoughts().firstOrNull { it.id == et.id } ?: et
            }
            ThoughtEditorSheet(
                editingThought = editingThought,
                onDelete = liveThought?.let { target ->
                    {
                        val deleted = plugin.thoughtRepository.deleteThought(target.id)
                        showThoughtEditor = false
                        editingThought = null
                        if (deleted != null) {
                            val label = deleted.title.take(14) + if (deleted.title.length > 14) "…" else ""
                            actionBanner = ActionBannerState(
                                id = System.nanoTime(),
                                message = "已删除思考「$label」",
                                actionLabel = "撤销",
                                onAction = { plugin.thoughtRepository.restoreThought(deleted) },
                            )
                        }
                    }
                },
                onDismiss = {
                    showThoughtEditor = false
                    editingThought = null
                },
                onSave = { title, content, pinned, autoSaved, closeSheet ->
                    val initial = editingThought
                    if (initial == null) {
                        plugin.thoughtRepository.addThought(
                            title = title,
                            content = content,
                            pinned = pinned,
                        )
                    } else {
                        plugin.thoughtRepository.updateThought(initial.id) { current ->
                            current.copy(
                                title = editedField(initial.title.trim(), title, current.title),
                                content = editedField(initial.content.trimEnd(), content, current.content),
                                pinned = editedField(initial.pinned, pinned, current.pinned),
                            )
                        }
                    }
                    if (closeSheet) {
                        showThoughtEditor = false
                        editingThought = null
                    }
                    if (autoSaved) {
                        Toast.makeText(activity, "已自动保存", Toast.LENGTH_SHORT).show()
                    }
                },
            )
        }

        if (showJournalEditor) {
            val liveJournal = editingJournal?.let { ej ->
                journalData.activeEntries().firstOrNull { it.id == ej.id } ?: ej
            }
            JournalEditorSheet(
                editingEntry = editingJournal,
                todayKey = todayKey,
                onDelete = liveJournal?.let { target ->
                    {
                        val deleted = plugin.journalRepository.deleteEntry(target.id)
                        showJournalEditor = false
                        editingJournal = null
                        if (deleted != null) {
                            val label = deleted.title.ifBlank { deleted.dateKey }.take(14)
                            actionBanner = ActionBannerState(
                                id = System.nanoTime(),
                                message = "已删除日记「$label」",
                                actionLabel = "撤销",
                                onAction = { plugin.journalRepository.restoreEntry(deleted) },
                            )
                        }
                    }
                },
                onDismiss = {
                    showJournalEditor = false
                    editingJournal = null
                },
                onSave = { dateKey, title, content, mood, autoSaved, closeSheet ->
                    val initial = editingJournal
                    if (initial == null) {
                        plugin.journalRepository.addEntry(
                            dateKey = dateKey,
                            title = title,
                            content = content,
                            mood = mood,
                        )
                    } else {
                        plugin.journalRepository.updateEntry(initial.id) { current ->
                            current.copy(
                                dateKey = editedField(initial.dateKey, dateKey, current.dateKey),
                                title = editedField(initial.title.trim(), title, current.title),
                                content = editedField(initial.content.trimEnd(), content, current.content),
                                mood = editedField(initial.mood, mood, current.mood),
                            )
                        }
                    }
                    if (closeSheet) {
                        showJournalEditor = false
                        editingJournal = null
                    }
                    if (autoSaved) {
                        Toast.makeText(activity, "已自动保存", Toast.LENGTH_SHORT).show()
                    }
                },
            )
        }

        if (showRewardEditor) {
            val liveReward = editingRewardItem?.let { er ->
                rewardData.activeRewards().firstOrNull { it.id == er.id } ?: er
            }
            RewardItemEditorSheet(
                editing = liveReward,
                onDismiss = {
                    showRewardEditor = false
                    editingRewardItem = null
                },
                onSave = { initial, draft, autoSaved ->
                    val saved = plugin.rewardRepository.saveRewardItem(initial, draft)
                    if (saved != null) {
                        val msg = if (autoSaved) "已自动保存" else "已保存奖励「${saved.name}」"
                        Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show()
                    }
                },
                onDelete = liveReward?.let { target ->
                    {
                        plugin.rewardRepository.deleteRewardItem(target.id)
                        showRewardEditor = false
                        editingRewardItem = null
                        Toast.makeText(activity, "已删除奖励项", Toast.LENGTH_SHORT).show()
                    }
                },
            )
        }

        val quickRescheduleTarget = reschedulingTodo
        if (quickRescheduleTarget != null) {
            QuickPlanDialog(
                todo = quickRescheduleTarget,
                todayKey = todayKey,
                onSelectPlan = { sc, tgt ->
                    plugin.todoRepository.setTodoPlan(quickRescheduleTarget.id, sc, tgt)
                },
                onDismiss = { reschedulingTodo = null },
            )
        }
    }
    }
}

@Composable
private fun AppleFloatingDock(
    currentTab: MainTab,
    onSelectTab: (MainTab) -> Unit,
    dockWidth: Dp = 256.dp,
    modifier: Modifier = Modifier,
) {
    val studio = MaterialTheme.studioColors
    val density = LocalDensity.current
    val tabs = remember {
        listOf(
            MainTab.TODOS to "待办",
            MainTab.PLANS to "规划",
            MainTab.THOUGHTS to "思考",
            MainTab.REWARDS to "积分",
        )
    }
    val selectedIdx = tabs.indexOfFirst { it.first == currentTab }.coerceAtLeast(0)

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.5.dp, studio.hairlineStrong),
        shadowElevation = if (studio.isDark) 0.dp else 6.dp,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .padding(4.dp)
                .width((dockWidth - 8.dp).coerceAtLeast(208.dp))
                .height(44.dp),
        ) {
            val segmentWidth = maxWidth / tabs.size
            val segmentWidthPx = with(density) { segmentWidth.toPx() }
            val thumbTranslationX by animateFloatAsState(
                targetValue = segmentWidthPx * selectedIdx,
                animationSpec = TodoMotion.SpringSnappy,
                label = "dockThumbTranslationX",
            )

            Box(
                modifier = Modifier
                    .width(segmentWidth)
                    .fillMaxHeight()
                    .graphicsLayer {
                        translationX = thumbTranslationX
                    }
                    .clip(RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.primary),
            )

            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                tabs.forEach { (tab, label) ->
                    val selected = currentTab == tab
                    val textColor by animateColorAsState(
                        targetValue = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                        animationSpec = tween(180),
                        label = "dockLabelColor",
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(24.dp))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { onSelectTab(tab) },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = textColor,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }
}

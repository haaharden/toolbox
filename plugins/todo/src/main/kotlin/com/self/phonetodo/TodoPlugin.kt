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
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.foundation.layout.offset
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
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.self.phonetodo.data.SettingsRepository
import com.self.phonetodo.data.TodoRepository
import com.self.phonetodo.data.UsageRepository
import com.self.phonetodo.domain.PlannerEngine
import com.self.phonetodo.domain.ReminderCalculator
import com.self.phonetodo.model.PhoneTodoComponentNames
import com.self.phonetodo.model.PhoneTodoRuntimeHost
import com.self.phonetodo.model.Plan
import com.self.phonetodo.model.PlanScope
import com.self.phonetodo.model.PlanStatus
import com.self.phonetodo.model.ThemeMode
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
import com.self.phonetodo.ui.components.TodoHaptics
import com.self.phonetodo.ui.components.TodoMotion
import com.self.phonetodo.ui.components.applePress
import com.self.phonetodo.ui.importer.ImportScreen
import com.self.phonetodo.ui.memo.MemoScreen
import com.self.phonetodo.ui.plan.PlanEditorSheet
import com.self.phonetodo.ui.plan.PlanScreen
import com.self.phonetodo.ui.settings.SettingsActions
import com.self.phonetodo.ui.settings.SettingsScreen
import com.self.phonetodo.ui.settings.SettingsUiState
import com.self.phonetodo.ui.stats.StatsScreen
import com.self.phonetodo.ui.theme.PhoneToDoTheme
import com.self.phonetodo.ui.todo.HabitManagerScreen
import com.self.phonetodo.ui.todo.QuickPlanDialog
import com.self.phonetodo.ui.todo.TodoEditorSheet
import com.self.phonetodo.ui.todo.TodoScreen
import com.self.phonetodo.update.ReleaseUpdateInfo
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

private enum class MainTab { TODOS, PLANS, MEMOS }
private enum class OverlayPage { NONE, STATS, IMPORT, SETTINGS, HABITS }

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
    override val subtitle: String = "待办、个人规划、习惯与碎碎念"
    override val icon = Icons.Rounded.CheckCircleOutline
    override val accentColor: Color = Color(0xFF2EA88D)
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
            id = "open_todo_memos",
            shortLabel = "记碎碎念",
            longLabel = "快速记录一条碎碎念",
            extras = mapOf(
                "toolbox_plugin" to PLUGIN_ID,
                PhoneTodoComponentNames.EXTRA_OPEN_TAB to "memos",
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
    lateinit var usageRepository: UsageRepository
        private set
    lateinit var reminderScheduler: ReminderScheduler
        private set
    lateinit var unlockBannerController: UnlockBannerController
        private set
    lateinit var githubSyncManager: GithubSyncManager
        private set

    private var syncDebounceJob: Job? = null

    private var hasOverlayPermState by mutableStateOf(false)
    private var requestedTabState by mutableStateOf<MainTab?>(null)
    private var requestedOpenStatsState by mutableStateOf(false)
    private var requestedTodoIdState by mutableStateOf<String?>(null)
    private var resumeTickState by mutableIntStateOf(0)

    internal fun requireTodoRepository(): TodoRepository {
        val app = appRef ?: error("TodoPlugin has no Application bound")
        onActivate(app)
        return todoRepository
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
        )

        todoRepository.onDataMutated = { data, triggerSync ->
            reminderScheduler.syncAll(data, fireMissed = false)
            refreshWidgetAsync()
            if (triggerSync && settingsRepository.settings.value.githubSyncEnabled) {
                scheduleDebouncedSync()
            }
        }

        if (settingsRepository.settings.value.githubUpdateRepo == "haaharden/phone-todo") {
            settingsRepository.update { it.copy(githubUpdateRepo = "haaharden/toolbox") }
        }

        reminderScheduler.syncAll(fireMissed = true)
        usageRepository.refresh()
        activatedFlag = true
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
        reminderScheduler.syncAll(fireMissed = true)
        checkMemoTidyReminder()
        syncIfStale()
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
            "memos" -> {
                requestedTabState = MainTab.MEMOS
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
        if (activatedFlag) todoRepository.toggleTodoDone(todoId)
    }

    override fun snoozeReminder(todoId: String, minutes: Long) {
        if (activatedFlag) todoRepository.snoozeReminder(todoId, minutes)
    }

    override fun advanceReminderAfterFired(todoId: String, firedAt: Long) {
        if (activatedFlag) todoRepository.advanceReminderAfterFired(todoId, firedAt)
    }

    override fun syncReminders(fireMissed: Boolean) {
        if (activatedFlag && enabledFlag) reminderScheduler.syncAll(fireMissed = fireMissed)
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
        reminderScheduler.syncAll(fireMissed = true)
        checkMemoTidyReminder()
    }

    fun checkMemoTidyReminder(nowMs: Long = System.currentTimeMillis()) {
        val app = appRef ?: return
        if (!activatedFlag || !enabledFlag) return
        val s = settingsRepository.settings.value
        val data = todoRepository.data.value
        val today = PlannerEngine.todayDayKey(nowMs)
        val status = PlannerEngine.evaluateMemoTidy(
            activeMemos = data.activeMemos(),
            memoLastTidiedAt = data.memoLastTidiedAt,
            enabled = s.memoTidyEnabled,
            threshold = s.memoTidyThreshold,
            maxDays = s.memoTidyMaxDays,
            lastRemindedDay = s.memoLastRemindedDay,
            nowMs = nowMs,
        )
        if (status.needsTidy && !status.snoozedToday) {
            NotificationHelper.showMemoTidyNotification(app, status.bannerTitle, status.bannerSubtitle)
            settingsRepository.update { it.copy(memoLastRemindedDay = today) }
        }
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

    fun syncIfStale(minIntervalMs: Long = 60_000L) {
        if (!activatedFlag || !enabledFlag) return
        val s = settingsRepository.settings.value
        if (!s.githubSyncEnabled) return
        val last = s.lastSyncAt ?: 0L
        if (System.currentTimeMillis() - last < minIntervalMs) return
        pluginScope.launch {
            githubSyncManager.syncNow()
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
        val settings by settingsRepository.settings.collectAsState()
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
        val activeMemos = remember(data) { data.activeMemos() }
        val tidyStatus = remember(activeMemos, data.memoLastTidiedAt, settings) {
            PlannerEngine.evaluateMemoTidy(
                activeMemos = activeMemos,
                memoLastTidiedAt = data.memoLastTidiedAt,
                enabled = settings.memoTidyEnabled,
                threshold = settings.memoTidyThreshold,
                maxDays = settings.memoTidyMaxDays,
                lastRemindedDay = settings.memoLastRemindedDay,
                nowMs = nowMs,
            )
        }
        val statusText = when {
            tidyStatus.needsTidy -> "今日 $todayPending 项待办 · ${activeMemos.size} 条碎碎念待收纳"
            todayPending > 0 && activePlansCount > 0 -> "今日 $todayPending 项待办 · 进行中规划 $activePlansCount 项"
            todayPending > 0 -> "今日 $todayPending 项待办 · 碎碎念 ${activeMemos.size} 条"
            activePlansCount > 0 -> "今日待办已清零 · 进行中规划 $activePlansCount 项"
            activeMemos.isNotEmpty() -> "今日待办已清零 · 碎碎念 ${activeMemos.size} 条"
            else -> "今日待办已清零，轻松状态"
        }
        return PluginSummary(
            statusText = statusText,
            badgeCount = todayPending,
            hasAlertDot = tidyStatus.needsTidy,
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
    requestedOpenStats: Boolean,
    onRequestedOpenStatsConsumed: () -> Unit,
    requestedTodoId: String?,
    onRequestedTodoIdConsumed: () -> Unit,
) {
    val todoData by plugin.todoRepository.data.collectAsState()
    val recoveryNotice by plugin.todoRepository.recoveryNotice.collectAsState()
    val usageOverview by plugin.usageRepository.overview.collectAsState()
    val settings by plugin.settingsRepository.settings.collectAsState()
    val isMonitorRunning = HostComponentBridge.getOrNull()?.todoServiceRunning?.collectAsState()?.value ?: false
    val scope = rememberCoroutineScope()

    val view = LocalView.current
    var currentTab by remember { mutableStateOf(MainTab.TODOS) }
    var overlayPage by remember { mutableStateOf(OverlayPage.NONE) }
    var lastOverlayPage by remember { mutableStateOf(OverlayPage.SETTINGS) }
    if (overlayPage != OverlayPage.NONE) {
        lastOverlayPage = overlayPage
    }
    var selectedCategoryFilter by remember { mutableStateOf<String?>(null) }
    var latestRelease by remember { mutableStateOf<ReleaseUpdateInfo?>(null) }
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var actionBanner by remember { mutableStateOf<ActionBannerState?>(null) }

    var showTodoEditor by remember { mutableStateOf(false) }
    var editingTodo by remember { mutableStateOf<Todo?>(null) }
    var todoEditorDefaultPlanId by remember { mutableStateOf<String?>(null) }
    var reschedulingTodo by remember { mutableStateOf<Todo?>(null) }

    var showPlanEditor by remember { mutableStateOf(false) }
    var editingPlan by remember { mutableStateOf<Plan?>(null) }
    var returnToParentPlanId by remember { mutableStateOf<String?>(null) }

    var isAllTodoView by remember { mutableStateOf(false) }
    var activeViewedDay by remember { mutableStateOf(PlannerEngine.todayDayKey()) }
    var activeIsToday by remember { mutableStateOf(true) }

    val todayKey = remember(nowMillis) { PlannerEngine.todayDayKey(nowMillis) }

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
            if (res.advancedNextAt != null) {
                val tz = prev.reminder?.timeZone ?: settings.defaultTimeZone
                val nextLabel = ReminderCalculator.formatIn(res.advancedNextAt, tz)
                actionBanner = ActionBannerState(
                    id = System.nanoTime(),
                    message = "已完成本次 · 下次 $nextLabel",
                    actionLabel = "撤销",
                    onAction = { plugin.todoRepository.restoreTodo(prev) },
                )
            } else if (res.autoCompletedParentTitle != null) {
                val pTitle = res.autoCompletedParentTitle.take(12)
                actionBanner = ActionBannerState(
                    id = System.nanoTime(),
                    message = "子任务全清 · 已完成「$pTitle」",
                    actionLabel = "撤销",
                    onAction = { plugin.todoRepository.restoreTodo(prev) },
                )
            } else if (!prev.done) {
                val label = prev.text.take(14) + if (prev.text.length > 14) "…" else ""
                actionBanner = ActionBannerState(
                    id = System.nanoTime(),
                    message = "已完成「$label」",
                    actionLabel = "撤销",
                    onAction = { plugin.todoRepository.restoreTodo(prev) },
                )
            }
        }
    }

    fun handleTogglePlan(id: String) {
        val res = plugin.todoRepository.togglePlanDone(id)
        if (res != null) {
            val prev = res.previous
            if (res.autoCompletedParentTitle != null) {
                val pTitle = res.autoCompletedParentTitle.take(12)
                actionBanner = ActionBannerState(
                    id = System.nanoTime(),
                    message = "子规划全清 · 已完成「$pTitle」",
                    actionLabel = "撤销",
                    onAction = { plugin.todoRepository.restorePlan(prev) },
                )
            } else if (!prev.isCompleted()) {
                val label = prev.title.take(14) + if (prev.title.length > 14) "…" else ""
                actionBanner = ActionBannerState(
                    id = System.nanoTime(),
                    message = "已完成「$label」",
                    actionLabel = "撤销",
                    onAction = { plugin.todoRepository.restorePlan(prev) },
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

    LaunchedEffect(requestedTab) {
        if (requestedTab != null) {
            currentTab = requestedTab
            overlayPage = OverlayPage.NONE
            onRequestedTabConsumed()
        }
    }

    LaunchedEffect(requestedOpenStats) {
        if (requestedOpenStats) {
            openStatsOverlay()
            onRequestedOpenStatsConsumed()
        }
    }

    LaunchedEffect(requestedTodoId, todoData) {
        if (requestedTodoId != null) {
            val target = todoData.activeTodos().firstOrNull { it.id == requestedTodoId }
            currentTab = MainTab.TODOS
            overlayPage = OverlayPage.NONE
            if (target != null) {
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

    BackHandler(enabled = overlayPage == OverlayPage.NONE && !showTodoEditor && !showPlanEditor && currentTab != MainTab.TODOS) {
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
    val allPendingCount = remember(todoData) { todoData.activeTodos().count { !it.done && it.parentId == null } }
    val activeMemos = remember(todoData) { todoData.activeMemos() }
    val archivedMemos = remember(todoData) { todoData.archivedMemos() }
    val memoTidyStatus = remember(activeMemos, todoData.memoLastTidiedAt, settings, nowMillis) {
        PlannerEngine.evaluateMemoTidy(
            activeMemos = activeMemos,
            memoLastTidiedAt = todoData.memoLastTidiedAt,
            enabled = settings.memoTidyEnabled,
            threshold = settings.memoTidyThreshold,
            maxDays = settings.memoTidyMaxDays,
            lastRemindedDay = settings.memoLastRemindedDay,
            nowMs = nowMillis,
        )
    }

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
                            Triple("所有待办", if (allPendingCount > 0) "$allPendingCount 项" else "", false)
                        } else {
                            Triple(
                                if (activeIsToday) "今日待办" else "日待办",
                                todayFormatted,
                                false,
                            )
                        }

                        MainTab.PLANS -> Triple(
                            "规划",
                            if (activePlanCount > 0) "$activePlanCount 项" else "",
                            false,
                        )

                        MainTab.MEMOS -> {
                            val sub = if (memoTidyStatus.needsTidy) {
                                "未收纳 ${memoTidyStatus.activeCount} 条 · 建议收纳"
                            } else if (memoTidyStatus.activeCount > 0) {
                                "${memoTidyStatus.activeCount} 条"
                            } else {
                                ""
                            }
                            Triple("碎碎念", sub, memoTidyStatus.needsTidy)
                        }
                    }
                    Text(
                        text = topTitle,
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (topSub.isNotBlank()) {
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
                when (currentTab) {
                    MainTab.TODOS -> TodoScreen(
                        todoData = todoData,
                        usageOverview = usageOverview,
                        settings = settings,
                        nowMillis = nowMillis,
                        hasOverlayPermission = hasOverlayPermission,
                        isMonitorRunning = isMonitorRunning,
                        isTopScreen = overlayPage == OverlayPage.NONE && !showTodoEditor && !showPlanEditor && reschedulingTodo == null,
                        selectedCategoryFilter = selectedCategoryFilter,
                        onSelectCategoryFilter = { selectedCategoryFilter = it },
                        onTodoContextChanged = { allView, viewedDay, isToday ->
                            isAllTodoView = allView
                            activeViewedDay = viewedDay
                            activeIsToday = isToday
                        },
                        onToggleTodo = ::handleToggleTodo,
                        onEditTodo = {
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
                        onToggleHabitCheck = { hid, dayKey ->
                            plugin.todoRepository.toggleHabitCheck(hid, dayKey)
                        },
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

                    MainTab.MEMOS -> MemoScreen(
                        activeMemos = activeMemos,
                        archivedMemos = archivedMemos,
                        activePlans = activePlans,
                        tidyStatus = memoTidyStatus,
                        nowMillis = nowMillis,
                        onAddMemo = { plugin.todoRepository.addMemo(it) },
                        onUpdateMemo = { id, text -> plugin.todoRepository.updateMemo(id, text) },
                        onArchiveMemo = { memo ->
                            val prev = plugin.todoRepository.archiveMemo(memo.id)
                            if (prev != null) {
                                actionBanner = ActionBannerState(
                                    id = System.nanoTime(),
                                    message = "已收纳这条碎碎念",
                                    actionLabel = "撤销",
                                    onAction = { plugin.todoRepository.unarchiveMemo(prev.id) },
                                )
                            }
                        },
                        onUnarchiveMemo = { plugin.todoRepository.unarchiveMemo(it) },
                        onArchiveAll = {
                            val n = plugin.todoRepository.archiveAllActiveMemos()
                            if (n > 0) Toast.makeText(activity, "已收纳 $n 条碎碎念", Toast.LENGTH_SHORT).show()
                        },
                        onConvertToTodo = { memo ->
                            plugin.todoRepository.convertMemoToTodo(memo.id, PlanScope.BACKLOG, null)
                            Toast.makeText(activity, "已转入所有待办并收纳", Toast.LENGTH_SHORT).show()
                        },
                        onConvertToNewPlan = { memo ->
                            val created = plugin.todoRepository.convertMemoToPlan(memo.id)
                            if (created != null) {
                                Toast.makeText(activity, "已转入规划并收纳", Toast.LENGTH_SHORT).show()
                            }
                        },
                        onAppendToPlanNote = { memo, planId ->
                            if (plugin.todoRepository.appendMemoToPlanNote(memo.id, planId)) {
                                Toast.makeText(activity, "已追加到规划思路并收纳", Toast.LENGTH_SHORT).show()
                            }
                        },
                        onDeleteMemo = { memo ->
                            val deleted = plugin.todoRepository.deleteMemo(memo.id)
                            if (deleted != null) {
                                actionBanner = ActionBannerState(
                                    id = System.nanoTime(),
                                    message = "已删除碎碎念",
                                    actionLabel = "撤销",
                                    onAction = { plugin.todoRepository.restoreMemo(deleted) },
                                )
                            }
                        },
                        onClearArchived = {
                            val n = plugin.todoRepository.clearArchivedMemos()
                            if (n > 0) Toast.makeText(activity, "已清空 $n 条归档", Toast.LENGTH_SHORT).show()
                        },
                        onSnoozeToday = {
                            val todayStr = PlannerEngine.todayDayKey(nowMillis)
                            plugin.settingsRepository.update { it.copy(memoLastRemindedDay = todayStr) }
                            Toast.makeText(activity, "今日已暂停收纳提醒", Toast.LENGTH_SHORT).show()
                        },
                        onOpenSettings = { overlayPage = OverlayPage.SETTINGS },
                    )
                }
            }
        }

        // Bottom Floating 3-Tab Dock + Context-Aware FAB
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 16.dp)
                .fillMaxWidth(),
        ) {
            AppleFloatingDock(
                currentTab = currentTab,
                showMemoBadge = memoTidyStatus.needsTidy,
                onSelectTab = { next ->
                    if (next != currentTab) {
                        TodoHaptics.tick(view)
                        currentTab = next
                    }
                },
                modifier = Modifier.align(Alignment.CenterStart),
            )

            AnimatedVisibility(
                visible = currentTab == MainTab.TODOS || currentTab == MainTab.PLANS,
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
                                if (currentTab == MainTab.PLANS) {
                                    returnToParentPlanId = null
                                    editingPlan = null
                                    showPlanEditor = true
                                } else {
                                    editingTodo = null
                                    todoEditorDefaultPlanId = null
                                    showTodoEditor = true
                                }
                            },
                        ),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Rounded.Add,
                            contentDescription = if (currentTab == MainTab.PLANS) "新建规划" else "新建待办",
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
                            onToggleHabitCheck = { hid, dk -> plugin.todoRepository.toggleHabitCheck(hid, dk) },
                            onDeleteHabit = { plugin.todoRepository.deleteHabit(it) },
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
                                latestRelease = latestRelease,
                            ),
                            actions = SettingsActions(
                                onReleaseChecked = { latestRelease = it },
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
            visible = actionBanner != null && !showTodoEditor && !showPlanEditor,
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
                                color = MaterialTheme.colorScheme.primary,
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
                subtasks = liveSubtasks,
                onToggleSubtask = { subId -> plugin.todoRepository.toggleTodoDone(subId) },
                onAddSubtask = liveEditing?.let { parent ->
                    { subText -> plugin.todoRepository.addSubtask(parent.id, subText) }
                },
                onEditSubtask = { sub ->
                    editingTodo = sub
                    todoEditorDefaultPlanId = sub.planId
                },
                onSetSubtaskPlan = { subId, sc, tgt -> plugin.todoRepository.setTodoPlan(subId, sc, tgt) },
                onDeleteSubtask = { subId -> plugin.todoRepository.deleteTodo(subId) },
                onDismiss = { showTodoEditor = false },
                onSave = { text, catId, reminder, strongAlert, pinned, pScope, pTarget, pId, autoSaved, closeSheet ->
                    val target = liveEditing
                    if (target == null) {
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
                    } else {
                        plugin.todoRepository.updateTodo(
                            target.copy(
                                text = text.trim(),
                                categoryId = catId,
                                reminder = reminder,
                                strongAlert = strongAlert,
                                pinned = pinned,
                                planScope = pScope,
                                planTarget = pTarget,
                                planId = pId,
                            ),
                        )
                    }
                    if (closeSheet) {
                        showTodoEditor = false
                    }
                    if (autoSaved) {
                        Toast.makeText(activity, "已自动保存", Toast.LENGTH_SHORT).show()
                    }
                },
                onDelete = liveEditing?.let { target ->
                    {
                        val deleted = plugin.todoRepository.deleteTodo(target.id)
                        showTodoEditor = false
                        if (deleted != null) {
                            val label = deleted.text.take(14) + if (deleted.text.length > 14) "…" else ""
                            actionBanner = ActionBannerState(
                                id = System.nanoTime(),
                                message = "已删除「$label」",
                                actionLabel = "撤销",
                                onAction = { plugin.todoRepository.restoreTodo(deleted) },
                            )
                        }
                    }
                },
                onFinishPermanently = liveEditing?.let { target ->
                    {
                        val finished = plugin.todoRepository.finishTodoPermanently(target.id)
                        showTodoEditor = false
                        if (finished != null) {
                            val label = finished.text.take(14) + if (finished.text.length > 14) "…" else ""
                            actionBanner = ActionBannerState(
                                id = System.nanoTime(),
                                message = "已结束重复「$label」",
                                actionLabel = "撤销",
                                onAction = { plugin.todoRepository.restoreTodo(finished) },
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
                editingPlan = livePlan,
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
                onToggleSubPlan = { subId -> plugin.todoRepository.togglePlanDone(subId) },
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
                    if (livePlan == null) {
                        plugin.todoRepository.addPlanWithSubPlans(
                            title = title,
                            note = note,
                            horizonType = horizonType,
                            periodKey = periodKey,
                            pinned = pinned,
                            subPlanTitles = initialSubPlans,
                        )
                    } else {
                        plugin.todoRepository.updatePlan(
                            livePlan.copy(
                                title = title,
                                note = note,
                                horizonType = horizonType,
                                periodKey = periodKey,
                                pinned = pinned,
                            ),
                        )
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

@Composable
private fun AppleFloatingDock(
    currentTab: MainTab,
    showMemoBadge: Boolean,
    onSelectTab: (MainTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tabs = remember {
        listOf(
            MainTab.TODOS to "待办",
            MainTab.PLANS to "规划",
            MainTab.MEMOS to "碎碎念",
        )
    }
    val selectedIdx = tabs.indexOfFirst { it.first == currentTab }.coerceAtLeast(0)

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 8.dp,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .padding(4.dp)
                .width(228.dp)
                .height(44.dp),
        ) {
            val segmentWidth = maxWidth / tabs.size
            val thumbOffset by animateDpAsState(
                targetValue = segmentWidth * selectedIdx,
                animationSpec = TodoMotion.SpringDpSnappy,
                label = "dockThumbOffset",
            )

            Box(
                modifier = Modifier
                    .offset(x = thumbOffset)
                    .width(segmentWidth)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.onBackground),
            )

            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                tabs.forEach { (tab, label) ->
                    val selected = currentTab == tab
                    val textColor by animateColorAsState(
                        targetValue = if (selected) MaterialTheme.colorScheme.background else MaterialTheme.colorScheme.onSurfaceVariant,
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
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = textColor,
                            )
                            if (tab == MainTab.MEMOS && showMemoBadge) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.secondary),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

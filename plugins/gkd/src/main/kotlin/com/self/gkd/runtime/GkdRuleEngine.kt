package com.self.gkd.runtime

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Region
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.SystemClock
import android.util.DisplayMetrics
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import com.self.gkd.data.GkdRepository
import com.self.gkd.data.GkdRuleInputs
import com.self.gkd.engine.GkdSelector
import com.self.gkd.engine.GkdSelectorMatcher
import com.self.gkd.engine.GkdSelectorParser
import com.self.gkd.engine.GkdSubscriptionParser
import com.self.gkd.engine.NodeAdapter
import com.self.gkd.engine.QueryResult
import com.self.gkd.model.BUILTIN_SPLASH_SUB_ID
import com.self.gkd.model.CUSTOM_RULES_SUB_ID
import com.self.gkd.model.GkdGlobalGroupAppRule
import com.self.gkd.model.GkdGroupPolicy
import com.self.gkd.model.GkdIntRangeFilter
import com.self.gkd.model.GkdOverrideKeys
import com.self.gkd.model.GkdRawApp
import com.self.gkd.model.GkdRawGroup
import com.self.gkd.model.GkdRawRule
import com.self.gkd.model.GkdRawSubscription
import com.self.gkd.model.GkdRulePosition
import com.self.gkd.model.GkdSettings
import com.self.gkd.model.GkdStringSetFilter
import com.self.gkd.model.GkdTriggerLog
import com.self.toolbox.pluginapi.HostAccessibilityBridge
import com.self.toolbox.pluginapi.HostAccessibilityConnectionListener
import com.self.toolbox.pluginapi.HostAccessibilityEventListener
import com.self.toolbox.pluginapi.HostComponentBridge
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class GkdEngineStatus(
    val running: Boolean = false,
    val currentPackage: String = "",
    val currentActivity: String = "",
    val compiledAppCount: Int = 0,
    val compiledRuleCount: Int = 0,
    val lastSkipSummary: String = "",
    val querySummary: String = "",
    val actionOutcome: String = "",
    val checks: Map<String, String> = emptyMap(),
)

data class RuleValidationReport(
    val validGroupCount: Int,
    val validRuleCount: Int,
    val skippedRuleCount: Int,
    val warnings: List<String>,
)

class GkdRuleEngine(private val app: Application, private val repository: GkdRepository) {
    private val lifecycleLock = Any()
    private val dispatcher = Dispatchers.Default.limitedParallelism(1)
    private val mutableStatus = MutableStateFlow(GkdEngineStatus())
    val status: StateFlow<GkdEngineStatus> = mutableStatus.asStateFlow()

    @Volatile private var active: Worker? = null

    fun start() = synchronized(lifecycleLock) {
        if (active != null) return@synchronized
        val worker = Worker()
        active = worker
        mutableStatus.value = GkdEngineStatus(running = true)
        HostAccessibilityBridge.registerConnectionListener(OWNER, worker.connectionListener)
        HostAccessibilityBridge.registerEventListener(OWNER, worker.listener)
        worker.start()
    }

    fun stop() = synchronized(lifecycleLock) {
        val worker = active ?: return@synchronized
        active = null
        HostAccessibilityBridge.unregisterOwnedBy(OWNER)
        worker.stop()
        mutableStatus.update { it.copy(running = false, currentPackage = "", currentActivity = "") }
    }

    fun rebuildRuleIndex() {
        active?.requestRebuild()
    }

    private inner class Worker {
        private val scope = CoroutineScope(SupervisorJob() + dispatcher)
        private val events = Channel<AccessibilityTriggerEvent>(Channel.CONFLATED)
        private val windowTransitions = ConcurrentLinkedQueue<AccessibilityTriggerEvent>()
        private val latestWindow = AtomicReference<AccessibilityTriggerEvent?>()
        private var processedWindow: AccessibilityTriggerEvent? = null
        private var service: AccessibilityService? = null
        private var foreground = GkdForeground()
        private var compiledInputs: GkdRuleInputs? = null
        private var index = CompiledRuleIndex()
        private val state = GkdRuleState()
        private val pending = mutableMapOf<GkdRuleIdentity, PendingAction>()
        private val due = mutableMapOf<GkdRuleIdentity, Long>()
        private var verification: Verification? = null
        private var attempted: AccessibilityNodeInfo? = null
        private var activityHint: AccessibilityTriggerEvent? = null
        private var pageRetryUntil = 0L
        private var lastScan = 0L
        private val registeredActivities = lru<Pair<String, String>, Boolean>(512)
        private val appKinds = lru<String, AppKind>(256)
        private val appLabels = lru<String, String>(256)
        private val routedRules = lru<String, List<CompiledRule>>(128)
        private val versions = lru<String, InstalledVersionEntry>(128)
        private val launcherIds by lazy(LazyThreadSafetyMode.NONE) {
            runCatching {
                val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                app.packageManager.queryIntentActivities(intent, 0).mapNotNull { it.activityInfo?.packageName }.toSet()
            }.getOrNull()
        }

        val listener = HostAccessibilityEventListener { service, event ->
            val type = event.eventType
            if (type !in TRIGGER_TYPES || service !== HostAccessibilityBridge.service) return@HostAccessibilityEventListener
            val snapshot = AccessibilityTriggerEvent(
                type, event.packageName?.toString().orEmpty(), event.className?.toString().orEmpty(), event.eventTime, event.windowId,
            )
            if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || type == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
                recordTransition(snapshot)
            } else events.trySend(snapshot)
        }

        val connectionListener = object : HostAccessibilityConnectionListener {
            override fun onServiceConnected(service: AccessibilityService) = recordConnectionChange()
            override fun onServiceDisconnected() = recordConnectionChange()
        }

        private fun recordConnectionChange() {
            recordTransition(AccessibilityTriggerEvent(CONNECTION_CHANGED, "", "", SystemClock.uptimeMillis()))
        }

        private fun recordTransition(snapshot: AccessibilityTriggerEvent) {
            // Preserve every transition and invalidate actions before waking the evaluator.
            latestWindow.set(snapshot)
            windowTransitions.add(snapshot)
            events.trySend(snapshot)
        }

        fun start() {
            scope.launch {
                repository.ruleInputs.collect {
                    refreshIndex(it)
                    events.trySend(AccessibilityTriggerEvent(INPUTS_CHANGED, "", "", SystemClock.uptimeMillis()))
                }
            }
            scope.launch { consumeEvents() }
        }

        fun stop() {
            events.close()
            scope.cancel()
        }

        fun requestRebuild() {
            scope.launch {
                refreshIndex(repository.ruleInputs.value, force = true)
                events.trySend(AccessibilityTriggerEvent(INPUTS_CHANGED, "", "", SystemClock.uptimeMillis()))
            }
        }

        private fun refreshIndex(inputs: GkdRuleInputs, force: Boolean = false) {
            val previous = compiledInputs
            if (previous === inputs && !force) return
            if (force || previous == null || previous.metas !== inputs.metas || previous.subscriptions !== inputs.subscriptions ||
                previous.settings.groupOverrides != inputs.settings.groupOverrides
            ) {
                index = compileRules(inputs)
                routedRules.clear()
                pending.clear()
                publish { it.copy(compiledAppCount = index.byAppId.size, compiledRuleCount = index.ruleCount) }
            }
            clearTasks()
            compiledInputs = inputs
        }

        private suspend fun consumeEvents() {
            var retryAt = Long.MAX_VALUE
            while (true) {
                scope.coroutineContext.ensureActive()
                val timer = AccessibilityTriggerEvent(TIMER, "", "", 0)
                val event = if (retryAt == Long.MAX_VALUE) {
                    events.receiveCatching().getOrNull() ?: break
                } else {
                    val waitMs = retryAt - SystemClock.uptimeMillis()
                    events.tryReceive().getOrNull() ?: if (waitMs <= 0) timer else {
                        withTimeoutOrNull(waitMs) { events.receiveCatching().getOrNull() } ?: timer
                    }
                }
                retryAt = try {
                    evaluate(event)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    Log.w(OWNER, "GKD rule evaluation failed", failure)
                    Long.MAX_VALUE
                }
            }
        }

        private suspend fun evaluate(event: AccessibilityTriggerEvent): Long {
            val currentService = HostAccessibilityBridge.service
            if (currentService !== service) {
                service = currentService
                moveForeground(GkdForeground())
            }
            val timed = event.type == TIMER
            val supportsCacheClear = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
            if (timed && supportsCacheClear) currentService?.clearCache()
            val activeRoot = currentService?.let { readRoot(it, refreshNodes = timed && !supportsCacheClear) }
            reconcileWindow(activeRoot)
            while (true) {
                val transition = windowTransitions.poll() ?: break
                when (transition.type) {
                    CONNECTION_CHANGED -> {
                        activityHint = null
                        moveForeground(GkdForeground())
                        reconcileWindow(activeRoot)
                    }
                    AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                        if (transition.windowId >= 0 &&
                            isRegisteredActivity(transition.packageName, transition.className)
                        ) activityHint = transition
                    }
                }
                clearTasks()
                processedWindow = transition
            }
            val observed = SystemClock.uptimeMillis()
            // An activity event can precede its root. Only bind a short-lived hint to that exact window.
            activityHint?.let { hint ->
                if (currentService == null) activityHint = null
                else if (activeRoot != null && hint.packageName == foreground.packageName && hint.windowId == foreground.currentWindowId) {
                    moveForeground(foreground.confirmActivity(hint.packageName, hint.windowId, hint.className, hint.uptimeMs))
                    if (supportedPage(hint.packageName, foreground.activityId)) pageRetryUntil = observed + 6000
                    activityHint = null
                } else if (observed - hint.uptimeMs !in 0..2000) activityHint = null
            }
            if (currentService == null || activeRoot == null || latestWindow.get() !== processedWindow) {
                clearTasks()
                if (activeRoot == null && protectedApp(event.packageName)) diagnose(event.packageName, "系统没有提供当前窗口，请重新打开应用")
                return if (activityHint != null) observed + RECHECK_MS else Long.MAX_VALUE
            }
            val pkg = foreground.packageName
            if (pkg.isBlank() || (event.packageName.isNotBlank() && event.packageName != pkg &&
                    event.type != AccessibilityEvent.TYPE_WINDOWS_CHANGED)
            ) return nextDeadline()
            val inputs = repository.ruleInputs.value
            val settings = inputs.settings
            if (!mayRun(settings, pkg)) {
                clearTasks()
                return Long.MAX_VALUE
            }
            refreshIndex(inputs)
            val candidates = routedRules.getOrPut(pkg) { routeRules(pkg, settings) }
            val now = SystemClock.uptimeMillis()
            verifyAction(activeRoot, pkg, now)
            val guarded = protectedApp(pkg)
            if (guarded && !supportedPage(pkg, foreground.activityId)) {
                clearTasks()
                if (foreground.activityId.isBlank() && pkg !in status.value.checks) diagnose(pkg, "页面尚未确认，请重新进入广告所在页面")
                return nextDeadline()
            }
            // Coalesce content storms. A silent redraw is covered only during short page-entry bursts.
            if (guarded && event.type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED && now - lastScan < 180) {
                for (rule in candidates) due.putIfAbsent(rule.identity(pkg), lastScan + 180)
                return nextDeadline()
            }
            if (guarded) lastScan = now
            val inspection by lazy(LazyThreadSafetyMode.NONE) { inspectAd(activeRoot, pkg, foreground.activityId) }
            if (event.type != TIMER) due.clear()
            var diagnosis = "当前没有启用的适用规则"
            val version by lazy(LazyThreadSafetyMode.NONE) { installedVersion(pkg) }
            val ordered = if (candidates.size > 1 && candidates.any { it.timing.priorityTime > 0 }) {
                candidates.sortedBy { !state.isPriority(it.identity(pkg), it.timing, foreground, now) }
            } else candidates
            for (rule in ordered) {
                val identity = rule.identity(pkg)
                if (event.type == TIMER && (due[identity] ?: Long.MAX_VALUE) > now) continue
                due.remove(identity)
                val unconfirmedWindow = foreground.activityId.isBlank() && (rule.timing.matchTime ?: 0) > 0
                val hasVersionFilters = rule.hasVersionFilters(pkg)
                if (unconfirmedWindow || !rule.matchesActivity(pkg, foreground.activityId) ||
                    (hasVersionFilters && !rule.matchesVersion(pkg, version))
                ) {
                    pending.remove(identity)
                    continue
                }
                val wait = state.waitBeforeMatch(identity, rule.timing, foreground, now)
                if (wait == null || wait > 0) {
                    pending.remove(identity)
                    if (wait != null) due[identity] = deadline(now, wait)
                    continue
                }
                val root = activeRoot
                val until = rule.timing.automaticUntil(foreground)
                val interval = if (guarded) 550L else RECHECK_MS
                if (now + interval < until || guarded && now + interval < pageRetryUntil) due[identity] = now + interval
                val control = if (guarded) inspection.control else null
                if (guarded && control == null) {
                    diagnosis = inspection.reason
                    pending.remove(identity)
                    continue
                }
                val query = safeQuery(root, rule, pkg, control)
                val target = (query as? QueryResult.Matched)?.node as? AccessibilityNodeAdapter
                if (target == null) {
                    if (query == QueryResult.Incomplete) diagnosis = "节点读取不完整"
                    else if (!guarded) diagnosis = "未找到目标"
                    pending.remove(identity)
                    continue
                }
                if (guarded && attempted == target.rawNode) {
                    diagnosis = "已尝试过此按钮，不会重复点击"
                    continue
                }
                diagnosis = "已找到目标，动作尚未发出"
                val delay = maxOf(rule.actionDelay, when {
                    pkg == WECHAT && control?.kind == AdKind.START -> 800L
                    pkg == WECHAT -> 400L
                    pkg == MUSIC -> 150L
                    else -> 0L
                })
                if (delay > 0) {
                    val actionNow = SystemClock.uptimeMillis()
                    val windowId = root.rawNode.windowId
                    val existing = pending[identity]?.takeIf {
                        it.node.sameNode(target) && it.windowId == windowId && it.windowEvent === processedWindow
                    }
                    val scheduled = existing ?: PendingAction(target, windowId, processedWindow, deadline(actionNow, delay))
                    if (actionNow < scheduled.dueAt) {
                        pending[identity] = scheduled
                        due[identity] = scheduled.dueAt
                        continue
                    }
                }
                pending.remove(identity)
                val activity = foreground.activityId
                fun stillEligible() = state.waitBeforeMatch(identity, rule.timing, foreground, SystemClock.uptimeMillis()) == 0L &&
                    (!hasVersionFilters || rule.matchesVersion(pkg, installedVersion(pkg)))
                if (execute(currentService, root, target, rule, inputs, pkg, ::stillEligible)) {
                    state.recordTrigger(identity, rule.timing, SystemClock.uptimeMillis())
                    val logId = recordTrigger(rule, pkg, activity, settings.showSkipToast)
                    if (rule.action != RuleAction.NONE) {
                        val label = "${rule.appName ?: appLabels[pkg] ?: pkg} · ${rule.ruleName ?: rule.group.name}"
                        publish { it.copy(actionOutcome = "$label · 动作已发出，关闭结果未确认", querySummary = "") }
                        val checkAt = deadline(SystemClock.uptimeMillis(), RECHECK_MS)
                        verification = Verification(logId, label, root.rawNode.windowId, target, control?.panel as? AccessibilityNodeAdapter, checkAt)
                        if (guarded) {
                            attempted = target.rawNode
                            pending.clear()
                            diagnose(pkg, "已发出操作，尚未确认关闭")
                        }
                        // A trigger can satisfy another rule’s preKeys inside the active recheck window.
                        for (candidate in candidates) {
                            if (checkAt < candidate.timing.automaticUntil(foreground)) due[candidate.identity(pkg)] = checkAt
                        }
                        return nextDeadline()
                    }
                } else if (guarded) {
                    diagnosis = "窗口或按钮已变化，未能发出操作"
                }
            }
            if (guarded && verification == null && (event.type != TIMER || diagnosis != "当前没有启用的适用规则")) diagnose(pkg, diagnosis)
            else if (!guarded && event.type != TIMER) publish { it.copy(querySummary = "$pkg · $diagnosis") }
            return nextDeadline()
        }

        private fun diagnose(pkg: String, result: String) = publish { it.copy(checks = it.checks + (pkg to result), querySummary = result) }

        private fun nextDeadline() = minOf(due.values.minOrNull() ?: Long.MAX_VALUE, verification?.dueAt ?: Long.MAX_VALUE,
            if (activityHint != null) SystemClock.uptimeMillis() + RECHECK_MS else Long.MAX_VALUE)

        private fun clearTasks() {
            pending.clear()
            due.clear()
            verification = null
        }

        private suspend fun verifyAction(root: AccessibilityNodeAdapter, pkg: String, now: Long) {
            val check = verification ?: return
            if (now < check.dueAt) return
            verification = null
            if (root.rawNode.windowId != check.windowId || !root.rawNode.refresh() || !activeApplication(root.rawNode)) return
            fun remains(node: AccessibilityNodeAdapter) = node.rawNode.refresh() && node.rawNode.isVisibleToUser
            val outcome = when {
                remains(check.target) -> "操作已发出，按钮仍在"
                check.panel == null -> "按钮已消失，未确认广告关闭"
                remains(check.panel) -> "按钮已消失，广告区域仍在"
                root.childCount == 0 || latestWindow.get() !== processedWindow -> "操作已发出，未确认关闭"
                else -> {
                    val result = inspectAd(root, pkg, foreground.activityId)
                    when {
                        result.control != null -> "复查时仍有广告控件"
                        root.isIncomplete || latestWindow.get() !== processedWindow || !result.clear ->
                            "操作已发出，未确认关闭"
                        else -> {
                            attempted = null
                            "复查时广告区域已消失"
                        }
                    }
                }
            }
            publish { it.copy(actionOutcome = "${check.label} · $outcome") }
            if (protectedApp(pkg)) diagnose(pkg, outcome)
            withContext(Dispatchers.IO) { repository.updateOutcome(check.logId, outcome) }
        }

        private fun safeQuery(root: AccessibilityNodeAdapter, rule: CompiledRule, pkg: String, control: AdControl?): QueryResult {
            if (!protectedApp(pkg)) return queryTarget(root, rule, pkg)
            if (control == null) return QueryResult.NotMatched
            val hit = if (rule.subId == BUILTIN_SPLASH_SUB_ID && !rule.isGlobal) QueryResult.Matched(control.node)
                else queryTarget(root, rule, pkg)
            return if (hit is QueryResult.Matched && !control.accepts(rule, hit.node)) QueryResult.NotMatched else hit
        }

        private fun activeApplication(node: AccessibilityNodeInfo): Boolean = node.window?.let {
            it.id == node.windowId && it.isActive && it.isFocused && it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION
        } == true

        private fun routeRules(pkg: String, settings: GkdSettings): List<CompiledRule> {
            val appRules = index.byAppId[pkg].orEmpty()
            if (index.globalRules.isEmpty()) return appRules
            val kind = appKinds.getOrPut(pkg) { appKind(pkg) }
            val globals = index.globalRules.filter { it.appliesToGlobalApp(pkg, kind, settings) }
            return when {
                globals.isEmpty() -> appRules
                appRules.isEmpty() -> globals
                else -> (appRules + globals).sortedBy { it.order }
            }
        }

        private fun reconcileWindow(root: AccessibilityNodeAdapter?) {
            val pkg = root?.packageName?.takeIf { it.isNotBlank() } ?: return
            moveForeground(foreground.reconcileWindow(pkg, root.rawNode.windowId, SystemClock.uptimeMillis()))
        }

        private fun moveForeground(next: GkdForeground) {
            if (next == foreground) return
            state.onForegroundChanged(foreground, next)
            if (next.packageName != foreground.packageName) versions.remove(next.packageName)
            foreground = next
            attempted = null
            pageRetryUntil = 0
            clearTasks()
            publish { it.copy(currentPackage = next.packageName, currentActivity = next.activityId) }
        }

        private fun isRegisteredActivity(pkg: String, className: String): Boolean {
            if (pkg.isBlank() || className.isBlank()) return false
            val name = expandedActivityId(pkg, className)
            return registeredActivities.getOrPut(pkg to name) {
                runCatching { app.packageManager.getActivityInfo(ComponentName(pkg, name), 0) }.isSuccess
            }
        }

        private fun appKind(pkg: String): AppKind = AppKind(
            launcher = launcherIds?.contains(pkg),
            system = runCatching {
                val flags = app.packageManager.getApplicationInfo(pkg, 0).flags
                flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
            }.getOrNull(),
        )

        private fun mayRun(settings: GkdSettings, pkg: String): Boolean =
            settings.enabled && pkg != app.packageName && pkg !in settings.excludedAppIds &&
                app.getSystemService(android.os.PowerManager::class.java).isInteractive &&
                !app.getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked &&
                (!settings.pauseDuringZaiAgent || HostComponentBridge.getOrNull()?.zaiAgentServiceInstance == null)

        private fun installedVersion(pkg: String): InstalledVersion? {
            val now = SystemClock.uptimeMillis()
            versions[pkg]?.takeIf { now - it.checkedAt < VERSION_CACHE_MS }?.let { return it.version }
            val version = runCatching {
                val info = app.packageManager.getPackageInfo(pkg, 0)
                InstalledVersion(info.longVersionCode, info.versionName)
            }.getOrNull()
            versions[pkg] = InstalledVersionEntry(now, version)
            return version
        }

        private fun readRoot(service: AccessibilityService, refreshNodes: Boolean = false): AccessibilityNodeAdapter? =
            runCatching { service.rootInActiveWindow }.getOrNull()?.let { AccessibilityNodeAdapter(it, refreshNodes) }

        private suspend fun execute(
            service: AccessibilityService,
            root: AccessibilityNodeAdapter,
            target: AccessibilityNodeAdapter,
            rule: CompiledRule,
            inputs: GkdRuleInputs,
            pkg: String,
            stillEligible: () -> Boolean,
        ): Boolean {
            val windowId = root.rawNode.windowId
            fun stillCurrent(): Boolean = active === this && latestWindow.get() === processedWindow &&
                HostAccessibilityBridge.service === service && repository.ruleInputs.value === inputs &&
                mayRun(inputs.settings, pkg) && stillEligible()
            fun activeWindow(): Boolean {
                if (!stillCurrent()) return false
                val currentRoot = readRoot(service) ?: return false
                return currentRoot.rawNode.windowId == windowId && currentRoot.packageName == pkg &&
                    activeApplication(currentRoot.rawNode) && stillCurrent()
            }
            fun confirmTarget(): AccessibilityNodeInfo? {
                if (!stillCurrent()) return null
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) service.clearCachedSubtree(root.rawNode)
                val freshRoot = service.rootInActiveWindow ?: return null
                if (freshRoot.windowId != windowId || !freshRoot.refresh() || freshRoot.packageName?.toString() != pkg) return null
                val fresh = AccessibilityNodeAdapter(freshRoot, refreshNodes = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU)
                val control = if (protectedApp(pkg)) inspectAd(fresh, pkg, foreground.activityId).control else null
                val confirmed = (safeQuery(fresh, rule, pkg, control) as? QueryResult.Matched)?.node as? AccessibilityNodeAdapter ?: return null
                val node = confirmed.rawNode
                return node.takeIf { windowId == it.windowId && confirmed.sameNode(target) && stillCurrent() }
            }

            return try {
                var node = confirmTarget() ?: return false
                if (!activeWindow()) return false
                when (rule.action) {
                    RuleAction.NONE -> return true
                    RuleAction.BACK -> return service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
                    else -> Unit
                }
                fun isActionable(node: AccessibilityNodeInfo): Boolean =
                    node.packageName?.toString() == pkg && node.isVisibleToUser && node.isEnabled
                if (!isActionable(node)) return false
                val nodeAction = if (rule.action.longPress) AccessibilityNodeInfo.ACTION_LONG_CLICK else AccessibilityNodeInfo.ACTION_CLICK
                if (rule.action.nodeOnly) return activeWindow() && node.performAction(nodeAction)
                if (!rule.action.centerOnly && rule.position == null) {
                    val clickable = if (rule.action.longPress) node.isLongClickable else node.isClickable
                    if (clickable) {
                        if (!activeWindow()) return false
                        if (node.performAction(nodeAction)) return true
                        if (protectedApp(pkg)) return false
                        node = confirmTarget()?.takeIf(::isActionable) ?: return false
                    }
                }
                val bounds = Rect().also(node::getBoundsInScreen)
                val point = evaluatePosition(rule.position, bounds.left, bounds.top, bounds.right, bounds.bottom) ?: return false
                // Dispatch uses Float coordinates, so check the same rounded point Android will receive.
                val gesturePoint = GkdPositionPoint(point.x.toFloat().toDouble(), point.y.toFloat().toDouble())
                val window = node.window?.takeIf { it.id == windowId } ?: return false
                val displayId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) window.displayId else Display.DEFAULT_DISPLAY
                val windowBounds = Rect().also(window::getBoundsInScreen)
                val metrics = displayMetrics(displayId) ?: return false
                val nodeArea = GkdScreenBounds(bounds.left, bounds.top, bounds.right, bounds.bottom)
                val windowArea = GkdScreenBounds(windowBounds.left, windowBounds.top, windowBounds.right, windowBounds.bottom)
                if (!isGesturePointWithinBounds(gesturePoint, nodeArea, windowArea, metrics.widthPixels, metrics.heightPixels)) return false
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                    !Region().also(window::getRegionInScreen).contains(gesturePoint.x.toInt(), gesturePoint.y.toInt())
                ) return false
                if (!activeWindow()) return false
                dispatchGesture(service, gesturePoint, displayId, rule.action.longPress)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: RuntimeException) {
                false
            }
        }

        @Suppress("DEPRECATION")
        private fun displayMetrics(displayId: Int): DisplayMetrics? {
            if (displayId == Display.DEFAULT_DISPLAY) return app.resources.displayMetrics
            val displayManager = app.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager ?: return null
            val display = displayManager.getDisplay(displayId) ?: return null
            return DisplayMetrics().also(display::getRealMetrics)
        }

        private suspend fun recordTrigger(rule: CompiledRule, pkg: String, activity: String, showToast: Boolean): String {
            val appName = rule.appName ?: appLabels.getOrPut(pkg) {
                runCatching {
                    val pm = app.packageManager
                    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                }.getOrDefault(pkg)
            }
            val log = GkdTriggerLog(
                id = UUID.randomUUID().toString(),
                timestampMs = System.currentTimeMillis(),
                subscriptionId = rule.subId,
                subscriptionName = rule.subName,
                appId = pkg,
                appName = appName,
                activityId = activity,
                groupKey = rule.group.key,
                groupName = rule.group.name,
                ruleKey = rule.ruleKey,
                ruleName = rule.ruleName,
                isGlobal = rule.isGlobal,
                action = rule.action.value,
                outcome = if (rule.action == RuleAction.NONE) "仅匹配，未发出操作" else "操作已发出，未确认关闭",
            )
            val summary = "$appName · ${rule.ruleName ?: rule.group.name}"
            publish { it.copy(lastSkipSummary = summary) }
            if (showToast) scope.launch(Dispatchers.Main) { Toast.makeText(app, summary, Toast.LENGTH_SHORT).show() }
            try {
                withContext(Dispatchers.IO + NonCancellable) { repository.recordTriggerLog(log).getOrThrow() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.w(OWNER, "GKD trigger log could not be saved", failure)
            }
            return log.id
        }

        private fun publish(transform: (GkdEngineStatus) -> GkdEngineStatus) {
            mutableStatus.update { if (active === this) transform(it) else it }
        }
    }

    companion object {
        fun validateSubscription(sub: GkdRawSubscription): RuleValidationReport = validateRules(sub)

        private const val OWNER = "gkd"
        private const val TIMER = -2
        private const val INPUTS_CHANGED = -1
        private const val RECHECK_MS = 300L
        private const val CONNECTION_CHANGED = 0
        private const val VERSION_CACHE_MS = 30_000L
        private val TRIGGER_TYPES = setOf(
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
            AccessibilityEvent.TYPE_WINDOWS_CHANGED,
            AccessibilityEvent.TYPE_VIEW_SCROLLED,
            AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED,
            AccessibilityEvent.TYPE_VIEW_CLICKED,
        )
    }
}

private data class AccessibilityTriggerEvent(
    val type: Int,
    val packageName: String,
    val className: String,
    val uptimeMs: Long,
    val windowId: Int = -1,
)
private data class Verification(
    val logId: String, val label: String, val windowId: Int,
    val target: AccessibilityNodeAdapter, val panel: AccessibilityNodeAdapter?, val dueAt: Long,
)
private data class PendingAction(
    val node: AccessibilityNodeAdapter,
    val windowId: Int,
    val windowEvent: AccessibilityTriggerEvent?,
    val dueAt: Long,
)
private data class InstalledVersionEntry(val checkedAt: Long, val version: InstalledVersion?)
internal data class AppKind(val launcher: Boolean?, val system: Boolean?)
internal data class InstalledVersion(val code: Long, val name: String?)

internal data class CompiledRuleIndex(
    val byAppId: Map<String, List<CompiledRule>> = emptyMap(),
    val globalRules: List<CompiledRule> = emptyList(),
) {
    val ruleCount: Int = byAppId.values.sumOf { it.size } + globalRules.size
}

internal data class CompiledRule(
    val subId: Long,
    val subName: String,
    val appId: String?,
    val appName: String?,
    val group: GkdRawGroup,
    val appVersionCodes: GkdIntRangeFilter?,
    val appVersionNames: GkdStringSetFilter?,
    val globalApps: Map<String, GkdGlobalGroupAppRule>,
    val ruleApps: Map<String, GkdGlobalGroupAppRule>,
    val ruleIndex: Int,
    val ruleKey: Int?,
    val ruleName: String?,
    val matches: List<GkdSelector>,
    val excludeMatches: List<GkdSelector>,
    val excludeAllMatches: List<GkdSelector>,
    val anyMatches: List<GkdSelector>,
    val activityIds: List<String>,
    val excludeActivityIds: List<String>,
    val versionCodes: GkdIntRangeFilter?,
    val versionNames: GkdStringSetFilter?,
    val order: Int,
    val fastQuery: Boolean,
    val matchRoot: Boolean,
    val timing: GkdRuleTiming,
    val actionDelay: Long,
    val action: RuleAction,
    val position: GkdRulePosition?,
) {
    val isGlobal: Boolean get() = appId == null

    fun hasVersionFilters(pkg: String): Boolean {
        val groupApp = globalApps[pkg]
        val ruleApp = ruleApps[pkg]
        return versionCodes != null || versionNames != null || group.versionCodes != null || group.versionNames != null ||
            appVersionCodes != null || appVersionNames != null || groupApp?.versionCodes != null || groupApp?.versionNames != null ||
            ruleApp?.versionCodes != null || ruleApp?.versionNames != null
    }

    fun identity(pkg: String) = GkdRuleIdentity(GkdRuleScope(subId, pkg, group.key, isGlobal), ruleIndex, ruleKey)

    fun appliesToGlobalApp(pkg: String, kind: AppKind, settings: GkdSettings): Boolean {
        if (!group.matchLauncher && kind.launcher != false || !group.matchSystemApp && kind.system != false) return false
        val groupApp = globalApps[pkg]
        val ruleApp = ruleApps[pkg]
        if (ruleApp?.enable == false || groupApp?.hasUnsupportedConstraint == true || ruleApp?.hasUnsupportedConstraint == true) return false
        if (!group.matchAnyApp && groupApp?.enable != true && ruleApp?.enable != true) return false
        val perAppOverride = settings.groupOverrides[GkdOverrideKeys.globalAppKey(subId, group.key, pkg)]
        return perAppOverride ?: groupApp?.enable ?: true
    }

    fun matchesActivity(pkg: String, activity: String): Boolean {
        val groupApp = globalApps[pkg]
        val ruleApp = ruleApps[pkg]
        val allowed = ruleApp?.activityIds.orEmpty().ifEmpty { groupApp?.activityIds.orEmpty() }.ifEmpty { activityIds }
        val excluded = excludeActivityIds + groupApp?.excludeActivityIds.orEmpty() + ruleApp?.excludeActivityIds.orEmpty()
        return activityMatches(pkg, activity, allowed, excluded)
    }

    fun matchesVersion(pkg: String, version: InstalledVersion?): Boolean {
        if (version == null) return !hasVersionFilters(pkg)
        val groupApp = globalApps[pkg]
        val ruleApp = ruleApps[pkg]
        val (code, name) = version
        return group.versionCodes.allows(code) && group.versionNames.allows(name) &&
            versionCodes.allows(code) && versionNames.allows(name) &&
            appVersionCodes.allows(code) && appVersionNames.allows(name) &&
            groupApp?.versionCodes.allows(code) && groupApp?.versionNames.allows(name) &&
            ruleApp?.versionCodes.allows(code) && ruleApp?.versionNames.allows(name)
    }
}

private fun GkdIntRangeFilter?.allows(code: Long): Boolean = this == null || (
    code !in exclude && (include.isEmpty() || code in include) &&
        (minimum == null || code >= minimum) && (maximum == null || code <= maximum)
    )

private fun GkdStringSetFilter?.allows(name: String?): Boolean = this == null || (
    name != null && name !in exclude && (include.isEmpty() || name in include)
    )

internal enum class RuleAction(val value: String, val nodeOnly: Boolean = false, val centerOnly: Boolean = false, val longPress: Boolean = false) {
    CLICK("click"),
    CLICK_NODE("clickNode", nodeOnly = true),
    CLICK_CENTER("clickCenter", centerOnly = true),
    LONG_CLICK("longClick", longPress = true),
    LONG_CLICK_NODE("longClickNode", nodeOnly = true, longPress = true),
    LONG_CLICK_CENTER("longClickCenter", centerOnly = true, longPress = true),
    BACK("back"),
    NONE("none"),
}

internal fun compileRules(inputs: GkdRuleInputs): CompiledRuleIndex {
    val enabled = inputs.metas.filter { it.enabled }.mapTo(hashSetOf()) { it.id }
    enabled.add(CUSTOM_RULES_SUB_ID)
    val byApp = linkedMapOf<String, MutableList<CompiledRule>>()
    val globals = mutableListOf<CompiledRule>()
    for ((id, sub) in inputs.subscriptions) {
        if (id !in enabled) continue
        fun addGroups(groups: List<GkdRawGroup>, app: GkdRawApp?, add: (CompiledRule) -> Unit) {
            val appId = app?.id
            val overrides = inputs.settings.groupOverrides
            for (group in groups) {
                val enabledGroup = if (appId == null) GkdGroupPolicy.isGlobalGroupEnabled(sub, group, overrides)
                else GkdGroupPolicy.isAppGroupEnabled(sub, appId, group, overrides)
                if (!enabledGroup || group.hasUnsupportedConstraint) continue
                group.rules.forEachIndexed { index, rule ->
                    compileRule(sub, app, group, index, rule)?.let(add)
                }
            }
        }
        addGroups(sub.globalGroups, null) { globals.add(it) }
        for (entry in sub.apps) {
            addGroups(entry.groups, entry) { byApp.getOrPut(entry.id) { mutableListOf() }.add(it) }
        }
    }
    return CompiledRuleIndex(byApp.mapValues { (_, rules) -> rules.sortedBy { it.order } }, globals.sortedBy { it.order })
}

private fun validateRules(input: GkdRawSubscription): RuleValidationReport {
    val sub = GkdSubscriptionParser.normalizeSubscription(input)
    var validGroups = 0
    var validRules = 0
    var skippedRules = 0
    val warnings = mutableListOf<String>()
    fun validateGroups(groups: List<GkdRawGroup>, app: GkdRawApp?) {
        for (group in groups) {
            val label = if (app == null) group.name else "${app.id} · ${group.name}"
            if (group.rules.isEmpty()) warnings.add("$label：没有规则")
            var hasValidRule = false
            group.rules.forEachIndexed { index, rule ->
                val compiled = compileRule(sub, app, group, index, rule) { reason ->
                    warnings.add("$label · 规则 ${rule.key ?: index + 1}：$reason")
                }
                if (compiled == null) skippedRules++ else {
                    validRules++
                    hasValidRule = true
                }
            }
            if (hasValidRule) validGroups++
        }
    }
    validateGroups(sub.globalGroups, null)
    for (entry in sub.apps) validateGroups(entry.groups, entry)
    return RuleValidationReport(validGroups, validRules, skippedRules, warnings)
}

internal fun compileRule(
    sub: GkdRawSubscription,
    app: GkdRawApp?,
    group: GkdRawGroup,
    index: Int,
    rule: GkdRawRule,
    onSkipped: ((String) -> Unit)? = null,
): CompiledRule? {
    fun skip(reason: String): CompiledRule? {
        onSkipped?.invoke(reason)
        return null
    }
    if (app?.hasUnsupportedConstraint == true || group.hasUnsupportedConstraint || rule.hasUnsupportedConstraint) {
        return skip("存在无法验证的约束")
    }
    if (app != null && (group.apps.isNotEmpty() || rule.apps.isNotEmpty())) {
        return skip("应用规则不支持嵌套 apps 约束")
    }
    if (rule.matches.isEmpty() && rule.anyMatches.isEmpty()) return skip("需要至少一个 matches 或 anyMatches 选择器")
    val matches = compileSelectors(rule.matches) ?: return skip("matches 选择器无法解析")
    val excludes = compileSelectors(rule.excludeMatches) ?: return skip("excludeMatches 选择器无法解析")
    val excludesAll = compileSelectors(rule.excludeAllMatches) ?: return skip("excludeAllMatches 选择器无法解析")
    val alternatives = compileSelectors(rule.anyMatches) ?: return skip("anyMatches 选择器无法解析")
    val actionName = rule.action ?: group.action ?: RuleAction.CLICK.value
    val action = RuleAction.entries.firstOrNull { it.value == actionName } ?: return skip("不支持的动作 $actionName")
    val position = rule.position
    if (position != null) {
        if (action.nodeOnly || action == RuleAction.BACK || action == RuleAction.NONE) return skip("动作 $actionName 不支持点击位置")
        if (position.hasConflictingAliases()) return skip("点击位置包含冲突的坐标表达式")
        if (!position.isValid()) return skip("点击位置需要有效的水平和垂直表达式")
    }
    val globalApps = group.apps.indexAppConstraints()
    val ruleApps = rule.apps.indexAppConstraints()
    val cdKey = rule.actionCdKey ?: group.actionCdKey
    val maximumKey = rule.actionMaximumKey ?: group.actionMaximumKey
    fun referenced(key: Int?) = key?.let { group.rules.firstOrNull { candidate -> candidate.key == it } }
    return CompiledRule(
        sub.id, sub.name, app?.id, app?.name, group, app?.versionCodes, app?.versionNames,
        globalApps, ruleApps, index, rule.key, rule.name,
        matches, excludes, excludesAll, alternatives,
        rule.activityIds.ifEmpty { group.activityIds }, rule.excludeActivityIds + group.excludeActivityIds,
        rule.versionCodes, rule.versionNames,
        rule.order ?: group.order ?: 0,
        rule.fastQuery ?: group.fastQuery ?: false, rule.matchRoot ?: group.matchRoot ?: false,
        GkdRuleTiming(
            preKeys = rule.preKeys,
            matchTime = rule.matchTime ?: group.matchTime,
            matchDelay = rule.matchDelay ?: group.matchDelay,
            actionCd = rule.actionCd ?: referenced(cdKey)?.actionCd ?: group.actionCd ?: 1000,
            actionCdKey = cdKey,
            actionMaximum = rule.actionMaximum ?: referenced(maximumKey)?.actionMaximum ?: group.actionMaximum,
            actionMaximumKey = maximumKey,
            forcedTime = rule.forcedTime ?: group.forcedTime ?: 0,
            priorityTime = rule.priorityTime ?: group.priorityTime ?: 0,
            priorityActionMaximum = rule.priorityActionMaximum ?: group.priorityActionMaximum ?: 1,
            resetMatch = rule.resetMatch ?: group.resetMatch,
        ),
        rule.actionDelay ?: group.actionDelay ?: 0, action, rule.position,
    )
}

private fun List<GkdGlobalGroupAppRule>.indexAppConstraints(): Map<String, GkdGlobalGroupAppRule> =
    groupBy { it.id }.mapValues { (_, entries) ->
        val first = entries.first()
        if (entries.size == 1) first else first.copy(hasUnsupportedConstraint = true)
    }

private fun compileSelectors(sources: List<String>): List<GkdSelector>? =
    sources.map { GkdSelectorParser.parseOrNull(it) ?: return null }

internal fun selectTarget(node: NodeAdapter, rule: CompiledRule, pkg: String, windowRoot: NodeAdapter = node): NodeAdapter? =
    (queryTarget(node, rule, pkg, windowRoot) as? QueryResult.Matched)?.node

internal fun queryTarget(node: NodeAdapter, rule: CompiledRule, pkg: String, windowRoot: NodeAdapter = node): QueryResult {
    val origin = if (rule.matchRoot) windowRoot else node
    fun query(selector: GkdSelector, fast: Boolean = rule.fastQuery) =
        GkdSelectorMatcher.matchDetailed(if (selector.rootOnly) windowRoot else origin, selector, fast, pkg)

    var result: QueryResult = QueryResult.NotMatched
    for (selector in rule.anyMatches) {
        val hit = query(selector)
        if (hit is QueryResult.Matched) {
            result = hit
            break
        }
        if (hit == QueryResult.Incomplete) result = hit
    }
    if (rule.anyMatches.isNotEmpty() && result !is QueryResult.Matched) return result
    for (selector in rule.matches) {
        result = query(selector)
        if (result !is QueryResult.Matched) return result
    }
    // Both exclusion lists veto on the first hit in upstream Android v1.13.2.
    for (selector in rule.excludeMatches + rule.excludeAllMatches) {
        when (query(selector, false)) {
            is QueryResult.Matched -> return QueryResult.NotMatched
            QueryResult.Incomplete -> return QueryResult.Incomplete
            QueryResult.NotMatched -> Unit
        }
    }
    return result
}

private suspend fun dispatchGesture(service: AccessibilityService, point: GkdPositionPoint, displayId: Int, longPress: Boolean): Boolean {
    val duration = if (longPress) 600L else 40L
    val path = Path().apply { moveTo(point.x.toFloat(), point.y.toFloat()) }
    val builder = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, duration))
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) builder.setDisplayId(displayId)
    val completed = CompletableDeferred<Boolean>()
    val callback = object : AccessibilityService.GestureResultCallback() {
        override fun onCompleted(gestureDescription: GestureDescription) { completed.complete(true) }
        override fun onCancelled(gestureDescription: GestureDescription) { completed.complete(false) }
    }
    if (!service.dispatchGesture(builder.build(), callback, null)) return false
    return withTimeoutOrNull(duration + 1000) { completed.await() } == true
}

private fun <K, V> lru(limit: Int): MutableMap<K, V> = object : LinkedHashMap<K, V>(16, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean = size > limit
}

internal fun expandedActivityId(pkg: String, id: String): String {
    val owner = id.substringBefore('/', pkg)
    val name = id.substringAfter('/')
    return if (name.startsWith('.')) owner + name else name
}

internal fun activityMatches(pkg: String, current: String, allowed: List<String>, excluded: List<String>): Boolean {
    if (allowed.isEmpty() && excluded.isEmpty()) return true
    if (current.isBlank() || current.substringBefore('/', pkg) != pkg) return false
    val activity = expandedActivityId(pkg, current)
    fun matchesPrefix(id: String): Boolean = id.isNotBlank() && id.substringBefore('/', pkg) == pkg &&
        activity.startsWith(expandedActivityId(pkg, id))
    if (excluded.any(::matchesPrefix)) return false
    return allowed.isEmpty() || allowed.any(::matchesPrefix)
}

internal data class GkdForeground(
    val packageName: String = "",
    val activityId: String = "",
    val appEnterUptimeMs: Long = 0,
    val activityEnterUptimeMs: Long = 0,
    val currentWindowId: Int = -1,
) {
    fun reconcileWindow(pkg: String, windowId: Int, uptimeMs: Long): GkdForeground = when {
        pkg != packageName -> GkdForeground(pkg, "", uptimeMs, uptimeMs, windowId)
        windowId != currentWindowId -> copy(activityId = "", activityEnterUptimeMs = uptimeMs, currentWindowId = windowId)
        else -> this
    }

    fun confirmActivity(pkg: String, windowId: Int, activity: String, uptimeMs: Long): GkdForeground {
        if (pkg != packageName || windowId < 0 || windowId != currentWindowId) return this
        val activityId = expandedActivityId(pkg, activity)
        return if (activityId == this.activityId) this else {
            copy(activityId = activityId, activityEnterUptimeMs = maxOf(appEnterUptimeMs, uptimeMs))
        }
    }
}

internal data class GkdRuleScope(val subId: Long, val appId: String, val groupKey: Int, val isGlobal: Boolean)
internal data class GkdRuleIdentity(val scope: GkdRuleScope, val ruleIndex: Int, val ruleKey: Int?)
internal data class GkdRuleTiming(
    val preKeys: List<Int> = emptyList(),
    val matchTime: Long? = null,
    val matchDelay: Long? = null,
    val actionCd: Long = 1000,
    val actionCdKey: Int? = null,
    val actionMaximum: Int? = null,
    val actionMaximumKey: Int? = null,
    val resetMatch: String? = null,
    val forcedTime: Long = 0,
    val priorityTime: Long = 0,
    val priorityActionMaximum: Int = 1,
) {
    fun start(foreground: GkdForeground): Long = deadline(
        if (resetMatch == "app") foreground.appEnterUptimeMs else foreground.activityEnterUptimeMs,
        (matchDelay ?: 0).coerceAtLeast(0),
    )

    fun automaticUntil(foreground: GkdForeground): Long = minOf(
        maxOf(deadline(foreground.appEnterUptimeMs, 3000), deadline(start(foreground), forcedTime.coerceIn(0, 60_000))),
        matchTime?.let { deadline(start(foreground), it) } ?: Long.MAX_VALUE,
    )
}

internal class GkdRuleState {
    private val cooldowns = mutableMapOf<CounterKey, Long>()
    private val appWindow = MatchWindow()
    private val activityWindow = MatchWindow()

    fun onForegroundChanged(previous: GkdForeground, next: GkdForeground) {
        if (previous.packageName != next.packageName) appWindow.clear()
        if (previous != next) activityWindow.clear()
    }

    /** Returns zero when ready, a positive match delay, or null when ineligible. */
    fun waitBeforeMatch(identity: GkdRuleIdentity, timing: GkdRuleTiming, foreground: GkdForeground, now: Long): Long? {
        val window = window(timing)
        if (timing.preKeys.isNotEmpty() && window.lastKeys[identity.scope] !in timing.preKeys) return null
        val count = count(identity, timing)
        if (timing.actionMaximum != null && count >= timing.actionMaximum) return null
        val start = timing.start(foreground)
        if (now < start) return start - now
        if (timing.matchTime != null && now - start > timing.matchTime) return null
        val last = cooldowns[identity.counter(timing.actionCdKey)]
        if (last != null && now - last < timing.actionCd) {
            val ready = deadline(last, timing.actionCd)
            return (ready - now).takeIf { ready < timing.automaticUntil(foreground) }
        }
        return 0
    }

    private fun window(timing: GkdRuleTiming) = if (timing.resetMatch == "app") appWindow else activityWindow

    private fun count(identity: GkdRuleIdentity, timing: GkdRuleTiming) =
        window(timing).counts[identity.counter(timing.actionMaximumKey)] ?: 0

    fun isPriority(identity: GkdRuleIdentity, timing: GkdRuleTiming, foreground: GkdForeground, now: Long): Boolean =
        timing.priorityTime > 0 && now < deadline(timing.start(foreground), timing.priorityTime) &&
            count(identity, timing) < timing.priorityActionMaximum && waitBeforeMatch(identity, timing, foreground, now) == 0L

    fun recordTrigger(identity: GkdRuleIdentity, timing: GkdRuleTiming, now: Long) {
        cooldowns[identity.counter(timing.actionCdKey)] = now
        val key = identity.counter(timing.actionMaximumKey)
        appWindow.record(identity, key)
        activityWindow.record(identity, key)
    }

    private fun GkdRuleIdentity.counter(override: Int?): CounterKey = CounterKey(scope, override ?: ruleKey, if (override == null && ruleKey == null) ruleIndex else null)

    private data class CounterKey(val scope: GkdRuleScope, val key: Int?, val unkeyedIndex: Int?)

    private class MatchWindow {
        val counts = mutableMapOf<CounterKey, Int>()
        val lastKeys = mutableMapOf<GkdRuleScope, Int>()

        fun clear() {
            counts.clear()
            lastKeys.clear()
        }

        fun record(identity: GkdRuleIdentity, key: CounterKey) {
            val count = counts[key] ?: 0
            counts[key] = if (count == Int.MAX_VALUE) count else count + 1
            val ruleKey = identity.ruleKey
            if (ruleKey == null) lastKeys.remove(identity.scope) else lastKeys[identity.scope] = ruleKey
        }
    }
}

internal data class GkdPositionPoint(val x: Double, val y: Double)

internal data class GkdScreenBounds(val left: Int, val top: Int, val right: Int, val bottom: Int)

internal fun isGesturePointWithinBounds(
    point: GkdPositionPoint,
    node: GkdScreenBounds,
    window: GkdScreenBounds,
    displayWidth: Int,
    displayHeight: Int,
): Boolean = point.x >= maxOf(node.left, window.left, 0) && point.x < minOf(node.right, window.right, displayWidth) &&
    point.y >= maxOf(node.top, window.top, 0) && point.y < minOf(node.bottom, window.bottom, displayHeight)

private fun GkdRulePosition.hasConflictingAliases(): Boolean =
    x != null && (left != null || right != null) || y != null && (top != null || bottom != null)

private fun GkdRulePosition.isValid(): Boolean {
    if ((left ?: x ?: right) == null || (top ?: y ?: bottom) == null) return false
    return listOfNotNull(left, top, right, bottom, x, y).all { expression ->
        expression.length <= 256 && runCatching { PositionExpression(expression, 1.0, 1.0).parse(requireFinite = false) }.isSuccess
    }
}

internal fun evaluatePosition(position: GkdRulePosition?, left: Int, top: Int, right: Int, bottom: Int): GkdPositionPoint? {
    val width = right.toDouble() - left
    val height = bottom.toDouble() - top
    if (width <= 0 || height <= 0) return null
    if (position == null) return GkdPositionPoint(left + width / 2, top + height / 2)
    fun coordinate(fromStart: String?, fromEnd: String?, start: Int, end: Int): Double? = when {
        fromStart != null -> evaluatePositionExpression(fromStart, width, height)?.let { start + it }
        fromEnd != null -> evaluatePositionExpression(fromEnd, width, height)?.let { end - it }
        else -> null
    }
    val x = coordinate(position.left ?: position.x, position.right, left, right) ?: return null
    val y = coordinate(position.top ?: position.y, position.bottom, top, bottom) ?: return null
    return GkdPositionPoint(x, y).takeIf { x >= left && x < right && y >= top && y < bottom }
}

internal fun evaluatePositionExpression(expression: String, width: Double, height: Double): Double? {
    if (expression.length > 256) return null
    return runCatching { PositionExpression(expression, width, height).parse() }.getOrNull()
}

private class PositionExpression(private val text: String, private val width: Double, private val height: Double) {
    private var offset = 0

    fun parse(requireFinite: Boolean = true): Double {
        val value = sum()
        whitespace()
        require(offset == text.length && (!requireFinite || value.isFinite()))
        return value
    }

    private fun sum(): Double {
        var value = product()
        while (true) {
            value = when {
                take('+') -> value + product()
                take('-') -> value - product()
                else -> return value
            }
        }
    }

    private fun product(): Double {
        var value = atom()
        while (true) {
            value = when {
                take('*') -> value * atom()
                take('/') -> value / atom()
                else -> return value
            }
        }
    }

    private fun atom(): Double {
        if (take('+')) return atom()
        if (take('-')) return -atom()
        if (take('(')) {
            val value = sum()
            require(take(')'))
            return value
        }
        if (text.startsWith("width", offset)) {
            offset += 5
            return width
        }
        if (text.startsWith("height", offset)) {
            offset += 6
            return height
        }
        val start = offset
        while (offset < text.length && (text[offset] in '0'..'9' || text[offset] == '.')) offset++
        return text.substring(start, offset).toDouble()
    }

    private fun take(char: Char): Boolean {
        whitespace()
        if (text.getOrNull(offset) != char) return false
        offset++
        return true
    }

    private fun whitespace() {
        while (text.getOrNull(offset)?.isWhitespace() == true) offset++
    }
}

private fun deadline(now: Long, delay: Long): Long = if (delay > Long.MAX_VALUE - now) Long.MAX_VALUE else now + delay

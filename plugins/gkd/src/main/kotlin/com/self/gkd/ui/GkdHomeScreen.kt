package com.self.gkd.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.self.gkd.data.GkdRepository
import com.self.gkd.data.GkdRuleInputs
import com.self.gkd.launchMutation
import com.self.gkd.model.*
import com.self.gkd.runtime.*
import com.self.toolbox.coreui.ToolboxPluginTopBar
import com.self.toolbox.coreui.ToolboxSettingsButton
import com.self.toolbox.pluginapi.HostAccessibilityBridge
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CoroutineScope

internal class Screens(
    val repo: GkdRepository,
    val inputs: GkdRuleInputs,
    val engine: GkdEngineStatus,
    val connected: Boolean,
    val open: (String) -> Unit,
    val back: () -> Unit,
    val message: (String) -> Unit,
    val setup: () -> Unit,
    val setEnabled: (Boolean) -> Unit,
    val scope: CoroutineScope,
) {
    val settings get() = inputs.settings
    fun change(operation: GkdRepository.() -> Result<*>) {
        repo.launchMutation(scope, message, "保存失败，请重试") {
            repo.operation().getOrThrow()
            null
        }
    }
    fun app(id: String) = open("app/$id")
    fun source(id: Long) = open("source/$id")
    fun enabled(id: Long) = id == CUSTOM_RULES_SUB_ID || inputs.metas.any { it.id == id && it.enabled }
    fun title(id: String): String = when (id) {
        MUSIC -> "酷狗音乐"
        WECHAT -> "微信小程序"
        else -> inputs.subscriptions.values.firstNotNullOfOrNull { it.apps.find { a -> a.id == id }?.name } ?: id
    }
    fun unavailable() = when {
        !settings.enabled -> "自动跳过已暂停"
        !connected -> "需要开启无障碍服务"
        !engine.running -> "服务正在准备中"
        engine.compiledRuleCount == 0 -> "没有启用的规则"
        else -> null
    }
    fun appStatus(pkg: String): String {
        if (pkg in settings.excludedAppIds) return "已排除，点此恢复"
        val sources = inputs.subscriptions.values.filter { s -> s.apps.any { it.id == pkg } }
        if (sources.none { enabled(it.id) }) return "应用规则来源已停用"
        val groups = sources.filter { enabled(it.id) }.flatMap { sub -> sub.apps.first { it.id == pkg }.groups.filter {
            GkdGroupPolicy.isAppGroupEnabled(sub, pkg, it, settings.groupOverrides) && !it.hasUnsupportedConstraint
        } }
        if (groups.isEmpty()) return "应用规则已关闭"
        return if (protectedApp(pkg)) groups.take(2).joinToString("、") { it.name } else "已开启应用规则"
    }
}

@Composable
internal fun GkdScreens(
    repository: GkdRepository,
    engine: GkdRuleEngine,
    homeRequested: Boolean,
    onHomeHandled: () -> Unit,
    onOpenSwitcher: () -> Unit,
    message: (String) -> Unit,
    setEnabled: (Boolean) -> Unit,
    openAccessibility: () -> Unit,
    refreshAll: suspend () -> Result<String>,
    refreshOne: suspend (Long) -> Result<GkdSubscriptionMeta>,
) {
    val loaded by repository.isLoaded.collectAsState()
    val inputs by repository.ruleInputs.collectAsState()
    val status by engine.status.collectAsState()
    val connected by HostAccessibilityBridge.isConnected.collectAsState()
    val scope = rememberCoroutineScope()
    var stack by rememberSaveable { mutableStateOf(listOf("home")) }
    val holder = rememberSaveableStateHolder()
    val route = stack.last()
    fun back() {
        if (stack.size > 1) {
            holder.removeState(stack.size)
            stack = stack.dropLast(1)
        }
    }
    LaunchedEffect(homeRequested) {
        if (homeRequested) {
            // The host re-delivers the plugin shortcut when Android recreates the activity.
            // Only an explicit editor exit can discard a draft or its current tab.
            if (route != "import" && route != "custom") {
                while (stack.size > 1) back()
            }
            onHomeHandled()
        }
    }
    BackHandler(stack.size > 1) { back() }
    val ui = Screens(repository, inputs, status, connected, { if (it != route) stack = stack + it }, ::back,
        message, openAccessibility, setEnabled, scope)
    val dark = MaterialTheme.colorScheme.background.luminance() < .5f
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val bg = if (dark) Color(0xff171717) else Color.White
    val ink = if (dark) Color(0xfff2f2f2) else Color(0xff1b1c1e)
    val accent = if (dark) Color(0xff77dabb) else Color(0xff096853)
    val soft = if (dark) Color(0xff282828) else Color(0xfff3f5f5)
    val muted = if (dark) Color(0xffb9bbbd) else Color(0xff606669)
    MaterialTheme(colorScheme = base.copy(
        background = bg, surface = bg, onBackground = ink, onSurface = ink, primary = accent,
        onPrimary = bg, surfaceVariant = soft, onSurfaceVariant = muted, surfaceContainer = soft,
        surfaceContainerHigh = soft, surfaceContainerHighest = soft, surfaceTint = Color.Transparent,
        secondary = accent, secondaryContainer = soft, onSecondaryContainer = ink, outline = muted,
        outlineVariant = ink.copy(alpha = .1f),
    ), typography = MaterialTheme.typography) {
        Column(Modifier.fillMaxSize().background(bg).statusBarsPadding().navigationBarsPadding().imePadding()) {
            if (route == "home") ToolboxPluginTopBar(title = "跳广告", onOpenSwitcher = onOpenSwitcher) {
                ToolboxSettingsButton(onClick = { ui.open("settings") })
            }
            if (!loaded) LinearProgressIndicator(Modifier.fillMaxWidth())
            else holder.SaveableStateProvider(stack.size) {
                with(ui) {
                    when (route.substringBefore('/')) {
                        "home" -> Home()
                        "settings" -> Settings()
                        "exclude" -> Exclusions()
                        "diagnose" -> Diagnostics()
                        "search" -> FindApp()
                        "app" -> AppDetails(route.substringAfter('/'))
                        "sources" -> Sources(refreshAll)
                        "source" -> SourceDetails(route.substringAfter('/').toLong(), refreshOne)
                        "import", "custom" -> ImportRules(route == "custom") { id ->
                            back()
                            if (stack.last() != "source/$id") stack = stack + "source/$id"
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun Screens.Header(title: String, goBack: () -> Unit = back, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        val ink = MaterialTheme.colorScheme.onSurface
        IconButton(onClick = goBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = ink) }
        Text(title, Modifier.weight(1f), color = ink, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        actions()
    }
}

@Composable
internal fun Heading(text: String) {
    Text(text, Modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 5.dp),
        color = MaterialTheme.colorScheme.primary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
}

@Composable
internal fun Note(text: String, error: Boolean = false) {
    Text(text, Modifier.padding(horizontal = 20.dp, vertical = 6.dp), fontSize = 14.sp, lineHeight = 21.sp,
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun Line(
    title: String, detail: String? = null, icon: ImageVector? = null,
    checked: Boolean? = null, onCheck: ((Boolean) -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val action = when {
        checked != null && onCheck != null -> Modifier.toggleable(checked, role = Role.Switch, onValueChange = onCheck)
        onClick != null -> Modifier.clickable(role = Role.Button, onClick = onClick)
        else -> Modifier
    }
    Row(Modifier.fillMaxWidth().then(action).heightIn(min = 56.dp).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        if (icon != null) Icon(icon, null, Modifier.size(23.dp), tint = colors.onSurfaceVariant)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, color = colors.onSurface)
            if (!detail.isNullOrBlank()) Text(detail, fontSize = 14.sp, lineHeight = 20.sp, color = colors.onSurfaceVariant)
        }
        if (checked != null) Switch(checked, onCheckedChange = null,
            colors = SwitchDefaults.colors(uncheckedThumbColor = colors.onSurfaceVariant, uncheckedTrackColor = colors.surfaceVariant))
        else if (onClick != null) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = colors.onSurfaceVariant)
    }
}

@Composable
internal fun Screens.ServiceStatus() {
    val state = unavailable()
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
        .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(20.dp)).padding(vertical = 5.dp)) {
        Line(if (state == null) "自动跳过已开启" else "自动跳过", state ?: "点按后会复查结果", checked = settings.enabled, onCheck = setEnabled)
        if (settings.enabled && (!connected || engine.compiledRuleCount == 0)) {
            Button(if (!connected) setup else ({ open("sources") }), Modifier.padding(start = 18.dp, bottom = 10.dp)) {
                Text(if (!connected) "打开无障碍设置" else "选择规则来源")
            }
            if (!connected) Note("在已安装的服务中开启“Zai 手机操控”，然后返回这里。")
        }
    }
}

private fun GkdTriggerLog.result() = outcome.ifBlank { "旧记录未确认关闭结果" }
private fun GkdTriggerLog.time() = SimpleDateFormat("M月d日 HH:mm", Locale.CHINA).format(Date(timestampMs))

@Composable
private fun Screens.Home() {
    val logs by repo.triggerLogs.collectAsState()
    val error by repo.loadError.collectAsState()
    val last = logs.firstOrNull()
    val appName = last?.let { if (protectedApp(it.appId)) title(it.appId) else it.appName }
    LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
        item { ServiceStatus() }
        if (error != null) item { Line("读取设置遇到问题", error) { open("settings") } }
        item {
            Line(if (last == null) "还没有操作记录" else "$appName · 上次操作",
                last?.let { it.result() + "\n" + it.time() + "  诊断" } ?: "遇到漏跳？检查服务和规则", Icons.Rounded.History) { open("diagnose") }
            HorizontalDivider(Modifier.padding(horizontal = 20.dp))
            Heading("按应用查看")
        }
        items(listOf(MUSIC, WECHAT)) { pkg ->
            Line(title(pkg), appStatus(pkg), if (pkg == MUSIC) Icons.Rounded.MusicNote else Icons.Rounded.ChatBubbleOutline) { app(pkg) }
        }
        item {
            Line("查找应用", icon = Icons.Rounded.Search) { open("search") }
            HorizontalDivider(Modifier.padding(horizontal = 20.dp))
            Line("规则与订阅", "管理规则来源", Icons.Rounded.Tune) { open("sources") }
            Line("添加规则", "订阅网址或粘贴内容", Icons.Rounded.Add) { open("import") }
        }
    }
}

@Composable
private fun Screens.Diagnostics() {
    val logs by repo.triggerLogs.collectAsState()
    var confirm by remember { mutableStateOf(false) }
    Header("漏跳诊断")
    LazyColumn(contentPadding = PaddingValues(bottom = 30.dp)) {
        item { ServiceStatus() }
        item { Heading("最近检查") }
        items(listOf(MUSIC, WECHAT)) { pkg ->
            val why = when {
                pkg in settings.excludedAppIds -> "已排除，点此恢复"
                unavailable() != null -> unavailable()
                else -> engine.checks[pkg] ?: "打开应用重试，再回到这里查看"
            }
            Line(title(pkg), why) { app(pkg) }
        }
        item {
            Note("若页面没有提供按钮，请手动关闭。重新连接服务后，退出并重新打开目标应用。")
            Line("查看其他应用", icon = Icons.Rounded.Search) { open("search") }
            Heading("操作记录")
            Note("只在同一窗口复查。广告区域消失也可能是倒计时结束。此处不保存页面文字或截图。")
        }
        if (logs.isEmpty()) item { Line("还没有操作记录", "查看哪些规则正在使用") { open("sources") } }
        items(logs, key = { it.id }) { log ->
            val name = if (protectedApp(log.appId)) title(log.appId) else log.appName
            Line(name + " · " + log.time(), log.result() + "\n" + log.groupName) { app(log.appId) }
        }
        if (logs.isNotEmpty()) item { TextButton({ confirm = true }, Modifier.padding(horizontal = 12.dp)) { Text("清空操作记录") } }
    }
    if (confirm) Confirm("清空操作记录？", "已保存的规则和开关会保留。", "清空", { confirm = false }) {
        change { clearTriggerLogs() }; confirm = false
    }
}

@Composable
internal fun Confirm(title: String, text: String, action: String, cancel: () -> Unit, confirm: () -> Unit) {
    AlertDialog(onDismissRequest = cancel, title = { Text(title) }, text = { Text(text) },
        confirmButton = { TextButton(confirm) { Text(action) } }, dismissButton = { TextButton(cancel) { Text("取消") } })
}

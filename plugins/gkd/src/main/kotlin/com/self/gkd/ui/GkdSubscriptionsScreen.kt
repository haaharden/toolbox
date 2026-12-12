package com.self.gkd.ui

import android.content.Intent
import android.content.pm.ApplicationInfo
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.self.gkd.model.*
import com.self.gkd.runtime.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun Screens.Sources(refreshAll: suspend () -> Result<String>) {
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    Header("规则与订阅")
    LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
        item {
            Line("查找应用", "查看生效范围与停用原因", Icons.Rounded.Search) { open("search") }
            Line("添加规则", "订阅网址或粘贴内容", Icons.Rounded.Add) { open("import") }
            Heading("规则来源")
        }
        items(inputs.metas, key = { it.id }) { meta ->
            val kind = when {
                meta.isBuiltIn -> "跟随应用更新"
                meta.url == null -> "本地导入"
                else -> "网址订阅"
            }
            Line(meta.name, (if (meta.enabled) "已开启" else "已停用") + " · " + kind) { source(meta.id) }
        }
        item {
            if (settings.customRulesJson5.isNotBlank()) Line("我的规则", "本地保存") { source(CUSTOM_RULES_SUB_ID) }
            if (inputs.metas.any { it.url != null }) {
                HorizontalDivider(Modifier.padding(horizontal = 20.dp))
                Line(if (busy) "正在检查更新…" else "更新网址订阅", result, Icons.Rounded.Refresh) {
                    if (!busy) scope.launch {
                        busy = true
                        try { result = refreshAll().getOrElse { "更新失败，请检查网络后重试" } } finally { busy = false }
                    }
                }
            }
            Note("关闭来源会暂停整份规则。按应用设置的开关会保留。")
        }
    }
}

@Composable
internal fun Screens.SourceDetails(id: Long, refreshOne: suspend (Long) -> Result<GkdSubscriptionMeta>) {
    val sub = inputs.subscriptions[id]
    val meta = inputs.metas.find { it.id == id }
    val local = id == CUSTOM_RULES_SUB_ID
    val builtIn = id == BUILTIN_SPLASH_SUB_ID
    var confirm by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    Header(if (local) "我的规则" else sub?.name ?: "规则来源")
    if (sub == null) {
        Line("未能读取规则", "重新导入规则") { open("import") }
        return
    }
    LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
        item {
            if (meta != null) Line("使用这份规则", if (builtIn) "随工具箱更新，不需要额外订阅" else "关闭后保留现有设置",
                checked = meta.enabled, onCheck = { v -> change { setSubscriptionEnabled(id, v) } })
            if (local) Line("编辑内容", "预览后再保存") { open("custom") }
            if (meta?.url != null) Line(if (busy) "正在更新…" else "检查更新", status) {
                if (!busy) scope.launch {
                    busy = true
                    try { status = if (refreshOne(id).isSuccess) "已检查更新" else "更新失败，已保留原规则。点此重试" }
                    finally { busy = false }
                }
            }
        }
        if (sub.categories.isNotEmpty()) {
            item { Heading("应用规则类别"); Note("单独调整过的规则优先使用自己的开关。") }
            items(sub.categories) { c ->
                val choice = settings.groupOverrides[GkdOverrideKeys.categoryKey(id, c.key)]
                Line(c.name, if (choice == null) "跟随订阅" else "已单独设置", checked = choice ?: c.enable ?: true,
                    onCheck = { v -> change { setCategoryEnabled(id, c.key, v) } })
            }
        }
        if (sub.globalGroups.isNotEmpty()) {
            item { Heading("通用规则") }
            items(sub.globalGroups) { group ->
                Line(group.name, if (builtIn && group.key == 0) "开屏倒计时或明确的关闭广告按钮" else group.desc,
                    checked = GkdGroupPolicy.isGlobalGroupEnabled(sub, group, settings.groupOverrides),
                    onCheck = { v -> change { setGroupEnabled(id, null, group.key, v) } })
            }
        }
        item {
            Heading("管理")
            if (!local) Note(listOfNotNull(sub.author, "版本 " + sub.version, "编号 " + sub.id).joinToString(" · "))
            Line("恢复默认开关", "清除本来源的类别和应用偏好") { confirm = "reset" }
            if (!builtIn) Line(if (local) "清空我的规则" else "移除订阅") { confirm = "remove" }
        }
        if (sub.apps.isNotEmpty()) {
            item {
                Heading("支持的应用")
                if (sub.apps.size > 6) OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                    singleLine = true, label = { Text("搜索应用或规则组") }, trailingIcon = {
                        if (query.isNotBlank()) IconButton({ query = "" }) { Icon(Icons.Rounded.Close, "清空搜索") }
                    })
            }
            val term = query.trim()
            val filtered = sub.apps.filter { app ->
                term.isEmpty() || app.id.contains(term, true) || (app.name ?: title(app.id)).contains(term, true) ||
                    app.groups.any { it.name.contains(term, true) }
            }
            if (filtered.isEmpty()) item { Line("没有匹配的应用", "清空搜索") { query = "" } }
            items(filtered, key = { it.id }) { app -> Line(title(app.id)) { app(app.id) } }
        }
    }
    if (confirm.isNotEmpty()) {
        val remove = confirm == "remove"
        Confirm(if (remove) "移除这些规则？" else "恢复默认开关？",
            if (remove) "此来源及单独设置将被移除。其他来源不受影响。" else "此来源内的规则将恢复默认设置。不会改变应用排除列表。",
            if (remove) "移除" else "恢复", { confirm = "" }) {
            confirm = ""
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    when {
                        !remove -> repo.clearGroupOverridesForSubscription(id)
                        local -> repo.saveCustomRules("")
                        else -> repo.removeSubscription(id)
                    }
                }
                if (result.isFailure) message("未能保存，请重试") else if (remove) back()
            }
        }
    }
}

private data class AppInfo(val label: String, val version: InstalledVersion?, val kind: AppKind)

@Composable
internal fun Screens.AppDetails(pkg: String) {
    val context = LocalContext.current
    val info by produceState<AppInfo?>(null, pkg) {
        value = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            runCatching {
                val app = pm.getApplicationInfo(pkg, 0)
                val version = pm.getPackageInfo(pkg, 0)
                val launcher = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
                    .any { it.activityInfo.packageName == pkg }
                AppInfo(pm.getApplicationLabel(app).toString(), InstalledVersion(version.longVersionCode, version.versionName),
                    AppKind(launcher, app.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0))
            }.getOrElse { AppInfo(pkg, null, AppKind(null, null)) }
        }
    }
    val label = title(pkg).let { if (it == pkg) info?.label ?: pkg else it }
    Header(label)
    val excluded = pkg in settings.excludedAppIds
    val guarded = protectedApp(pkg)
    val logs by repo.triggerLogs.collectAsState()
    val last = logs.firstOrNull { it.appId == pkg }
    LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
        item {
            Line("在此应用中自动跳过", when {
                excluded -> "已排除，所有来源均暂停"
                unavailable() != null -> unavailable()
                info?.version == null -> "尚未安装或暂时无法读取应用"
                guarded -> appStatus(pkg)
                else -> "按下方规则检查"
            }, checked = !excluded, onCheck = { change { toggleExcludedApp(pkg) } })
            if (unavailable() != null) Line("检查服务与设置") { open("settings") }
            if (guarded) {
                Note(if (pkg == WECHAT) "仅检查小程序广告。不会点右上角胶囊、聊天内容或反馈菜单。" else
                    "仅检查启动页和播放器。普通弹窗和没有广告标识的关闭图标会保留。")
                val reason = engine.checks[pkg]
                Line("最近检查", reason ?: "重新打开目标页面后，回到这里查看") { open("diagnose") }
                if (reason != null && !reason.contains("已消失")) Note("若按钮不可读或仍在，请手动关闭。可以重新进入页面再试。")
            }
            if (last != null) Line("上次操作", last.outcome.ifBlank { "未记录关闭结果" }) { open("diagnose") }
        }
        for (sub in inputs.subscriptions.values) {
            val owner = sub.apps.firstOrNull { it.id == pkg }
            val global = if (guarded && sub.id == BUILTIN_SPLASH_SUB_ID) emptyList() else sub.globalGroups
            if (owner == null && global.isEmpty()) continue
            item {
                HorizontalDivider(Modifier.padding(horizontal = 20.dp))
                Line(if (sub.id == CUSTOM_RULES_SUB_ID) "我的规则" else sub.name,
                    if (!enabled(sub.id)) "来源已关闭，点此恢复" else "管理来源和默认开关") { source(sub.id) }
            }
            owner?.let { items(it.groups) { group -> GroupLine(pkg, sub, owner, group, info) } }
            items(global) { group -> GroupLine(pkg, sub, null, group, info) }
        }
        item { Line("添加规则", icon = Icons.Rounded.Add) { open("import") } }
    }
}

@Composable
private fun Screens.GroupLine(pkg: String, sub: GkdRawSubscription, owner: GkdRawApp?, group: GkdRawGroup, info: AppInfo?) {
    val overrides = settings.groupOverrides
    val category = GkdGroupPolicy.findCategory(sub, group.name)
    val isGlobal = owner == null
    val globalEnabled = !isGlobal || GkdGroupPolicy.isGlobalGroupEnabled(sub, group, overrides)
    val choice = if (isGlobal) overrides[GkdOverrideKeys.globalAppKey(sub.id, group.key, pkg)] ?:
        group.apps.find { it.id == pkg }?.enable ?: true else GkdGroupPolicy.isAppGroupEnabled(sub, pkg, group, overrides)
    val compiled = remember(sub, group, owner) { group.rules.mapIndexedNotNull { i, rule -> compileRule(sub, owner, group, i, rule) } }
    val available = compiled.filter { rule ->
        !isGlobal || info == null || rule.appliesToGlobalApp(pkg, info.kind, settings)
    }
    val reason = when {
        !enabled(sub.id) -> "来源已关闭"
        pkg in settings.excludedAppIds -> "应用已排除"
        !globalEnabled -> "通用规则已停用，请在来源中开启"
        !choice && category != null && GkdOverrideKeys.groupKey(sub.id, pkg, group.key) !in overrides -> "跟随“${category.name}”关闭，可单独开启"
        !choice -> "已关闭"
        compiled.isEmpty() -> "暂不支持这组规则"
        info == null -> "正在检查应用版本"
        info.version == null -> "未安装或无法读取应用"
        available.isEmpty() -> "规则不适用于此应用"
        available.none { it.matchesVersion(pkg, info.version) } -> "不适用于当前版本"
        unavailable() != null -> unavailable()
        protectedApp(pkg) && sub.id != BUILTIN_SPLASH_SUB_ID -> "仅允许已核实的广告关闭控件"
        else -> group.desc ?: if (isGlobal) "通用规则" else "已开启"
    }
    Line(group.name, reason, checked = choice, onCheck = { value ->
        change {
            if (isGlobal) setGlobalGroupEnabledForApp(sub.id, group.key, pkg, value)
            else setGroupEnabled(sub.id, pkg, group.key, value)
        }
    })
}

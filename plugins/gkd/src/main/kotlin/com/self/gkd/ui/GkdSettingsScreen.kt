package com.self.gkd.ui

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun Screens.Settings() {
    Header("跳广告设置")
    LazyColumn(contentPadding = PaddingValues(bottom = 28.dp)) {
        item { ServiceStatus() }
        item {
            Heading("自动操作")
            Line("排除应用", if (settings.excludedAppIds.isEmpty()) "选择不希望自动操作的应用" else "已有 ${settings.excludedAppIds.size} 个应用被排除") { open("exclude") }
            Line("点击时提示", "操作结果可在诊断中查看", checked = settings.showSkipToast,
                onCheck = { v -> change { updateSettings { it.copy(showSkipToast = v) } } })
            Line("手机助手运行时暂停", "避免与 Zai 同时点击", checked = settings.pauseDuringZaiAgent,
                onCheck = { v -> change { updateSettings { it.copy(pauseDuringZaiAgent = v) } } })
            Heading("规则")
            Line("自动更新订阅", "每天检查网址订阅，保留开关状态", checked = settings.autoUpdateSubscriptions,
                onCheck = { v -> change { updateSettings { it.copy(autoUpdateSubscriptions = v) } } })
            Line("我的规则", if (settings.customRulesJson5.isBlank()) "粘贴本地 JSON5 规则" else "查看或修改已保存的内容") { open("custom") }
            Line("规则与订阅") { open("sources") }
            Heading("帮助")
            Line("漏跳诊断", "查看操作与复查结果") { open("diagnose") }
            Line("系统无障碍设置", if (connected) "Zai 手机操控已连接" else "开启 Zai 手机操控") { setup() }
        }
    }
}

@Composable
internal fun Screens.Exclusions() {
    Header("排除应用")
    LazyColumn(contentPadding = PaddingValues(bottom = 28.dp)) {
        item {
            Note("关闭应用详情中的自动跳过后，该应用的所有规则都会暂停。")
            Line("查找应用", icon = Icons.Rounded.Search) { open("search") }
        }
        if (settings.excludedAppIds.isEmpty()) item { Note("还没有排除应用。") }
        items(settings.excludedAppIds.sorted(), key = { it }) { id ->
            Line(title(id), "已排除，点此恢复", checked = true, onCheck = { change { toggleExcludedApp(id) } })
        }
    }
}

@Composable
internal fun Screens.FindApp() {
    Header("查找应用")
    val focus = LocalFocusManager.current
    var query by rememberSaveable { mutableStateOf("") }
    val state = rememberLazyListState()
    val context = LocalContext.current
    val installed by produceState<Map<String, String>?>(null) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val pm = context.packageManager
                pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                    .associate { it.activityInfo.packageName to it.loadLabel(pm).toString() } - context.packageName
            }.getOrDefault(emptyMap())
        }
    }
    val names = remember(inputs.subscriptions, settings.excludedAppIds, installed) {
        val names = linkedMapOf<String, String>()
        inputs.subscriptions.values.flatMap { it.apps }.forEach { names[it.id] = title(it.id) }
        settings.excludedAppIds.forEach { names.putIfAbsent(it, installed?.get(it) ?: it) }
        installed?.forEach { (pkg, label) -> names.putIfAbsent(pkg, label) }
        names
    }
    val rows = remember(names, query) {
        val term = query.trim()
        names.filter { (pkg, name) -> name.contains(term, true) || pkg.contains(term, true) }.toList()
    }
    LaunchedEffect(query) { if (state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 0) state.scrollToItem(0) }
    LaunchedEffect(state.isScrollInProgress) { if (state.isScrollInProgress) focus.clearFocus() }
    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        label = { Text("应用名称或包名") }, leadingIcon = { Icon(Icons.Rounded.Search, null) },
        trailingIcon = { if (query.isNotEmpty()) IconButton({ query = "" }) { Icon(Icons.Rounded.Close, "清空搜索") } },
        singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }))
    LazyColumn(state = state, contentPadding = PaddingValues(bottom = 30.dp, top = 10.dp)) {
        if (query.isBlank()) item { Note("优先显示有专用规则的应用。其他应用可使用通用开屏规则。") }
        items(rows, key = { it.first }) { (pkg, name) ->
            val specific = inputs.subscriptions.values.any { s -> s.apps.any { it.id == pkg } }
            Line(name, when {
                pkg in settings.excludedAppIds -> "已排除"
                specific -> appStatus(pkg)
                else -> "查看通用规则"
            }) { focus.clearFocus(); app(pkg) }
        }
        if (rows.isEmpty()) item {
            Note(if (installed == null) "正在查找…" else "没有找到应用，请试试其他名称或完整包名。")
            if (Regex("[a-zA-Z][a-zA-Z0-9_]*(?:[.][a-zA-Z0-9_]+)+").matches(query.trim())) {
                Line("按包名管理", query.trim()) { focus.clearFocus(); app(query.trim()) }
            }
            Line("添加更多规则") { focus.clearFocus(); open("import") }
        }
    }
}

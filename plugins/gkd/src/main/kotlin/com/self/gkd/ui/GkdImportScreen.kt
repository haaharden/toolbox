package com.self.gkd.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.self.gkd.data.ImportPreview
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.URI
import java.util.UUID

private val examples = mapOf(
    "奥怪" to "https://raw.githubusercontent.com/aoguai/subscription/custom/dist/aoguai_gkd.json5",
    "id667" to "https://gkd-subscription-667.pages.dev/gkd.json5",
    "甘霖" to "https://registry.npmmirror.com/@ganlinte/gkd-subscription/latest/files/dist/ganlin_gkd.json5",
)

// Only the session key crosses process recreation. Large rule bodies stay in memory during rotation.
private class ImportDraft(val session: String, val original: String, editCustom: Boolean) {
    var address = mutableStateOf("")
    var content = mutableStateOf(original)
    var remote = mutableStateOf(!editCustom)
}

private class DraftStore : ViewModel() {
    var draft: ImportDraft? = null
}

@Suppress("DEPRECATION")
@Composable
internal fun Screens.ImportRules(editCustom: Boolean, onSaved: (Long) -> Unit) {
    val session = rememberSaveable { UUID.randomUUID().toString() }
    val store = viewModel { DraftStore() }
    val draft = remember(session) {
        store.draft?.takeIf { it.session == session } ?: ImportDraft(
            session, if (editCustom) settings.customRulesJson5 else "", editCustom,
        ).also { store.draft = it }
    }
    val original = draft.original
    var address by draft.address
    var content by draft.content
    var remote by draft.remote
    var busy by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<ImportPreview?>(null) }
    var discard by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val clipboard = LocalClipboardManager.current
    val work = rememberCoroutineScope()
    val text = if (remote) address else content
    val current = preview
    val formScroll = rememberScrollState()
    LaunchedEffect(remote, error) {
        if (remote && error != null) formScroll.scrollTo(0)
    }
    fun change(value: String) {
        error = null
        if (remote) address = value.trim() else content = value
    }
    fun closeEditor() {
        store.draft = null
        back()
    }
    fun leave() {
        when {
            saving -> return
            current != null -> preview = null
            address.isNotBlank() || content != original -> discard = true
            else -> closeEditor()
        }
    }
    fun submit() {
        if (busy || text.isBlank()) return
        focus.clearFocus()
        error = null
        busy = true
        saving = current != null
        work.launch {
            try {
                if (current == null) {
                    preview = repo.previewImport(text, remote, editCustom)
                } else {
                    withContext(Dispatchers.IO) { repo.confirmImport(current).getOrThrow() }
                    message(if (current.previousMeta?.enabled == false) "已保存，仍为停用状态" else "已保存规则")
                    store.draft = null
                    onSaved(current.sub.id)
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                preview = null
                error = when {
                    failure is IOException && remote && current == null -> "下载失败，请检查网络和订阅网址后重试。"
                    current != null -> "保存失败，原规则未替换。请重新预览。"
                    failure.message?.startsWith("已") == true || failure.message?.startsWith("订阅") == true ||
                        failure.message?.startsWith("这个编号") == true -> failure.message?.take(90)
                    remote && !address.startsWith("http://") && !address.startsWith("https://") -> "请输入以 https:// 或 http:// 开头的网址。"
                    remote -> "无法识别订阅。请使用规则原文的网址，不要粘贴网页链接。"
                    else -> "未识别到可用规则。请检查 JSON5 的括号、引号和匹配条件。"
                }
            } finally { busy = false; saving = false }
        }
    }
    BackHandler { leave() }
    Header(when {
        current != null -> "确认规则"
        editCustom -> "我的规则"
        else -> "添加规则"
    }, ::leave)
    Column(Modifier.fillMaxSize()) {
        if (current == null) {
            Column(Modifier.weight(1f).verticalScroll(formScroll)) {
                if (!editCustom) TabRow(selectedTabIndex = if (remote) 0 else 1) {
                    listOf("订阅网址", "粘贴内容").forEachIndexed { i, label ->
                        Tab(selected = remote == (i == 0), enabled = !busy, onClick = {
                            focus.clearFocus()
                            error = null
                            remote = i == 0
                            work.launch { formScroll.scrollTo(0) }
                        }, text = { Text(label) })
                    }
                }
                Spacer(Modifier.height(10.dp))
                Note(when {
                    remote -> "输入规则原文的网址。保存后可自动获取更新。"
                    editCustom -> "在这里编辑本地规则。保存前会先检查，不会自动更新。"
                    else -> "粘贴完整订阅或单条应用规则（JSON5）。本地内容不会自动更新。"
                })
                // Single-line and multi-line fields must not restore each other's scroller state.
                key(remote) {
                    OutlinedTextField(text, ::change, Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                        enabled = !busy, isError = error != null, singleLine = remote,
                        minLines = if (remote) 1 else 5, maxLines = if (remote) 1 else 10,
                        label = { Text(if (remote) "订阅网址" else "规则内容") },
                        placeholder = { if (remote) Text("https://…") },
                        keyboardOptions = KeyboardOptions(keyboardType = if (remote) KeyboardType.Uri else KeyboardType.Text,
                            imeAction = if (remote) ImeAction.Done else ImeAction.Default),
                        keyboardActions = KeyboardActions(onDone = { submit() }),
                        trailingIcon = { if (text.isNotEmpty() && !busy) IconButton({ change("") }) { Icon(Icons.Rounded.Close, "清空输入") } })
                }
                if (remote && error != null) Note(error.orEmpty(), true)
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton({
                        val pasted = clipboard.getText()?.text
                        if (pasted.isNullOrBlank()) error = "剪贴板里没有文字，请先复制。" else change(pasted)
                    }, enabled = !busy) { Text(if (text.isEmpty()) "从剪贴板粘贴" else "替换为剪贴板内容") }
                    if (editCustom && content != original) TextButton({ change(original) }, enabled = !busy) { Text("还原") }
                }
                if (remote) {
                    Heading("常用订阅")
                    examples.forEach { (label, url) ->
                        Line(label, if (url == address) "已填入网址" else null) {
                            if (!busy) {
                                change(url)
                                focus.clearFocus()
                                work.launch { formScroll.animateScrollTo(0) }
                            }
                        }
                    }
                }
            }
        } else {
            val sub = current.sub
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Line(if (current.localRules != null) "我的规则" else sub.name,
                    when {
                        current.localRules != null -> "仅保存在本机"
                        current.url == null -> "本地订阅 · 版本 " + sub.version
                        else -> "网址订阅 · 版本 " + sub.version + "\n" + runCatching { URI(current.url).host }.getOrNull().orEmpty()
                    })
                Heading("识别结果")
                val coverage = if (sub.apps.isEmpty()) "" else "，涉及 " + sub.apps.size + " 个应用"
                Note("${current.report.validRuleCount} 条规则通过检查$coverage")
                if (sub.globalGroups.isNotEmpty()) Note("含通用规则，可能在多个应用内自动操作。")
                if (sub.apps.isNotEmpty()) Note(sub.apps.take(5).joinToString("、") { it.name ?: it.id } + if (sub.apps.size > 5) "等" else "")
                if (current.report.skippedRuleCount > 0) Note("${current.report.skippedRuleCount} 条规则不兼容，将跳过。", true)
                if (current.previous != null) {
                    Heading("将替换已有内容")
                    Note(if (current.localRules != null) "保存将替换全部“我的规则”。如需保留，请返回编辑并合并内容。" else
                        "同一编号的“${current.previous.name}”将被替换，原有开关和排除设置会保留。", true)
                    if (current.previousMeta?.enabled == false) Note("这份订阅仍会保持停用。")
                }
                Note("规则能代你点击屏幕。请确认来源可信，再保存。")
                TextButton({ preview = null }, Modifier.padding(horizontal = 12.dp), enabled = !busy) { Text("返回修改") }
            }
        }
        if (!remote && error != null) Note(error.orEmpty(), true)
        Button(::submit, Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp).heightIn(min = 48.dp),
            enabled = !busy && text.isNotBlank()) {
            Text(when {
                saving -> "正在保存…"
                busy -> if (remote) "正在下载…" else "正在检查…"
                current == null -> "预览规则"
                current.previous != null -> "确认替换"
                else -> "保存规则"
            })
        }
    }
    if (discard) Confirm("放弃未保存的内容？", "已保存的规则不会改变。", "放弃", { discard = false }, ::closeEditor)
}

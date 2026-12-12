package com.self.toolbox

import android.accounts.AccountManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.Date

@Composable internal fun CloudSettings(cloud: GoogleCloud) {
    val state by cloud.state.collectAsState()
    val authorization = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        cloud.result?.complete(it.data.takeIf { _ -> it.resultCode == android.app.Activity.RESULT_OK })
    }
    val account = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { reply ->
        reply.data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)?.let { name -> cloud.login(name) { authorization.launch(it) } }
    }
    CloudPanel(state, login = { switch ->
        if (switch) account.launch(AccountManager.newChooseAccountIntent(null, null, arrayOf("com.google"), null, null, null, null))
        else cloud.login(null) { authorization.launch(it) }
    }, cancel = cloud::cancel, choose = { cloud.choose(it) }, disconnect = { cloud.choose(null, true) }, retry = cloud::retry)
}

private fun date(at: Long) = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date(at))
@Composable internal fun CloudPanel(state: CloudState, login: (Boolean) -> Unit, cancel: () -> Unit,
    choose: (Set<String>) -> Unit, disconnect: () -> Unit, retry: (String?, String?) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val enabled = state.rows.filter { it.enabled }.map { it.id }.toSet()
    var review by remember(state.review, state.connected) { mutableStateOf(state.review) }
    val defaults = if (state.switching) emptySet() else state.rows.map { it.id }.toSet()
    var selected by remember(state.review, state.connected, state.switching) { mutableStateOf(defaults) }
    var history by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<Pair<CloudRow, Version>?>(null) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Google Drive", style = type.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(state.busy ?: when {
            !state.connected -> "同步待办、习惯与书架。饮食和跳广告仅在手机间同步。"
            review -> "选择同步内容，确认后开始合并"
            state.legacy -> "已沿用阅读授权，仅同步阅读"
            state.error != null -> "同步暂停"
            state.pending -> "有更改待同步"
            enabled.isEmpty() -> "已连接，尚未开启同步"
            else -> "已连接，自动同步已开启"
        }, style = type.bodyMedium, color = colors.onSurfaceVariant)
        state.error?.let { Text(it, style = type.bodyMedium, color = colors.error) }
        if (state.busy == "正在登录") TextButton(onClick = cancel) { Text("取消登录") }
        else if (!state.connected) Button(onClick = { login(false) }) { Text("连接 Google Drive") }
        else {
            if (review) Text((if (state.switching) "账号已变更。本机可能有上个账号的数据。" else "") +
                "同意后会备份本机内容，核对旧来源，再与此账号合并并自动上传所选数据。旧版同步会暂停，原云端文件保留。",
                style = type.bodyMedium, color = colors.onSurfaceVariant)
            state.rows.forEach { row ->
                HorizontalDivider(color = colors.outlineVariant)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(row.title, style = type.bodyLarge, fontWeight = FontWeight.Medium)
                        val scope = when (row.id) {
                            "todo" -> "分类、备忘、规划、想法和流水"
                            "habits" -> "打卡、日记、主题与提醒时间"
                            "meals" -> "记录、照片与已有分析"
                            "reader" -> "书架和进度，打开时下载正文"
                            "gkd" -> "规则和排除设置，恢复后需手动开启"
                            else -> row.title
                        }
                        Text(if (review || !row.enabled) scope else if (row.success > 0) "上次成功 ${date(row.success)}" else "待首次同步",
                            style = type.bodySmall, color = colors.onSurfaceVariant)
                    }
                    Switch(checked = if (review) row.id in selected else row.enabled, onCheckedChange = { on ->
                        if (review) selected = if (on) selected + row.id else selected - row.id
                        else if (on) { selected = enabled + row.id; review = true }
                        else choose(enabled - row.id)
                    })
                }
                if (row.enabled && !review && row.error != null) {
                    Text(row.error, style = type.bodySmall, color = colors.error)
                    TextButton(enabled = state.busy == null, onClick = { retry(row.id, null) }) { Text("重试${row.title}") }
                }
            }
            if (review) {
                Button(enabled = selected.isNotEmpty() && state.busy == null, onClick = { choose(selected); review = false }) { Text("同意并同步") }
                TextButton(onClick = { review = false }) { Text("暂不开启") }
            } else {
                if (enabled.isEmpty() || state.legacy) Button(onClick = { selected = defaults; review = true }) { Text("选择同步内容") }
                else Button(enabled = state.busy == null, onClick = { retry(null, null) }) { Text(if (state.pending) "重试" else "立即同步") }
                TextButton(onClick = { history = !history }) { Text(if (history) "收起历史" else "历史与恢复") }
                if (history) {
                    Text("本机每项保留最近 20 份备份，开启后可恢复。", style = type.bodySmall)
                    state.rows.filter { it.enabled }.forEach { row -> row.history.forEach { version ->
                        TextButton(onClick = { preview = row to version }) { Text("预览${row.title} · ${date(version.time)}") }
                    } }
                }
                TextButton(onClick = { login(true) }) { Text("重新登录或换号") }
                TextButton(onClick = disconnect) { Text("断开连接，保留本机内容") }
            }
        }
    }
    preview?.let { (row, version) ->
        AlertDialog(onDismissRequest = { preview = null }, title = { Text("恢复${row.title}") },
            text = { Text("${date(version.time)}\n${version.detail}\n恢复前会再次备份，并更新已连接设备上这一项的内容。") },
            confirmButton = { TextButton(enabled = state.busy == null, onClick = { retry(row.id, version.digest); preview = null }) { Text("确认恢复") } },
            dismissButton = { TextButton(onClick = { preview = null }) { Text("取消") } })
    }
}

package com.self.phonetodo.ui.settings

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.self.phonetodo.model.AppSettings
import kotlinx.coroutines.launch

@Composable
internal fun SettingsSyncCard(
    settings: AppSettings,
    hasSavedGithubToken: Boolean,
    paused: Boolean,
    onGithubConnectAndSync: suspend (repo: String, token: String) -> Result<String>,
    onGithubSyncNow: suspend () -> Result<String>,
    onGithubDisconnect: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var syncRepoInput by remember(settings.githubSyncRepo) { mutableStateOf(settings.githubSyncRepo) }
    var syncTokenInput by remember { mutableStateOf("") }
    var tokenVisible by remember { mutableStateOf(false) }
    var tokenSaved by remember(hasSavedGithubToken) { mutableStateOf(hasSavedGithubToken) }
    var syncBusy by remember { mutableStateOf(false) }

    SettingsGroup(title = "旧版 GitHub 同步") {
        Text(
            text = if (paused) "已暂停旧仓库写入，可更新配置后在全局同步重试。" else settings.lastSyncStatus,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Medium,
        )
        Text(
            text = "仅供原有仓库使用。新设备请直接通过全局设置连接 Google Drive。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        OutlinedTextField(
            value = syncRepoInput,
            onValueChange = { syncRepoInput = it },
            label = { Text("私有仓库 (owner/repo)") },
            placeholder = { Text("haaharden/todo-sync") },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
            value = syncTokenInput,
            onValueChange = { syncTokenInput = it },
            label = { Text("GitHub Personal Access Token") },
            placeholder = {
                Text(if (tokenSaved) "已加密保存（留空则沿用当前 Token）" else "github_pat_... 或 ghp_...")
            },
            singleLine = true,
            visualTransformation = if (tokenVisible) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { tokenVisible = !tokenVisible }) {
                    Icon(
                        imageVector = if (tokenVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = if (tokenVisible) "隐藏 Token" else "显示 Token",
                    )
                }
            },
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
        )

        val configModified = syncRepoInput.trim() != settings.githubSyncRepo || syncTokenInput.isNotBlank()

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!settings.githubSyncEnabled || configModified) {
                Button(
                    onClick = {
                        if (!syncBusy) {
                            syncBusy = true
                            scope.launch {
                                val res = onGithubConnectAndSync(syncRepoInput, syncTokenInput)
                                res.onSuccess { msg ->
                                    tokenSaved = true
                                    syncTokenInput = ""
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                }.onFailure { err ->
                                    Toast.makeText(context, err.message ?: "连接失败", Toast.LENGTH_LONG).show()
                                }
                                syncBusy = false
                            }
                        }
                    },
                    enabled = !syncBusy && syncRepoInput.isNotBlank() && (syncTokenInput.isNotBlank() || tokenSaved),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(if (syncBusy) "验证中…" else if (paused) "验证并保存" else "验证并启用同步")
                }
            } else {
                Button(
                    onClick = {
                        if (!syncBusy) {
                            syncBusy = true
                            scope.launch {
                                val res = onGithubSyncNow()
                                val msg = res.getOrElse { it.message ?: "同步失败" }
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                syncBusy = false
                            }
                        }
                    },
                    enabled = !syncBusy && !paused,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(if (paused) "旧版写入已暂停" else if (syncBusy) "同步中…" else "立即同步")
                }
            }

            if (settings.githubSyncEnabled || tokenSaved) {
                OutlinedButton(
                    onClick = {
                        onGithubDisconnect()
                        tokenSaved = false
                        syncTokenInput = ""
                        Toast.makeText(context, "已断开 GitHub 同步", Toast.LENGTH_SHORT).show()
                    },
                    enabled = !syncBusy,
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("断开")
                }
            }
        }
    }
}

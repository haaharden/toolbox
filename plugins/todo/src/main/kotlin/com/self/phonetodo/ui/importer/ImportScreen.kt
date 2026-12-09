package com.self.phonetodo.ui.importer

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.self.phonetodo.importer.ImportPreview
import com.self.phonetodo.importer.TodoDataPort
import com.self.phonetodo.model.Category
import com.self.phonetodo.model.Todo
import com.self.phonetodo.ui.components.SubtaskCheckbox
import com.self.phonetodo.ui.components.firstLineOpticalOffsets
import com.self.phonetodo.ui.components.isolateVerticalNestedScroll
import com.self.phonetodo.ui.theme.studioColors
import com.self.phonetodo.ui.theme.warmStudioTextFieldColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportScreen(
    existingTodoIds: Set<String>,
    defaultTimeZone: String,
    onBack: () -> Unit,
    onConfirmImport: (categories: List<Category>, todos: List<Todo>) -> Pair<Int, Int>,
) {
    val context = LocalContext.current
    val studio = MaterialTheme.studioColors
    val pasteState = remember { TextFieldState() }
    val pasteScrollState = rememberScrollState()
    var preview by remember { mutableStateOf<ImportPreview?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var resultBanner by remember { mutableStateOf<String?>(null) }

    var includeActive by remember { mutableStateOf(true) }
    var includeRepeat by remember { mutableStateOf(true) }
    var includeArchived by remember { mutableStateOf(false) }

    fun parseRaw(raw: String) {
        errorMsg = null
        resultBanner = null
        TodoDataPort.parse(raw, existingTodoIds, defaultTimeZone)
            .onSuccess { p ->
                preview = p
                includeActive = true
                includeRepeat = true
                includeArchived = p.activeTodos.isEmpty() && p.repeatTodos.isEmpty() && p.archivedTodos.isNotEmpty()
            }
            .onFailure {
                preview = null
                errorMsg = it.message ?: "解析失败"
            }
    }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
            }.onSuccess { content ->
                parseRaw(content)
            }.onFailure {
                errorMsg = "读取文件失败：${it.message}"
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
                title = { Text("导入数据", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "从通用文件导入",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "支持标准 JSON 备份、CSV 表格（title, done, category, reminder_date, reminder_time...）以及 Markdown / 纯文本清单，导入前会自动预览并去重。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = { filePicker.launch(arrayOf("*/*")) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.FileUpload, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("选择 JSON / CSV / 文本文件")
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "或直接粘贴内容",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    OutlinedTextField(
                        state = pasteState,
                        scrollState = pasteScrollState,
                        placeholder = { Text("粘贴 JSON / CSV，或每行一条待办（支持 - [ ] 清单）") },
                        colors = warmStudioTextFieldColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .isolateVerticalNestedScroll { pasteScrollState.maxValue > 0 },
                        lineLimits = TextFieldLineLimits.MultiLine(
                            minHeightInLines = 4,
                            maxHeightInLines = 8,
                        ),
                        shape = RoundedCornerShape(12.dp),
                    )
                    val pastedText = pasteState.text.toString()
                    OutlinedButton(
                        onClick = { parseRaw(pastedText) },
                        enabled = pastedText.isNotBlank(),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("解析粘贴内容")
                    }
                }
            }

            errorMsg?.let { err ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = err,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }

            resultBanner?.let { ok ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = studio.success.copy(alpha = 0.14f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = ok,
                        color = studio.success,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }

            preview?.let { p ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = p.sourceType,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = "分类 ${p.categories.size} 个  自动去重跳过 ${p.skippedDuplicateCount} 条",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        p.warnings.forEach { w ->
                            Text(w, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }

                        val (cbTop, txtTop) = firstLineOpticalOffsets(MaterialTheme.typography.bodyMedium.lineHeight, 36.dp, minTextTopPadding = 6.dp)
                        if (p.activeTodos.isNotEmpty()) {
                            Row(verticalAlignment = Alignment.Top) {
                                SubtaskCheckbox(checked = includeActive, onToggle = { includeActive = !includeActive }, modifier = Modifier.padding(top = cbTop))
                                Text("导入未完成待办（${p.activeTodos.size} 条）", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(top = txtTop, bottom = txtTop))
                            }
                        }
                        if (p.repeatTodos.isNotEmpty()) {
                            Row(verticalAlignment = Alignment.Top) {
                                SubtaskCheckbox(checked = includeRepeat, onToggle = { includeRepeat = !includeRepeat }, modifier = Modifier.padding(top = cbTop))
                                Text("导入重复待办（${p.repeatTodos.size} 条）", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(top = txtTop, bottom = txtTop))
                            }
                        }
                        if (p.archivedTodos.isNotEmpty()) {
                            Row(verticalAlignment = Alignment.Top) {
                                SubtaskCheckbox(checked = includeArchived, onToggle = { includeArchived = !includeArchived }, modifier = Modifier.padding(top = cbTop))
                                Text("同时导入已完成 / 历史记录（${p.archivedTodos.size} 条）", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(top = txtTop, bottom = txtTop))
                            }
                        }

                        val selectedTodos = buildList {
                            if (includeActive) addAll(p.activeTodos)
                            if (includeRepeat) addAll(p.repeatTodos)
                            if (includeArchived) addAll(p.archivedTodos)
                        }

                        Spacer(Modifier.height(4.dp))

                        Button(
                            onClick = {
                                val (catsAdded, todosAdded) = onConfirmImport(p.categories, selectedTodos)
                                resultBanner = "导入完成：新增 $catsAdded 个分类、$todosAdded 条待办"
                                preview = null
                            },
                            enabled = selectedTodos.isNotEmpty(),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                        ) {
                            Text("确认批量导入（${selectedTodos.size} 条）", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

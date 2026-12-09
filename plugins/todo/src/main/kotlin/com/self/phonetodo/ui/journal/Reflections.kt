package com.self.phonetodo.ui.journal

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.self.phonetodo.data.JournalRepository
import com.self.phonetodo.data.RewardRepository
import com.self.phonetodo.model.*
import com.self.phonetodo.ui.components.*
import java.time.LocalDate
import java.util.UUID

@Composable
internal fun ReflectionInput(
    topic: ReflectionTopic,
    day: String,
    entry: JournalEntry?,
    save: (String) -> Unit,
) {
    val saved = entry?.content.orEmpty()
    var draft by rememberSaveable(day, topic.id, saved) { mutableStateOf(saved) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        OutlinedTextField(
            draft,
            { draft = it },
            label = { Text(topic.name) },
            placeholder = { Text(topic.prompt) },
            modifier = Modifier.fillMaxWidth(),
            minLines = 2,
        )
        if (draft != saved)
            TextButton(onClick = { save(draft) }, modifier = Modifier.align(Alignment.End)) {
                Text("保存反思")
            }
    }
}

@Composable
internal fun ReflectionsScreen(
    repository: JournalRepository,
    rewards: RewardRepository,
    settings: AppSettings,
    setTime: (String?) -> Unit,
    editLegacy: (JournalEntry) -> Unit,
) {
    val data by repository.data.collectAsState()
    var dayKey by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    var managing by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf<ReflectionTopic?>(null) }
    val topics =
        data.reflectionTopics
            .filter { it.deletedAt == null }
            .sortedWith(
                compareBy(ReflectionTopic::order, ReflectionTopic::createdAt, ReflectionTopic::id)
            )
    val entries = data.activeEntries().filter { it.dateKey == dayKey }
    LazyColumn(
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { DaySelector(LocalDate.parse(dayKey)) { dayKey = it.toString() } }
        item { ReminderTimeField("晚间提醒", settings.reflectionReminderTime, setTime) }
        item {
            Row {
                TextButton(onClick = { managing = !managing }) {
                    Text(if (managing) "收起主题" else "管理主题")
                }
                TextButton(
                    onClick = {
                        editing =
                            ReflectionTopic(
                                UUID.randomUUID().toString(),
                                "",
                                order = (topics.maxOfOrNull { it.order } ?: -1) + 1,
                            )
                    }
                ) {
                    Text("添加主题")
                }
            }
        }
        if (managing)
            itemsIndexed(topics, key = { _, t -> "manage:" + t.id }) { index, topic ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { editing = topic }, modifier = Modifier.weight(1f)) {
                        Text(topic.name + if (topic.archived) "（归档）" else "")
                    }
                    TextButton(
                        enabled = index > 0,
                        onClick = {
                            repository.orderTopics(
                                topics
                                    .map { it.id }
                                    .toMutableList()
                                    .apply { add(index - 1, removeAt(index)) }
                            )
                        },
                    ) {
                        Text("上移")
                    }
                    TextButton(
                        onClick = { repository.saveTopic(topic.copy(archived = !topic.archived)) }
                    ) {
                        Text(if (topic.archived) "恢复" else "归档")
                    }
                }
            }
        items(
            topics.filter { topic -> !topic.archived || entries.any { it.topicId == topic.id } },
            key = { it.id },
        ) { topic ->
            ReflectionInput(
                topic,
                dayKey,
                entries.filter { it.topicId == topic.id }.maxByOrNull { it.updatedAt },
            ) {
                repository.saveReflection(topic.id, dayKey, it, rewards)
            }
        }
        items(
            entries.filter {
                it.topicId == null || topics.none { topic -> topic.id == it.topicId }
            },
            key = { "entry:" + it.id },
        ) { entry ->
            TextButton(onClick = { editLegacy(entry) }) {
                Text(entry.title.ifBlank { entry.content.take(40) })
            }
        }
    }
    editing?.let { topic ->
        var name by remember(topic.id) { mutableStateOf(topic.name) }
        var prompt by remember(topic.id) { mutableStateOf(topic.prompt) }
        var points by remember(topic.id) { mutableStateOf(topic.points.toString()) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("反思主题") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        name,
                        { name = it },
                        label = { Text("主题名称") },
                        singleLine = true,
                    )
                    OutlinedTextField(prompt, { prompt = it }, label = { Text("反思提示") })
                    PointsField(points, { points = it })
                }
            },
            confirmButton = {
                TextButton(
                    enabled = name.isNotBlank(),
                    onClick = {
                        repository.saveTopic(
                            topic.copy(
                                name = name,
                                prompt = prompt,
                                points = points.toIntOrNull() ?: 0,
                            )
                        )
                        editing = null
                    },
                ) {
                    Text("保存")
                }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("取消") } },
        )
    }
}

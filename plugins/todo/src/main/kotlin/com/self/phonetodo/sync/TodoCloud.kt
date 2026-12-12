package com.self.phonetodo.sync

import com.self.phonetodo.data.*
import com.self.phonetodo.domain.*
import com.self.phonetodo.model.*
import com.self.toolbox.pluginapi.CloudFiles
import com.self.toolbox.pluginapi.CloudScope
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.*

private val codec = Json { encodeDefaults = true; ignoreUnknownKeys = true }
internal fun splitTodos(data: TodoData, habits: Boolean): JsonObject {
    val portable = data.copy(inboxCollapsed = false, categories = data.categories.map { it.copy(collapsed = false) })
    return JsonObject(codec.encodeToJsonElement(portable).jsonObject.filterKeys {
        if (habits) it == "version" || it == "habits" else it != "habits"
    })
}
internal fun mergeProjection(habits: Boolean, local: JsonObject, heads: List<JsonObject>, now: Long): JsonObject {
    fun <T> mergePart(key: String, serializer: KSerializer<T>, empty: T, merge: (T, T, Long) -> T): JsonObject {
        fun decode(doc: JsonObject) = GithubSyncManager.decodeRemote(doc.getValue(key).jsonObject, serializer, empty)
        var data = decode(local)
        heads.forEach { data = merge(data, decode(it), now) }
        var encoded = codec.encodeToJsonElement(serializer, data)
        for (doc in listOf(local) + heads) encoded = GithubSyncManager.preserveRemoteFields(encoded, doc[key])
        return encoded.jsonObject
    }
    return buildJsonObject {
        val todos = mergePart("todos", TodoData.serializer(), TodoData(), SyncMerger::merge)
        put("todos", JsonObject(todos.filterKeys { if (habits) it in setOf("version", "habits") else it != "habits" }))
        if (habits) put("journals", mergePart("journals", JournalData.serializer(), JournalData(), JournalEngine::merge))
        else {
            put("thoughts", mergePart("thoughts", ThoughtData.serializer(), ThoughtData(), ThoughtEngine::merge))
            put("rewards", mergePart("rewards", RewardData.serializer(), RewardData(), RewardEngine::mergeForSync))
        }
    }
}

class TodoStores(val todoRepository: TodoRepository, val journalRepository: JournalRepository,
    val thoughtRepository: ThoughtRepository, val rewardRepository: RewardRepository,
    val legacy: (Boolean) -> JsonObject? = { null })

class TodoCloud(stores: () -> TodoStores, private val habits: Boolean) : CloudScope {
    private val plugin by lazy(stores)
    override val id = if (habits) "habits" else "todo"
    override val title = if (habits) "习惯与反思" else "待办与积分"
    override fun snapshot() = buildJsonObject {
        put("todos", splitTodos(plugin.todoRepository.data.value, habits))
        if (habits) put("journals", codec.encodeToJsonElement(plugin.journalRepository.data.value))
        else {
            put("thoughts", codec.encodeToJsonElement(plugin.thoughtRepository.data.value))
            put("rewards", codec.encodeToJsonElement(plugin.rewardRepository.data.value))
        }
    }
    override fun describe(data: JsonObject): String {
        fun count(key: String, name: String) = data.getValue(key).jsonObject.getValue(name).jsonArray.size
        return if (habits) "${count("todos", "habits")} 个习惯，${count("journals", "entries")} 篇日记"
            else "${count("todos", "todos")} 条待办，${count("todos", "plans")} 个规划，${count("rewards", "ledger")} 条流水"
    }
    override fun reconcile(local: JsonObject, heads: List<JsonObject>, first: Boolean, files: CloudFiles, restore: JsonObject?): JsonObject {
        for (head in heads) {
            val todo = head.getValue("todos").jsonObject
            require(if (habits) todo["habits"] is JsonArray else "habits" !in todo && todo["todos"] is JsonArray)
        }
        val legacy = try {
            if (first) plugin.legacy(habits) else null
        } catch (_: Exception) {
            throw com.self.toolbox.pluginapi.MigrationIssue("无法读取旧 GitHub 仓库，请在待办设置核对仓库、令牌和读取权限后重试")
        }
        files.checkActive()
        return mergeProjection(habits, restore ?: local, if (restore != null) emptyList() else listOfNotNull(legacy) + heads, System.currentTimeMillis())
    }
    override fun apply(before: JsonObject, result: JsonObject, checkActive: () -> Unit): JsonObject = with(plugin) {
        val todos = todoRepository.data.value
        val journal = journalRepository.data.value
        val thoughts = thoughtRepository.data.value
        val rewards = rewardRepository.data.value
        check(before == snapshot())
        val incoming = codec.decodeFromJsonElement<TodoData>(result.getValue("todos"))
        val folded = todos.categories.associate { it.id to it.collapsed }
        val next = if (habits) todos.copy(habits = incoming.habits) else incoming.copy(habits = todos.habits,
            inboxCollapsed = todos.inboxCollapsed, categories = incoming.categories.map { it.copy(collapsed = folded[it.id] ?: false) })
        if (habits) {
            val value = codec.decodeFromJsonElement<JournalData>(result.getValue("journals"))
            checkActive()
            todoRepository.driveReplace(todos, next)
            journalRepository.driveReplace(journal, value)
            buildJsonObject { put("todos", splitTodos(next, true)); put("journals", codec.encodeToJsonElement(value)) }
        } else {
            val messages = codec.decodeFromJsonElement<ThoughtData>(result.getValue("thoughts"))
            val balance = codec.decodeFromJsonElement<RewardData>(result.getValue("rewards"))
            checkActive()
            todoRepository.driveReplace(todos, next)
            thoughtRepository.driveReplace(thoughts, messages)
            rewardRepository.driveReplace(rewards, balance)
            buildJsonObject {
                put("todos", splitTodos(next, false)); put("thoughts", codec.encodeToJsonElement(messages)); put("rewards", codec.encodeToJsonElement(balance))
            }
        }
    }
}

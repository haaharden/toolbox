package com.self.toolbox

import com.self.toolbox.pluginapi.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

internal val wire = Json { encodeDefaults = true; ignoreUnknownKeys = true }
internal fun File.atomic(text: String) {
    parentFile!!.mkdirs()
    val tmp = File(parentFile, "$name.${UUID.randomUUID()}")
    try {
        tmp.outputStream().use { it.write(text.toByteArray()); it.fd.sync() }
        Files.move(tmp.toPath(), toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    } finally { tmp.delete() }
}
@Serializable internal data class Version(val time: Long, val digest: String, val detail: String, val json: String)
@Serializable private data class Node(val v: Int, val scope: String, val epoch: String, val parents: List<String>, val data: JsonObject)
@Serializable private data class Checkpoint(
    val index: DriveIndex = DriveIndex(), val nodes: MutableMap<String, Node> = mutableMapOf(),
    var epoch: String = "", var fingerprint: String = "", var success: Long = 0,
    var retired: Set<String> = emptySet(),
)
internal val CloudScope.namespace get() = prefix ?: "Toolbox-v1-$id-"
internal class Replica(root: File, private val scope: CloudScope) {
    private val checkpoint = File(root, "${scope.id}.json")
    private val versions = File(root, "${scope.id}-versions.json")
    private fun state() = if (checkpoint.exists()) wire.decodeFromString<Checkpoint>(checkpoint.readText()) else Checkpoint()
    private fun history(): List<Version> {
        if (!versions.exists()) return emptyList()
        return wire.decodeFromString<List<Version>>(versions.readText()).onEach { verify(cloudHash(it.json.toByteArray()) == it.digest) }
    }
    fun status() = state().success to history().map { it.copy(json = "") }
    private fun backup(data: JsonObject) {
        val saved = history()
        val text = data.toString()
        val digest = cloudHash(text.toByteArray())
        if (saved.firstOrNull()?.digest == digest) return
        val version = Version(System.currentTimeMillis(), digest, scope.describe(data), text)
        versions.atomic(wire.encodeToString((listOf(version) + saved).take(20)))
        verify(history().first().digest == digest)
    }
    fun protect() = backup(scope.snapshot())
    fun run(drive: Drive, restore: String? = null, mode: ImportMode = ImportMode.AUTO) {
        val state = state()
        val first = state.success == 0L
        val previous = restore?.let { key -> Json.parseToJsonElement(history().first { it.digest == key }.json).jsonObject }
        val include = mode == ImportMode.INCLUDE && scope.optionalImport
        val local = scope.snapshot()
        if (first || include || previous != null) backup(local)
        val files = object : CloudFiles by drive.collection(scope.namespace, state.index) {
            override val importMode = mode
        }
        val names = files.names().filter { it.startsWith("r-") }
        val parents = state.retired.toMutableSet()
        var epoch = ""
        if (scope.prefix == null) {
            for (key in names) {
                if (key in state.retired) continue
                val node = state.nodes.getOrPut(key) { wire.decodeFromString<Node>(files.read(key).decodeToString(throwOnInvalidSequence = true)) }
                verify(node.v == 1 && node.scope == scope.id && (node.epoch.isEmpty() || node.epoch.matches(Regex("[0-9]{12}-[a-f0-9]{32}"))))
                node.parents.forEach { verify(it.matches(Regex("r-[a-f0-9]{64}"))); parents.add(it) }
                epoch = maxOf(node.epoch, epoch)
            }
            state.nodes.keys.forEach { verify(it in names || it in parents) }
        }
        val heads = if (scope.prefix != null) emptyList() else names.filterNot { it in parents }
        val remote = heads.map { state.nodes.getValue(it) }.filter { it.epoch == epoch }.map { it.data }
        verify(scope.prefix != null || names.isEmpty() || remote.isNotEmpty())
        files.checkActive()
        val reset = !first && epoch > state.epoch
        val result = scope.reconcile(if (reset) remote.first() else local, remote, first, files, previous)
        val changed = result != local
        if (changed && !first && previous == null) backup(local)
        if (previous != null) {
            val seq = (epoch.take(12).toLongOrNull() ?: 0) + 1
            epoch = seq.toString().padStart(12, '0') + "-" + UUID.randomUUID().toString().replace("-", "")
        }
        val dirty = first || include || cloudHash(local.toString().toByteArray()) != state.fingerprint
        if (scope.prefix == null && (previous != null || ((!reset || include) && dirty && result !in remote))) {
            val node = Node(1, scope.id, epoch, heads, result)
            val bytes = wire.encodeToString(node).toByteArray()
            val key = "r-" + cloudHash(bytes)
            files.put(key, bytes)
            state.nodes[key] = node
            parents.addAll(heads)
        }
        state.nodes.keys.removeAll(parents)
        state.retired = parents
        files.checkActive()
        // Stage both projections before the first repository write. A partial materialization
        // keeps its verified Drive head and never advances this device's cursor.
        if (changed && scope.prefix == null) backup(result)
        files.checkActive()
        val saved = scope.apply(local, result, files::checkActive)
        verify(saved == scope.snapshot())
        files.checkActive()
        state.fingerprint = cloudHash(saved.toString().toByteArray())
        state.epoch = epoch
        state.success = System.currentTimeMillis()
        if (first || changed || dirty) backup(saved)
        files.checkActive()
        checkpoint.atomic(wire.encodeToString(state))
        scope.committed()
    }
}

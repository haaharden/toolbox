package com.self.reader

import com.self.toolbox.pluginapi.*
import kotlinx.serialization.json.*
import java.util.UUID
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import android.util.Xml

private fun JsonObject.value(key: String) = getValue(key).jsonPrimitive.content
private fun ReaderStorage.shelf(): JsonObject {
    val saved = read("shelf") as? String ?: return buildJsonObject {
        put("v", 1); put("device", UUID.randomUUID().toString()); put("font", 19); put("width", 36)
        putJsonObject("books") {}; putJsonObject("revisions") {}; putJsonArray("seen") {}; putJsonArray("cached") {}
    }
    return Json.parseToJsonElement(decode(saved).decodeToString(throwOnInvalidSequence = true)).jsonObject.also {
        require(it.getValue("v").jsonPrimitive.int == 1)
    }
}
private fun JsonObject.removed() = get("removed")?.jsonArray.orEmpty().map { it.jsonPrimitive.content }.toSet()
internal fun ReaderStorage.openShelf(): Any = synchronized(this) {
    deletion.recover(shelf().removed())
    read("shelf")
}
private fun JsonObject.project() = JsonObject(filterKeys { it == "books" || it == "revisions" })
private class Shelf(doc: JsonObject) {
    val books = doc.getValue("books").jsonObject.toMutableMap()
    val revisions = doc.getValue("revisions").jsonObject.toMutableMap()
    fun accept(book: JsonObject, hash: String) {
        val id = book.value("id")
        require(book.getValue("v").jsonPrimitive.int == 1 && id.matches(Regex("[0-9a-f]{64}")))
        require(book.value("kind") in listOf("epub", "txt", "article"))
        for (key in listOf("title", "source", "device")) require(book.getValue(key).jsonPrimitive.isString)
        val position = book.getValue("position")
        if (position != JsonNull) {
            for (k in listOf("spine", "anchor")) require(position.jsonObject.getValue(k).jsonPrimitive.isString)
            for (k in listOf("paragraph", "offset")) require(position.jsonObject.getValue(k).jsonPrimitive.int >= 0)
        }
        val old = books[id]?.jsonObject
        val winner = compareBy<JsonObject>({ it.getValue("stamp").jsonPrimitive.long }, { it.value("device") })
        val cmp = if (old == null) 1 else winner.compare(book, old)
        if (cmp > 0 || (cmp == 0 && hash > revisions.getValue(id).jsonPrimitive.content)) {
            books[id] = book
            revisions[id] = JsonPrimitive(hash)
        }
    }
    fun data() = buildJsonObject { put("books", JsonObject(books)); put("revisions", JsonObject(revisions)) }
}
internal fun ReaderStorage.saveShelf(encoded: String, change: JSONObject?) = synchronized(this) {
    val incoming = Json.parseToJsonElement(decode(encoded).decodeToString()).jsonObject
    val disk = shelf()
    val current = Shelf(disk)
    val updated = Shelf(incoming)
    val before = change?.let { Json.parseToJsonElement(it.toString()).jsonObject.getValue("before").jsonArray.map { v -> v.jsonPrimitive.content }.toSet() }
    check((before ?: incoming.removed()) == disk.removed()) { "书架已更新，请同步后重试" }
    val remove = change?.optString("remove")?.takeIf { it.isNotEmpty() }
    if (remove != null) check(remove in incoming.removed() && remove !in updated.books && remove in current.books &&
        current.revisions.getValue(remove).jsonPrimitive.content == change.getString("revision")) { "书架已更新，请同步后重试" }
    current.books.forEach { (key, book) -> if (key != remove) updated.accept(book.jsonObject, current.revisions.getValue(key).jsonPrimitive.content) }
    val save = { write("shelf", encode(JsonObject(incoming + updated.data()).toString().toByteArray())) }
    if (remove != null) deletion.remove(remove, disk.removed(), save) else save()
}
private class OldLibrary(val connection: JSONObject, val files: CloudFiles) {
    private val network = ReaderNetwork()
    val titles = mutableSetOf<String>()
    fun read(path: String): ByteArray {
        files.checkActive()
        val req = JSONObject().put("connection", connection.getString("connection")).put("url", path)
        if (path.isEmpty()) req.put("method", "PROPFIND").put("headers", JSONObject().put("Depth", "1"))
        val response = network.remote(connection, req)
        files.checkActive()
        check(response.getInt("status") == if (path.isEmpty()) 207 else 200)
        val bytes = decode(response.getString("body"))
        check(path.isEmpty() || cloudHash(bytes) == path.drop(2))
        return bytes
    }
    fun mergeInto(shelf: Shelf) {
        val xml = read("").decodeToString(throwOnInvalidSequence = true)
        require(!xml.contains("<!DOCTYPE", ignoreCase = true))
        val parser = Xml.newPullParser()
        parser.setInput(xml.reader())
        parser.nextTag()
        require(parser.name == "multistatus")
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            if (parser.name == "status") require(parser.nextText().trim().split(' ').getOrNull(1)?.startsWith('2') == true)
            if (parser.eventType != XmlPullParser.START_TAG || parser.name != "href") continue
            val name = android.net.Uri.decode(parser.nextText().substringAfterLast('/'))
            if (name.matches(Regex("r-[0-9a-f]{64}"))) {
                val book = Json.parseToJsonElement(read(name).decodeToString(throwOnInvalidSequence = true)).jsonObject
                shelf.accept(book, name.drop(2))
                titles.add(book.value("id"))
            }
        }
    }
}
internal class ReaderCloud(private val storage: ReaderStorage) : CloudScope {
    private var pending: String? = null
    override fun selectionChanged(paused: Boolean) = synchronized(storage) {
        if (!paused) {
            val c = storage.connection()
            if (c.optString("provider") == "dav" && c.optString("paused") == "pending") {
                c.remove("paused")
                storage.saveConnection(c)
            }
        }
    }
    override val id = "reader"
    override val title = "阅读"
    override val prefix = "ToolboxReader-v1-"
    override fun legacyAuthorized() = storage.connection().optString("provider") == "drive"
    override fun snapshot() = storage.shelf().project()
    override fun describe(data: JsonObject) = "${data.getValue("books").jsonObject.size} 本书与阅读位置"
    override fun reconcile(local: JsonObject, heads: List<JsonObject>, first: Boolean, files: CloudFiles, restore: JsonObject?): JsonObject {
        val shelf = Shelf(local)
        val names = files.names()
        val source = storage.connection()
        val dav = if (source.optString("provider") == "dav" && source.optString("paused") != "done") {
            pending = source.getString("connection")
            storage.saveConnection(source.put("paused", "pending"))
            OldLibrary(source, files).also { it.mergeInto(shelf) }
        } else null
        val disk = storage.shelf()
        val seen = if (first) emptySet() else disk.getValue("seen").jsonArray.map { it.jsonPrimitive.content }.toSet()
        for (name in names) if (name.startsWith("r-") && name !in seen) {
            val book = Json.parseToJsonElement(files.read(name).decodeToString(throwOnInvalidSequence = true)).jsonObject
            shelf.accept(book, name.drop(2))
        }
        if (restore != null) Shelf(restore).books.forEach { (key, entry) ->
            val stamp = maxOf(System.currentTimeMillis(), (shelf.books[key]?.jsonObject?.value("stamp")?.toLong() ?: 0) + 1)
            val next = JsonObject(entry.jsonObject + ("stamp" to JsonPrimitive(stamp)) + ("device" to JsonPrimitive(UUID.randomUUID().toString())))
            shelf.accept(next, cloudHash(next.toString().toByteArray()))
        }
        for (id in disk.removed()) {
            shelf.books.remove(id)
            shelf.revisions.remove(id)
        }
        fun publish(id: String, key: String, bytes: ByteArray) {
            check(id !in storage.shelf().removed()) { "书架已更新，请重试" }
            files.put(key, bytes)
        }
        for ((id, book) in shelf.books) {
            val body = "b-$id"
            if (body !in names) publish(id, body, (storage.read(body) as? String)?.let(::decode) ?: requireNotNull(dav).read(body))
            else if (dav != null && id in dav.titles) files.read(body)
            if ("r-" + shelf.revisions.getValue(id).jsonPrimitive.content !in names) {
                val raw = book.toString().toByteArray()
                val rev = cloudHash(raw)
                publish(id, "r-$rev", raw)
                shelf.revisions[id] = JsonPrimitive(rev)
            }
        }
        return JsonObject(shelf.data() + disk.filterKeys { it == "removed" } + ("seen" to JsonArray(files.names().filter { it.startsWith("r-") }.map(::JsonPrimitive))))
    }
    override fun apply(before: JsonObject, result: JsonObject, checkActive: () -> Unit): JsonObject = synchronized(storage) {
        val current = storage.shelf()
        check(current.project() == before && current.removed() == result.removed())
        val updated = JsonObject(current + result + ("synced" to JsonPrimitive(System.currentTimeMillis())))
        checkActive()
        storage.write("shelf", encode(updated.toString().toByteArray()))
        updated.project()
    }
    override fun committed() {
        synchronized(storage) {
            val expected = pending ?: return
            val c = storage.connection()
            check(c.getString("connection") == expected)
            storage.saveConnection(c.put("paused", "done"))
            pending = null
        }
    }
}

package com.self.reader

import com.self.toolbox.pluginapi.*
import kotlinx.serialization.json.*
import java.util.UUID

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
internal fun ReaderStorage.saveShelf(encoded: String) = synchronized(this) {
    val incoming = Json.parseToJsonElement(decode(encoded).decodeToString()).jsonObject
    val current = Shelf(shelf())
    val updated = Shelf(incoming)
    current.books.forEach { (key, book) -> updated.accept(book.jsonObject, current.revisions.getValue(key).jsonPrimitive.content) }
    write("shelf", encode(JsonObject(incoming + updated.data()).toString().toByteArray()))
}
internal class ReaderCloud(private val storage: ReaderStorage) : CloudScope {
    override val id = "reader"
    override val title = "阅读"
    override val prefix = "ToolboxReader-v1-"
    override fun legacyAuthorized() = storage.connection().optString("provider") == "drive"
    override fun snapshot() = storage.shelf().project()
    override fun describe(data: JsonObject) = "${data.getValue("books").jsonObject.size} 本书与阅读位置"
    override fun reconcile(local: JsonObject, heads: List<JsonObject>, first: Boolean, files: CloudFiles, restore: JsonObject?): JsonObject {
        val shelf = Shelf(local)
        val names = files.names()
        val seen = if (first) emptySet() else storage.shelf().getValue("seen").jsonArray.map { it.jsonPrimitive.content }.toSet()
        for (name in names) if (name.startsWith("r-") && name !in seen) {
            val book = Json.parseToJsonElement(files.read(name).decodeToString(throwOnInvalidSequence = true)).jsonObject
            shelf.accept(book, name.drop(2))
        }
        if (restore != null) Shelf(restore).books.forEach { (key, entry) ->
            val stamp = maxOf(System.currentTimeMillis(), (shelf.books[key]?.jsonObject?.value("stamp")?.toLong() ?: 0) + 1)
            val next = JsonObject(entry.jsonObject + ("stamp" to JsonPrimitive(stamp)) + ("device" to JsonPrimitive(UUID.randomUUID().toString())))
            shelf.accept(next, cloudHash(next.toString().toByteArray()))
        }
        for ((id, book) in shelf.books) {
            val body = "b-$id"
            if (body !in names) files.put(body, decode(requireNotNull(storage.read(body) as? String)))
            if ("r-" + shelf.revisions.getValue(id).jsonPrimitive.content !in names) {
                val raw = book.toString().toByteArray()
                val rev = cloudHash(raw)
                files.put("r-$rev", raw)
                shelf.revisions[id] = JsonPrimitive(rev)
            }
        }
        return JsonObject(shelf.data() + ("seen" to JsonArray(files.names().filter { it.startsWith("r-") }.map(::JsonPrimitive))))
    }
    override fun apply(before: JsonObject, result: JsonObject, checkActive: () -> Unit): JsonObject = synchronized(storage) {
        val current = storage.shelf()
        check(current.project() == before)
        val updated = JsonObject(current + result + ("synced" to JsonPrimitive(System.currentTimeMillis())))
        checkActive()
        storage.write("shelf", encode(updated.toString().toByteArray()))
        updated.project()
    }
}

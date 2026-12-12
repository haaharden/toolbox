package com.self.toolbox

import com.self.toolbox.pluginapi.CloudFiles
import com.self.toolbox.pluginapi.cloudHash
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.util.UUID
import java.util.concurrent.TimeUnit

internal class LoginRequired : Exception()
internal class CloudCorruption : Exception()
internal fun verify(value: Boolean) { if (!value) throw CloudCorruption() }
internal fun json(bytes: ByteArray) = Json.parseToJsonElement(bytes.decodeToString(throwOnInvalidSequence = true)).jsonObject
internal fun JsonObject.str(key: String) = getValue(key).jsonPrimitive.content
@Serializable internal data class DriveIndex(var cursor: String? = null, val pins: MutableMap<String,String> = mutableMapOf(), val files: MutableMap<String, String> = mutableMapOf())

internal class Drive(
    private val token: String,
    private val http: OkHttpClient,
    private val guard: () -> Unit,
) {
    private var identified = false
    private lateinit var identity: String
    private val valid = Regex("[br]-[0-9a-f]{64}")
    private val validId = Regex("[A-Za-z0-9_-]+")
    fun identify(expected: String? = null): String {
        val id = json(send("drive/v3/about", mapOf("fields" to "user(permissionId)"))).getValue("user").jsonObject.str("permissionId")
        val owner = cloudHash(id.toByteArray())
        if (id.isBlank() || (expected != null && expected != owner)) throw LoginRequired()
        identity = owner
        identified = true
        return owner
    }
    private fun send(path: String, params: Map<String, String> = emptyMap(), body: okhttp3.RequestBody? = null, etag: String? = null, capture: ((String?) -> Unit)? = null): ByteArray {
        val url = (if (path.startsWith("sheets/")) "https://sheets.googleapis.com/" + path.removePrefix("sheets/") else "https://www.googleapis.com/$path").toHttpUrl().newBuilder().apply {
            params.forEach { (k, v) -> addQueryParameter(k, v) }
        }.build()
        val request = Request.Builder().url(url).header("Authorization", "Bearer $token").apply { if (etag != null) { header("If-Match",etag); patch(requireNotNull(body)) } else if (body != null) post(body) }.build()
        for (n in 0..2) {
            guard()
            http.newCall(request).execute().use { response ->
                guard()
                capture?.invoke(response.header("ETag"))
                if (response.isSuccessful) return requireNotNull(response.body).bytes().also { guard() }
                if (response.code == 401) throw LoginRequired()
                if (body != null || n == 2 || (response.code != 429 && response.code < 500)) error("Drive ${response.code}")
                Thread.sleep((response.header("Retry-After")?.toLongOrNull()?.times(1000) ?: (500L shl n)).coerceIn(500, 30000))
            }
        }
        error("Drive")
    }
    private val fields = "id,name,mimeType,parents,ownedByMe,shared,trashed,capabilities(canEdit),appProperties,sha256Checksum"
    private fun JsonObject.property(key: String) = get("appProperties")?.jsonObject?.get(key)?.jsonPrimitive?.content
    private fun checkPrivate(file: JsonObject, parent: String) {
        verify(file.str("id").matches(validId) && file.getValue("parents").jsonArray.single().jsonPrimitive.content == parent &&
            file.str("shared") == "false" && file.str("ownedByMe") == "true" && file.str("trashed") == "false" &&
            file.getValue("capabilities").jsonObject.str("canEdit") == "true")
    }
    private fun listFiles(q: String, space: String = "drive"): List<JsonObject> = buildList {
        var page: String? = null
        val seen = mutableSetOf<String>()
        do {
            val params = mutableMapOf("spaces" to space, "pageSize" to "1000", "q" to q,
                "fields" to "incompleteSearch,nextPageToken,files($fields)")
            page?.let { verify(seen.add(it)); params["pageToken"] = it }
            val data = json(send("drive/v3/files",params))
            verify(data["incompleteSearch"]?.jsonPrimitive?.boolean != true)
            data.getValue("files").jsonArray.forEach { add(it.jsonObject) }
            page = data["nextPageToken"]?.jsonPrimitive?.content
        } while (!page.isNullOrEmpty())
    }
    private fun upload(meta: JsonObject, bytes: ByteArray, suffix: String = "", etag: String? = null): String {
        val boundary = UUID.randomUUID().toString()
        val before = "--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$meta\r\n--$boundary\r\nContent-Type: application/octet-stream\r\n\r\n"
        val payload = before.toByteArray() + bytes + "\r\n--$boundary--\r\n".toByteArray()
        return json(send("upload/drive/v3/files$suffix", mapOf("uploadType" to "multipart", "fields" to "id"),
            payload.toRequestBody("multipart/related; boundary=$boundary".toMediaType()),etag)).str("id").also { verify(it.matches(validId)) }
    }
    private fun resolve(index: DriveIndex, parent: String, key: String, name: String, mime: String, bytes: ByteArray? = null): JsonObject {
        verify(identified && parent.matches(validId) && key.matches(Regex("[a-zA-Z0-9._-]+")) && !name.contains("'"))
        val query = "trashed = false and (appProperties has { key='tb' and value='$key' } or ('$parent' in parents and name = '$name'))"
        var matches = listFiles(query)
        var expected = index.pins[key]
        if (expected == null && matches.isEmpty()) {
            val meta = buildJsonObject {
                put("name",name); put("mimeType",mime); putJsonArray("parents") { add(parent) }
                putJsonObject("appProperties") { put("tb",key); if (bytes != null) put("digest",cloudHash(bytes)) }
            }
            expected = if (bytes != null) upload(meta,bytes) else json(send("drive/v3/files",mapOf("fields" to "id"),
                meta.toString().toRequestBody("application/json".toMediaType()))).str("id")
            matches = listFiles(query)
        }
        val file = matches.single()
        checkPrivate(file,parent)
        verify((expected == null || expected == file.str("id")) && file.property("tb") == key && file.str("mimeType") == mime)
        index.pins[key] = file.str("id")
        return file
    }
    fun directory(index: DriveIndex, vararg parts: String): String {
        var parent = json(send("drive/v3/files/root",mapOf("fields" to "id"))).str("id")
        var key = "v2"
        for (name in listOf("Toolbox") + parts) {
            key += "." + cloudHash(name.toByteArray()).take(12)
            parent = resolve(index,parent,key,name,"application/vnd.google-apps.folder").str("id")
        }
        return parent
    }
    fun detail(index: DriveIndex, path: List<String>, key: String, title: String, content: String) {
        val parent = directory(index,*path.toTypedArray())
        val bytes = content.toByteArray()
        val digest = cloudHash(bytes)
        val file = resolve(index,parent,key,title,"text/plain",bytes)
        val id = file.str("id")
        verify(file.str("sha256Checksum") == file.property("digest"))
        if (file.str("sha256Checksum") != digest) {
            var tag: String? = null
            val current = json(send("drive/v3/files/$id",mapOf("fields" to fields),capture = { tag = it }))
            checkPrivate(current,parent)
            verify(current.str("sha256Checksum") == file.str("sha256Checksum"))
            upload(buildJsonObject { putJsonObject("appProperties") { put("tb",key); put("digest",digest) } },bytes,"/$id",requireNotNull(tag))
            verify(cloudHash(download(id)) == digest)
        }
    }
    fun sheet(index: DriveIndex, key: String, name: String) = resolve(index,directory(index,"交接"),key,name,"application/vnd.google-apps.spreadsheet").str("id")
    fun rows(id: String): JsonArray {
        verify(id.matches(validId))
        return json(send("sheets/v4/spreadsheets/$id/values/A1:Z10001",mapOf("valueRenderOption" to "FORMULA")))["values"]?.jsonArray ?: JsonArray(emptyList())
    }
    fun append(id: String, row: JsonArray) {
        verify(id.matches(validId))
        val body = buildJsonObject { putJsonArray("values") { add(row) } }
        send("sheets/v4/spreadsheets/$id/values/A:Z:append",mapOf("valueInputOption" to "RAW","insertDataOption" to "INSERT_ROWS"),
            body.toString().toRequestBody("application/json".toMediaType()))
    }
    private fun download(id: String): ByteArray {
        verify(id.matches(validId))
        return send("drive/v3/files/$id",mapOf("alt" to "media"))
    }
    fun collection(prefix: String, index: DriveIndex, hidden: Boolean = false): CloudFiles {
        verify(identified && prefix.matches(Regex("[A-Za-z0-9-]+-")))
        val parent = if (hidden) "appDataFolder" else directory(index,"_系统")
        val bodies = when {
            hidden -> parent
            prefix == "ToolboxReader-v1-" -> directory(index,"阅读","正文")
            prefix == "Toolbox-v1-meals-" -> directory(index,"饮食","照片")
            else -> parent
        }
        fun add(f: JsonObject) {
            val key = if (hidden) f.str("name") else f.property("tb") ?: return
            if (!key.startsWith(prefix)) return
            if (!hidden) checkPrivate(f,if (key.startsWith(prefix+"b-")) bodies else parent)
            val name = key.removePrefix(prefix)
            verify(name.matches(valid) && f.str("id").matches(validId))
            f["sha256Checksum"]?.let { verify(it.jsonPrimitive.content == name.drop(2)) }
            index.files[f.str("id")] = name
        }
        var page = index.cursor
        if (page == null || hidden) {
            index.files.clear()
            if (!hidden) index.cursor = json(send("drive/v3/changes/startPageToken")).str("startPageToken")
            val files = if (hidden) listFiles("trashed = false and name contains '$prefix'","appDataFolder")
                else setOf(parent,bodies).flatMap { listFiles("trashed = false and '$it' in parents") }
            files.forEach(::add)
        } else {
            val seen = mutableSetOf<String>()
            do {
                val token = requireNotNull(page)
                verify(seen.add(token))
                val result = json(send("drive/v3/changes",mapOf("spaces" to "drive","pageToken" to token,
                    "fields" to "nextPageToken,newStartPageToken,changes(removed,fileId,file($fields))")))
                for (entry in result.getValue("changes").jsonArray) {
                    val change = entry.jsonObject
                    val removed = change["removed"]?.jsonPrimitive?.boolean == true
                    index.files[change.str("fileId")]?.let { verify(!removed && change.getValue("file").jsonObject.property("tb") == prefix + it) }
                    if (!removed) add(change.getValue("file").jsonObject)
                }
                index.cursor = result["newStartPageToken"]?.jsonPrimitive?.content
                page = result["nextPageToken"]?.jsonPrimitive?.content
            } while (!page.isNullOrEmpty())
        }
        verify(hidden || !index.cursor.isNullOrBlank())
        return object : CloudFiles {
            override val handoff = if (hidden) null else object : com.self.toolbox.pluginapi.Handoff {
                override val owner = identity
                override fun sheet(key: String, name: String) = this@Drive.sheet(index,key,name)
                override fun readRows(id: String) = rows(id)
                override fun append(id: String, row: JsonArray) = this@Drive.append(id,row)
                override fun photoLink(hash: String): String {
                    verify(prefix == "Toolbox-v1-meals-")
                    val id = index.files.entries.first { it.value == "b-$hash" }.key
                    verify(id.matches(validId))
                    val file = json(send("drive/v3/files/$id",mapOf("fields" to fields)))
                    checkPrivate(file,bodies)
                    verify(file.str("sha256Checksum") == hash && file.str("mimeType") == "image/jpeg")
                    return "https://drive.google.com/file/d/$id/view"
                }
            }
            override fun checkActive() = guard()
            override fun names() = index.files.values.toSortedSet()
            override fun read(name: String): ByteArray {
                verify(name.matches(valid))
                for ((id, file) in index.files) if (name == file) {
                    val bytes = download(id)
                    if (cloudHash(bytes) == name.drop(2)) return bytes
                }
                throw CloudCorruption()
            }
            override fun put(name: String, bytes: ByteArray) {
                verify(!hidden && name.matches(valid) && cloudHash(bytes) == name.drop(2))
                if (name in index.files.values) return
                val meta = buildJsonObject {
                    val body = name.startsWith("b-") && bodies != parent
                    val jpeg = prefix == "Toolbox-v1-meals-"
                    val epub = bytes.size > 1 && bytes[0].toInt() == 80 && bytes[1].toInt() == 75
                    if (body) {
                        put("mimeType", if (jpeg) "image/jpeg" else if (epub) "application/epub+zip" else "text/plain")
                        put("name",(if (jpeg) "餐照 " else "正文 ") + name.substring(2,14) + if (jpeg) ".jpg" else if (epub) ".epub" else ".txt")
                    } else put("name",prefix + name)
                    putJsonArray("parents") { add(if (body) bodies else parent) }
                    putJsonObject("appProperties") { put("tb",prefix+name) }
                }
                index.files[upload(meta,bytes)] = name
                read(name)
            }
        }
    }
    companion object {
        fun client() = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .callTimeout(65, TimeUnit.SECONDS).build()
    }
}

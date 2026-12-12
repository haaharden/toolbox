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
@Serializable internal data class DriveIndex(var cursor: String? = null, val files: MutableMap<String, String> = mutableMapOf())

internal class Drive(
    private val token: String,
    private val http: OkHttpClient,
    private val guard: () -> Unit,
) {
    private var identified = false
    private val valid = Regex("[br]-[0-9a-f]{64}")
    private val validId = Regex("[A-Za-z0-9_-]+")
    fun identify(expected: String? = null): String {
        val id = json(send("drive/v3/about", mapOf("fields" to "user(permissionId)"))).getValue("user").jsonObject.str("permissionId")
        val owner = cloudHash(id.toByteArray())
        if (id.isBlank() || (expected != null && expected != owner)) throw LoginRequired()
        identified = true
        return owner
    }
    private fun send(path: String, params: Map<String, String> = emptyMap(), body: okhttp3.RequestBody? = null): ByteArray {
        val url = "https://www.googleapis.com/$path".toHttpUrl().newBuilder().apply {
            params.forEach { (k, v) -> addQueryParameter(k, v) }
        }.build()
        val request = Request.Builder().url(url).header("Authorization", "Bearer $token").apply { if (body != null) post(body) }.build()
        for (n in 0..2) {
            guard()
            http.newCall(request).execute().use { response ->
                guard()
                if (response.isSuccessful) return requireNotNull(response.body).bytes().also { guard() }
                if (response.code == 401) throw LoginRequired()
                if (n == 2 || (response.code != 429 && response.code < 500)) error("Drive ${response.code}")
                Thread.sleep((response.header("Retry-After")?.toLongOrNull()?.times(1000) ?: (500L shl n)).coerceIn(500, 30000))
            }
        }
        error("Drive")
    }
    fun collection(prefix: String, index: DriveIndex): CloudFiles {
        verify(identified && prefix.matches(Regex("[A-Za-z0-9-]+-")))
        val full = index.cursor == null
        var page = index.cursor
        if (full) {
            index.files.clear()
            index.cursor = json(send("drive/v3/changes/startPageToken")).str("startPageToken")
        }
        fun add(f: JsonObject) {
            val filename = f.str("name")
            if (!filename.startsWith(prefix)) return
            val name = filename.removePrefix(prefix)
            verify(name.matches(valid) && f.str("id").matches(validId))
            index.files[f.str("id")] = name
        }
        val visited = mutableSetOf<String>()
        do {
            val params = mutableMapOf("spaces" to "appDataFolder", "pageSize" to "1000")
            page?.let { verify(visited.add(it)); params["pageToken"] = it }
            if (full) {
                params["q"] = "trashed = false and name contains '$prefix'"
                params["fields"] = "incompleteSearch,nextPageToken,files(id,name)"
            } else params["fields"] = "nextPageToken,newStartPageToken,changes(removed,fileId,file(id,name,trashed))"
            val result = json(send(if (full) "drive/v3/files" else "drive/v3/changes", params))
            verify(result["incompleteSearch"]?.jsonPrimitive?.boolean != true)
            if (full) result.getValue("files").jsonArray.forEach { add(it.jsonObject) }
            else {
                result.getValue("changes").jsonArray.forEach { element ->
                    val c = element.jsonObject
                    index.files.remove(c.str("fileId"))
                    if (c["removed"]?.jsonPrimitive?.boolean != true) {
                        val f = c.getValue("file").jsonObject
                        if (f["trashed"]?.jsonPrimitive?.boolean != true) add(f)
                    }
                }
                index.cursor = result["newStartPageToken"]?.jsonPrimitive?.content
            }
            page = result["nextPageToken"]?.jsonPrimitive?.content
        } while (!page.isNullOrEmpty())
        verify(!index.cursor.isNullOrBlank())
        return object : CloudFiles {
            override fun checkActive() = guard()
            override fun names() = index.files.values.toSortedSet()
            override fun read(name: String): ByteArray {
                verify(name.matches(valid))
                for ((id, file) in index.files) if (name == file) {
                    verify(id.matches(validId))
                    val bytes = send("drive/v3/files/$id", mapOf("alt" to "media"))
                    if (cloudHash(bytes) == name.drop(2)) return bytes
                }
                throw CloudCorruption()
            }
            override fun put(name: String, bytes: ByteArray) {
                verify(name.matches(valid) && cloudHash(bytes) == name.drop(2))
                if (name in index.files.values) return
                val boundary = UUID.randomUUID().toString()
                val meta = buildJsonObject { put("name", prefix + name); putJsonArray("parents") { add("appDataFolder") } }
                val before = "--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$meta\r\n--$boundary\r\nContent-Type: application/octet-stream\r\n\r\n"
                val payload = before.toByteArray() + bytes + "\r\n--$boundary--\r\n".toByteArray()
                val result = send("upload/drive/v3/files", mapOf("uploadType" to "multipart", "fields" to "id"),
                    payload.toRequestBody("multipart/related; boundary=$boundary".toMediaType()))
                index.files[json(result).str("id")] = name
                read(name)
            }
        }
    }
    companion object {
        fun client() = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .callTimeout(65, TimeUnit.SECONDS).build()
    }
}

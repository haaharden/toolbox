package com.self.reader

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.AtomicFile
import com.self.toolbox.pluginapi.PluginStorageSandbox
import okhttp3.Credentials
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val LIMIT = 25 * 1024 * 1024
internal fun encode(data: ByteArray): String = Base64.encodeToString(data, Base64.NO_WRAP)
private fun decode(value: String): ByteArray = Base64.decode(value, Base64.DEFAULT)
internal class ReaderStorage(private val space: PluginStorageSandbox) {
    private val prefs = space.preferences("reader-connection-v1")
    private fun secretKey(): SecretKey {
        val alias = "toolbox.reader.connection.v1"
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return store.getKey(alias, null) as? SecretKey ?: KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }
    @Synchronized fun connection(): JSONObject {
        val data = prefs.getString("encrypted", null) ?: return JSONObject().put("provider", "local")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val parts = data.split('.')
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, decode(parts[0])))
        return JSONObject(String(cipher.doFinal(decode(parts[1])), Charsets.UTF_8))
    }
    @Synchronized fun saveConnection(value: JSONObject) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val encrypted = cipher.doFinal(value.toString().toByteArray())
        check(prefs.edit().putString("encrypted", encode(cipher.iv) + "." + encode(encrypted)).commit()) { "保存凭据失败" }
    }
    private fun file(key: String): AtomicFile {
        require(key == "shelf" || key.matches(Regex("[bm]-[0-9a-f]{64}"))) { "无效的书库文件" }
        return AtomicFile(File(space.filesDir, key))
    }
    @Synchronized fun read(key: String): Any = try { encode(file(key).readFully()) } catch (_: java.io.FileNotFoundException) { JSONObject.NULL }
    @Synchronized fun write(key: String, data: String) {
        require(data.length <= LIMIT * 4L / 3 + 4) { "文件过大" }
        val file = file(key); val output = file.startWrite()
        try { output.write(decode(data)); file.finishWrite(output) } catch (e: Exception) { file.failWrite(output); throw e }
    }
}
internal class ReaderNetwork {
    private val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).callTimeout(30, TimeUnit.SECONDS).build()
    private fun publicAddress(a: InetAddress): Boolean {
        if (a.isAnyLocalAddress || a.isLoopbackAddress || a.isLinkLocalAddress || a.isSiteLocalAddress || a.isMulticastAddress) return false
        val bytes = a.address.map { it.toInt() and 255 }
        return if (bytes.size == 16) bytes[0] in 32..63 else bytes[0] !in listOf(0,127) && bytes[0] < 224 && !(bytes[0] == 100 && bytes[1] in 64..127)
    }
    private val publicClient = client.newBuilder().dns(object : Dns {
        override fun lookup(hostname: String): List<InetAddress> = Dns.SYSTEM.lookup(hostname).also {
            require(it.isNotEmpty() && it.all(::publicAddress)) { "请使用公开文章地址" }
        }
    }).build()
    fun article(address: String): JSONObject {
        var url = address.toHttpUrl()
        repeat(6) {
            require(url.username.isEmpty() && url.password.isEmpty()) { "链接不能含凭据" }
            // OkHttp skips DNS lookup for numeric IP literals.
            if (url.host.contains(':') || url.host.matches(Regex("[0-9.]+"))) require(publicAddress(InetAddress.getByName(url.host))) { "请使用公开文章地址" }
            val result = call(publicClient, Request.Builder().url(url).header("User-Agent", "Mozilla/5.0 (Toolbox Reader)").build())
            if (result.getInt("status") !in listOf(301,302,303,307,308) || !result.has("location")) return result
            url = requireNotNull(url.resolve(result.getString("location")))
        }
        error("文章重定向过多")
    }
    fun remote(c: JSONObject, r: JSONObject, token: String?): JSONObject {
        require(c.optString("connection") == r.optString("connection")) { "同步源已变更，请重试" }
        val path = r.getString("url"); val method = r.optString("method", "GET")
        val builder = Request.Builder()
        when (c.getString("provider")) {
            "dav" -> {
                val directory = c.getString("endpoint").trimEnd('/') + "/ToolboxReader-v1/"
                val staged = path.matches(Regex("t-[a-f0-9]{64}-[a-f0-9-]{36}"))
                require(path.isEmpty() || staged || path.matches(Regex("[br]-[a-f0-9]{64}")))
                require(method in listOf("GET","PROPFIND","MKCOL","PUT","MOVE","DELETE"))
                if (method in listOf("PUT","MOVE","DELETE")) require(staged)
                if (method == "MOVE") {
                    val dest = r.getJSONObject("headers").getString("Destination")
                    require(dest.matches(Regex("[br]-[a-f0-9]{64}")))
                    builder.header("Destination",directory+dest)
                }
                builder.url(directory + path)
                builder.header("Authorization", Credentials.basic(c.optString("username"), c.optString("password"), Charsets.UTF_8))
            }
            "drive" -> {
                require(path.matches(Regex("(?:drive/v3/files(?:/[\\w-]+)?|upload/drive/v3/files)\\?[^#]*")) && method in listOf("GET","POST"))
                builder.url("https://www.googleapis.com/$path").header("Authorization", "Bearer " + requireNotNull(token))
            }
            else -> error("请先设置同步源")
        }
        val headers = r.optJSONObject("headers") ?: JSONObject()
        for (name in listOf("Depth","Overwrite","Content-Type")) if (headers.has(name)) builder.header(name,headers.getString(name))
        val body = if (r.has("body")) decode(r.getString("body")).toRequestBody(headers.optString("Content-Type").toMediaTypeOrNull()) else null
        return call(client, builder.method(method,body).build())
    }
    private fun call(client: OkHttpClient, req: Request): JSONObject = client.newCall(req).execute().use { response ->
        val bytes = ByteArrayOutputStream()
        response.body?.byteStream()?.use { input -> val buf = ByteArray(16384); while (true) { val count = input.read(buf); if (count < 0) break; require(bytes.size() + count <= LIMIT) { "文件过大" }; bytes.write(buf,0,count) } }
        JSONObject().put("status",response.code).put("type",response.header("Content-Type") ?: "").put("url",req.url.toString()).put("body",encode(bytes.toByteArray())).put("location",response.header("Location"))
    }
}

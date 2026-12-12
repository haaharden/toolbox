package com.self.toolbox.pluginapi

import kotlinx.serialization.json.JsonObject
import java.security.MessageDigest

enum class ImportMode { AUTO, INCLUDE, LOCAL, DONE }
class MigrationIssue(val hint: String) : Exception()

interface CloudFiles {
    val importMode: ImportMode get() = ImportMode.AUTO
    fun names(): Set<String>
    fun read(name: String): ByteArray
    fun put(name: String, bytes: ByteArray)
    fun checkActive()
}

/** Only portable projections cross this boundary. Implementations run on Dispatchers.IO. */
interface CloudScope {
    val id: String
    val title: String
    val prefix: String? get() = null
    val optionalImport: Boolean get() = false
    fun selectionChanged(paused: Boolean) {}
    fun committed() {}
    fun legacyAuthorized(): Boolean = false
    fun snapshot(): JsonObject
    fun describe(data: JsonObject): String
    fun reconcile(local: JsonObject, heads: List<JsonObject>, first: Boolean, files: CloudFiles, restore: JsonObject?): JsonObject
    fun apply(before: JsonObject, result: JsonObject, checkActive: () -> Unit): JsonObject
}

interface CloudOwner { val cloud: CloudAccess }
interface CloudAccess {
    fun owns(scope: String): Boolean
    fun active(scope: String): Boolean
    fun edited()
    suspend fun sync()
    suspend fun syncReader()
    suspend fun book(key: String): ByteArray
}

fun cloudHash(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes)
    .joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }

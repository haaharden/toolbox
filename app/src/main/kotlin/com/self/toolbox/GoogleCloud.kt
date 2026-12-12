package com.self.toolbox

import android.accounts.Account
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import androidx.activity.result.IntentSenderRequest
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import com.self.toolbox.pluginapi.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { if (cont.isActive) cont.resume(it) }
    addOnFailureListener { if (cont.isActive) cont.resumeWithException(it) }
    addOnCanceledListener { if (cont.isActive) cont.resumeWithException(LoginRequired()) }
}
@Serializable private data class Selection(
    val account: String? = null, val connected: Boolean = false, val legacy: Boolean = false,
    val enabled: Set<String> = emptySet(), val owned: Set<String> = emptySet(),
    val switching: Boolean = false, val hint: String? = null,
)
internal data class CloudRow(val id: String, val title: String, val enabled: Boolean,
    val success: Long = 0L, val history: List<Version> = emptyList(), val error: String? = null)
internal data class CloudState(val connected: Boolean = false, val legacy: Boolean = false,
    val pending: Boolean = false, val busy: String? = null, val error: String? = null,
    val review: Boolean = false, val switching: Boolean = false, val rows: List<CloudRow> = emptyList())

internal class GoogleCloud(private val app: ToolboxApplication) : CloudAccess {
    private val root = File(app.noBackupFilesDir, "drive")
    private val prefs = File(root, "settings.json")
    private val initial = runCatching { if (prefs.exists()) wire.decodeFromString<Selection>(prefs.readText()) else Selection() }
    @Volatile private var selection = initial.getOrDefault(Selection())
    private val worker = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val http = Drive.client()
    private val client by lazy { Identity.getAuthorizationClient(app) }
    @Volatile private var selected: Account? = null
    private var debounce: Job? = null
    private var loginJob: Job? = null
    @Volatile private var generation = 0L
    @Volatile private var expired = false
    val state = MutableStateFlow(CloudState())
    var result: CompletableDeferred<Intent?>? = null
    private fun adapters() = app.enabledPlugins().flatMap { it.cloudScopes(app, app.storageFor(it.id)) }
    private fun save(next: Selection) {
        prefs.atomic(wire.encodeToString(next))
        selection = next
    }
    private fun replica(scope: CloudScope): Replica {
        val account = requireNotNull(selection.account)
        verify(account.matches(Regex("[0-9a-f]{64}")) && scope.id.matches(Regex("[a-z]+")))
        return Replica(File(root, account), scope)
    }
    private fun refresh() {
        val rows = adapters().map { a ->
            val status = runCatching { if (selection.account != null && active(a.id)) replica(a).status() else 0L to emptyList() }
            val (time, history) = status.getOrDefault(0L to emptyList())
            CloudRow(a.id, a.title, active(a.id), time, history, if (status.isFailure) "同步记录损坏，已保留本机内容" else null)
        }
        state.value = CloudState(selection.connected, selection.legacy, switching = selection.switching, rows = rows)
    }
    fun start() {
        worker.launch {
            runCatching {
                mutex.withLock {
                    initial.getOrThrow()
                    if (!prefs.exists()) {
                        val previous = adapters().filter { it.legacyAuthorized() }.map { it.id }.toSet()
                        if (previous.isNotEmpty()) save(Selection(connected = true, legacy = true, enabled = previous, owned = previous))
                    }
                    refresh()
                }
                sync()
            }.onFailure { state.update { it.copy(error = "读取同步设置失败，已暂停") } }
        }
        app.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { schedule(1500) }
        })
    }
    override fun owns(scope: String) = scope in selection.owned
    override fun active(scope: String) = selection.connected && scope in selection.enabled
    override fun edited() {
        if (!selection.connected || selection.enabled.isEmpty()) return
        state.update { it.copy(pending = true) }
        schedule(2500)
    }
    @Synchronized fun schedule(ms: Long = 0) {
        debounce?.cancel()
        debounce = worker.launch { delay(ms); worker.launch { sync() } }
    }
    private fun invalidate() {
        generation++
        http.dispatcher.cancelAll()
        debounce?.cancel()
    }
    fun pluginsChanged() {
        invalidate()
        worker.launch { mutex.withLock { refresh() }; sync() }
    }
    private suspend fun token(prompt: ((IntentSenderRequest) -> Unit)? = null, account: Account? = selected): String {
        val request = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope("https://www.googleapis.com/auth/drive.appdata")))
        if (account != null) request.setAccount(account)
        var auth = client.authorize(request.build()).awaitResult()
        if (auth.hasResolution()) {
            if (prompt == null) throw LoginRequired()
            val reply = CompletableDeferred<Intent?>()
            result = reply
            try {
                withContext(Dispatchers.Main) { prompt(IntentSenderRequest.Builder(requireNotNull(auth.pendingIntent).intentSender).build()) }
                auth = client.getAuthorizationResultFromIntent(reply.await() ?: throw LoginRequired())
            } finally { result = null }
        }
        return auth.accessToken ?: throw LoginRequired()
    }
    private fun drive(access: String, version: Long) = Drive(access, http) {
        if (generation != version) throw CancellationException()
    }
    fun login(name: String?, prompt: (IntentSenderRequest) -> Unit) {
        invalidate()
        val version = generation
        loginJob = worker.launch {
            mutex.withLock {
                state.update { it.copy(busy = "正在登录", error = null) }
                try {
                    val account = name?.let { Account(it, "com.google") }
                    val owner = drive(token(prompt, account), version).identify()
                    ensureActive()
                    if (generation != version) return@withLock
                    val switching = selection.switching || (selection.account != null && selection.account != owner)
                    val hint = account?.let(AccountHint::seal)
                    if (generation != version) throw CancellationException()
                    save(Selection(owner, true, owned = selection.owned, switching = switching, hint = hint))
                    selected = account
                    expired = false
                    refresh()
                    state.update { it.copy(review = true, switching = switching) }
                } catch (_: Exception) { state.update { it.copy(busy = null, error = "未完成登录，可重新连接") } }
            }
        }
    }
    fun cancel() { loginJob?.cancel(); invalidate() }
    fun choose(enabled: Set<String>?, disconnect: Boolean = false) {
        invalidate()
        val version = generation
        worker.launch {
            try { mutex.withLock {
                if (version != generation) return@launch
                val next = selection
                if (disconnect) {
                    save(next.copy(connected = false, legacy = false, enabled = emptySet(), hint = null))
                    selected = null
                } else if (enabled != null && next.connected) {
                    require(adapters().map { it.id }.containsAll(enabled))
                    save(next.copy(enabled = enabled, owned = next.owned + enabled, legacy = false, switching = false))
                }
                refresh()
            } } catch (_: Exception) {
                state.update { it.copy(error = "设置未保存，请重试") }
                return@launch
            }
            sync()
        }
    }
    private suspend fun session(version: Long): Drive {
        val hint = selection.hint
        val chosen = selected ?: hint?.let { runCatching { AccountHint.open(it) }.getOrElse { throw LoginRequired() } }
        val d = drive(token(account = chosen), version)
        val account = d.identify(selection.account)
        if (generation != version) throw CancellationException()
        if (selection.account == null) save(selection.copy(account = account))
        return d
    }
    override suspend fun book(key: String): ByteArray = withContext(Dispatchers.IO) {
        require(active("reader") && key.matches(Regex("b-[0-9a-f]{64}")))
        val scope = adapters().first { it.id == "reader" }
        session(generation).collection(scope.namespace, DriveIndex()).read(key)
    }
    override suspend fun sync() = run(null, null)
    fun retry(id: String? = null, restore: String? = null) { worker.launch { run(id, restore) } }
    private suspend fun run(only: String?, restore: String?): Unit = withContext(Dispatchers.IO) {
        val version = generation
        if (expired || selection.enabled.isEmpty()) return@withContext
        mutex.withLock {
            if (version != generation || expired || !selection.connected) return@withLock
            state.update { it.copy(busy = "正在连接", pending = false, error = null) }
            try {
                val drive = session(version)
                for (a in adapters()) {
                    if (!active(a.id) || (only != null && only != a.id)) continue
                    state.update { it.copy(busy = "正在同步${a.title}") }
                    val store = replica(a)
                    val error = try {
                        store.run(drive, restore)
                        null
                    } catch (e: Exception) {
                        if (e is LoginRequired || e is CancellationException) throw e
                        if (e is CloudCorruption) "文件校验失败，已保留原数据" else "同步未完成，请检查网络、旧来源和附件后重试"
                    }
                    if (generation != version) return@withLock
                    val (success, history) = runCatching { store.status() }.getOrDefault(0L to emptyList())
                    state.update { s -> s.copy(pending = s.pending || error != null, rows = s.rows.map {
                        if (it.id == a.id) it.copy(success = success, history = history, error = error) else it
                    }) }
                }
            } catch (e: Exception) {
                if (version == generation) {
                    expired = e is LoginRequired
                    state.update { it.copy(pending = true, error = if (expired) "授权失效或账号有变，请重新连接原账号" else "连接失败，联网后重试") }
                }
            } finally {
                state.update { s -> s.copy(busy = null, pending = s.pending || s.rows.any { it.enabled && it.error != null }) }
                if (!expired && version == generation && state.value.pending) schedule(30000)
            }
        }
    }
}

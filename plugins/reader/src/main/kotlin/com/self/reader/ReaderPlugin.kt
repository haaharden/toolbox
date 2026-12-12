package com.self.reader

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.view.WindowCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import com.self.toolbox.pluginapi.*
import kotlinx.coroutines.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayInputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val ORIGIN = "https://reader.toolbox.invalid/"
private const val DRIVE = "https://www.googleapis.com/auth/drive.appdata"
private suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { if(cont.isActive) cont.resume(it) }; addOnFailureListener { if(cont.isActive) cont.resumeWithException(it) }; addOnCanceledListener { cont.cancel() }
}
private class GoogleAuthorization(private val activity: ComponentActivity) {
    private val client = Identity.getAuthorizationClient(activity)
    var launch: ((IntentSenderRequest) -> Unit)? = null
    private var result: CompletableDeferred<Intent?>? = null
    private var cached: String? = null
    private var expires = 0L
    fun complete(intent: Intent?) { result?.complete(intent) }
    fun forget() { cached = null }
    suspend fun token(): String = withContext(Dispatchers.Main) {
        cached?.takeIf { System.currentTimeMillis() < expires }?.let { return@withContext it }
        val request = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(DRIVE))).build()
        var auth = client.authorize(request).awaitResult()
        if (auth.hasResolution()) {
            val pending = requireNotNull(auth.pendingIntent) { "Google 登录暂时不可用" }
            val reply = CompletableDeferred<Intent?>(); result = reply
            try {
                requireNotNull(launch)(IntentSenderRequest.Builder(pending.intentSender).build())
                val intent = reply.await() ?: error("已取消 Google 登录，可重新授权")
                auth = client.getAuthorizationResultFromIntent(intent)
            } finally { result = null }
        }
        val token = requireNotNull(auth.accessToken) { "未取得 Google Drive 访问权限" }
        cached = token; expires = System.currentTimeMillis() + 45 * 60_000L; token
    }
}
private class ReaderBridge(private val storage: ReaderStorage, private val auth: GoogleAuthorization,
    private val scope: CoroutineScope, private val view: WebView,
    private val switchPlugin: () -> Unit, private val setBackEnabled: (Boolean) -> Unit,
    private val setPaper: (String) -> Unit) {
    private val network = ReaderNetwork()
    @JavascriptInterface fun call(id: Int, method: String, payload: String) {
        scope.launch {
            // Apply navigation state in delivery order, even while a book is being decoded.
            val result = runCatching {
                when (method) {
                    "backEnabled" -> setBackEnabled(payload == "true").let { JSONObject.NULL }
                    "paper" -> setPaper(JSONTokener(payload).nextValue() as String).let { JSONObject.NULL }
                    else -> withContext(Dispatchers.IO) { handle(method, JSONTokener(payload).nextValue()) }
                }
            }
            val value = result.getOrNull() ?: result.exceptionOrNull()?.localizedMessage ?: "操作失败，请重试"
            val json = jsonValue(value)
            // Split large offline books before crossing the WebView process boundary.
            if (json.length < 100_000) view.evaluateJavascript("window.readerResult($id,${result.isSuccess},$json)", null)
            else {
                view.evaluateJavascript("window.readerChunks$id=[]",null)
                json.chunked(64000).forEach { chunk -> view.evaluateJavascript("window.readerChunks$id.push(${JSONObject.quote(chunk)})",null) }
                view.evaluateJavascript("window.readerResult($id,${result.isSuccess},JSON.parse(window.readerChunks$id.join('')));delete window.readerChunks$id",null)
            }
        }
    }
    private suspend fun handle(method: String, value: Any): Any {
        val p = value as? JSONObject ?: JSONObject()
        when(method) {
            "switchPlugin" -> withContext(Dispatchers.Main) { switchPlugin() }
            "read" -> return storage.read(value as String)
            "write" -> storage.write(p.getString("key"),p.getString("data"))
            "config" -> return storage.connection().apply { remove("password") }
            "configure" -> {
                val old = storage.connection(); val next = JSONObject().put("provider",p.getString("provider"))
                when(next.getString("provider")) {
                    "local" -> auth.forget()
                    "dav" -> {
                        val url = p.getString("endpoint").toHttpUrl()
                        require(url.username.isEmpty() && url.password.isEmpty() && url.query == null && url.fragment == null && (url.isHttps || url.host in listOf("127.0.0.1","localhost","::1"))) { "请使用 HTTPS 集合地址，本机测试可用 HTTP" }
                        val user = p.optString("username")
                        val saved = if(old.optString("endpoint") == url.toString() && old.optString("username") == user) old.optString("password") else ""
                        next.put("endpoint",url.toString()).put("username",user).put("password",p.optString("password").ifEmpty { saved })
                    }
                    "drive" -> { auth.forget(); auth.token() }
                    else -> error("未知同步源")
                }
                next.put("connection",java.util.UUID.randomUUID().toString())
                storage.saveConnection(next)
            }
            "request" -> {
                val r = p.getJSONObject("request")
                if (p.getString("channel") == "article") return network.article(r.getString("url"))
                require(p.getString("channel") == "remote")
                val c = storage.connection(); val drive = c.getString("provider") == "drive"
                val reply = network.remote(c,r,if(drive)auth.token() else null)
                if(drive && reply.getInt("status") == 401) { auth.forget(); return network.remote(c,r,auth.token()) }
                return reply
            }
            else -> error("未知操作")
        }
        return JSONObject.NULL
    }
}
private fun jsonValue(value: Any): String = org.json.JSONArray().put(value).toString().let { it.substring(1,it.length-1) }
private class OfflineClient(private val context: Context, private val theme: () -> String): WebViewClient() {
    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
        val name = request.url.toString().removePrefix(ORIGIN)
        val type = mapOf("index.html" to "text/html", "reader.js" to "text/javascript", "theme.css" to "text/css", "reader.css" to "text/css")[name]
        if(request.method != "GET" || !request.url.toString().startsWith(ORIGIN) || type == null) return WebResourceResponse("text/plain","utf-8",403,"Forbidden",emptyMap(),ByteArrayInputStream(byteArrayOf()))
        return WebResourceResponse(type,"utf-8",context.assets.open("reader/$name"))
    }
    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
    override fun onPageFinished(view: WebView, url: String) { if(url == ORIGIN+"index.html") view.evaluateJavascript("document.documentElement.className='${theme()}'",null) }
}
class ReaderPlugin: ToolboxPlugin {
    override val id = "reader"
    override val displayName = "阅读"
    override val subtitle = "书架、网页收藏与离线阅读"
    override val icon = Icons.Rounded.MenuBook
    override val accentColor = Color(0xFF446D8B)
    override val order = 40
    override val versionName = "1.0.0"
    override var isActivated = false
        private set
    override fun onActivate(app: android.app.Application) { isActivated = true }
    override fun onEnabledChanged(app: android.app.Application, enabled: Boolean, registry: ToolboxServiceRegistry) { if (!enabled) isActivated = false }
    @Composable override fun Content(host: ToolboxHostContext, activity: ComponentActivity) {
        val scope = rememberCoroutineScope()
        val auth = remember(activity) { GoogleAuthorization(activity) }
        val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            auth.complete(result.data.takeIf { result.resultCode == android.app.Activity.RESULT_OK })
        }
        auth.launch = { consent.launch(it) }
        var choose by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> choose?.onReceiveValue(uri?.let { arrayOf(it) }); choose=null }
        val mode by host.themeMode.collectAsState()
        val dark = mode == ToolboxThemeMode.DARK || mode == ToolboxThemeMode.AMOLED || (mode == ToolboxThemeMode.SYSTEM && isSystemInDarkTheme())
        val theme by rememberUpdatedState(if(dark)"dark" else "light")
        var paper by remember { mutableStateOf("auto") }
        val background = when (paper) {
            "dark" -> Color(0xFF191919)
            "light" -> Color.White
            "sepia" -> Color(0xFFF3EAD7)
            else -> if (dark) Color(0xFF181818) else Color(0xFFF8F7F3)
        }
        DisposableEffect(activity, paper, dark) {
            val bars = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
            fun applyIcons(light: Boolean) {
                bars.isAppearanceLightStatusBars = light
                bars.isAppearanceLightNavigationBars = light
            }
            applyIcons(if (paper == "auto") !dark else paper != "dark")
            onDispose { applyIcons(!dark) }
        }
        var webView by remember { mutableStateOf<WebView?>(null) }
        var backEnabled by remember { mutableStateOf(false) }
        val fontScale = LocalDensity.current.fontScale
        BackHandler(enabled = backEnabled) {
            webView?.evaluateJavascript("window.dispatchEvent(new Event('readerback'))", null)
        }
        Column(Modifier.fillMaxSize().background(background).safeDrawingPadding()) {
            // The switcher shares the shelf header so the reading viewport can use all safe insets.
            AndroidView(modifier=Modifier.fillMaxWidth().weight(1f),factory={ context -> WebView(context).apply {
                settings.javaScriptEnabled=true; settings.allowFileAccess=false; settings.allowContentAccess=false
                settings.javaScriptCanOpenWindowsAutomatically=false; settings.setSupportMultipleWindows(false)
                webViewClient=OfflineClient(context) { theme }
                webChromeClient=object: WebChromeClient() {
                    override fun onShowFileChooser(webView: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                        choose?.onReceiveValue(null); choose=callback; picker.launch(arrayOf("application/epub+zip","text/plain","application/octet-stream")); return true
                    }
                }
                webView = this
                addJavascriptInterface(ReaderBridge(ReaderStorage(host.storageFor(this@ReaderPlugin.id)), auth, scope,
                    this, host::openPluginSwitcher, { backEnabled = it }, { paper = it }), "ReaderHost")
                loadUrl(ORIGIN+"index.html")
            } }, update={
                it.settings.textZoom = (fontScale * 100).toInt()
                it.evaluateJavascript("document.documentElement.className='$theme'", null)
            }, onRelease={
                choose?.onReceiveValue(null)
                choose = null
                webView = null
                it.removeJavascriptInterface("ReaderHost")
                it.stopLoading()
                it.destroy()
            })
        }
    }
}

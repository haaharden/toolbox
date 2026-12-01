package com.self.toolbox

import android.annotation.SuppressLint
import android.app.Application
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.self.toolbox.coreui.ToolboxHeaderIconButton
import com.self.toolbox.coreui.ToolboxPluginTopBar
import com.self.toolbox.coreui.ToolboxSettingsButton
import com.self.toolbox.pluginapi.PluginAction
import com.self.toolbox.pluginapi.PluginActionBus
import com.self.toolbox.pluginapi.PluginActionResult
import com.self.toolbox.pluginapi.PluginStorageSandbox
import com.self.toolbox.pluginapi.PluginSummary
import com.self.toolbox.pluginapi.ToolboxHostApp
import com.self.toolbox.pluginapi.ToolboxHostContext
import com.self.toolbox.pluginapi.ToolboxPlugin
import com.self.toolbox.pluginapi.ToolboxThemeMode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.io.FileInputStream
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

/**
 * Sandboxed WebView runtime implementing [ToolboxPlugin] for any independently installed
 * dynamic mini-app plugin (`manifest.json` + HTML/CSS/JS bundle).
 *
 * Each plugin is served from its own isolated virtual HTTPS origin
 * (`https://<id>.plugin.toolbox.local/`), receives live host theme CSS variables, and talks to
 * Toolbox storage and [com.self.toolbox.pluginapi.PluginActionBus] via `window.ToolboxBridge`.
 */
class DynamicWebPlugin(
    val record: InstalledDynamicPluginRecord,
    private val actionExecutorOverride: (suspend (actionId: String, argsJson: String) -> PluginActionResult)? = null,
) : ToolboxPlugin {
    private val manifest = record.manifest

    override val id: String = manifest.id
    override val displayName: String = manifest.name
    override val shortLabel: String = manifest.shortLabel.ifBlank { manifest.name.take(4) }
    override val subtitle: String = manifest.subtitle.ifBlank { "独立插件 · v${manifest.version}" }
    override val icon: ImageVector = DynamicPluginStyleResolver.resolveIcon(manifest.icon)
    override val accentColor: Color = DynamicPluginStyleResolver.resolveColor(manifest.accentHex)
    override val isDynamic: Boolean = true
    override val versionName: String = manifest.version
    override val order: Int = 500

    private val hostAppRef = AtomicReference<Application?>(null)
    private val activeWebViewRef = AtomicReference<WebView?>(null)
    private val pendingActionCalls = ConcurrentHashMap<String, CompletableDeferred<PluginActionResult>>()
    private val headlessScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override val isActivated: Boolean
        get() = hostAppRef.get() != null

    private val virtualHost = "${manifest.id}.plugin.toolbox.local"
    private val entryUrl = "https://$virtualHost/${manifest.entry.trimStart('/')}"

    override val actions: List<PluginAction> = manifest.actions.map { spec ->
        object : PluginAction {
            override val id: String = spec.id.trim()
            override val title: String = spec.title.trim()
            override val description: String = spec.description.trim().ifBlank { "${manifest.name}：${spec.title}" }
            override val paramsSchemaJson: String = spec.paramsSchemaJson.ifBlank {
                """{"type":"object","properties":{}}"""
            }

            override suspend fun execute(argsJson: String): PluginActionResult =
                invokeWebAction(actionId = id, argsJson = argsJson)
        }
    }

    override fun onActivate(app: Application) {
        hostAppRef.compareAndSet(null, app)
    }

    internal fun resolveIncomingActionResult(
        requestId: String,
        ok: Boolean,
        summary: String,
        payloadJson: String,
    ) {
        val deferred = pendingActionCalls.remove(requestId) ?: return
        deferred.complete(
            PluginActionResult(
                ok = ok,
                summary = summary.ifBlank { if (ok) "执行完成" else "动作执行失败" },
                payloadJson = payloadJson.takeIf { it.isNotBlank() },
            ),
        )
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun invokeWebAction(actionId: String, argsJson: String): PluginActionResult {
        actionExecutorOverride?.let { return it(actionId, argsJson) }

        val requestId = UUID.randomUUID().toString()
        val deferred = CompletableDeferred<PluginActionResult>()
        pendingActionCalls[requestId] = deferred

        val liveWebView = activeWebViewRef.get()
        if (liveWebView != null) {
            withContext(Dispatchers.Main) {
                liveWebView.evaluateJavascript(
                    buildInvokeActionScript(requestId, actionId, argsJson),
                    null,
                )
            }
            return try {
                withTimeoutOrNull(ACTION_TIMEOUT_MS) { deferred.await() }
                    ?: PluginActionResult(ok = false, summary = "插件动作「$actionId」执行超时")
            } finally {
                pendingActionCalls.remove(requestId)
            }
        }

        // Background execution: spin up an isolated headless WebView so Zai / ActionBus can invoke
        // this plugin's actions even when the plugin UI is not currently open on screen.
        val app = hostAppRef.get()
            ?: return PluginActionResult(ok = false, summary = "插件尚未激活，无法执行动作「$actionId」")
                .also { pendingActionCalls.remove(requestId) }

        var headlessWebView: WebView? = null
        return try {
            withContext(Dispatchers.Main) {
                val hostApp = app as? ToolboxHostApp
                val bridge = ToolboxJsBridge(
                    pluginId = manifest.id,
                    pluginVersion = manifest.version,
                    storageProvider = { pid -> hostApp?.storageFor(pid) ?: DefaultPluginStorageSandbox(app, pid) },
                    actionBusProvider = { hostApp?.actionBus },
                    host = null,
                    scope = headlessScope,
                    webViewProvider = { headlessWebView },
                    isDarkProvider = { false },
                    onResolvePluginAction = ::resolveIncomingActionResult,
                )
                headlessWebView = WebView(app).apply {
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        databaseEnabled = true
                        allowFileAccess = false
                        allowContentAccess = false
                        cacheMode = WebSettings.LOAD_NO_CACHE
                        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    }
                    addJavascriptInterface(bridge, "ToolboxBridge")
                    webViewClient = object : WebViewClient() {
                        private var dispatched = false

                        override fun shouldInterceptRequest(
                            view: WebView,
                            request: WebResourceRequest,
                        ): WebResourceResponse? {
                            val uri = request.url ?: return null
                            if (uri.scheme == "https" && uri.host.equals(virtualHost, ignoreCase = true)) {
                                return serveLocalAsset(uri.path.orEmpty())
                            }
                            return super.shouldInterceptRequest(view, request)
                        }

                        override fun onPageFinished(view: WebView, url: String?) {
                            super.onPageFinished(view, url)
                            if (!dispatched) {
                                dispatched = true
                                view.evaluateJavascript(
                                    buildInvokeActionScript(requestId, actionId, argsJson),
                                    null,
                                )
                            }
                        }
                    }
                    loadUrl(entryUrl)
                }
            }
            withTimeoutOrNull(ACTION_TIMEOUT_MS) { deferred.await() }
                ?: PluginActionResult(ok = false, summary = "后台执行插件动作「$actionId」超时")
        } finally {
            pendingActionCalls.remove(requestId)
            val toDestroy = headlessWebView
            if (toDestroy != null) {
                withContext(Dispatchers.Main) {
                    runCatching {
                        toDestroy.stopLoading()
                        toDestroy.removeJavascriptInterface("ToolboxBridge")
                        toDestroy.destroy()
                    }
                }
            }
        }
    }

    @Composable
    override fun rememberSummary(): PluginSummary = PluginSummary(
        statusText = if (manifest.actions.isNotEmpty()) {
            "v${manifest.version} · ${manifest.actions.size} 项 AI 动作"
        } else {
            "v${manifest.version}"
        },
    )

    @OptIn(ExperimentalMaterial3Api::class)
    @SuppressLint("SetJavaScriptEnabled")
    @Composable
    override fun Content(host: ToolboxHostContext, activity: ComponentActivity) {
        val themeMode by host.themeMode.collectAsState()
        val systemDark = isSystemInDarkTheme()
        val isDark = when (themeMode) {
            ToolboxThemeMode.SYSTEM -> systemDark
            ToolboxThemeMode.LIGHT -> false
            ToolboxThemeMode.DARK, ToolboxThemeMode.AMOLED -> true
        }

        val scheme = MaterialTheme.colorScheme
        val cssVarsScript = remember(scheme, isDark, themeMode) {
            buildThemeCssScript(
                bg = scheme.background.toCssHex(),
                surface = scheme.surface.toCssHex(),
                surfaceVariant = scheme.surfaceVariant.toCssHex(),
                onSurface = scheme.onSurface.toCssHex(),
                onSurfaceVariant = scheme.onSurfaceVariant.toCssHex(),
                primary = scheme.primary.toCssHex(),
                outline = scheme.outlineVariant.toCssHex(),
                isDark = isDark,
                themeMode = themeMode.name,
            )
        }

        val scope = rememberCoroutineScope()
        var webViewRef by remember { mutableStateOf<WebView?>(null) }
        var reloadNonce by remember { mutableIntStateOf(0) }
        var showPluginSheet by remember { mutableStateOf(false) }

        LaunchedEffect(host.application) {
            onActivate(host.application)
        }

        LaunchedEffect(cssVarsScript, webViewRef) {
            webViewRef?.evaluateJavascript(cssVarsScript, null)
        }

        DisposableEffect(Unit) {
            onDispose {
                val current = webViewRef
                activeWebViewRef.compareAndSet(current, null)
                current?.apply {
                    stopLoading()
                    removeJavascriptInterface("ToolboxBridge")
                    destroy()
                }
                webViewRef = null
            }
        }

        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
            ) {
                ToolboxPluginTopBar(
                    title = displayName,
                    subtitle = "v${manifest.version}",
                    onOpenSwitcher = host::openPluginSwitcher,
                    actions = {
                        ToolboxHeaderIconButton(
                            icon = Icons.Rounded.Refresh,
                            contentDescription = "刷新插件",
                            onClick = {
                                reloadNonce++
                                webViewRef?.reload()
                            },
                        )
                        Spacer(Modifier.width(8.dp))
                        ToolboxSettingsButton(
                            onClick = { showPluginSheet = true },
                        )
                    },
                )

                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                )

                AndroidView(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                            )
                            setBackgroundColor(AndroidColor.TRANSPARENT)
                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                databaseEnabled = true
                                allowFileAccess = false
                                allowContentAccess = false
                                cacheMode = WebSettings.LOAD_NO_CACHE
                                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            }
                            val bridge = ToolboxJsBridge(
                                pluginId = manifest.id,
                                pluginVersion = manifest.version,
                                storageProvider = host::storageFor,
                                actionBusProvider = { host.actionBus },
                                host = host,
                                scope = scope,
                                webViewProvider = { this },
                                isDarkProvider = { isDark },
                                onResolvePluginAction = ::resolveIncomingActionResult,
                            )
                            addJavascriptInterface(bridge, "ToolboxBridge")
                            webViewClient = object : WebViewClient() {
                                override fun shouldInterceptRequest(
                                    view: WebView,
                                    request: WebResourceRequest,
                                ): WebResourceResponse? {
                                    val uri = request.url ?: return null
                                    if (uri.scheme == "https" && uri.host.equals(virtualHost, ignoreCase = true)) {
                                        return serveLocalAsset(uri.path.orEmpty())
                                    }
                                    return super.shouldInterceptRequest(view, request)
                                }

                                override fun shouldOverrideUrlLoading(
                                    view: WebView,
                                    request: WebResourceRequest,
                                ): Boolean {
                                    val uri = request.url ?: return false
                                    if (uri.scheme == "https" && uri.host.equals(virtualHost, ignoreCase = true)) {
                                        return false
                                    }
                                    if (uri.scheme == "http" || uri.scheme == "https") {
                                        runCatching {
                                            ctx.startActivity(
                                                Intent(Intent.ACTION_VIEW, uri)
                                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                            )
                                        }
                                        return true
                                    }
                                    return true
                                }

                                override fun onPageFinished(view: WebView, url: String?) {
                                    super.onPageFinished(view, url)
                                    view.evaluateJavascript(cssVarsScript, null)
                                }
                            }
                            webViewRef = this
                            activeWebViewRef.set(this)
                            loadUrl(entryUrl)
                        }
                    },
                    update = { view ->
                        if (reloadNonce > 0 && view.url == null) {
                            view.loadUrl(entryUrl)
                        }
                    },
                )
            }
        }

        if (showPluginSheet) {
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = { showPluginSheet = false },
                sheetState = sheetState,
                containerColor = MaterialTheme.colorScheme.surface,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "$displayName · v${manifest.version}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (manifest.description.isNotBlank()) {
                        Text(
                            text = manifest.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "插件 ID：$id",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = if (record.meta.signed) "签名校验：已通过 ECDSA 签名验证" else "签名状态：本地开发包",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = {
                                host.storageFor(id).preferences("kv").edit().clear().apply()
                                webViewRef?.reload()
                                host.showToast("已清空插件数据")
                                showPluginSheet = false
                            },
                            shape = RoundedCornerShape(11.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("清空数据")
                        }
                        Button(
                            onClick = {
                                showPluginSheet = false
                                host.openUpdateCenter()
                            },
                            shape = RoundedCornerShape(11.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.SystemUpdateAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("更新与管理")
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }
            }
        }
    }

    private fun serveLocalAsset(rawPath: String): WebResourceResponse {
        val relPath = Uri.decode(rawPath).trimStart('/').ifBlank { manifest.entry }
        val canonicalRoot = record.contentDir.canonicalFile
        val target = File(canonicalRoot, relPath).canonicalFile
        if (!target.path.startsWith(canonicalRoot.path + File.separator) || !target.isFile) {
            return WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), null)
        }
        val mime = guessMimeType(target.name)
        val encoding = if (mime.startsWith("text/") || mime.contains("javascript") || mime.contains("json") || mime.contains("svg")) {
            "utf-8"
        } else {
            null
        }
        return WebResourceResponse(mime, encoding, FileInputStream(target))
    }

    private fun guessMimeType(fileName: String): String = when (fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
        "html", "htm" -> "text/html"
        "js", "mjs" -> "application/javascript"
        "css" -> "text/css"
        "json" -> "application/json"
        "svg" -> "image/svg+xml"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"
        "woff2" -> "font/woff2"
        "woff" -> "font/woff"
        else -> "application/octet-stream"
    }

    private fun Color.toCssHex(): String {
        val argb = toArgb()
        return String.format(Locale.ROOT, "#%06X", argb and 0xFFFFFF)
    }

    private fun buildThemeCssScript(
        bg: String,
        surface: String,
        surfaceVariant: String,
        onSurface: String,
        onSurfaceVariant: String,
        primary: String,
        outline: String,
        isDark: Boolean,
        themeMode: String,
    ): String = """
        (function() {
          var r = document.documentElement;
          if (!r) return;
          r.style.setProperty('--tb-bg', '$bg');
          r.style.setProperty('--tb-surface', '$surface');
          r.style.setProperty('--tb-surface-variant', '$surfaceVariant');
          r.style.setProperty('--tb-on-surface', '$onSurface');
          r.style.setProperty('--tb-on-surface-variant', '$onSurfaceVariant');
          r.style.setProperty('--tb-primary', '$primary');
          r.style.setProperty('--tb-outline', '$outline');
          r.dataset.tbTheme = '${themeMode.lowercase(Locale.ROOT)}';
          r.dataset.tbDark = '$isDark';
          window.dispatchEvent(new CustomEvent('toolbox:theme', { detail: { isDark: $isDark, mode: '$themeMode' } }));
        })();
    """.trimIndent()

    private fun buildInvokeActionScript(
        requestId: String,
        actionId: String,
        argsJson: String,
    ): String {
        val escReq = JsonPrimitive(requestId).toString()
        val escAction = JsonPrimitive(actionId).toString()
        val escArgs = JsonPrimitive(argsJson).toString()
        return """
            (function() {
              var reqId = $escReq;
              var actionId = $escAction;
              var rawArgs = $escArgs;
              var parsedArgs = {};
              try { parsedArgs = rawArgs ? JSON.parse(rawArgs) : {}; } catch (e) {}
              function finish(ok, summary, payload) {
                var p = '';
                if (typeof payload === 'string') {
                  p = payload;
                } else if (payload !== undefined && payload !== null) {
                  try { p = JSON.stringify(payload); } catch (e) {}
                }
                if (window.ToolboxBridge && window.ToolboxBridge.resolvePluginAction) {
                  window.ToolboxBridge.resolvePluginAction(reqId, !!ok, String(summary || ''), p);
                }
              }
              try {
                var fn = null;
                if (window.ToolboxActions && typeof window.ToolboxActions[actionId] === 'function') {
                  fn = function() { return window.ToolboxActions[actionId](parsedArgs, rawArgs); };
                } else if (typeof window.__toolboxInvokeAction === 'function') {
                  fn = function() { return window.__toolboxInvokeAction(actionId, parsedArgs, rawArgs); };
                }
                if (!fn) {
                  finish(false, '插件未注册动作处理器：' + actionId, '');
                  return;
                }
                Promise.resolve(fn()).then(function(res) {
                  if (res && typeof res === 'object') {
                    var payloadVal = res.payloadJson !== undefined ? res.payloadJson : res.payload;
                    finish(res.ok !== false, res.summary || '执行完成', payloadVal);
                  } else {
                    finish(true, (res === undefined || res === null) ? '执行完成' : String(res), '');
                  }
                }).catch(function(err) {
                  finish(false, (err && err.message) ? err.message : String(err), '');
                });
              } catch (err) {
                finish(false, (err && err.message) ? err.message : String(err), '');
              }
            })();
        """.trimIndent()
    }

    companion object {
        private const val ACTION_TIMEOUT_MS = 12_000L
    }
}

private class ToolboxJsBridge(
    private val pluginId: String,
    private val pluginVersion: String,
    storageProvider: (String) -> PluginStorageSandbox,
    private val actionBusProvider: () -> PluginActionBus?,
    private val host: ToolboxHostContext?,
    private val scope: CoroutineScope,
    private val webViewProvider: () -> WebView?,
    private val isDarkProvider: () -> Boolean,
    private val onResolvePluginAction: (String, Boolean, String, String) -> Unit,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val kvPrefs = storageProvider(pluginId).preferences("kv")

    @JavascriptInterface
    fun getHostInfo(): String {
        val obj = JsonObject(
            mapOf(
                "pluginId" to JsonPrimitive(pluginId),
                "pluginVersion" to JsonPrimitive(pluginVersion),
                "hostVersion" to JsonPrimitive(host?.appVersionName ?: BuildConfig.VERSION_NAME),
                "hostVersionCode" to JsonPrimitive(host?.appVersionCode ?: BuildConfig.VERSION_CODE),
                "themeMode" to JsonPrimitive(host?.themeMode?.value?.name ?: ToolboxThemeMode.SYSTEM.name),
                "isDark" to JsonPrimitive(isDarkProvider()),
            ),
        )
        return obj.toString()
    }

    @JavascriptInterface
    fun storageGet(key: String): String = kvPrefs.getString(key, null).orEmpty()

    @JavascriptInterface
    fun storageSet(key: String, value: String) {
        kvPrefs.edit().putString(key, value).apply()
    }

    @JavascriptInterface
    fun storageRemove(key: String) {
        kvPrefs.edit().remove(key).apply()
    }

    @JavascriptInterface
    fun toast(message: String) {
        val h = host ?: return
        if (message.isNotBlank()) {
            mainHandler.post { h.showToast(message) }
        }
    }

    @JavascriptInterface
    fun openSwitcher() {
        val h = host ?: return
        mainHandler.post { h.openPluginSwitcher() }
    }

    @JavascriptInterface
    fun openUpdateCenter() {
        val h = host ?: return
        mainHandler.post { h.openUpdateCenter() }
    }

    @JavascriptInterface
    fun listActions(): String {
        val bus = actionBusProvider() ?: return "[]"
        val items = bus.listEnabledActions().map { action ->
            JsonObject(
                mapOf(
                    "id" to JsonPrimitive(action.id),
                    "pluginId" to JsonPrimitive(action.pluginId),
                    "title" to JsonPrimitive(action.title),
                    "description" to JsonPrimitive(action.description),
                    "paramsSchemaJson" to JsonPrimitive(action.paramsSchemaJson),
                ),
            )
        }
        return JsonArray(items).toString()
    }

    @JavascriptInterface
    fun executeAction(actionId: String, argsJson: String, callbackId: String) {
        val bus = actionBusProvider()
        scope.launch(Dispatchers.IO) {
            val result = bus?.execute(actionId, argsJson)
                ?: PluginActionResult(ok = false, summary = "动作总线不可用")
            val payload = JsonObject(
                mapOf(
                    "ok" to JsonPrimitive(result.ok),
                    "summary" to JsonPrimitive(result.summary),
                    "payloadJson" to JsonPrimitive(result.payloadJson.orEmpty()),
                ),
            ).toString()
            val escapedCb = JsonPrimitive(callbackId).toString()
            val escapedPayload = JsonPrimitive(payload).toString()
            mainHandler.post {
                webViewProvider()?.evaluateJavascript(
                    "window.__toolboxResolveAction && window.__toolboxResolveAction($escapedCb, $escapedPayload);",
                    null,
                )
            }
        }
    }

    @JavascriptInterface
    fun resolvePluginAction(requestId: String, ok: Boolean, summary: String, payloadJson: String) {
        onResolvePluginAction(requestId, ok, summary, payloadJson)
    }
}

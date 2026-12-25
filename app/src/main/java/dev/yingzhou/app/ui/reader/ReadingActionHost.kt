package dev.yingzhou.app.ui.reader

import dev.yingzhou.app.ui.yzOutlinedTextFieldColors

import dev.yingzhou.app.ui.YzShape

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Bitmap
import android.webkit.*
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.yingzhou.app.reader.legado.account.*
import kotlinx.coroutines.*
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean

/** Untrusted remote login has no native interface. Source-owned local HTML uses the rule engine. */
@Composable
internal fun ReadingActionHost() {
    val context = LocalContext.current
    val aliceRequest by AliceSite.pending.collectAsState()
    var aliceLaunchedId by remember { mutableStateOf("") }
    val aliceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val expected = aliceLaunchedId
        aliceLaunchedId = ""
        val data = result.data
        val returnedId = data?.getStringExtra(AliceReadingActivity.ID).orEmpty()
        val chapter = data?.getStringExtra(AliceReadingActivity.NUMBER).orEmpty()
        val state = data?.getStringExtra(AliceReadingActivity.STATE)
        val access = data?.getStringExtra(AliceReadingActivity.ACCESS)
        val refresh = data?.getStringExtra(AliceReadingActivity.REFRESH)
        if (result.resultCode == Activity.RESULT_OK && expected.isNotBlank() && returnedId == expected) {
            // No "synced" message here: finish() may reject the page (complete(null))
            // while the state extra still says member. visitLogin()/clearSiteSession()
            // await the validated result and their caller reports what actually landed.
            AliceSite.finish(returnedId, chapter, data?.getStringExtra(AliceReadingActivity.TEXT),
                state, data?.getStringExtra("page_url"), access, refresh)
        } else if (expected.isNotBlank()) AliceSite.cancel(expected)
    }
    LaunchedEffect(aliceRequest?.id) {
        val request = aliceRequest ?: return@LaunchedEffect
        if (aliceLaunchedId == request.id) return@LaunchedEffect
        aliceLaunchedId = request.id
        try { aliceLauncher.launch(AliceReadingActivity.intent(context, request, request.check)) }
        catch (_: Exception) { aliceLaunchedId = ""; AliceSite.cancel(request.id); ReadingActions.message("爱丽丝站内窗口打开失败，请重试") }
    }
    val page by ReadingActions.page.collectAsState()
    val message by ReadingActions.message.collectAsState()
    if (message.isNotBlank()) AlertDialog(onDismissRequest = ReadingActions::clearMessage,
        title = { Text("书源提示") }, text = { Text(message) },
        confirmButton = { TextButton(ReadingActions::clearMessage) { Text("确定") } })
    val account by ReadingActions.accountRequest.collectAsState()
    if (account != null) ReadingLoginDialog(account!!, "当前书源", ReadingActions::closeAccount)
    val current = page ?: return
    key(current.id) {
        when {
            current.awaitType == "getVerificationCode" -> VerificationCodeDialog(current)
            current.html.isBlank() -> RemoteReadingLogin(current)
            else -> SourceHtmlPage(current)
        }
    }
}

/**
 * java.getVerificationCode(imageUrl): show the captcha image, block the
 * script until the user types the code (or cancels with "").
 */
@Composable
private fun VerificationCodeDialog(page: ReadingPage) {
    var code by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = { ReadingActions.dismiss(page.id) },
        title = { Text("输入验证码") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (page.url.startsWith("http")) {
                    coil.compose.AsyncImage(
                        model = page.url, contentDescription = "验证码图片",
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp, max = 160.dp))
                }
                OutlinedTextField(code, { code = it.take(64) }, Modifier.fillMaxWidth(),
                    singleLine = true, label = { Text("验证码") }, colors = yzOutlinedTextFieldColors(), shape = RoundedCornerShape(12.dp))
                Text("提交后书源脚本会继续执行；取消则本次操作中止。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            TextButton(onClick = { ReadingActions.completeAwait(page.id, code.trim()) },
                enabled = code.isNotBlank()) { Text("提交并继续") }
        },
        dismissButton = {
            TextButton(onClick = { ReadingActions.dismiss(page.id) }) { Text("取消") }
        })
}

@Composable
private fun RemoteReadingLogin(page: ReadingPage) {
    val context = LocalContext.current
    var launched by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val source = result.data?.getStringExtra(SourceLoginActivity.EXTRA_SOURCE_ID)
        val saved = result.resultCode == Activity.RESULT_OK && source == page.sourceId &&
            result.data?.getBooleanExtra(SourceLoginActivity.EXTRA_SUCCESS, false) == true
        if (saved) ReadingAccountStore.invalidate(page.sourceId)
        // startBrowserAwait: the blocked script resumes with true/false here,
        // after cookies/tokens were saved by the login activity.
        // webView/webViewGetSource: the script resumes with the evaluated
        // result string ("" on cancel), never the boolean saved flag.
        val webViewAwait = page.awaitType in setOf("webView", "webview", "webViewGetSource")
        if (page.awaitId != 0L) ReadingActions.completeAwait(page.id,
            if (webViewAwait) {
                if (saved) result.data?.getStringExtra(SourceLoginActivity.EXTRA_EVAL_RESULT).orEmpty()
                else ""
            } else saved)
        else ReadingActions.dismiss(page.id, notify = !saved)
        if (saved) {
            // A local settings page may still be in history. It must not suppress the change.
            // Login can unlock the open chapter, so ask the reader to reload it.
            ReadingActions.requestContentRefresh(page.sourceId)
            if (page.awaitId == 0L) {
                val hasCookies = result.data?.getBooleanExtra(SourceLoginActivity.EXTRA_HAS_COOKIES, false) == true
                ReadingActions.message(if (hasCookies) "本书源会话已保存 · 请使用书源的验证登录按钮确认上游状态" else "本书源会话已清除")
            }
        }
    }
    LaunchedEffect(page.id) {
        if (!launched) {
            launched = true
            val webViewAwait = page.awaitType in setOf("webView", "webview", "webViewGetSource")
            try { launcher.launch(SourceLoginActivity.intent(context, page.sourceId, page.url,
                if (page.evalOnly) page.webJs else "",
                returnSource = webViewAwait,
                sourceRegex = if (page.awaitType == "webViewGetSource") page.config else "")) }
            catch (_: Exception) { ReadingActions.dismiss(page.id); ReadingActions.message("独立登录页面打开失败，请重试") }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun SourceHtmlPage(page: ReadingPage) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var web by remember { mutableStateOf<WebView?>(null) }
    var rendererEpoch by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    val alive = remember { AtomicBoolean(true) }
    var config by remember { mutableStateOf(runCatching { JSONObject(page.config) }.getOrDefault(JSONObject())) }
    val height = config.optDouble("heightPercentage", .94).takeIf { it.isFinite() }?.coerceIn(.4, 1.0)?.toFloat() ?: .94f
    val radius = config.optInt("expandedCornersRadius", 24).coerceIn(0, 40).dp
    val dismiss = { ReadingActions.dismiss(page.id) }
    DisposableEffect(Unit) {
        onDispose {
            alive.set(false)
            web?.let { it.removeJavascriptInterface("YingzhouReading"); it.stopLoading(); it.webViewClient = WebViewClient(); it.destroy() }
            web = null
        }
    }
    // 22轮39：系统返回先走网页历史，无历史才关页。
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
        dismissOnBackPress = false)) {
        BackHandler {
            val view = web
            if (view != null && view.canGoBack()) view.goBack() else dismiss()
        }
        Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.BottomCenter) {
            Surface(Modifier.fillMaxWidth().fillMaxHeight(height), color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(topStart = radius, topEnd = radius)) {
                Column(Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(dismiss) { Icon(dev.yingzhou.app.ui.appGlyph("close"), "返回阅读") }
                        Text(page.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1)
                        IconButton({ error = ""; web?.reload() }) { Icon(dev.yingzhou.app.ui.appGlyph("refresh"), "刷新页面") }
                        if (page.awaitId != 0L) TextButton({
                            // java.webView: run the source JS once, now that the
                            // user finished interacting; its return value resumes
                            // the blocked script call.
                            val view = web
                            if (view == null) ReadingActions.completeAwait(page.id, "")
                            else view.evaluateJavascript(webViewResultScript(page.webJs)) { raw ->
                                val value = runCatching {
                                    org.json.JSONTokener(raw ?: "\"\"").nextValue() as? String
                                }.getOrNull().orEmpty()
                                ReadingActions.completeAwait(page.id, value.take(2_000_000))
                            }
                        }) { Text("完成并继续") }
                        TextButton(dismiss) { Text(if (page.awaitId != 0L) "取消" else "关闭") }
                    }
                    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (error.isNotBlank()) Text(error, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.error)
                    androidx.compose.runtime.key(rendererEpoch) {
                    AndroidView(modifier = Modifier.fillMaxWidth().weight(1f), factory = {
                        WebView(context).apply {
                            web = this
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = false
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            settings.javaScriptCanOpenWindowsAutomatically = false
                            settings.setSupportMultipleWindows(false)
                            settings.blockNetworkLoads = true
                            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            settings.cacheMode = WebSettings.LOAD_NO_CACHE
                            setBackgroundColor(android.graphics.Color.TRANSPARENT)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                            addJavascriptInterface(SourcePageBridge(page, alive, { result ->
                                scope.launch {
                                    if (ReadingActions.pageCurrent(page.id)) {
                                        val events = result.optJSONArray("events")
                                        if (events != null) for (i in 0 until events.length()) {
                                            val event = events.optJSONObject(i) ?: continue
                                            if (event.optString("type") == "upConfig") runCatching { config = JSONObject(event.optString("config")) }
                                        }
                                        ReadingActions.accept(page.sourceId, result)
                                    }
                                }
                            }, { scope.launch { dismiss() } }), "YingzhouReading")
                            webChromeClient = WebChromeClient()
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
                                @Deprecated("Legacy navigation is also blocked")
                                override fun shouldOverrideUrlLoading(view: WebView, url: String) = true
                                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest) =
                                    WebResourceResponse("text/plain", "UTF-8", "".byteInputStream())
                                override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) { loading = true }
                                override fun onPageFinished(view: WebView, url: String?) {
                                    if (!alive.get() || view !== web || url != LOCAL_ORIGIN) return
                                    loading = false
                                    // Awaited webView defers webJs to the finish
                                    // tap so it runs once and its value returns.
                                    view.evaluateJavascript(
                                        bootstrap(if (page.awaitId != 0L) "" else page.webJs), null)
                                }
                                override fun onReceivedError(view: WebView, request: WebResourceRequest, e: WebResourceError) {
                                    if (request.isForMainFrame) { loading = false; error = "本地阅读页面载入失败，可刷新或返回重试" }
                                }
                                override fun onRenderProcessGone(
                                    view: WebView, detail: android.webkit.RenderProcessGoneDetail,
                                ): Boolean {
                                    // 不处理系统会杀整个进程；重建 WebView 重新载入本地页。
                                    loading = true; error = ""
                                    if (web === view) web = null
                                    runCatching { view.destroy() }
                                    rendererEpoch++
                                    return true
                                }
                            }
                            loadDataWithBaseURL(LOCAL_ORIGIN, sourcePageHtml(page.html), "text/html", "UTF-8", null)
                        }
                    })
                    }
                }
            }
        }
    }
}
private const val LOCAL_ORIGIN = "https://yingzhou-reader.invalid/"

/**
 * Inject the CSP meta inside <head>. Prepending it before <!doctype html>
 * drops the panel WebView into quirks mode, which breaks its height/scroll
 * layout; fragments without a head keep the old prepend behaviour.
 */
internal fun sourcePageHtml(html: String): String {
    val csp = "<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; script-src 'unsafe-inline' 'unsafe-eval'; style-src 'unsafe-inline'; img-src data:; font-src data:; connect-src 'none'; frame-src 'none'; form-action 'none'\">"
    val head = Regex("(?i)<head(\\s[^>]*)?>").find(html) ?: return csp + html
    val at = head.range.last + 1
    return html.replaceRange(at, at, csp)
}

private class SourcePageBridge(private val page: ReadingPage, private val alive: AtomicBoolean,
    private val events: (JSONObject) -> Unit, private val close: () -> Unit) {
    @JavascriptInterface fun run(script: String): String {
        if (!alive.get() || !ReadingActions.pageCurrent(page.id) || script.length > 100_000)
            return JSONObject().put("ok", false).put("error", "页面已关闭或动作过长").toString()
        return try {
            // First comment open may register a guest device + sign + list;
            // match the runtime wall clock instead of cutting it at 25s.
            val result = runBlocking { withTimeout(58_000) {
                dev.yingzhou.app.reader.legado.BookRules.action(page.sourceId, script, mapOf("baseUrl" to page.url))
            } }
            if (!alive.get() || !ReadingActions.pageCurrent(page.id)) return JSONObject().put("ok", false).put("error", "页面已关闭").toString()
            events(result)
            JSONObject().put("ok", true).put("value", result.opt("value") ?: JSONObject.NULL).toString()
        } catch (e: Exception) {
            val msg = e.message.orEmpty().trim()
            val safe = if (msg.length in 1..220 &&
                !msg.contains(Regex("(?i)(https?://|cookie|authorization|source-library)"))) msg
                else "书源动作执行失败，请检查登录或重试"
            JSONObject().put("ok", false).put("error", safe).toString()
        }
    }
    @JavascriptInterface fun dismiss() { if (alive.get()) close() }
}

internal fun bootstrap(webJs: String): String = """
(function(){
if(window.__yzReadingReady)return;window.__yzReadingReady=true;
function invoke(code){var r=JSON.parse(YingzhouReading.run(String(code)));if(!r.ok)throw Error(r.error||'书源动作失败');return r.value;}
window.run=function(code){return Promise.resolve().then(function(){return invoke(code);});};
window.fqRun=window.run;
var names=['ajax','get','post','connect','getCookie','setCookie','removeCookie','getThemeMode','getThemeConfig','upConfig','refreshExplore','refreshContent','reLoginView','toast','longToast'];
window.java={};names.forEach(function(name){window.java[name]=function(){var a=Array.prototype.slice.call(arguments).map(function(v){return JSON.stringify(v);}).join(',');return invoke('java.'+name+'('+a+')');};});
window.close=function(){YingzhouReading.dismiss();};
window.fqConfig=function(o){return window.java.upConfig(JSON.stringify(o));};
$webJs
})();
""".trimIndent()


/** Wrap source webView JS so its completion value returns as a string.
 *  Expression-style JS ("document.title") has no return statement, so try
 *  eval (completion value) first and fall back to a function body for
 *  statement-style JS that uses return. */
internal fun webViewResultScript(webJs: String): String {
    val quoted = org.json.JSONObject.quote(webJs)
    return "(function(){try{var r=eval($quoted);return r==null?'':String(r);}" +
        "catch(e){try{var r2=(function(){\n" + webJs +
        "\n})();return r2==null?'':String(r2);}catch(e2){return '';}}})()"
}

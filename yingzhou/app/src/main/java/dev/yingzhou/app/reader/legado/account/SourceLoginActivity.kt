package dev.yingzhou.app.reader.legado.account

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.concurrent.Executors

/** Remote pages have no native bridge; the result carries identity and saved/pending status only. */
class SourceLoginActivity : Activity() {
    companion object {
        const val EXTRA_SOURCE_ID = "sourceId"
        const val EXTRA_URL = "url"
        const val EXTRA_SUCCESS = "success"
        const val EXTRA_HAS_COOKIES = "hasCookies"
        const val EXTRA_EVAL_JS = "evalJs"
        const val EXTRA_EVAL_RESULT = "evalResult"
        const val EXTRA_RETURN_SOURCE = "returnSource"
        const val EXTRA_SOURCE_REGEX = "sourceRegex"
        fun intent(context: Context, sourceId: String, url: String, evalJs: String = "",
                   returnSource: Boolean = false, sourceRegex: String = ""): Intent =
            Intent(context, SourceLoginActivity::class.java).putExtra(EXTRA_SOURCE_ID, sourceId)
                .putExtra(EXTRA_URL, url).putExtra(EXTRA_EVAL_JS, evalJs.take(100_000))
                .putExtra(EXTRA_RETURN_SOURCE, returnSource)
                .putExtra(EXTRA_SOURCE_REGEX, sourceRegex.take(2000))
    }
    private lateinit var sourceId: String
    private lateinit var status: TextView
    private lateinit var complete: Button
    private var web: WebView? = null
    private var jar: CookieManager? = null
    private val cookieTargets = SourceLoginCookieTargets()
    private val persistenceGate = Any()
    @Volatile private var abandoned = false
    private val load = LoginLoad()
    private val worker = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private var busy = false
    private var evalJs = ""
    private var evalDone = false
    // webView/webViewGetSource: evaluated result returns to the blocked script.
    private var returnSource = false
    private var sourceRegex = ""
    @Volatile private var evalResult = ""
    @Volatile private var matchedSourceUrl = ""
    private var userAgent = ""
    private var ownsProcess = false
    private var leaving = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sourceId = intent.getStringExtra(EXTRA_SOURCE_ID).orEmpty()
        evalJs = intent.getStringExtra(EXTRA_EVAL_JS).orEmpty().take(100_000)
        returnSource = intent.getBooleanExtra(EXTRA_RETURN_SOURCE, false)
        sourceRegex = intent.getStringExtra(EXTRA_SOURCE_REGEX).orEmpty().take(2000)
        setResult(RESULT_CANCELED, result(false))
        val url = intent.getStringExtra(EXTRA_URL).orEmpty().toHttpUrlOrNull()
        if (sourceId.isBlank() || sourceId.length > 4096 || url == null || url.username.isNotEmpty() || url.password.isNotEmpty()) {
            Toast.makeText(this, "书源登录地址或标识无效", Toast.LENGTH_LONG).show(); finish(); return
        }
        if (!ReaderLoginProcess.isLoginProcess(application) || !ReaderLoginProcess.claim()) { finish(); return }
        ownsProcess = true
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(16, 24, 16, 8) }
        // Edge-to-edge is enforced for target 36. Keep actions above system bars and IME.
        panel.setOnApplyWindowInsetsListener { view, insets ->
            view.setPadding(16 + insets.systemWindowInsetLeft, 24 + insets.systemWindowInsetTop,
                16 + insets.systemWindowInsetRight, 8 + insets.systemWindowInsetBottom)
            insets
        }
        val actions = LinearLayout(this)
        actions.addView(Button(this).apply { text = "取消"; setOnClickListener { cancelLogin() } })
        complete = Button(this).apply { text = "完成并保存"; isEnabled = false; setOnClickListener { save() } }
        actions.addView(complete)
        actions.addView(Button(this).apply {
            text = "重新打开"
            setOnClickListener { if (load.started && !busy && !leaving) {
                load.failed()
                complete.isEnabled = false
                web?.loadUrl(url.toString())
            } }
        })
        panel.addView(actions)
        status = TextView(this).apply { text = "正在准备独立登录页面…" }
        panel.addView(status)
        setContentView(panel)
        ReaderLoginProcess.preparationError?.let { status.text = it; return }
        try {
            web = WebView(this).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.allowFileAccessFromFileURLs = false
                settings.allowUniversalAccessFromFileURLs = false
                settings.javaScriptCanOpenWindowsAutomatically = false
                settings.setSupportMultipleWindows(false)
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                settings.saveFormData = false
                userAgent = settings.userAgentString.orEmpty()
                removeJavascriptInterface("searchBoxJavaBridge_")
                removeJavascriptInterface("accessibility")
                removeJavascriptInterface("accessibilityTraversal")
                webChromeClient = WebChromeClient()
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = !allowed(request.url.toString())
                    @Deprecated("Legacy WebView callback")
                    override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean = !allowed(url)
                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                        val requestUrl = request.url.toString()
                        if (!allowed(requestUrl)) return WebResourceResponse("text/plain", "UTF-8", "".byteInputStream())
                        cookieTargets.observe(requestUrl)
                        // webViewGetSource sourceRegex: first matching request
                        // is re-fetched with this jar's cookies as the result.
                        if (returnSource && sourceRegex.isNotBlank() && matchedSourceUrl.isEmpty() &&
                            runCatching { Regex(sourceRegex).containsMatchIn(requestUrl) }
                                .getOrDefault(false)) {
                            matchedSourceUrl = requestUrl
                            worker.execute { fetchSourceBody(requestUrl) }
                        }
                        return null
                    }
                    override fun onLoadResource(view: WebView, url: String) { cookieTargets.observe(url) }
                    override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                        if (busy || leaving) return
                        load.start(url)
                        complete.isEnabled = false
                        url?.let(::visit)
                        status.text = "正在打开 ${url?.toHttpUrlOrNull()?.host.orEmpty()}…"
                    }
                    override fun onPageFinished(view: WebView, url: String?) {
                        if (busy || leaving || url == null || !allowed(url) || !load.finish(url)) return
                        visit(url)
                        complete.isEnabled = true
                        if (effectiveEvalJs().isNotBlank() && !evalDone) { evalDone = true; runEvalSync() }
                        val page = url.toHttpUrlOrNull() ?: return
                        status.text = "${page.scheme}://${page.host}:${page.port} · 确认域名，登录后点完成并保存。保存后仍需验证。"
                    }
                    private fun failed() {
                        if (busy || leaving) return
                        load.failed()
                        complete.isEnabled = false
                        status.text = "网页加载失败，尚未保存。可重新打开或取消。"
                    }
                    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                        if (request.isForMainFrame) failed()
                    }
                    override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                        if (request.isForMainFrame) failed()
                    }
                    override fun onRenderProcessGone(
                        view: WebView, detail: android.webkit.RenderProcessGoneDetail,
                    ): Boolean {
                        // 不处理系统会杀整个进程；销毁后提示取消重试，不保存任何会话。
                        failed()
                        if (web === view) web = null
                        runCatching {
                            (view.parent as? android.view.ViewGroup)?.removeView(view)
                            view.destroy()
                        }
                        return true
                    }
                    override fun onReceivedSslError(view: WebView, handler: android.webkit.SslErrorHandler, error: android.net.http.SslError) {
                        handler.cancel()
                        failed()
                    }
                }
            }
            panel.addView(web, LinearLayout.LayoutParams(-1, 0, 1f))
            jar = CookieManager.getInstance().apply { setAcceptCookie(true); setAcceptThirdPartyCookies(web!!, false) }
            // Completion callback is required even when this jar was already empty.
            jar!!.removeAllCookies {
                if (leaving || isFinishing) return@removeAllCookies
                try {
                    check(!jar!!.hasCookies()) { "隔离 Cookie 清理失败" }
                    worker.execute {
                        try {
                            val cookies = ReadingAccountStore.webViewCookies(sourceId, url.toString())
                            handler.post { if (!leaving && !isFinishing) import(cookies, 0) {
                                cookies.forEach { cookieTargets.observe(it.first) }
                                visit(url.toString()); web?.loadUrl(url.toString())
                            } }
                        } catch (_: Exception) { handler.post { status.text = "本源账号读取失败；未打开登录页面，请取消后重试。" } }
                    }
                } catch (_: Exception) { status.text = "隔离 Cookie 清理失败；未打开登录页面，请取消后重试。" }
            }
        } catch (_: Exception) { status.text = "独立登录页面创建失败，请取消后重试。" }
    }
    private fun allowed(url: String): Boolean = url.toHttpUrlOrNull()?.let { it.username.isEmpty() && it.password.isEmpty() } == true
    private fun visit(url: String) { cookieTargets.observe(url) }
    private fun import(cookies: List<Pair<String, String>>, index: Int, done: () -> Unit) {
        if (leaving || isFinishing) return
        try {
        if (index == cookies.size) { jar?.flush(); done(); return }
        val (url, value) = cookies[index]
        jar!!.setCookie(url, value) { accepted ->
            if (!accepted) { status.text = "本源 Cookie 导入失败；请取消后重试。" }
            else import(cookies, index + 1, done)
        }
        } catch (_: Exception) { status.text = "本源会话准备失败，请取消后重试。" }
    }
    private fun result(success: Boolean): Intent {
        val intent = Intent().putExtra(EXTRA_SOURCE_ID, sourceId).putExtra(EXTRA_SUCCESS, success)
        if (evalResult.isNotBlank()) intent.putExtra(EXTRA_EVAL_RESULT, evalResult)
        return intent
    }

    /** JS to evaluate for the return value; blank webView JS means page source. */
    private fun effectiveEvalJs(): String = evalJs.ifBlank {
        if (returnSource) "document.documentElement.outerHTML" else ""
    }

    /** Store an evaluateJavascript raw value (string/object/number) as text. */
    private fun captureEvalResult(raw: String?) {
        val value = runCatching { org.json.JSONTokener(raw ?: "null").nextValue() }.getOrNull()
        val text = when (value) {
            null, org.json.JSONObject.NULL -> ""
            is String -> value
            else -> value.toString()
        }
        // Intent extras ride Binder (~1MiB); cap well below that.
        if (text.isNotBlank()) evalResult = text.take(400_000)
    }

    /** Re-fetch the sourceRegex-matched request with the isolated jar cookies. */
    private fun fetchSourceBody(url: String) {
        try {
            val connection = java.net.URL(url).openConnection() as java.net.HttpURLConnection
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            connection.instanceFollowRedirects = true
            if (userAgent.isNotBlank()) connection.setRequestProperty("User-Agent", userAgent)
            CookieManager.getInstance().getCookie(url)?.takeIf { it.isNotBlank() }
                ?.let { connection.setRequestProperty("Cookie", it) }
            val body = connection.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (out.size() <= 1_200_000) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    out.write(buffer, 0, count)
                }
                out.toString("UTF-8")
            }
            if (body.isNotBlank()) {
                evalResult = body.take(400_000)
                handler.post {
                    if (!leaving && !isFinishing)
                        status.text = "已截获书源请求响应，点完成并保存返回书源脚本。"
                }
            }
        } catch (_: Exception) { /* 页面本身仍可手动完成，eval 结果兜底 */ }
    }
    /** Archive-style login bridge: many sources keep the session in localStorage
     *  (access_token/refresh_token), not cookies. Capture it in this same-origin
     *  WebView and store it source-scoped; only a success flag leaves the process. */
    private fun captureTokens(done: (Boolean) -> Unit) {
        val view = web
        if (view == null) { done(false); return }
        val script = "(function(){try{var o={};['access_token','refresh_token','token','auth_token','accessToken','refreshToken'].forEach(function(k){var v=localStorage.getItem(k);if(v)o[k]=v;});return JSON.stringify(o);}catch(e){return '{}';}})()"
        view.evaluateJavascript(script) { raw ->
            var saved = false
            try {
                val text = org.json.JSONTokener(raw ?: "\"{}\"").nextValue() as? String ?: "{}"
                val tokens = org.json.JSONObject(text)
                val access = listOf("access_token", "accessToken", "token", "auth_token")
                    .firstNotNullOfOrNull { tokens.optString(it).takeIf { v -> v.isNotBlank() } }
                if (access != null && '\n' !in access && '\r' !in access) {
                    val info = org.json.JSONObject().put("access_token", access)
                    listOf("refresh_token", "refreshToken").firstNotNullOfOrNull {
                        tokens.optString(it).takeIf { v -> v.isNotBlank() }
                    }?.let { info.put("refresh_token", it) }
                    worker.execute {
                        runCatching {
                            ReadingAccountStore.register(sourceId, web?.url.orEmpty())
                            ReadingAccountStore.putLoginInfo(sourceId, info.toString())
                            ReadingAccountStore.putLoginHeader(sourceId,
                                org.json.JSONObject().put("Authorization", "Bearer $access").toString())
                        }
                        handler.post { done(true) }
                    }
                    saved = true
                }
            } catch (_: Exception) { }
            if (!saved) done(false)
        }
    }
    private fun runEvalSync() {
        // java.webView(html,url,js): evaluate the source script on the same origin;
        // its return value (or the localStorage token) becomes the login state.
        val view = web ?: return
        status.text = "正在同步登录态…"
        view.evaluateJavascript(effectiveEvalJs()) { raw ->
            captureEvalResult(raw)
            var ok = false
            try {
                val text = org.json.JSONTokener(raw ?: "null").nextValue() as? String
                val tokens = text?.let { runCatching { org.json.JSONObject(it) }.getOrNull() }
                val access = tokens?.optString("access_token")?.takeIf { it.isNotBlank() }
                if (access != null && tokens != null) {
                    ok = true
                    worker.execute {
                        runCatching {
                            ReadingAccountStore.register(sourceId, web?.url.orEmpty())
                            ReadingAccountStore.putLoginInfo(sourceId, tokens.toString())
                            ReadingAccountStore.putLoginHeader(sourceId,
                                org.json.JSONObject().put("Authorization", "Bearer $access").toString())
                        }
                        handler.post {
                            if (!leaving && !isFinishing) {
                                leaving = true
                                setResult(RESULT_OK, result(true).putExtra(EXTRA_HAS_COOKIES, true))
                                cleanup()
                            }
                        }
                    }
                }
            } catch (_: Exception) { }
            if (!ok) captureTokens { captured ->
                if (captured && !leaving && !isFinishing) {
                    leaving = true
                    setResult(RESULT_OK, result(true).putExtra(EXTRA_HAS_COOKIES, true))
                    cleanup()
                } else if (!leaving) status.text = "尚未读取到登录态：请先在本页完成登录，再点完成并保存。"
            }
        }
    }
    private fun save() {
        if (busy || leaving || !complete.isEnabled) return
        busy = true; complete.isEnabled = false
        status.text = "正在保存本源会话…"
        val view = web
        // webView: re-evaluate at finish time so interaction results (captcha,
        // login) are what returns to the script, not the first-load value.
        if (returnSource && view != null && effectiveEvalJs().isNotBlank() &&
            matchedSourceUrl.isEmpty()) {
            view.evaluateJavascript(effectiveEvalJs()) { raw ->
                captureEvalResult(raw)
                captureTokens { tokenSaved -> saveCookies(tokenSaved) }
            }
        } else captureTokens { tokenSaved -> saveCookies(tokenSaved) }
    }
    private fun saveCookies(tokenSaved: Boolean) {
        try {
            jar!!.flush()
            web?.url?.let(::visit)
            val snapshots = cookieTargets.snapshot().associateWith { jar!!.getCookie(it).orEmpty() }
            if (snapshots.values.all { it.isBlank() }) {
                // Pure webView fetch may set no cookie/token; a captured
                // result is still a successful return to the script.
                if (tokenSaved || (returnSource && evalResult.isNotBlank())) {
                    leaving = true
                    setResult(RESULT_OK, result(true).putExtra(EXTRA_HAS_COOKIES, true))
                    cleanup()
                    return
                }
                busy = false; complete.isEnabled = true
                status.text = "尚未读取到登录 Cookie 或登录态。请确认已在官方页面登录后再保存；取消会保留原账号。"
                return
            }
            worker.execute {
                try {
                    synchronized(persistenceGate) {
                        check(!abandoned) { "登录页面已关闭" }
                        ReadingAccountStore.saveWebViewCookies(sourceId, snapshots)
                    }
                    handler.post {
                        if (!leaving && !isFinishing) {
                            leaving = true
                            setResult(RESULT_OK, result(true).putExtra(EXTRA_HAS_COOKIES, true))
                            cleanup()
                        }
                    }
                } catch (_: Exception) { handler.post { if (!leaving) {
                    busy = false; complete.isEnabled = true; status.text = "账号保存失败，未报告成功；请重试或取消。"
                } } }
            }
        } catch (_: Exception) { busy = false; complete.isEnabled = true; status.text = "登录 Cookie 读取失败，尚未保存。" }
    }
    private fun cleanup() {
        // A committed result must not depend on an asynchronous WebView callback.
        val timeout = Runnable { if (!isFinishing && !isDestroyed) finish() }
        handler.postDelayed(timeout, 1500)
        try {
            web?.stopLoading()
            jar?.removeAllCookies {
                if (isFinishing || isDestroyed) return@removeAllCookies
                handler.removeCallbacks(timeout)
                try { jar?.flush() } catch (_: Exception) { /* isolated process exits below */ }
                finish()
            }
        } catch (_: Exception) { finish() }
    }
    private fun cancelLogin() {
        if (leaving || busy) return
        leaving = true; setResult(RESULT_CANCELED, result(false)); finish()
    }
    @Deprecated("Activity back handling")
    override fun onBackPressed() { if (web?.canGoBack() == true && !busy) web?.goBack() else cancelLogin() }
    override fun onDestroy() {
        synchronized(persistenceGate) { abandoned = true }
        leaving = true
        val view = web
        web = null
        runCatching {
            (view?.parent as? android.view.ViewGroup)?.removeView(view)
            view?.stopLoading()
            view?.clearHistory()
            view?.clearCache(true)
        }
        runCatching { view?.destroy() }
        worker.shutdown()
        super.onDestroy()
        // Releases all WebView memory/DOM/session state before another source can claim this suffix.
        if (ownsProcess) handler.postDelayed({ android.os.Process.killProcess(android.os.Process.myPid()) }, 250)
    }
}

internal class LoginLoad {
    private var pending: String? = null
    var started = false
        private set
    fun start(url: String?) { started = true; pending = url?.substringBefore('#') }
    fun failed() { pending = null }
    fun finish(url: String): Boolean = pending == url.substringBefore('#')
}

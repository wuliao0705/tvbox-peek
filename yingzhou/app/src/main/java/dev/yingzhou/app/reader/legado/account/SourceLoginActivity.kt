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
        fun intent(context: Context, sourceId: String, url: String): Intent =
            Intent(context, SourceLoginActivity::class.java).putExtra(EXTRA_SOURCE_ID, sourceId).putExtra(EXTRA_URL, url)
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
    private var ownsProcess = false
    private var leaving = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sourceId = intent.getStringExtra(EXTRA_SOURCE_ID).orEmpty()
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
    private fun result(success: Boolean) = Intent().putExtra(EXTRA_SOURCE_ID, sourceId).putExtra(EXTRA_SUCCESS, success)
    private fun save() {
        if (busy || leaving || !complete.isEnabled) return
        busy = true; complete.isEnabled = false
        status.text = "正在保存本源会话…"
        try {
            jar!!.flush()
            web?.url?.let(::visit)
            val snapshots = cookieTargets.snapshot().associateWith { jar!!.getCookie(it).orEmpty() }
            if (snapshots.values.all { it.isBlank() }) {
                busy = false; complete.isEnabled = true
                status.text = "尚未读取到登录 Cookie。请确认已在官方页面登录后再保存；取消会保留原账号。"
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

package dev.yingzhou.app.push

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import dev.yingzhou.app.subscription.SubscriptionParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Main-looper WebView only; no JS bridge, file access or second media player. */
object PushWebSniffer {
    @SuppressLint("SetJavaScriptEnabled")
    suspend fun sniff(context: Context, url: String, headers: Map<String, String>): PushPayload = withContext(Dispatchers.Main.immediate) {
        var web: WebView? = null
        try {
            withTimeout(20_000) {
                suspendCancellableCoroutine { continuation ->
                    val done = AtomicBoolean(false)
                    val view = WebView(context.applicationContext)
                    web = view
                    // 弱候选（伪装清单）先记下给强候选 1.2 秒宽限；强候选立即采用。
                    val weak = java.util.concurrent.atomic.AtomicReference<Pair<String, Map<String, String>>?>(null)
                    fun finish(target: String, captured: Map<String, String>) {
                        if (!done.compareAndSet(false, true)) return
                        view.post {
                            if (continuation.isActive) {
                                val cookie = CookieManager.getInstance().getCookie(target)
                                val actual = captured + mapOf("User-Agent" to view.settings.userAgentString) +
                                    (if (!cookie.isNullOrBlank()) mapOf("Cookie" to cookie) else emptyMap())
                                continuation.resume(PushPayload(
                                    target, format = SniffCandidateRules.inferFormat(target),
                                    headers = actual))
                            }
                        }
                    }
                    view.settings.apply {
                        javaScriptEnabled = true; domStorageEnabled = true; allowFileAccess = false
                        allowContentAccess = false; setSupportMultipleWindows(false); mediaPlaybackRequiresUserGesture = false
                    }
                    view.webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                            request.url.scheme !in setOf("http", "https")
                        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                            val target = request.url.toString()
                            if (request.isForMainFrame || request.url.scheme !in setOf("http", "https")) return null
                            val accept = request.requestHeaders.entries
                                .firstOrNull { it.key.equals("Accept", true) }?.value.orEmpty()
                            val score = SniffCandidateRules.score(target, accept)
                            if (score < 50 || done.get()) return null
                            val captured = SubscriptionParser.scopedHeaders(url, target, headers) + request.requestHeaders
                            if (score >= 80) {
                                finish(target, captured)
                            } else if (weak.compareAndSet(null, target to captured)) {
                                // 弱候选宽限期：期间来强候选 finish 先赢，弱的自动作废；
                                // 宽限到期仍无强候选就用弱的，不白等满 20 秒。
                                view.postDelayed({
                                    weak.get()?.let { (weakUrl, weakHeaders) -> finish(weakUrl, weakHeaders) }
                                }, 1_200)
                            }
                            // 拦下该请求不让 WebView 真下载媒体浪费流量；正片由 Exo 拉。
                            return WebResourceResponse("text/plain", "UTF-8", java.io.ByteArrayInputStream(ByteArray(0)))
                        }
                        override fun onRenderProcessGone(
                            view: WebView, detail: android.webkit.RenderProcessGoneDetail,
                        ): Boolean {
                            // 不处理系统会杀整个进程；以失败结束本次嗅探，finally 会销毁 WebView。
                            if (done.compareAndSet(false, true) && continuation.isActive) {
                                continuation.resumeWithException(
                                    IllegalStateException("网页渲染进程已退出，请重试"))
                            }
                            return true
                        }
                        override fun onPageFinished(view: WebView, page: String) {
                            // Start an HTML5 media element so pages requiring play() emit their network request.
                            view.evaluateJavascript("document.querySelectorAll('video,audio').forEach(function(v){v.muted=true;v.play().catch(function(){});});", null)
                        }
                    }
                    continuation.invokeOnCancellation { done.set(true); view.post { view.stopLoading() } }
                    view.loadUrl(url, headers)
                }
            }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            throw IllegalStateException("20 秒内未发现可播放媒体；可选择订阅解析服务后重试")
        } finally {
            web?.apply { stopLoading(); loadUrl("about:blank"); clearHistory(); removeAllViews(); destroy() }
        }
    }
}

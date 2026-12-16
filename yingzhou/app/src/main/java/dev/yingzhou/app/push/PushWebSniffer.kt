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
                    view.settings.apply {
                        javaScriptEnabled = true; domStorageEnabled = true; allowFileAccess = false
                        allowContentAccess = false; setSupportMultipleWindows(false); mediaPlaybackRequiresUserGesture = false
                    }
                    view.webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                            request.url.scheme !in setOf("http", "https")
                        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                            val target = request.url.toString()
                            if (!request.isForMainFrame && request.url.scheme in setOf("http", "https") && PushPayloadCodec.isMedia(target) && done.compareAndSet(false, true)) {
                                val captured = SubscriptionParser.scopedHeaders(url, target, headers) + request.requestHeaders
                                view.post {
                                    if (continuation.isActive) {
                                        val cookie = CookieManager.getInstance().getCookie(target)
                                        val actual = captured + mapOf("User-Agent" to view.settings.userAgentString) +
                                            (if (!cookie.isNullOrBlank()) mapOf("Cookie" to cookie) else emptyMap())
                                        continuation.resume(PushPayload(target, headers = actual))
                                    }
                                }
                                return WebResourceResponse("text/plain", "UTF-8", java.io.ByteArrayInputStream(ByteArray(0)))
                            }
                            return null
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

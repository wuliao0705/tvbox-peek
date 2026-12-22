package dev.yingzhou.app.ui.settings

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.yingzhou.app.cloudpan.CloudPanCredentialCheck
import dev.yingzhou.app.cloudpan.CloudPanProvider
import dev.yingzhou.app.cloudpan.CloudPanWebCapture
import dev.yingzhou.app.cloudpan.CloudPanWebLoginSpec
import kotlinx.coroutines.delay

/**
 * 网盘 App 内登录界面：全屏 WebView 打开官方网页版，登录全程不出映舟。
 * - 跳外部 App 的链接（intent://、微信/支付宝/QQ 拉起等）一律拦截留在本页；
 * - 每 1.5 秒检测登录标记（标记 Cookie / 页面 Token），命中自动捕获保存；
 * - 标记不明确的网盘登录后点「完成登录」手动捕获；
 * - 凭据经 onSave 交 CloudPanStore 加密保存，不回显、不进日志。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun CloudPanWebLoginDialog(
    spec: CloudPanWebLoginSpec,
    extraValues: Map<String, String> = emptyMap(),
    onDismiss: () -> Unit,
    onSave: (Map<String, String>) -> Unit,
) {
    var webView by remember { mutableStateOf<WebView?>(null) }
    var rendererEpoch by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf("正在打开${spec.provider.label}官方登录页…") }
    var saved by remember { mutableStateOf(false) }

    fun tryCapture(auto: Boolean) {
        val view = webView ?: return
        if (saved) return
        val jar = CookieManager.getInstance()
        jar.flush()
        val cookie = CloudPanWebCapture.mergeCookies(
            spec.cookieUrls.map { jar.getCookie(it).orEmpty() } +
                listOfNotNull(view.url?.let { jar.getCookie(it) }))
        view.evaluateJavascript(CloudPanWebCapture.captureScript(spec.storageKeys)) { raw ->
            if (saved) return@evaluateJavascript
            val storage = CloudPanWebCapture.parseStorage(raw)
            val cred = CloudPanWebCapture.credential(spec.provider, cookie, storage, auto)
            if (cred == null) {
                if (!auto) status = "还没捕获到登录凭据：请先在本页完成登录（扫码/短信/账号），" +
                    "进入网盘首页后再点「完成登录」。"
                return@evaluateJavascript
            }
            val values = extraValues + cred
            val problem = CloudPanCredentialCheck.check(spec.provider, values)
            if (problem != null) {
                if (!auto) status = "捕获到的凭据不完整：$problem"
                return@evaluateJavascript
            }
            saved = true
            onSave(values)
        }
    }

    // 自动检测登录完成
    LaunchedEffect(webView) {
        if (webView == null) return@LaunchedEffect
        while (!saved) {
            delay(1500)
            tryCapture(auto = true)
        }
    }

    // 22轮39：系统返回先走网页历史，无历史才关弹窗（旧版一按返回
    // 整页关闭，登录中途误触全丢）。
    Dialog(onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false,
            dismissOnBackPress = false)) {
        androidx.activity.compose.BackHandler {
            val view = webView
            if (view != null && view.canGoBack()) view.goBack() else onDismiss()
        }
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onDismiss) { Text("取消") }
                    Column(Modifier.weight(1f)) {
                        Text("${spec.provider.label}登录",
                            style = MaterialTheme.typography.titleMedium)
                        Text(status, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                    }
                    TextButton(onClick = { webView?.reload() }) { Text("刷新") }
                    Button(onClick = { tryCapture(auto = false) }) { Text("完成登录") }
                }
                Spacer(Modifier.height(2.dp))
                androidx.compose.runtime.key(rendererEpoch) {
                AndroidView(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    factory = { context ->
                        // WebView 提供者缺失/更新中时创建抛异常，未兜底即闪退；
                        // 失败给可读提示并留空视图，用户可改粘贴凭据登录。
                        val created = runCatching { WebView(context) }.getOrNull()
                        if (created == null) {
                            status = "本机 WebView 不可用，无法打开登录页；" +
                                "请更新 Android System WebView，或改用粘贴凭据登录。"
                            return@AndroidView android.widget.TextView(context).apply {
                                text = status
                            }
                        }
                        created.apply {
                            // 官方网页版登录须桌面 UA：移动 UA 下夸克/UC 会
                            // 跳移动入口页（h5.sm.cn/broccoli.uc.cn），登录
                            // Cookie 落不到规格域名、自动捕获判定失效。
                            settings.userAgentString =
                                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) " +
                                "AppleWebKit/537.36 (KHTML, like Gecko) " +
                                "Chrome/126.0.0.0 Safari/537.36"
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            settings.javaScriptCanOpenWindowsAutomatically = true
                            settings.setSupportMultipleWindows(false)
                            settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                            settings.saveFormData = false
                            settings.loadWithOverviewMode = true
                            settings.useWideViewPort = true
                            removeJavascriptInterface("searchBoxJavaBridge_")
                            removeJavascriptInterface("accessibility")
                            removeJavascriptInterface("accessibilityTraversal")
                            webChromeClient = WebChromeClient()
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView, request: WebResourceRequest): Boolean {
                                    val scheme = request.url.scheme?.lowercase()
                                    if (scheme == "http" || scheme == "https") return false
                                    // intent://、weixin://、alipays:// 等拉起外部 App 的链接拦截留在本页
                                    status = "已拦截跳转外部 App：请在本页用扫码、短信或账号密码登录。"
                                    return true
                                }
                                override fun onRenderProcessGone(
                                    view: WebView,
                                    detail: android.webkit.RenderProcessGoneDetail,
                                ): Boolean {
                                    // 不处理系统会杀整个进程；重建 WebView 重新打开登录页。
                                    status = "登录页渲染进程已退出，正在重新打开…"
                                    if (webView == view) webView = null
                                    runCatching { view.destroy() }
                                    rendererEpoch++
                                    return true
                                }
                                override fun onPageFinished(view: WebView, url: String?) {
                                    if (!saved) {
                                        status = "在官方页面完成登录后会自动保存；" +
                                            "没自动保存就点右上「完成登录」。"
                                        tryCapture(auto = true)
                                    }
                                }
                            }
                            val jar = CookieManager.getInstance()
                            jar.setAcceptCookie(true)
                            jar.setAcceptThirdPartyCookies(this, true)
                            loadUrl(spec.loginUrl)
                            webView = this
                        }
                    },
                    onRelease = { view ->
                        // 登录态持久化：离开登录页前落盘 Cookie，进程被杀也不丢。
                        runCatching { CookieManager.getInstance().flush() }
                        (view as? WebView)?.let { it.stopLoading(); it.destroy() }
                        if (webView == view) webView = null
                    })
                }
            }
        }
    }
}

/** AList 服务登录规格：登录页就是用户自己的服务地址，捕获其 localStorage token。 */
fun alistWebLoginSpec(server: String): CloudPanWebLoginSpec? {
    val url = server.trim().trimEnd('/')
    if (!url.startsWith("http://") && !url.startsWith("https://")) return null
    return CloudPanWebLoginSpec(CloudPanProvider.ALIST, url,
        cookieUrls = listOf(url), storageKeys = listOf("token", "access_token"))
}

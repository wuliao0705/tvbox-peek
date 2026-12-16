package dev.yingzhou.app.ui.htmlzone

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.yingzhou.app.cloudpan.CloudPanLoginMetaStore
import dev.yingzhou.app.cloudpan.CloudPanStore
import dev.yingzhou.app.ui.SvgIcon
import dev.yingzhou.app.ui.YzPageHeader
import java.io.File
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/**
 * HTML 专区（WebHome 式）：内置/导入的 HTML 页面在 WebView 里观看，
 * 通过 fm 原生桥调用映舟能力（跨域请求、原生播放、网盘、原生搜索、缓存）。
 * 借鉴 WebHTV 的 WebHome + Native SDK 思路，独立实现，未抄其代码。
 * 桥与地址还原见 HtmlBridge.kt。
 */
data class HtmlPage(
    val id: String, val title: String, val subtitle: String,
    val asset: String = "", val file: String = "", val url: String = "",
) {
    val builtin get() = asset.isNotBlank()
}

object HtmlPages {
    val builtin = listOf(
        HtmlPage("builtin:bilibili", "哔哩哔哩", "内置 HTML · 番剧/直播/视频", asset = "htmlzone/bilibili.html"),
        HtmlPage("builtin:youtube", "YouTube", "内置 HTML · 视频/列表", asset = "htmlzone/youtube.html"),
        HtmlPage("builtin:panlian", "盘链", "内置 HTML · 网盘资源聚合", asset = "htmlzone/panlian.html"),
        HtmlPage("builtin:pomo", "Pomo", "内置 HTML · 4K 原盘资源", asset = "htmlzone/pomo.html"),
    )

    private fun dir(context: Context) = File(context.filesDir, "htmlzone").apply { mkdirs() }

    fun imported(context: Context): List<HtmlPage> {
        val meta = File(dir(context), "index.json")
        if (!meta.isFile) return emptyList()
        return runCatching {
            val arr = JSONArray(meta.readText())
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                HtmlPage(
                    o.getString("id"), o.optString("title", "HTML 页面"),
                    o.optString("subtitle", "导入的 HTML"),
                    file = o.optString("file"), url = o.optString("url"),
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun save(context: Context, pages: List<HtmlPage>) {
        val arr = JSONArray()
        pages.forEach { p ->
            arr.put(
                JSONObject().put("id", p.id).put("title", p.title)
                    .put("subtitle", p.subtitle).put("file", p.file).put("url", p.url),
            )
        }
        File(dir(context), "index.json").writeText(arr.toString())
    }

    fun addFile(context: Context, name: String, html: String): HtmlPage {
        val id = "file:" + UUID.randomUUID()
        val f = File(dir(context), id.removePrefix("file:") + ".html")
        f.writeText(html)
        val title = Regex("(?is)<title>(.*?)</title>").find(html)?.groupValues?.get(1)
            ?.trim()?.takeIf { it.isNotBlank() } ?: name.removeSuffix(".html")
        val page = HtmlPage(id, title, "导入文件 · $name", file = f.absolutePath)
        save(context, imported(context) + page)
        return page
    }

    fun addUrl(context: Context, url: String): HtmlPage {
        val page = HtmlPage(
            "url:" + UUID.randomUUID(),
            Uri.parse(url).host ?: "HTML 页面", "链接 · $url", url = url,
        )
        save(context, imported(context) + page)
        return page
    }

    fun remove(context: Context, page: HtmlPage) {
        if (page.file.isNotBlank()) runCatching { File(page.file).delete() }
        save(context, imported(context).filter { it.id != page.id })
    }

    fun html(context: Context, page: HtmlPage): String? = when {
        page.asset.isNotBlank() -> runCatching {
            context.assets.open(page.asset).bufferedReader().readText()
        }.getOrNull()
        page.file.isNotBlank() -> runCatching { File(page.file).readText() }.getOrNull()
        else -> null
    }
}

@Composable
fun HtmlZoneScreen(onSearch: (String) -> Unit) {
    val context = LocalContext.current
    var imported by remember { mutableStateOf(HtmlPages.imported(context)) }
    var open by remember { mutableStateOf<HtmlPage?>(null) }
    var showUrl by remember { mutableStateOf(false) }
    var showPanLogin by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    // 网盘登录状态摘要（只读状态，不碰凭据）：入口卡上如实显示已登录几家。
    var panSummary by remember { mutableStateOf("") }
    fun refreshPanSummary() {
        val store = CloudPanStore(context)
        val states = CloudPanLoginMetaStore(context).states(store)
        val logged = states.filter { store.isConfigured(it.provider) }
        panSummary = if (logged.isEmpty()) {
            "未登录任何网盘 · 盘链/Pomo 的网盘资源播放前需先登录"
        } else {
            "已登录 ${logged.size} 家：" +
                logged.joinToString("、") { it.provider.label.removeSuffix("网盘") } +
                " · 点开管理"
        }
    }
    androidx.compose.runtime.LaunchedEffect(Unit) { refreshPanSummary() }
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) runCatching {
            val name = uri.lastPathSegment?.substringAfterLast('/') ?: "page.html"
            val html = context.contentResolver.openInputStream(uri)
                ?.bufferedReader()?.readText() ?: error("文件读不出来")
            require(html.length <= 8 * 1024 * 1024) { "HTML 文件超过 8MB" }
            HtmlPages.addFile(context, name, html)
            imported = HtmlPages.imported(context)
        }.onFailure { error = it.message ?: "导入失败" }
    }
    Box(Modifier.fillMaxSize()) {
        val page = open
        if (page != null) {
            HtmlViewer(
                page, onBack = { open = null }, onSearch = onSearch,
                onPanLogin = { showPanLogin = true },
            )
        } else {
            if (error.isNotBlank()) AlertDialog(
                onDismissRequest = { error = "" },
                title = { Text("操作未完成") }, text = { Text(error) },
                confirmButton = { TextButton(onClick = { error = "" }) { Text("关闭") } },
            )
            if (showUrl) {
                var draft by remember { mutableStateOf("") }
                AlertDialog(
                    onDismissRequest = { showUrl = false },
                    title = { Text("添加 HTML 链接") },
                    text = {
                        OutlinedTextField(
                            draft, { draft = it },
                            label = { Text("https://…/page.html") }, singleLine = true,
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            val url = draft.trim()
                            if (url.startsWith("http://") || url.startsWith("https://")) {
                                HtmlPages.addUrl(context, url)
                                imported = HtmlPages.imported(context)
                                showUrl = false
                            } else {
                                error = "链接要以 http:// 或 https:// 开头"
                            }
                        }) { Text("添加") }
                    },
                    dismissButton = {
                        TextButton(onClick = { showUrl = false }) { Text("取消") }
                    },
                )
            }
            Column(Modifier.fillMaxSize()) {
                YzPageHeader(
                    "HTML 专区", "WebHome 页面 · 原生播放与搜索",
                    Modifier.statusBarsPadding(),
                ) {
                    TextButton(onClick = { picker.launch(arrayOf("text/html", "text/*", "*/*")) }) {
                        SvgIcon("plus", null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("导入文件")
                    }
                    TextButton(onClick = { showUrl = true }) { Text("添加链接") }
                }
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item(key = "pan-login") {
                        // 网盘登录入口：走已有网盘登录界面/凭据（与设置里同一套）。
                        Card(Modifier.fillMaxWidth().clickable { showPanLogin = true }) {
                            Row(
                                Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                SvgIcon("folder", null, Modifier.size(26.dp))
                                Spacer(Modifier.width(14.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        "网盘登录",
                                        style = MaterialTheme.typography.titleMedium,
                                    )
                                    Text(
                                        panSummary,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Text(
                                    "去登录",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                    items(HtmlPages.builtin + imported, key = { it.id }) { item ->
                        Card(Modifier.fillMaxWidth().clickable { open = item }) {
                            Row(
                                Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                SvgIcon("globe", null, Modifier.size(26.dp))
                                Spacer(Modifier.width(14.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(item.title, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        item.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (!item.builtin) IconButton(onClick = {
                                    HtmlPages.remove(context, item)
                                    imported = HtmlPages.imported(context)
                                }) { SvgIcon("trash", "删除", Modifier.size(20.dp)) }
                            }
                        }
                    }
                    item {
                        Text(
                            "页面里的播放会走映舟原生播放器（解析页/分享页先还原直链再播），" +
                                "搜索走原生聚合搜索；跨域请求由 App 代发并自动重试。" +
                                "导入的 HTML 与内置页同等能力，只导入你信任的页面。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        if (showPanLogin) {
            // 覆盖层打开已有网盘登录界面：底下页面不销毁，登录完回来状态还在。
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                dev.yingzhou.app.ui.settings.CloudPanScreen(onBack = {
                    showPanLogin = false
                    refreshPanSummary()
                })
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun HtmlViewer(
    page: HtmlPage, onBack: () -> Unit, onSearch: (String) -> Unit,
    onPanLogin: () -> Unit,
) {
    val context = LocalContext.current
    var webView by remember { mutableStateOf<WebView?>(null) }
    var session by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf("") }
    // 用户主动关闭页面才销毁 WebView；跳播放页时组合退出但保活，
    // 切集还要回调页面 resolver 还原地址（见 HtmlResolverRegistry）。
    var userClosed by remember { mutableStateOf(false) }
    fun close() {
        userClosed = true
        webView?.let { HtmlResolverRegistry.release(it) }
        onBack()
    }
    BackHandler {
        val wv = webView
        if (wv != null && wv.canGoBack()) wv.goBack() else close()
    }
    Column(Modifier.fillMaxSize()) {
        YzPageHeader(page.title, page.subtitle, Modifier.statusBarsPadding()) {
            TextButton(onClick = onPanLogin) { Text("网盘登录") }
            IconButton(onClick = { webView?.reload() }) {
                SvgIcon("refresh", "刷新", Modifier.size(20.dp))
            }
            IconButton(onClick = { close() }) {
                SvgIcon("close", "关闭", Modifier.size(20.dp))
            }
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (failed.isNotBlank()) Text(
            failed, Modifier.padding(16.dp),
            color = MaterialTheme.colorScheme.error,
        )
        AndroidView(factory = { ctx ->
            WebView(ctx).apply {
                webView = this
                session = HtmlResolverRegistry.attach(this)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.databaseEnabled = true
                settings.mediaPlaybackRequiresUserGesture = false
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                // 与 fm.req 默认 UA 一致，页面 fetch 与代发请求不被站点区别对待。
                settings.userAgentString = HtmlReqPolicy.DEFAULT_UA
                runCatching {
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                }
                addJavascriptInterface(
                    HtmlBridge(ctx, { webView }, { session }, onSearch) { onPanLogin() },
                    "YingzhouHtml",
                )
                webChromeClient = WebChromeClient()
                webViewClient = object : WebViewClient() {
                    override fun onPageStarted(
                        view: WebView, url: String?,
                        favicon: android.graphics.Bitmap?,
                    ) {
                        loading = true
                    }

                    override fun onPageFinished(view: WebView, url: String?) {
                        loading = false
                        view.evaluateJavascript(HtmlBridgeScript.JS, null)
                    }

                    override fun onReceivedError(
                        view: WebView, request: WebResourceRequest,
                        error: WebResourceError,
                    ) {
                        if (request.isForMainFrame) {
                            loading = false
                            failed = "页面加载失败：${error.description}"
                        }
                    }

                    override fun shouldOverrideUrlLoading(
                        view: WebView,
                        request: WebResourceRequest,
                    ): Boolean {
                        val url = request.url.toString()
                        if (url.startsWith("http://") || url.startsWith("https://") ||
                            url.startsWith("about:") || url.startsWith("data:")
                        ) {
                            return false
                        }
                        return true
                    }
                }
                val html = HtmlPages.html(ctx, page)
                if (html != null) {
                    loadDataWithBaseURL(
                        "https://htmlzone.yingzhou.local/",
                        HtmlBridgeScript.inject(html), "text/html", "utf-8", null,
                    )
                } else if (page.url.isNotBlank()) {
                    loadUrl(page.url)
                } else {
                    failed = "页面内容不存在，可能已被删除"
                }
            }
        }, modifier = Modifier.fillMaxSize())
    }
    DisposableEffect(Unit) {
        onDispose {
            val view = webView
            // 保活中（已起播/待切集解析）不销毁；用户主动关闭才销毁。
            if (view != null && (userClosed || !HtmlResolverRegistry.isRetained(view))) {
                view.destroy()
            }
        }
    }
}

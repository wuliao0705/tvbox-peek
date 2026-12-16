package dev.yingzhou.app.ui.htmlzone

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.webkit.*
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.yingzhou.app.data.*
import dev.yingzhou.app.net.SharedHttp
import dev.yingzhou.app.player.*
import dev.yingzhou.app.ui.SvgIcon
import dev.yingzhou.app.ui.YzPageHeader
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * HTML 专区（WebHome 式）：内置/导入的 HTML 页面在 WebView 里观看，
 * 通过 fm 原生桥调用映舟能力（跨域请求、原生播放、原生搜索、缓存）。
 * 借鉴 WebHTV 的 WebHome + Native SDK 思路，独立实现，未抄其代码。
 */
data class HtmlPage(val id: String, val title: String, val subtitle: String,
    val asset: String = "", val file: String = "", val url: String = "") {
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
                HtmlPage(o.getString("id"), o.optString("title", "HTML 页面"),
                    o.optString("subtitle", "导入的 HTML"),
                    file = o.optString("file"), url = o.optString("url"))
            }
        }.getOrDefault(emptyList())
    }
    private fun save(context: Context, pages: List<HtmlPage>) {
        val arr = JSONArray()
        pages.forEach { p -> arr.put(JSONObject().put("id", p.id).put("title", p.title)
            .put("subtitle", p.subtitle).put("file", p.file).put("url", p.url)) }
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
        val page = HtmlPage("url:" + UUID.randomUUID(),
            Uri.parse(url).host ?: "HTML 页面", "链接 · $url", url = url)
        save(context, imported(context) + page)
        return page
    }
    fun remove(context: Context, page: HtmlPage) {
        if (page.file.isNotBlank()) runCatching { File(page.file).delete() }
        save(context, imported(context).filter { it.id != page.id })
    }
    fun html(context: Context, page: HtmlPage): String? = when {
        page.asset.isNotBlank() -> runCatching {
            context.assets.open(page.asset).bufferedReader().readText() }.getOrNull()
        page.file.isNotBlank() -> runCatching { File(page.file).readText() }.getOrNull()
        else -> null
    }
}

/** fm 桥注入脚本：页面脚本运行前装好 window.fm / fongmiClient。 */
object HtmlBridgeScript {
    fun inject(html: String): String {
        val script = "<script>" + JS + "</script>"
        val head = Regex("(?i)<head[^>]*>").find(html)
        return if (head != null) html.replaceRange(head.range.last + 1, head.range.last + 1, script)
        else script + html
    }
    // 注意：不用 $ 模板字面量，避免 Kotlin 字符串插值问题。
    val JS = """
(function(){
 if(window.fm&&window.fm.__yingzhou)return;
 var seq=0,pending={};
 window.__yzCb=function(id,ok,payload){var p=pending[id];if(!p)return;delete pending[id];
   if(ok)p.resolve(payload);else p.reject(new Error(payload&&payload.message||'请求失败'));};
 function call(method,args){return new Promise(function(resolve,reject){
   var id='r'+(++seq);pending[id]={resolve:resolve,reject:reject};
   try{YingzhouHtml.call(id,method,JSON.stringify(args||{}));}
   catch(e){delete pending[id];reject(e);}});}
 function cacheGet(k,ns){try{var v=localStorage.getItem('yz:'+(ns||'')+':'+k);
   return Promise.resolve(v==null?null:JSON.parse(v));}catch(e){return Promise.resolve(null);}}
 function cacheSet(k,v,ns){try{localStorage.setItem('yz:'+(ns||'')+':'+k,JSON.stringify(v));}catch(e){}
   return Promise.resolve(true);}
 var fm={__yingzhou:true,
  req:function(url,opt){return call('req',{url:url,opt:opt||{}});},
  play:function(url,title,opt){return call('play',{url:url,title:title||'',opt:opt||{}});},
  playUrl:function(url,title,opt){return call('play',{url:url,title:title||'',opt:opt||{}});},
  playVod:function(vod){return call('vod',{vod:vod||{}});},
  vodInline:function(vod){return call('vod',{vod:vod||{}});},
  search:function(kw,opt){return call('search',{kw:kw,opt:opt||{}});},
  config:function(){return Promise.resolve({driveCheck:false,app:'yingzhou'});},
  cache:{get:cacheGet,set:cacheSet,
    remove:function(k,ns){try{localStorage.removeItem('yz:'+(ns||'')+':'+k);}catch(e){}return Promise.resolve(true);}},
  ui:{setChrome:function(){return Promise.resolve(true);},
      toast:function(m){try{YingzhouHtml.toast(String(m||''));}catch(e){}return Promise.resolve(true);}},
  pan:{check:function(items){return Promise.resolve((items||[]).map(function(i){
        return {url:i&&i.url||'',valid:null,status:'unknown'};}));},
       play:function(p){return call('panPlay',{payload:p||{}});}},
  ext:{log:function(){return Promise.resolve(true);}},
  res:function(url){return url;},
  preloadArtwork:function(){return Promise.resolve(true);},
  ctrl:function(){return Promise.resolve(true);}};
 fm.video={play:function(v){return fm.playVod(v);}};
 fm.player={play:function(v){return fm.playVod(v);}};
 window.fm=fm;window.fongmiBridge=fm;window.fongmi=fm;
 window.fongmiClient={isLeanback:false,isMobile:true,app:'yingzhou'};
})();
""".trimIndent()
}

/** HTML 页面起播：多集保留选集，单集直达播放器。 */
object HtmlPlayback {
    suspend fun play(context: Context, title: String, pic: String,
        groupName: String, episodes: List<Pair<String, String>>,
        headers: Map<String, String>, mark: String = "") {
        require(episodes.isNotEmpty()) { "没有可播放的集数" }
        val headerJson = JSONObject(headers as Map<*, *>).toString()
        val eps = episodes.map { (name, url) ->
            Episode(name.ifBlank { title }, url + "\u0001" + headerJson) }
        val index = eps.indexOfFirst { it.name == mark }.coerceAtLeast(0)
        val id = "html-" + UUID.randomUUID()
        val vod = Vod(vodId = id, vodName = title.ifBlank { "HTML 播放" }, vodPic = pic,
            vodRemarks = "HTML 专区", typeName = "HTML", vodPlayFrom = groupName)
        val item = PlaybackItem(vod.vodName, eps[index].name,
            PlayerData(url = episodes[index].second, header = headers),
            "html:$id", id, 0, index, eps[index].url, 0, vod,
            listOf(PlayGroup(groupName.ifBlank { "HTML" }, eps)), "",
            sourceKind = "HTML")
        withContext(Dispatchers.Main.immediate) {
            val connection = PlaybackConnection(context)
            try {
                connection.bind()
                val service = withTimeout(8_000) { connection.service.filterNotNull().first() }
                service.accept(item)
                PlaybackNavigation.requestActive()
            } finally { connection.close() }
        }
    }
    fun resolveToken(token: String): PlayerData {
        val parts = token.split("\u0001", limit = 2)
        val headers = if (parts.size > 1) runCatching {
            val o = JSONObject(parts[1]); buildMap { o.keys().forEach { put(it, o.optString(it)) } }
        }.getOrDefault(emptyMap()) else emptyMap()
        return PlayerData(url = parts[0], header = headers)
    }
}

private class HtmlBridge(
    private val context: Context,
    private val webView: () -> WebView?,
    private val onSearch: (String) -> Unit,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private fun reply(id: String, ok: Boolean, payload: String) {
        webView()?.post {
            webView()?.evaluateJavascript(
                "window.__yzCb&&__yzCb(${JSONObject.quote(id)},$ok,$payload)", null)
        }
    }
    @JavascriptInterface fun toast(message: String) {
        webView()?.post { Toast.makeText(context, message, Toast.LENGTH_SHORT).show() }
    }
    @JavascriptInterface fun call(id: String, method: String, argsJson: String) {
        scope.launch {
            try {
                val args = JSONObject(argsJson)
                val result: String = when (method) {
                    "req" -> req(args)
                    "play" -> { play(args); "true" }
                    "vod" -> { vod(args.optJSONObject("vod") ?: JSONObject()); "true" }
                    "panPlay" -> { panPlay(args.optJSONObject("payload") ?: JSONObject()); "true" }
                    "search" -> {
                        val kw = args.optString("kw")
                        withContext(Dispatchers.Main) { onSearch(kw) }; "true"
                    }
                    else -> "true"
                }
                reply(id, true, result)
            } catch (e: Throwable) {
                reply(id, false, JSONObject().put("message",
                    e.message ?: "操作失败").toString())
            }
        }
    }
    private fun req(args: JSONObject): String {
        val url = args.getString("url")
        require(url.startsWith("http://") || url.startsWith("https://")) { "只支持 http/https 请求" }
        val opt = args.optJSONObject("opt") ?: JSONObject()
        val method = opt.optString("method", "GET").uppercase()
        val timeout = opt.optLong("timeout", 20).coerceIn(3, 60)
        val builder = Request.Builder().url(url)
        opt.optJSONObject("headers")?.let { h ->
            h.keys().forEach { k -> runCatching { builder.header(k, h.optString(k)) } }
        }
        if (builder.build().header("User-Agent") == null) builder.header("User-Agent",
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/120.0 Mobile Safari/537.36")
        val body = opt.optString("body")
        if (method != "GET" && method != "HEAD") {
            val type = opt.optJSONObject("headers")?.optString("Content-Type")
                ?.toMediaTypeOrNull() ?: "application/json; charset=utf-8".toMediaTypeOrNull()
            builder.method(method, body.toRequestBody(type))
        }
        val client = SharedHttp.builder()
            .connectTimeout(timeout, TimeUnit.SECONDS)
            .readTimeout(timeout, TimeUnit.SECONDS).build()
        client.newCall(builder.build()).execute().use { resp ->
            val text = resp.body?.string().orEmpty().take(8 * 1024 * 1024)
            val bodyValue: Any = if (opt.optString("responseType") == "json") {
                runCatching { JSONObject(text) as Any }
                    .getOrElse { runCatching { JSONArray(text) as Any }.getOrDefault(text) }
            } else text
            val headers = JSONObject()
            resp.headers.forEach { (k, v) -> headers.put(k, v) }
            return JSONObject().put("ok", resp.isSuccessful).put("status", resp.code)
                .put("url", resp.request.url.toString()).put("headers", headers)
                .put("body", bodyValue).put("text", text).put("data", bodyValue).toString()
        }
    }
    private fun headersOf(opt: JSONObject?): Map<String, String> {
        val out = linkedMapOf<String, String>()
        listOf("headers", "header").forEach { key ->
            opt?.optJSONObject(key)?.let { h -> h.keys().forEach { out[it] = h.optString(it) } }
        }
        opt?.optString("referer")?.takeIf { it.isNotBlank() }?.let { out["Referer"] = it }
        return out
    }
    private suspend fun play(args: JSONObject) {
        val url = args.optString("url")
        require(url.isNotBlank()) { "播放地址为空" }
        val opt = args.optJSONObject("opt")
        HtmlPlayback.play(context, args.optString("title").ifBlank { "HTML 播放" },
            opt?.optString("pic").orEmpty(), "HTML",
            listOf(args.optString("title").ifBlank { "播放" } to url), headersOf(opt))
    }
    private suspend fun vod(v: JSONObject) {
        val title = v.optString("vod_name").ifBlank { v.optString("title", "HTML 播放") }
        val pic = v.optString("vod_pic").ifBlank { v.optString("pic") }
        val group = v.optString("vod_play_from").ifBlank { "HTML" }
        val episodes = mutableListOf<Pair<String, String>>()
        v.optJSONArray("episodes")?.let { arr ->
            for (i in 0 until arr.length()) {
                val e = arr.optJSONObject(i) ?: continue
                val url = e.optString("url")
                if (url.isNotBlank()) episodes += e.optString("name", "第${i + 1}集") to url
            }
        }
        if (episodes.isEmpty()) {
            val url = v.optString("url").ifBlank { v.optString("playUrl") }
            if (url.isNotBlank()) episodes += title to url
        }
        require(episodes.isNotEmpty()) { "页面没有给出可播放地址" }
        HtmlPlayback.play(context, title, pic, group, episodes,
            headersOf(v), v.optString("mark"))
    }
    private suspend fun panPlay(p: JSONObject) {
        val url = p.optString("url")
        require(url.isNotBlank()) { "网盘链接为空" }
        // 网盘分享链交给推送解析链路（网盘登录/直链解析在那边）。
        dev.yingzhou.app.push.PushPlayback.play(context,
            dev.yingzhou.app.push.PushPayload(url,
                p.optString("title").ifBlank { "网盘播放" }),
            url, dev.yingzhou.app.push.PushMode.CLOUD)
    }
}

@Composable
fun HtmlZoneScreen(onSearch: (String) -> Unit) {
    val context = LocalContext.current
    var imported by remember { mutableStateOf(HtmlPages.imported(context)) }
    var open by remember { mutableStateOf<HtmlPage?>(null) }
    var showUrl by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching {
            val name = uri.lastPathSegment?.substringAfterLast('/') ?: "page.html"
            val html = context.contentResolver.openInputStream(uri)
                ?.bufferedReader()?.readText() ?: error("文件读不出来")
            require(html.length <= 8 * 1024 * 1024) { "HTML 文件超过 8MB" }
            HtmlPages.addFile(context, name, html)
            imported = HtmlPages.imported(context)
        }.onFailure { error = it.message ?: "导入失败" }
    }
    open?.let { page ->
        HtmlViewer(page, onBack = { open = null }, onSearch = onSearch)
        return
    }
    if (error.isNotBlank()) AlertDialog(onDismissRequest = { error = "" },
        title = { Text("操作未完成") }, text = { Text(error) },
        confirmButton = { TextButton(onClick = { error = "" }) { Text("关闭") } })
    if (showUrl) {
        var draft by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { showUrl = false },
            title = { Text("添加 HTML 链接") },
            text = { OutlinedTextField(draft, { draft = it },
                label = { Text("https://…/page.html") }, singleLine = true) },
            confirmButton = { TextButton(onClick = {
                val url = draft.trim()
                if (url.startsWith("http://") || url.startsWith("https://")) {
                    HtmlPages.addUrl(context, url); imported = HtmlPages.imported(context)
                    showUrl = false
                } else error = "链接要以 http:// 或 https:// 开头"
            }) { Text("添加") } },
            dismissButton = { TextButton(onClick = { showUrl = false }) { Text("取消") } })
    }
    Column(Modifier.fillMaxSize()) {
        YzPageHeader("HTML 专区", "WebHome 页面 · 原生播放与搜索",
            Modifier.statusBarsPadding()) {
            TextButton(onClick = { picker.launch(arrayOf("text/html", "text/*", "*/*")) }) {
                SvgIcon("plus", null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                Text("导入文件")
            }
            TextButton(onClick = { showUrl = true }) { Text("添加链接") }
        }
        LazyColumn(Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(HtmlPages.builtin + imported, key = { it.id }) { page ->
                Card(Modifier.fillMaxWidth().clickable { open = page }) {
                    Row(Modifier.padding(16.dp), verticalAlignment =
                        androidx.compose.ui.Alignment.CenterVertically) {
                        SvgIcon("globe", null, Modifier.size(26.dp))
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(page.title, style = MaterialTheme.typography.titleMedium)
                            Text(page.subtitle, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (!page.builtin) IconButton(onClick = {
                            HtmlPages.remove(context, page)
                            imported = HtmlPages.imported(context)
                        }) { SvgIcon("trash", "删除", Modifier.size(20.dp)) }
                    }
                }
            }
            item {
                Text("页面里的播放会走映舟原生播放器，搜索走原生聚合搜索；" +
                    "跨域请求由 App 代发。导入的 HTML 与内置页同等能力，只导入你信任的页面。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun HtmlViewer(page: HtmlPage, onBack: () -> Unit, onSearch: (String) -> Unit) {
    val context = LocalContext.current
    var webView by remember { mutableStateOf<WebView?>(null) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf("") }
    BackHandler {
        val wv = webView
        if (wv != null && wv.canGoBack()) wv.goBack() else onBack()
    }
    Column(Modifier.fillMaxSize()) {
        YzPageHeader(page.title, page.subtitle, Modifier.statusBarsPadding()) {
            IconButton(onClick = { webView?.reload() }) {
                SvgIcon("refresh", "刷新", Modifier.size(20.dp)) }
            IconButton(onClick = onBack) { SvgIcon("close", "关闭", Modifier.size(20.dp)) }
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (failed.isNotBlank()) Text(failed, Modifier.padding(16.dp),
            color = MaterialTheme.colorScheme.error)
        AndroidView(factory = { ctx ->
            WebView(ctx).apply {
                webView = this
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.mediaPlaybackRequiresUserGesture = false
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                settings.userAgentString = settings.userAgentString
                addJavascriptInterface(HtmlBridge(ctx, { webView }, onSearch), "YingzhouHtml")
                webChromeClient = WebChromeClient()
                webViewClient = object : WebViewClient() {
                    override fun onPageStarted(view: WebView, url: String?,
                        favicon: android.graphics.Bitmap?) { loading = true }
                    override fun onPageFinished(view: WebView, url: String?) {
                        loading = false
                        view.evaluateJavascript(HtmlBridgeScript.JS, null)
                    }
                    override fun onReceivedError(view: WebView, request: WebResourceRequest,
                        error: WebResourceError) {
                        if (request.isForMainFrame) {
                            loading = false
                            failed = "页面加载失败：${error.description}"
                        }
                    }
                    override fun shouldOverrideUrlLoading(view: WebView,
                        request: WebResourceRequest): Boolean {
                        val url = request.url.toString()
                        if (url.startsWith("http://") || url.startsWith("https://") ||
                            url.startsWith("about:") || url.startsWith("data:")) return false
                        return true
                    }
                }
                val html = HtmlPages.html(ctx, page)
                if (html != null) {
                    loadDataWithBaseURL("https://htmlzone.yingzhou.local/",
                        HtmlBridgeScript.inject(html), "text/html", "utf-8", null)
                } else if (page.url.isNotBlank()) loadUrl(page.url)
                else failed = "页面内容不存在，可能已被删除"
            }
        }, modifier = Modifier.fillMaxSize())
    }
    DisposableEffect(Unit) { onDispose { webView?.destroy() } }
}

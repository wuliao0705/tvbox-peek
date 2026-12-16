package dev.yingzhou.app.reader.legado.account

import dev.yingzhou.app.reader.legado.BookRules
import dev.yingzhou.app.reader.legado.LegadoStore
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicLong

/** Explicit source actions only. The current page keeps its exact source id throughout. */
data class ReadingPage(val id: Long, val sourceId: String, val url: String, val title: String,
    val html: String = "", val webJs: String = "", val config: String = "", val evalOnly: Boolean = false)
object ReadingActions {
    private val ids = AtomicLong()
    private val history = java.util.ArrayDeque<ReadingPage>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _page = MutableStateFlow<ReadingPage?>(null)
    val page = _page.asStateFlow()
    private val _accountRequest = MutableStateFlow<String?>(null)
    val accountRequest = _accountRequest.asStateFlow()
    fun closeAccount() { _accountRequest.value = null }
    private val _message = MutableStateFlow("")
    val message = _message.asStateFlow()
    private val _revision = MutableStateFlow(0L)
    val revision = _revision.asStateFlow()
    @Volatile var changedSource: String = ""
        private set
    @Synchronized fun changed(sourceId: String) { changedSource = sourceId; _revision.value++ }
    // Explicit chapter-content refresh (java.refreshContent / login saved),
    // kept apart from generic changed() so closing a comment panel does not
    // refetch the chapter, while appearance/login changes still reload it.
    private val _contentRefresh = MutableStateFlow(0L)
    val contentRefresh = _contentRefresh.asStateFlow()
    @Volatile var contentRefreshSource: String = ""
        private set
    @Synchronized fun requestContentRefresh(sourceId: String) {
        contentRefreshSource = sourceId; _contentRefresh.value++; changed(sourceId)
    }
    fun message(text: String) { _message.value = text.take(300) }
    fun clearMessage() { _message.value = "" }
    @Synchronized fun dismiss(id: Long, notify: Boolean = true) {
        val current = _page.value
        if (current?.id == id) {
            val source = current.sourceId
            _page.value = if (history.isEmpty()) null else history.removeLast()
            if (notify && _page.value == null) changed(source)
        }
    }
    @Synchronized private fun open(page: ReadingPage) {
        _page.value?.let { old ->
            if (old.sourceId != page.sourceId) history.clear()
            else if (old.html.isNotBlank()) { if (history.size >= 5) history.removeFirst(); history.addLast(old) }
        }
        _page.value = page
    }
    fun pageCurrent(id: Long): Boolean = _page.value?.id == id
    suspend fun execute(sourceId: String, script: String, context: Map<String, Any?> = emptyMap(), expectedPage: Long? = null): JSONObject {
        if (expectedPage != null && _page.value?.id != expectedPage) throw CancellationException("页面已关闭")
        val data = BookRules.action(sourceId, script, context)
        currentCoroutineContext().ensureActive()
        if (expectedPage == null || _page.value?.id == expectedPage) accept(sourceId, data)
        return data
    }
    fun launch(sourceId: String, script: String, context: Map<String, Any?> = emptyMap()) {
        scope.launch { try { execute(sourceId, script, context) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { message("书源操作未完成，请检查登录状态或重新打开") } }
    }
    @Synchronized fun accept(sourceId: String, data: JSONObject, propagateRefresh: Boolean = true) {
        val events = data.optJSONArray("events")
        if (events != null) for (i in 0 until minOf(events.length(), 12)) {
            val event = events.optJSONObject(i) ?: continue
            when (event.optString("type")) {
                "toast" -> message(event.optString("title").take(240))
                "startBrowser", "startBrowserAwait", "startBrowserDp", "showBrowser", "showReadingBrowser", "open", "openUrl", "webView", "webview" -> {
                    val url = event.optString("url")
                    if (event.optString("type") == "open" && url == "login") {
                        _accountRequest.value = sourceId; continue
                    }
                    if (!url.startsWith("https://", true) && !url.startsWith("http://", true)) {
                        message("书源请求的页面地址格式暂不支持"); continue
                    }
                    val evalOnly = event.optString("type") in setOf("webView", "webview")
                    open(ReadingPage(ids.incrementAndGet(), sourceId, url,
                        event.optString("title").takeIf { it.isNotBlank() && !it.contains('<') }?.take(80) ?: "书源阅读空间",
                        if (evalOnly) "" else event.optString("html").take(1_200_000),
                        event.optString("webJs", event.optString("script")).take(100_000),
                        event.optString("config").take(4000), evalOnly))
                }
                "reLoginView", "upLoginData" -> if (propagateRefresh) changed(sourceId)
                "refreshContent", "refreshBookToc", "refreshBookInfo", "refreshTocUrl" ->
                    if (propagateRefresh) requestContentRefresh(sourceId)
                "getVerificationCode" -> message("此书源需要验证码，请在书源登录页完成验证后重试")
                "copyText" -> scope.launch(Dispatchers.Main) {
                    val app = dev.yingzhou.app.YingzhouApp.instance
                    val text = event.optString("url").take(200_000)
                    (app.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager)
                        ?.setPrimaryClip(android.content.ClipData.newPlainText("书源文本", text))
                    message("已复制书源文本")
                }
                "openVideoPlayer" -> playMedia(sourceId, event)
                "showPhoto" -> message("图片可在正文或图集阅读器中查看")
                "searchBook" -> message("书源请求搜索："+event.optString("title").take(80)+"（请在阅读搜索中输入）")
            }
        }
        if (propagateRefresh && data.optBoolean("refresh")) changed(sourceId)
    }
    private fun playMedia(sourceId: String, event: JSONObject) {
        scope.launch {
            try {
                val raw = event.optString("url")
                val split = Regex(",\\s*\\{").find(raw)
                val url = dev.yingzhou.app.reader.legado.runtime.RuntimeHttp.checkedUrl(if (split == null) raw else raw.substring(0, split.range.first))
                val options = if (split == null) JSONObject() else JSONObject(raw.substring(split.range.first + 1))
                require(options.optString("method", "GET").equals("GET", true) && options.optString("body").isBlank())
                val headers = dev.yingzhou.app.reader.legado.runtime.RuntimeHttp.headers(options.optJSONObject("headers") ?: options.optJSONObject("header")) +
                    ReadingAccountStore.headersFor(sourceId, url)
                val payload = dev.yingzhou.app.push.PushPayload(url, event.optString("title").ifBlank { "书源媒体" },
                    options.optString("format", options.optString("mimeType")), headers)
                dev.yingzhou.app.push.PushPlayback.play(dev.yingzhou.app.YingzhouApp.instance, payload, url, dev.yingzhou.app.push.PushMode.DIRECT)
                synchronized(this@ReadingActions) { history.clear(); _page.value = null }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { message("书源媒体尚未打开，请检查地址或返回条目重试") }
        }
    }
    suspend fun loginEntry(sourceId: String, context: Map<String, Any?> = emptyMap()): JSONObject = withContext(Dispatchers.IO) {
        val definition = definition(sourceId)
        val entry = definition.optString("loginUrl")
        require(entry.isNotBlank()) { "书源未声明登录入口" }
        val base = definition.optString("bookSourceUrl")
        val target = SourceLoginRules.url(entry, base)
        val data = if (target != null) JSONObject().put("value", target) else {
            // action() normally evaluates loginUrl before the requested action. Remove it here
            // and evaluate its completion value once, supporting both login() and JS-returned URLs.
            ReadingAccountStore.register(sourceId, base)
            runInterruptible(Dispatchers.IO) {
                dev.yingzhou.app.reader.legado.runtime.LegadoRuntime(sourceId, SourceLoginRules.withoutEntry(definition),
                    BookRules.runtimeState, BookRules.runtimeTransport).action(SourceLoginRules.script(entry), context)
            }
        }
        SourceLoginRules.url(data.optString("value"), base)?.let { resolved ->
            val events = data.optJSONArray("events") ?: org.json.JSONArray().also { data.put("events", it) }
            if (events.length() == 0) events.put(JSONObject().put("type", "startBrowser").put("url", resolved).put("title", "书源登录"))
        }
        accept(sourceId, data)
        data
    }
    suspend fun loginUi(sourceId: String): JSONObject = BookRules.call(sourceId, "loginUi")
    suspend fun definition(sourceId: String) = JSONObject(LegadoStore.read(sourceId))
}

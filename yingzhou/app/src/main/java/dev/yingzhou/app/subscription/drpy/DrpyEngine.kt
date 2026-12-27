package dev.yingzhou.app.subscription.drpy

import dev.yingzhou.app.data.HomeData
import dev.yingzhou.app.data.PageData
import dev.yingzhou.app.data.PlayerData
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.data.VodClass
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.mozilla.javascript.BaseFunction
import org.mozilla.javascript.Context
import org.mozilla.javascript.ContextFactory
import org.mozilla.javascript.Function
import org.mozilla.javascript.NativeArray
import org.mozilla.javascript.NativeObject
import org.mozilla.javascript.Scriptable
import org.mozilla.javascript.ScriptableObject
import org.mozilla.javascript.Undefined
import java.util.concurrent.TimeUnit

// drpy 经典规则引擎：Rhino 沙箱（ClassShutter 全拒、指令预算+墙钟超时）
// + jsoup 选择器（pdfh/pdfa/pd）+ 同步 request()。
// 只跑字符串选择器与同步函数形态；async/cheerio/模块形态由
// DrpyRules.unsupportedFeature 先行明示拒绝，不进引擎假装能播。
// 网络走注入 fetcher（默认 OkHttp），单测可换假 fetcher 不联网。

fun interface DrpyFetcher {
    fun fetch(url: String, headers: Map<String, String>, method: String, body: String): String
}

class DrpyException(message: String) : Exception(message)

class DrpyEngine(
    private val script: String,
    private val extend: String = "",
    private val fetcher: DrpyFetcher = defaultFetcher(),
    private val timeoutMs: Long = 20_000,
) {
    private class Limit : RuntimeException("drpy 执行超时")

    private inner class BudgetFactory(private val deadlineNanos: Long) : ContextFactory() {
        override fun makeContext(): Context = super.makeContext().apply {
            optimizationLevel = -1
            languageVersion = Context.VERSION_ES6
            setClassShutter { false }
            instructionObserverThreshold = 10_000
            maximumInterpreterStackDepth = 1000
        }
        override fun observeInstructionCount(cx: Context, instructionCount: Int) {
            if (Thread.currentThread().isInterrupted || System.nanoTime() > deadlineNanos) throw Limit()
        }
    }

    private val localStore = mutableMapOf<String, String>()
    @Volatile private var scope: Scriptable? = null
    @Volatile private var rule: Scriptable? = null

    val host: String get() = synchronized(this) { ensureRule(); ruleString("host") }
    val title: String get() = synchronized(this) { ensureRule(); ruleString("title") }

    // ---- 对外操作（调用方切 IO 线程；引擎内同步串行防 scope 竞态） ----

    @Synchronized
    fun home(): HomeData {
        ensureRule()
        runPreprocess()
        val classes = classes()
        val recommend = ruleValue("推荐")
        val list = when {
            recommend is String && recommend.isNotBlank() -> {
                val spec = DrpyRules.parseListSpec(recommend)
                val pageUrl = DrpyRules.buildUrl(ruleString("homeUrl").ifBlank { "/" }, host)
                if (spec == null) emptyList()
                else parseList(fetchPage(pageUrl), spec, pageUrl)
            }
            recommend is Function -> callListFunction(recommend, host, "", 1)
            else -> emptyList()
        }
        return HomeData(classes = classes, list = list)
    }

    @Synchronized
    fun category(typeId: String, page: Int): PageData {
        ensureRule()
        runPreprocess()
        val pageUrl = DrpyRules.buildUrl(ruleString("url"), host, fyclass = typeId, fypage = page)
        val first = ruleValue("一级")
        val list = when {
            first is Function -> callListFunction(first, pageUrl, typeId, page)
            first is String && first.isNotBlank() -> {
                val spec = DrpyRules.parseListSpec(first)
                    ?: throw DrpyException("drpy 一级选择器无法解析")
                parseList(fetchPage(pageUrl), spec, pageUrl)
            }
            else -> throw DrpyException("这个 drpy 源没有声明一级（分类列表）规则")
        }
        // drpy 无总页数口径：本页非空视为可能还有下一页（PageData.hasNext 兜底）。
        return PageData(list = list, page = page)
    }

    @Synchronized
    fun search(keyword: String, page: Int): PageData {
        ensureRule()
        if (ruleInt("searchable", 1) == 0) throw DrpyException("这个 drpy 源声明了不可搜索")
        runPreprocess()
        val template = ruleString("searchUrl")
        if (template.isBlank()) throw DrpyException("这个 drpy 源没有声明 searchUrl，不能搜索")
        val pageUrl = DrpyRules.buildUrl(template, host, fypage = page, keyword = keyword)
        val specRaw = (ruleValue("搜索") as? String)?.takeIf { it.isNotBlank() }
            ?: (ruleValue("一级") as? String).orEmpty()
        val fn = ruleValue("搜索") as? Function
        val list = when {
            fn != null -> callListFunction(fn, pageUrl, "", page, keyword)
            specRaw.isNotBlank() -> {
                val spec = DrpyRules.parseListSpec(specRaw)
                    ?: throw DrpyException("drpy 搜索选择器无法解析")
                parseList(fetchPage(pageUrl), spec, pageUrl)
            }
            else -> throw DrpyException("这个 drpy 源没有声明搜索规则")
        }
        return PageData(list = list, page = page)
    }

    @Synchronized
    fun detail(vodId: String): Vod? {
        ensureRule()
        runPreprocess()
        val second = ruleValue("二级")
        if (second is String && second.trim() == "*") {
            // 二级:* 一级链接直达播放，详情即单集。
            return Vod(vodId = vodId, vodName = title.ifBlank { "播放" },
                vodPlayFrom = "直达", vodPlayUrl = "播放$${'$'}$vodId")
        }
        if (second is Function) {
            val json = callJsonFunction(second, vodId)
            return vodFromJson(json, vodId)
        }
        val obj = second as? Scriptable
            ?: throw DrpyException("这个 drpy 源没有声明二级（详情）规则")
        val pageUrl = detailUrl(vodId)
        val doc = Jsoup.parse(fetchPage(pageUrl), pageUrl)
        fun field(name: String): String {
            val raw = propString(obj, name)
            if (raw.isBlank()) return ""
            return raw.split(";").joinToString(";") { part ->
                val spec = DrpyRules.parseField(part.trim())
                extract(doc, spec, pageUrl)
            }
        }
        val titleParts = field("title").split(";")
        var vod = Vod(
            vodId = vodId,
            vodName = titleParts.getOrElse(0) { "" },
            typeName = titleParts.getOrElse(1) { "" },
            vodPic = DrpyRules.resolve(pageUrl, field("img")),
            vodContent = field("content"),
        )
        vod = DrpyRules.applyDesc(vod, field("desc").split(";"))
        // 线路 tabs + 每线剧集 lists（#id 占位替换为线路序号，drpy 口径）。
        val tabsRaw = propString(obj, "tabs")
        val listsRaw = propString(obj, "lists")
        val tabNames: List<String> = if (tabsRaw.isBlank()) listOf("播放") else {
            val spec = DrpyRules.parseField(tabsRaw)
            // 已选中的就是线路节点本身，取其文本/属性；再拿全选择器去
            // 节点子孙里找（如 .tabs a 找 a 的子孙）必然为空、只剩一条线。
            selectAll(doc, spec.selector).map { extractSelected(it, spec) }
                .filter { it.isNotBlank() }.ifEmpty { listOf("播放") }
        }
        val groups = tabNames.mapIndexed { index, name ->
            val selector = listsRaw.replace("#id", index.toString())
            val spec = DrpyRules.parseField(selector)
            val episodes = if (listsRaw.isBlank()) emptyList() else
                selectAll(doc, spec.selector).mapNotNull { el ->
                    // 剧集节点同理：href 缺省时取节点自身属性（如 &&data-href），
                    // 文本型规格不拿集名冒充链接。
                    val link = DrpyRules.resolve(pageUrl,
                        el.attr("href").ifBlank {
                            if (spec.attr.equals("Text", true)) ""
                            else extractSelected(el, spec)
                        })
                    val epName = el.text().trim().ifBlank { "第${index + 1}集" }
                    if (link.isBlank()) null else "$epName$${'$'}$link"
                }
            name to episodes
        }.filter { it.second.isNotEmpty() }
        if (groups.isEmpty()) {
            // 无选集：详情页仍展示信息，播放键走直达 id。
            return vod.copy(vodPlayFrom = "直达", vodPlayUrl = "播放$${'$'}$vodId")
        }
        return vod.copy(
            vodPlayFrom = groups.joinToString("\$\$\$") { it.first },
            vodPlayUrl = groups.joinToString("\$\$\$") { it.second.joinToString("#") },
        )
    }

    @Synchronized
    fun play(flag: String, id: String): PlayerData {
        ensureRule()
        runPreprocess()
        val lazy = ruleValue("lazy") as? Function
        if (lazy != null) {
            val raw = callJsonFunction(lazy, id, flag)
            val (url, parse, headerJson) = DrpyRules.parseLazyResult(raw)
            if (url.isBlank()) throw DrpyException("drpy lazy 没返回播放地址")
            val headers = runCatching {
                val obj = org.json.JSONObject(headerJson)
                obj.keys().asSequence().associateWith { obj.optString(it) }
            }.getOrDefault(emptyMap())
            return PlayerData(
                url = DrpyRules.resolve(host, url),
                parse = if (parse != 0 || !DrpyRules.looksDirectPlayable(url)) parse else 0,
                header = headers,
            )
        }
        val url = DrpyRules.resolve(host, id)
        return PlayerData(url = url, parse = if (DrpyRules.looksDirectPlayable(url)) 0 else 1)
    }

    // ---- 规则装载 ----

    private fun ensureRule() {
        if (rule != null) return
        DrpyRules.unsupportedFeature(script)?.let { throw DrpyException(it) }
        val cx = BudgetFactory(System.nanoTime() + timeoutMs * 1_000_000).enterContext()
        try {
            val sc = cx.initSafeStandardObjects()
            installGlobals(cx, sc)
            cx.evaluateString(sc, script, "drpy-rule.js", 1, null)
            val r = ScriptableObject.getProperty(sc, "rule") as? Scriptable
                ?: throw DrpyException("没找到 drpy 的 rule 定义，这个 JS 文件不是经典 drpy 源")
            scope = sc
            rule = r
        } catch (e: Limit) {
            throw DrpyException("drpy 规则加载超时")
        } catch (e: DrpyException) {
            throw e
        } catch (e: Exception) {
            throw DrpyException("drpy 规则加载失败：${e.message?.take(160) ?: e.javaClass.simpleName}")
        } finally {
            Context.exit()
        }
    }

    private fun runPreprocess() {
        val fn = ruleValue("预处理") as? Function ?: return
        withContext { cx -> fn.call(cx, scope, scope, emptyArray()) }
    }

    private fun classes(): List<VodClass> {
        val parse = ruleString("class_parse")
        if (parse.isNotBlank()) {
            val spec = DrpyRules.parseListSpec(parse)
            if (spec != null) {
                val pageUrl = DrpyRules.buildUrl(ruleString("homeUrl").ifBlank { "/" }, host)
                val doc = Jsoup.parse(fetchPage(pageUrl), pageUrl)
                return selectAll(doc, spec.listSelector).mapNotNull { el ->
                    val name = extract(el, DrpyRules.parseField(spec.title), pageUrl)
                    val idRaw = extract(el, DrpyRules.parseField(spec.link.ifBlank { spec.pic }), pageUrl)
                    if (name.isBlank()) null
                    else VodClass(typeId = classIdOf(idRaw), typeName = name)
                }
            }
        }
        return DrpyRules.parseClasses(ruleString("class_name"), ruleString("class_url"))
    }

    /** class_parse 链接抽分类 id：取路径末段去扩展名，抽不出用整链。 */
    private fun classIdOf(link: String): String {
        val path = link.substringBefore('?').trimEnd('/')
        val last = path.substringAfterLast('/')
        val stem = last.substringBefore('.')
        return stem.ifBlank { link }
    }

    private fun detailUrl(vodId: String): String {
        val template = ruleString("detailUrl")
        return if (template.isNotBlank())
            DrpyRules.buildUrl(template, host, fyid = vodId)
        else DrpyRules.resolve(host, vodId)
    }

    // ---- 选择器解析 ----

    private fun parseList(html: String, spec: DrpyRules.ListSpec, pageUrl: String): List<Vod> {
        val doc = Jsoup.parse(html, pageUrl)
        return selectAll(doc, spec.listSelector).mapNotNull { el ->
            val name = extract(el, DrpyRules.parseField(spec.title), pageUrl)
            val link = extract(el, DrpyRules.parseField(spec.link), pageUrl)
            if (name.isBlank() && link.isBlank()) null else Vod(
                vodId = DrpyRules.detailIdFromLink(DrpyRules.resolve(pageUrl, link)),
                vodName = name,
                vodPic = DrpyRules.resolve(pageUrl,
                    extract(el, DrpyRules.parseField(spec.pic), pageUrl)),
                vodRemarks = extract(el, DrpyRules.parseField(spec.remarks), pageUrl),
                vodContent = extract(el, DrpyRules.parseField(spec.content), pageUrl),
            )
        }
    }

    private fun selectAll(root: Element, selector: String): List<Element> {
        if (selector.isBlank()) return listOf(root)
        // drpy 选择器偶带 :eq(n) 后缀段（jsoup 原生支持），直接交给 jsoup。
        return runCatching { root.select(selector).toList() }.getOrDefault(emptyList())
    }

    /** 已被选择器选中的节点本身取值（线路名/剧集属性），不再向下找子孙。 */
    private fun extractSelected(el: Element, spec: DrpyRules.FieldSpec): String = when {
        spec.attr.equals("Text", true) -> el.text().trim()
        spec.attr.equals("Html", true) -> el.html()
        else -> el.attr(spec.attr).trim()
    }

    private fun extract(root: Element, spec: DrpyRules.FieldSpec, pageUrl: String): String {
        val el = if (spec.selector.isBlank()) root
            else selectAll(root, spec.selector).firstOrNull() ?: return ""
        return when {
            spec.attr.equals("Text", true) -> el.text().trim()
            spec.attr.equals("Html", true) -> el.html()
            else -> el.attr(spec.attr).trim()
        }
    }

    private fun fetchPage(url: String): String {
        val headers = ruleHeaders()
        return try {
            fetcher.fetch(url, headers, "GET", "")
        } catch (e: DrpyException) {
            throw e
        } catch (e: Exception) {
            throw DrpyException("drpy 源请求失败：${e.message?.take(120) ?: "网络异常"}")
        }
    }

    private fun ruleHeaders(): Map<String, String> {
        val obj = ruleValue("headers") as? Scriptable ?: return emptyMap()
        return obj.ids.mapNotNull { id ->
            val key = id.toString()
            val value = ScriptableObject.getProperty(obj, key)
            if (value == null || value === Undefined.instance) null
            else key to Context.toString(value)
        }.toMap()
    }

    // ---- JS 函数形态 ----

    /** 一级/搜索/推荐函数：注入 input/MY_CATE/MY_PAGE/VODS/setResult，收 JSON。 */
    private fun callListFunction(
        fn: Function, input: String, cate: String, page: Int, keyword: String = "",
    ): List<Vod> {
        val json = withContext { cx ->
            val sc = scope!!
            ScriptableObject.putProperty(sc, "input", input)
            ScriptableObject.putProperty(sc, "MY_CATE", cate)
            ScriptableObject.putProperty(sc, "MY_PAGE", page)
            ScriptableObject.putProperty(sc, "KEY", keyword)
            val vods = cx.newArray(sc, 0)
            ScriptableObject.putProperty(sc, "VODS", vods)
            var captured: String? = null
            ScriptableObject.putProperty(sc, "setResult", object : BaseFunction() {
                override fun call(c: Context, s: Scriptable, thisObj: Scriptable,
                    args: Array<out Any?>): Any {
                    captured = jsToJson(c, args.getOrNull(0))
                    return Undefined.instance
                }
            })
            val returned = fn.call(cx, sc, sc, emptyArray())
            captured ?: jsToJson(cx, ScriptableObject.getProperty(sc, "VODS"))
                .takeIf { it != "[]" && it != "null" }
                ?: jsToJson(cx, returned)
        }
        return vodsFromJson(json)
    }

    private fun callJsonFunction(fn: Function, input: String, flag: String = ""): String =
        withContext { cx ->
            val sc = scope!!
            ScriptableObject.putProperty(sc, "input", input)
            ScriptableObject.putProperty(sc, "MY_FLAG", flag)
            jsToJson(cx, fn.call(cx, sc, sc, emptyArray()))
        }

    private fun jsToJson(cx: Context, value: Any?): String = when (value) {
        null, Undefined.instance -> ""
        is String -> value
        is NativeObject, is NativeArray -> {
            val json = ScriptableObject.getProperty(scope, "JSON") as? Scriptable
            val stringify = json?.let { ScriptableObject.getProperty(it, "stringify") } as? Function
            stringify?.call(cx, scope, json, arrayOf(value))?.let { Context.toString(it) } ?: ""
        }
        else -> Context.toString(value)
    }

    private fun vodsFromJson(json: String): List<Vod> {
        val text = json.trim()
        if (text.isBlank() || text == "null") return emptyList()
        val array = runCatching { org.json.JSONArray(text) }.getOrNull()
            ?: runCatching { org.json.JSONObject(text).optJSONArray("list") }.getOrNull()
            ?: return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            Vod(
                vodId = o.optString("vod_id"),
                vodName = o.optString("vod_name"),
                vodPic = DrpyRules.resolve(host, o.optString("vod_pic")),
                vodRemarks = o.optString("vod_remarks"),
                vodYear = o.optString("vod_year"),
                vodArea = o.optString("vod_area"),
                typeName = o.optString("type_name"),
                vodContent = o.optString("vod_content"),
            ).takeIf { it.vodId.isNotBlank() || it.vodName.isNotBlank() }
        }
    }

    private fun vodFromJson(json: String, vodId: String): Vod? {
        val text = json.trim()
        val obj = runCatching { org.json.JSONObject(text) }.getOrNull() ?: return null
        val first = obj.optJSONArray("list")?.optJSONObject(0) ?: obj
        return Vod(
            vodId = first.optString("vod_id").ifBlank { vodId },
            vodName = first.optString("vod_name"),
            vodPic = DrpyRules.resolve(host, first.optString("vod_pic")),
            vodRemarks = first.optString("vod_remarks"),
            vodYear = first.optString("vod_year"),
            vodArea = first.optString("vod_area"),
            typeName = first.optString("type_name"),
            vodContent = first.optString("vod_content"),
            vodActor = first.optString("vod_actor"),
            vodDirector = first.optString("vod_director"),
            vodPlayFrom = first.optString("vod_play_from"),
            vodPlayUrl = first.optString("vod_play_url"),
        )
    }

    // ---- Rhino 宿主全局 ----

    private fun installGlobals(cx: Context, sc: Scriptable) {
        fun put(name: String, fn: (Context, Array<out Any?>) -> Any) {
            ScriptableObject.putProperty(sc, name, object : BaseFunction() {
                override fun call(c: Context, s: Scriptable, thisObj: Scriptable,
                    args: Array<out Any?>): Any = fn(c, args)
            })
        }
        put("request") { _, args -> doRequest(args, "GET") }
        put("post") { _, args -> doRequest(args, "POST") }
        put("fetch") { _, args -> doRequest(args, "GET") }
        put("log") { _, _ -> Undefined.instance }
        put("print") { _, _ -> Undefined.instance }
        put("pdfh") { _, args ->
            val html = Context.toString(args.getOrNull(0))
            val spec = DrpyRules.parseField(Context.toString(args.getOrNull(1)))
            extract(Jsoup.parse(html), spec, host)
        }
        put("pdfa") { c, args ->
            val html = Context.toString(args.getOrNull(0))
            val selector = Context.toString(args.getOrNull(1))
            val items = selectAll(Jsoup.parse(html), selector).map { it.outerHtml() }
            c.newArray(sc, Array<Any>(items.size) { items[it] })
        }
        put("pd") { _, args ->
            val html = Context.toString(args.getOrNull(0))
            val spec = DrpyRules.parseField(Context.toString(args.getOrNull(1)))
            val base = args.getOrNull(2)?.let { Context.toString(it) } ?: host
            DrpyRules.resolve(base, extract(Jsoup.parse(html), spec, base))
        }
        put("md5") { _, args ->
            val text = Context.toString(args.getOrNull(0))
            java.security.MessageDigest.getInstance("MD5")
                .digest(text.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it.toInt() and 255) }
        }
        // minSdk 24 无 java.util.Base64，手写编解码（纯逻辑单测可跑）。
        put("base64Encode") { _, args ->
            Base64Codec.encode(Context.toString(args.getOrNull(0)).toByteArray(Charsets.UTF_8))
        }
        put("base64Decode") { _, args ->
            runCatching {
                String(Base64Codec.decode(Context.toString(args.getOrNull(0))), Charsets.UTF_8)
            }.getOrDefault("")
        }
        put("encodeUrl") { _, args ->
            java.net.URLEncoder.encode(Context.toString(args.getOrNull(0)), "UTF-8")
        }
        val local = cx.newObject(sc)
        ScriptableObject.putProperty(local, "get", object : BaseFunction() {
            override fun call(c: Context, s: Scriptable, thisObj: Scriptable,
                args: Array<out Any?>): Any =
                localStore[Context.toString(args.getOrNull(0))] ?: Undefined.instance
        })
        ScriptableObject.putProperty(local, "set", object : BaseFunction() {
            override fun call(c: Context, s: Scriptable, thisObj: Scriptable,
                args: Array<out Any?>): Any {
                localStore[Context.toString(args.getOrNull(0))] =
                    Context.toString(args.getOrNull(1)).take(8192)
                return Undefined.instance
            }
        })
        ScriptableObject.putProperty(sc, "local", local)
        if (extend.isNotBlank()) ScriptableObject.putProperty(sc, "ext", extend)
    }

    private fun doRequest(args: Array<out Any?>, defaultMethod: String): String {
        val url = DrpyRules.resolve(host, Context.toString(args.getOrNull(0)))
        var method = defaultMethod
        var body = ""
        val headers = ruleHeaders().toMutableMap()
        (args.getOrNull(1) as? Scriptable)?.let { options ->
            propString(options, "method").takeIf { it.isNotBlank() }?.let { method = it.uppercase() }
            body = propString(options, "body").ifBlank { propString(options, "data") }
            (ScriptableObject.getProperty(options, "headers") as? Scriptable)?.let { h ->
                h.ids.forEach { id ->
                    headers[id.toString()] =
                        Context.toString(ScriptableObject.getProperty(h, id.toString()))
                }
            }
        }
        return fetcher.fetch(url, headers, method, body)
    }

    private fun <T> withContext(block: (Context) -> T): T {
        val cx = BudgetFactory(System.nanoTime() + timeoutMs * 1_000_000).enterContext()
        try {
            return block(cx)
        } catch (e: Limit) {
            throw DrpyException("drpy 源执行超时，请稍后重试或换源")
        } catch (e: DrpyException) {
            throw e
        } catch (e: Exception) {
            throw DrpyException("drpy 源执行失败：${e.message?.take(160) ?: e.javaClass.simpleName}")
        } finally {
            Context.exit()
        }
    }

    private fun ruleValue(name: String): Any? {
        val r = rule ?: return null
        val value = ScriptableObject.getProperty(r, name)
        return if (value === Undefined.instance || value === Scriptable.NOT_FOUND) null else value
    }

    private fun ruleString(name: String): String =
        (ruleValue(name) as? String) ?: ruleValue(name)?.let { Context.toString(it) } ?: ""

    private fun ruleInt(name: String, default: Int): Int =
        (ruleValue(name) as? Number)?.toInt() ?: ruleString(name).toIntOrNull() ?: default

    private fun propString(obj: Scriptable, name: String): String {
        val value = ScriptableObject.getProperty(obj, name)
        return if (value == null || value === Undefined.instance ||
            value === Scriptable.NOT_FOUND) "" else Context.toString(value)
    }

    companion object {
        private const val MAX_BODY_BYTES = 4 * 1024 * 1024

        fun defaultFetcher(): DrpyFetcher {
            val http = dev.yingzhou.app.net.SharedHttp.builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .followRedirects(true).followSslRedirects(true).build()
            return DrpyFetcher { url, headers, method, body ->
                val builder = Request.Builder().url(url)
                    .header("User-Agent",
                        "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36")
                headers.forEach { (k, v) ->
                    if (k.lowercase() !in setOf("host", "content-length")) builder.header(k, v)
                }
                if (method == "POST") {
                    builder.post(body.toRequestBody(
                        "application/x-www-form-urlencoded".toMediaTypeOrNull()))
                }
                http.newCall(builder.build()).execute().use { response ->
                    val bytes = response.body?.byteStream()?.use { input ->
                        val out = java.io.ByteArrayOutputStream()
                        val block = ByteArray(16384)
                        while (true) {
                            val n = input.read(block); if (n < 0) break
                            if (out.size() + n > MAX_BODY_BYTES)
                                throw DrpyException("drpy 源响应过大（超过 4 MiB）")
                            out.write(block, 0, n)
                        }
                        out.toByteArray()
                    } ?: ByteArray(0)
                    // drpy 站多为 UTF-8，个别 GBK：按响应头 charset 解，缺省 UTF-8。
                    val charset = response.body?.contentType()?.charset(Charsets.UTF_8)
                        ?: Charsets.UTF_8
                    String(bytes, charset)
                }
            }
        }
    }
}

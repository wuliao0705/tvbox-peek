package dev.yingzhou.app.ui.player

import android.content.Context
import com.github.catvod.crawler.Spider
import com.github.catvod.crawler.SpiderApi
import com.github.catvod.crawler.SpiderDebug
import com.google.gson.JsonArray
import dalvik.system.DexClassLoader
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.YingzhouApp
import dev.yingzhou.app.data.*
import dev.yingzhou.app.jar.JarProxyRegistry
import dev.yingzhou.app.jar.SpiderBridge
import dev.yingzhou.app.subscription.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.lang.reflect.Modifier
import java.util.UUID

/** Independent browse Spider; retains the parent even after subscription edits/removal. */
internal class RecommendationJar(private val site: SubscriptionSite) {
    private val subscriptions = AppGraph.content.subscriptions
    private val parent = subscriptions.config(site)
    private val key = "jar:player-browse:${UUID.randomUUID()}"
    private val lock = Any()
    private var spider: Any? = null
    private var loader: DexClassLoader? = null
    private var closed = false
    private fun base() = "http://127.0.0.1:${AppGraph.pythonBridge.gatewayPort}"
    private fun normalize(url: String) = JarProxyRegistry.normalize(url, key, base())
    private suspend fun ensure() {
        if (spider != null) return
        val context = YingzhouApp.instance.applicationContext
        // jarFile uses the retained owner of this exact site, never current selected site.
        val file = subscriptions.jarFile(site)
        val trusted = File(context.filesDir, "subscriptions/resources").canonicalFile
        require(file.canonicalFile.parentFile == trusted) { "JAR不在可信私有目录" }
        check(file.setReadOnly()) { "动态代码只读策略失败" }
        val optimized = File(context.codeCacheDir, "catvod-recommendations").apply { mkdirs() }
        val dex = DexClassLoader(file.absolutePath, optimized.absolutePath,
            dev.yingzhou.app.jar.JarNativeAssets.extract(context, file), context.classLoader)
        val init = try { dex.loadClass("com.github.catvod.spider.Init") } catch (_: ClassNotFoundException) { null }
        init?.getMethod("init", Context::class.java)?.invoke(null, context)
        val name = if (site.api.startsWith("csp_")) "com.github.catvod.spider.${site.api.removePrefix("csp_")}" else site.api
        val klass = dex.loadClass(name)
        val instance = klass.getDeclaredConstructor().newInstance()
        loader = dex
        spider = instance // Keep failures reachable for close().
        val api = object : SpiderApi() {
            override fun getAddress(local: Boolean) = base()
            override fun getPort() = AppGraph.pythonBridge.gatewayPort.toString()
            override fun log(message: String) = SpiderDebug.log(message)
            override fun multiReq(requests: JsonArray): String = dev.yingzhou.app.jar.SpiderHostServices.multiReq(requests)
            override fun webParse(url: String, headers: String): String = dev.yingzhou.app.jar.SpiderHostServices.webParse(YingzhouApp.instance.applicationContext, url, headers)
        }
        // Also reaches the inner spider Guard jars delegate to; must precede init().
        SpiderBridge.bindHost(instance, site.key, api)
        val rawExtend = if (site.ext is String && (site.extend.startsWith("./") || site.extend.startsWith("../") || site.extend.startsWith("/")))
            SubscriptionParser.resolve(parent.url, site.extend) else site.extend
        val initializer = klass.methods.firstOrNull { it.name == "init" && it.parameterTypes.contentEquals(arrayOf(Context::class.java, String::class.java)) }
        val extend = dev.yingzhou.app.cloudpan.CloudPanCredentialDistributor.distributeForSite(
                site.name, site.api, rawExtend,
                dev.yingzhou.app.cloudpan.CloudPanStore(context))
            if (initializer != null) initializer.invoke(instance, context, extend)
        else klass.getMethod("init", Context::class.java).invoke(instance, context)
        // Guard 内层也可能在 init() 里才创建：init 后再绑一次（幂等）。
        SpiderBridge.bindHost(instance, site.key, api)
        JarProxyRegistry.bind(key) { params -> synchronized(lock) {
            check(!closed)
            val own = klass.methods.firstOrNull { it.name in setOf("localProxy", "proxyLocal", "proxy") && it.parameterCount == 1 &&
                Map::class.java.isAssignableFrom(it.parameterTypes[0]) && it.declaringClass != Spider::class.java }
            if (own != null) own.invoke(instance, HashMap(params)) as? Array<*> ?: SpiderBridge.proxyNotFound()
            else {
                val proxy = runCatching { dex.loadClass("com.github.catvod.spider.Proxy") }.getOrNull()?.methods?.firstOrNull {
                    it.name == "proxy" && Modifier.isStatic(it.modifiers) && it.parameterCount == 1 && Map::class.java.isAssignableFrom(it.parameterTypes[0])
                } ?: return@bind SpiderBridge.proxyNotFound()
                proxy.invoke(null, HashMap(params)) as? Array<*> ?: SpiderBridge.proxyNotFound()
            }
        } }
    }
    private suspend fun call(name: String, vararg args: Any): JSONObject = withContext(Dispatchers.IO) {
        ensure()
        // runInterruptible：单源/整轮超时取消时中断阻塞在反射调用里的线程，
        // 旧版 withTimeout 取消协程但 JAR 调用照跑、还占着 lock 拖住后续请求。
        runInterruptible(Dispatchers.IO) { synchronized(lock) {
            check(!closed)
            val instance = checkNotNull(spider)
            val method = instance.javaClass.methods.firstOrNull { m -> m.name == name && m.parameterCount == args.size &&
                m.parameterTypes.indices.all { i -> m.parameterTypes[i].isAssignableFrom(args[i].javaClass) ||
                    (m.parameterTypes[i] == Boolean::class.javaPrimitiveType && args[i] is Boolean) ||
                    (m.parameterTypes[i] == Int::class.javaPrimitiveType && args[i] is Int) } }
            // Unimplemented/blank content methods are empty results (FongMi semantics).
            if (method == null) return@synchronized JSONObject()
            SpiderBridge.parseResult(method.invoke(instance, *args)?.toString())
        } }
    }
    private suspend fun homeJar(): HomeData {
        var home = TvBoxJson.home(call("homeContent", true), ::normalize)
        if (home.list.isEmpty()) {
            val videos = try { TvBoxJson.list(call("homeVideoContent"), ::normalize) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { emptyList() }
            home = home.copy(list = videos)
        }
        return home
    }
    var nextCursor: String? = null
        private set
    suspend fun category(id: String): List<Vod> = categoryPage(id, 1).list
    private suspend fun categoryPageJar(id: String, page: Int, cursor: String? = null, filters: Map<String,String> = emptyMap()): PageData {
        val data = call("categoryContent", id, cursor ?: page.toString(), true, HashMap(filters))
        nextCursor = data.optString("next").ifBlank { data.optString("next_page") }.takeIf { it.isNotBlank() && it != "null" }
        return TvBoxJson.page(data, page, id, ::normalize)
    }
    private suspend fun searchJar(keyword: String, page: Int, quick: Boolean): PageData {
        ensure()
        val methods = checkNotNull(spider).javaClass.methods
        val paged = methods.any { it.name == "searchContent" && it.parameterCount == 3 && it.declaringClass != Spider::class.java }
        val data = if (paged) call("searchContent", keyword, quick, page.toString())
            else if (page == 1) call("searchContent", keyword, quick) else return PageData(page = page, pageCount = page)
        val parsed = TvBoxJson.page(data, page, normalize = ::normalize)
        return if (paged) parsed else parsed.copy(pageCount = 1)
    }
    private suspend fun detailJar(id: String): Vod? = TvBoxJson.list(call("detailContent", listOf(id)), ::normalize).firstOrNull()

    // XBPQ/XYQ 规则站：推荐/搜索/详情同样规则先行、失败回退 jar，不漏到 jar 必抛路径。
    private suspend fun engine() = AppGraph.content.rule.engine(site)
    suspend fun home(): HomeData = if (!site.isRuleSite) homeJar() else
        dev.yingzhou.app.subscription.rule.ruleFirst<HomeData>(site,
            { it.classes.isEmpty() && it.list.isEmpty() }, false,
            { engine().home() }, { homeJar() })
    suspend fun categoryPage(id: String, page: Int, cursor: String? = null, filters: Map<String,String> = emptyMap()): PageData =
        if (!site.isRuleSite) categoryPageJar(id, page, cursor, filters) else
        dev.yingzhou.app.subscription.rule.ruleFirst<PageData>(site,
            { it.list.isEmpty() }, true,
            { engine().category(id, page, filters) },
            { categoryPageJar(id, page, cursor, filters) })
    suspend fun search(keyword: String, page: Int, quick: Boolean): PageData =
        if (!site.isRuleSite) searchJar(keyword, page, quick) else
        dev.yingzhou.app.subscription.rule.ruleFirst<PageData>(site,
            { it.list.isEmpty() }, true,
            { engine().search(keyword, page) }, { searchJar(keyword, page, quick) })
    suspend fun detail(id: String): Vod? = if (!site.isRuleSite) detailJar(id) else
        dev.yingzhou.app.subscription.rule.ruleFirst<Vod?>(site,
            { it == null }, false, { engine().detail(id) }, { detailJar(id) })
    fun close() = synchronized(lock) {
        if (!closed) {
            closed = true
            JarProxyRegistry.unbind(key)
            spider?.let { value -> runCatching {
                val methods = value.javaClass.methods
                val destroy = methods.firstOrNull { it.name == "destroy" && it.parameterCount == 0 && it.declaringClass != Spider::class.java }
                val release = methods.firstOrNull { it.name == "release" && it.parameterCount == 0 }
                (destroy ?: release)?.invoke(value)
            } }
            spider = null
            loader = null
        }
    }
}

package dev.yingzhou.app.player

import android.content.Context
import com.github.catvod.crawler.Spider
import com.github.catvod.crawler.SpiderApi
import com.github.catvod.crawler.SpiderDebug
import com.google.gson.JsonArray
import dalvik.system.DexClassLoader
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.data.PlayerData
import dev.yingzhou.app.jar.JarProxyRegistry
import dev.yingzhou.app.jar.SpiderBridge
import dev.yingzhou.app.subscription.SubscriptionParser
import dev.yingzhou.app.subscription.SubscriptionSite
import dev.yingzhou.app.subscription.TvBoxJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap

/** Playback-only JAR instance. Browsing/update cannot evict this instance or its proxy binding. */
internal object PlaybackJarSource {
    private class Lease(val spider: Any, val loader: DexClassLoader) {
        val lock = Any()
        var closed = false
        fun close() = synchronized(lock) {
            if (closed) return@synchronized
            closed = true
            val methods = spider.javaClass.methods
            val destroy = methods.firstOrNull { it.name == "destroy" && it.parameterCount == 0 && it.declaringClass != Spider::class.java }
            val release = methods.firstOrNull { it.name == "release" && it.parameterCount == 0 }
            (destroy ?: release)?.invoke(spider)
        }
    }
    private val leases = ConcurrentHashMap<String, Lease>()
    private fun base() = "http://127.0.0.1:${AppGraph.pythonBridge.gatewayPort}"

    /** 播放取链分发：XBPQ/XYQ 规则站规则先行、失败回退 jar 播放实例。 */
    suspend fun player(site: SubscriptionSite, flag: String, token: String, key: String, vodId: String = ""): PlayerData {
        if (!site.isRuleSite) return playerJar(site, flag, token, key, vodId)
        return dev.yingzhou.app.subscription.rule.ruleFirst<PlayerData>(
            site, { it.url.isBlank() }, false,
            { AppGraph.content.rule.engine(site).player(flag, token) },
            { playerJar(site, flag, token, key, vodId) },
        )
    }

    private suspend fun playerJar(site: SubscriptionSite, flag: String, token: String, key: String, vodId: String = ""): PlayerData = withContext(Dispatchers.IO) {
        check(key.isNotBlank())
        val subscriptions = AppGraph.content.subscriptions
        val context = dev.yingzhou.app.YingzhouApp.instance.applicationContext
        val file = subscriptions.jarFile(site)
        val trusted = File(context.filesDir, "subscriptions/resources").canonicalFile
        require(file.canonicalFile.parentFile == trusted) { "JAR不在可信私有目录" }
        check(file.setReadOnly()) { "动态代码只读策略失败" }
        val optimized = File(context.codeCacheDir, "catvod-playback").apply { mkdirs() }
        val loader = DexClassLoader(file.absolutePath, optimized.absolutePath,
            dev.yingzhou.app.jar.JarNativeAssets.extract(context, file), context.classLoader)
        val init = try { loader.loadClass("com.github.catvod.spider.Init") } catch (_: ClassNotFoundException) { null }
        init?.getMethod("init", Context::class.java)?.invoke(null, context)
        val name = if (site.api.startsWith("csp_")) "com.github.catvod.spider.${site.api.removePrefix("csp_")}" else site.api
        val klass = loader.loadClass(name)
        val spider = klass.getDeclaredConstructor().newInstance()
        val lease = Lease(spider, loader)
        leases[key] = lease
        synchronized(lease.lock) {
            val api = object : SpiderApi() {
                override fun getAddress(local: Boolean): String = base()
                override fun getPort(): String = AppGraph.pythonBridge.gatewayPort.toString()
                override fun log(message: String) = SpiderDebug.log(message)
                override fun multiReq(requests: JsonArray): String = dev.yingzhou.app.jar.SpiderHostServices.multiReq(requests)
                override fun webParse(url: String, headers: String): String = dev.yingzhou.app.jar.SpiderHostServices.webParse(context, url, headers)
            }
            // Also reaches the inner spider Guard jars delegate to; must precede init().
            SpiderBridge.bindHost(spider, site.key, api)
            val rawExtend = if (site.ext is String && (site.extend.startsWith("./") || site.extend.startsWith("../") || site.extend.startsWith("/")))
                SubscriptionParser.resolve(subscriptions.config(site).url, site.extend) else site.extend
            val initializer = klass.methods.firstOrNull { it.name == "init" && it.parameterTypes.contentEquals(arrayOf(Context::class.java, String::class.java)) }
            val extend = dev.yingzhou.app.cloudpan.CloudPanCredentialDistributor.distributeForSite(
                site.name, site.api, rawExtend,
                dev.yingzhou.app.cloudpan.CloudPanStore(context))
            if (initializer != null) initializer.invoke(spider, context, extend)
            else klass.getMethod("init", Context::class.java).invoke(spider, context)
            // Guard 内层也可能在 init() 里才创建：init 后再绑一次（幂等）。
            SpiderBridge.bindHost(spider, site.key, api)
            JarProxyRegistry.bind(key) { params -> synchronized(lease.lock) {
                check(!lease.closed) { "播放实例已停止" }
                val own = klass.methods.firstOrNull { it.name in setOf("localProxy", "proxyLocal", "proxy") &&
                    it.parameterCount == 1 && Map::class.java.isAssignableFrom(it.parameterTypes[0]) && it.declaringClass != Spider::class.java }
                if (own != null) own.invoke(spider, HashMap(params)) as? Array<*> ?: SpiderBridge.proxyNotFound()
                else {
                    val proxy = runCatching { loader.loadClass("com.github.catvod.spider.Proxy") }.getOrNull()?.methods?.firstOrNull {
                        it.name == "proxy" && Modifier.isStatic(it.modifiers) && it.parameterCount == 1 && Map::class.java.isAssignableFrom(it.parameterTypes[0])
                    } ?: return@bind SpiderBridge.proxyNotFound()
                    proxy.invoke(null, HashMap(params)) as? Array<*> ?: SpiderBridge.proxyNotFound()
                }
            } }
            // A playback lease has its own Spider; repeat detail on this exact
            // instance so stateful providers retain the same detail -> player contract.
            if (vodId.isNotBlank()) {
                val detail = klass.methods.firstOrNull { it.name == "detailContent" &&
                    it.parameterCount == 1 && List::class.java.isAssignableFrom(it.parameterTypes[0]) &&
                    it.declaringClass != Spider::class.java }
                if (detail != null) {
                    val raw = detail.invoke(spider, listOf(vodId))?.toString().orEmpty()
                    require(raw.length <= 8 * 1024 * 1024) { "JAR详情响应过大" }
                }
            }
            val flags = subscriptions.config(site).raw.optJSONArray("flags")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
            val method = klass.methods.firstOrNull { it.name == "playerContent" && it.parameterCount == 3 }
            // Unimplemented/blank playerContent is an empty result (FongMi semantics);
            // the caller reports the empty play URL instead of a bridge failure.
            val json = method?.invoke(spider, flag, token, flags)?.toString()
            TvBoxJson.player(SpiderBridge.parseResult(json), { JarProxyRegistry.normalize(it, key, base()) })
        }
    }

    fun release(key: String): Boolean {
        val lease = leases.remove(key) ?: return false
        JarProxyRegistry.unbind(key)
        try { lease.close() } catch (e: Exception) { android.util.Log.w("PlaybackJar", "播放实例清理失败: ${e.javaClass.simpleName}") }
        return true
    }
}

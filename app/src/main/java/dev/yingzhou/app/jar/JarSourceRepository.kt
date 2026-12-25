package dev.yingzhou.app.jar

import android.content.Context
import com.github.catvod.crawler.Spider
import com.github.catvod.crawler.SpiderApi
import com.github.catvod.crawler.SpiderDebug
import com.google.gson.JsonArray
import dalvik.system.DexClassLoader
import dev.yingzhou.app.data.*
import dev.yingzhou.app.python.PythonBridge
import dev.yingzhou.app.subscription.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap

class JarSourceRepository(rawContext: Context, private val subscriptions: SubscriptionRepository,
    private val bridge: PythonBridge) {
    // Spider/Init 拿到的须是能 startActivity 的 Context：原 applicationContext
    // 下配置中心点网盘登录拉起页面抛 AndroidRuntimeException 直接闪退。
    // 包装层统一补 FLAG_NEW_TASK，spider 自行拉页不再崩进程。
    // Guard 的 Init.init 强转 Application，包装层传进去必 ClassCastException
    // （aiwex 实测「Guard 初始化失败」根因），Init/Guard spider 用真 Application。
    private val appContext: Context = GuardHostContext.unwrapApplication(rawContext)
    private val context: Context = object : android.content.ContextWrapper(rawContext.applicationContext) {
        override fun startActivity(intent: android.content.Intent) {
            intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            super.startActivity(intent)
        }
        override fun startActivity(intent: android.content.Intent, options: android.os.Bundle?) {
            intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            super.startActivity(intent, options)
        }
    }
    private data class Holder(val loader: DexClassLoader, val file: File)
    private data class Instance(val spider: Any, val holder: Holder, val sourceKey: String) {
        // 同一 spider 实例非线程安全（Guard 内层状态），内容调用串行；代理不走此锁。
        val callLock = kotlinx.coroutines.sync.Mutex()
    }
    private val instances = ConcurrentHashMap<String, Instance>()
    private fun gatewayBase(): String = bridge.gatewayPort.takeIf { it > 0 }?.let { "http://127.0.0.1:$it" }.orEmpty()
    private suspend fun instance(site: SubscriptionSite): Instance = withContext(Dispatchers.IO) {
        val file = subscriptions.jarFile(site)
        // 指纹含类名/ext/headers：同站改 ext 或换类时不能复用旧实例（aiwex 更新形态）。
        val fingerprint = SubscriptionParser.hash(
            file.name + "\u0000" + site.key + "\u0000" + site.api + "\u0000" +
                resolvedExtend(site) + "\u0000" + site.headers.toSortedMap().toString()).take(24)
        val key = "jar:${site.id}:$fingerprint"
        instances[key] ?: synchronized(instances) {
            instances[key] ?: guarded(site, "load") {
                // One loader + one Init per jar process-wide (JarLoaderRegistry):
                // a second DexClassLoader for a Guard jar breaks its JNI natives.
                val holder = Holder(JarLoaderRegistry.loader(context, file, appContext), file)
                val name = if (site.api.startsWith("csp_")) "com.github.catvod.spider.${site.api.removePrefix("csp_")}" else site.api
                val spiderClass = holder.loader.loadClass(name)
                // Guard constructor delegates to Init.getSpider (native);
                // run it with the jar loader as TCCL like FongMi.
                val spider = JarLoaderRegistry.withContextClassLoader(holder.loader) {
                    spiderClass.getDeclaredConstructor().newInstance()
                }
                val api = object : SpiderApi() {
                    override fun getAddress(local: Boolean): String = gatewayBase().ifBlank { error("媒体代理尚未就绪") }
                    override fun getPort(): String = bridge.gatewayPort.toString()
                    override fun log(message: String) = SpiderDebug.log(message)
                    override fun multiReq(requests: JsonArray): String = SpiderHostServices.multiReq(requests)
                    override fun webParse(url: String, headers: String): String = SpiderHostServices.webParse(context, url, headers)
                }
                // Also reaches the inner spider Guard jars delegate to; must precede init().
                SpiderBridge.bindHost(spider, site.key, api)
                val init = spiderClass.methods.firstOrNull { it.name == "init" && it.parameterTypes.contentEquals(arrayOf(Context::class.java,String::class.java)) }
                val spiderContext = GuardHostContext.spiderContext(context, appContext, site.api)
                JarLoaderRegistry.withContextClassLoader(holder.loader) {
                    if (init != null) init.invoke(spider,spiderContext, resolvedExtend(site))
                    else spiderClass.getMethod("init",Context::class.java).invoke(spider,spiderContext)
                }
                // Guard 内层也可能在 init() 里才创建：init 后再绑一次（幂等），
                // 否则内层 siteKey/spiderApi 为空，detailContent 等委托调用全空。
                SpiderBridge.bindHost(spider, site.key, api)
                val value = Instance(spider,holder,key)
                JarProxyRegistry.bind(key) { params -> guarded(site,"proxy") { proxy(value,params) } }
                // Keep each selected site bound; only evict old generations of the same site.
                instances.keys.filter { it.startsWith("jar:${site.id}:") && it != key }.forEach { old -> instances.remove(old); JarProxyRegistry.unbind(old) }
                instances[key] = value
                value
            }
        }
    }
    private fun resolvedExtend(site: SubscriptionSite): String {
        val value = site.ext
        val base = if (value is String && (value.startsWith("./") || value.startsWith("../") || value.startsWith("/")))
            SubscriptionParser.resolve(subscriptions.config(site).url,value) else site.extend
        // 网盘登录态桥接：App 已登录的百度/夸克等凭据合并进 jar extend，
        // 接口网盘线免在接口配置中心重复登录。源名/api/extend 命中网盘
        // 关键词才分发对应家；extend 非 JSON 时 distributor 原样返回，
        // 此时靠 SharedHttp 网盘域名 Cookie 注入兜底（见 CloudPanCookieBridge）。
        return dev.yingzhou.app.cloudpan.CloudPanCredentialDistributor.distributeForSite(
            site.name, site.api, base, dev.yingzhou.app.cloudpan.CloudPanStore(context))
    }

    /** 配置中心等 action 型集数：走 spider.action，异常 guarded 不闪退。 */
    suspend fun action(site: SubscriptionSite, action: String): String {
        val (data, _) = call(site, "action", action)
        return data.toString()
    }
    private fun proxy(instance: Instance, params: Map<String,String>): Array<*>? =
        JarLoaderRegistry.withContextClassLoader(instance.holder.loader) { proxyInner(instance, params) }
    private fun proxyInner(instance: Instance, params: Map<String,String>): Array<*>? {
        val s = instance.spider
        val own = s.javaClass.methods.firstOrNull { it.name in setOf("localProxy","proxyLocal","proxy") &&
            it.parameterCount == 1 && Map::class.java.isAssignableFrom(it.parameterTypes[0]) && it.declaringClass != Spider::class.java }
        if (own != null) return own.invoke(s,HashMap(params)) as? Array<*> ?: SpiderBridge.proxyNotFound()
        val proxy = try { instance.holder.loader.loadClass("com.github.catvod.spider.Proxy") } catch (_: ClassNotFoundException) { null }
        val global = proxy?.methods?.firstOrNull { it.name == "proxy" && Modifier.isStatic(it.modifiers) && it.parameterCount == 1 && Map::class.java.isAssignableFrom(it.parameterTypes[0]) }
            ?: return SpiderBridge.proxyNotFound()
        return global.invoke(null,HashMap(params)) as? Array<*> ?: SpiderBridge.proxyNotFound()
    }
    private suspend fun call(site: SubscriptionSite, name: String, vararg args: Any): Pair<JSONObject,Instance> {
        val instance = instance(site)
        return withContext(Dispatchers.IO) {
            instance.callLock.lock()
            try { guarded(site,name) {
                val methods = instance.spider.javaClass.methods.filter { it.name == name && it.parameterCount == args.size }
                val method = methods.firstOrNull { m -> m.parameterTypes.indices.all { i ->
                    m.parameterTypes[i].isAssignableFrom(args[i].javaClass) || (m.parameterTypes[i] == Boolean::class.javaPrimitiveType && args[i] is Boolean)
                } }
                // Unimplemented content methods are empty results (FongMi semantics),
                // e.g. Guard sites whose inner spider has no detailContent.
                if (method == null) return@guarded JSONObject() to instance
                val result = JarLoaderRegistry.withContextClassLoader(instance.holder.loader) {
                    method.invoke(instance.spider,*args)?.toString()
                }
                SpiderBridge.parseResult(result) to instance
            } } finally { instance.callLock.unlock() }
        }
    }
    private fun normalizer(instance: Instance): (String)->String = { JarProxyRegistry.normalize(it,instance.sourceKey,gatewayBase()) }
    suspend fun home(site: SubscriptionSite): HomeData {
        val (data,instance) = call(site,"homeContent",true)
        var home = TvBoxJson.home(data,normalizer(instance))
        if (home.list.isEmpty() && instance.spider.javaClass.methods.any { it.name == "homeVideoContent" && it.declaringClass != Spider::class.java }) {
            val (video,_) = call(site,"homeVideoContent"); home = home.copy(list=TvBoxJson.list(video,normalizer(instance)))
        }
        return home
    }
    suspend fun category(site: SubscriptionSite,tid: String,page: Int,filters: Map<String,String>): PageData {
        val (data,instance)=call(site,"categoryContent",tid,page.coerceAtLeast(1).toString(),true,HashMap(filters))
        return TvBoxJson.page(data,page,tid,normalizer(instance))
    }
    suspend fun detail(site: SubscriptionSite,id: String): Vod? {
        val (data,instance)=call(site,"detailContent",listOf(id)); return TvBoxJson.list(data,normalizer(instance)).firstOrNull()
    }
    suspend fun search(site: SubscriptionSite,key: String,page: Int): PageData {
        val instance=instance(site)
        val paged=instance.spider.javaClass.methods.any { it.name=="searchContent" && it.parameterCount==3 && it.declaringClass!=Spider::class.java }
        if (!paged && page > 1) return PageData(page = page, pageCount = page)
        val (data,i)=if(paged) call(site,"searchContent",key,false,page.toString()) else call(site,"searchContent",key,false)
        return TvBoxJson.page(data,page,normalize=normalizer(i))
    }
    suspend fun player(site: SubscriptionSite,flag: String,id: String): PlayerData {
        val flags=subscriptions.config(site).raw.optJSONArray("flags")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
        val (data,instance)=call(site,"playerContent",flag,id,flags)
        return TvBoxJson.player(data,normalizer(instance))
    }
    private inline fun <T> guarded(site: SubscriptionSite, method: String, action: () -> T): T = try { action() }
    catch (error: Throwable) {
        if (error is kotlinx.coroutines.CancellationException) throw error
        if (error is VirtualMachineError || error is ThreadDeath) throw error
        var cause=error; while(cause is InvocationTargetException && cause.targetException!=null) cause=cause.targetException
        // Error class and missing-class descriptor are useful; arbitrary plugin messages may contain signed URLs.
        val detail=if(cause is LinkageError || cause is ClassNotFoundException) cause.message.orEmpty().replace(Regex("https?://\\S+"),"[URL]").take(300) else cause.javaClass.simpleName
        // 人话原因：Guard 类 jar 常校验宿主包名/签名，过不了要明说而不是只报 load 失败。
        val human=when {
            // 宿主侧已翻成人话的错误（如返回网页/无法解析）原样透传，不再盖成泛泛的 JAR 失败。
            cause is YingzhouException -> cause.message.orEmpty()
            cause is ClassNotFoundException || cause is NoClassDefFoundError -> {
                val missing = cause.message.orEmpty().substringBefore(' ').trim()
                    .removePrefix("L").removeSuffix(";").replace('/', '.')
                val spiderName = site.api.removePrefix("csp_")
                if (missing.isBlank() || missing.endsWith(spiderName))
                    "spider 类 ${site.api} 不在 JAR 里，接口与 JAR 版本可能对不上，请更新接口"
                else
                    "JAR 内层缺少类 $missing（宿主兼容层或 Guard 内层未就绪），不是接口类本身缺失"
            }
            cause is UnsatisfiedLinkError ->
                "JAR 的 native 库加载失败，此 Guard 包可能与本机架构/系统不兼容"
            cause is ClassCastException ->
                "Guard 宿主 Context 类型不兼容（期望 Application），请更新映舟后再试"
            cause is SecurityException || cause.javaClass.simpleName.contains("Signature", true) ->
                "Guard 校验未通过（包名/签名校验），此接口可能只允许在指定壳里运行"
            method == "load" && site.api.contains("Guard", true) ->
                "Guard 初始化失败，可能是包名/签名校验或网盘配置未就绪；先在配置中心登录网盘再试，仍失败说明此 Guard 包与映舟不兼容"
            else -> "JAR $method 失败"
        }
        throw YingzhouException("${site.name}：$human", "${cause.javaClass.simpleName}: $detail")
    }
}

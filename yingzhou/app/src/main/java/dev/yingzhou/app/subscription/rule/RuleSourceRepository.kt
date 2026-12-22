package dev.yingzhou.app.subscription.rule

import dev.yingzhou.app.data.YingzhouException
import dev.yingzhou.app.net.SharedHttp
import dev.yingzhou.app.subscription.SubscriptionParser
import dev.yingzhou.app.subscription.SubscriptionRepository
import dev.yingzhou.app.subscription.SubscriptionSite
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.nio.charset.Charset
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 规则引擎的装配层：ext 三形态归一（内联对象 / 规则文件 URL / JSON 字符串）、
 * 规则缓存、SharedHttp 抓页（含 21 条 DoH、超时、有限重试、大小上限、取消）。
 * 坏规则只抛人话 RuleException，不拖死全 App；分发层据此回退 jar。
 */
class RuleSourceRepository(private val subscriptions: SubscriptionRepository) {

    private data class CachedEngine(val engine: RuleEngine, val expiresAtMs: Long)
    private val cache = ConcurrentHashMap<String, CachedEngine>()

    // 关闭自动重定向：逐跳手动处理，每跳重做敏感头作用域过滤，
    // 防显式 Cookie 随跨域重定向泄漏（OkHttp 只自动剥 Authorization）。
    private val http = SharedHttp.builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    fun isRuleSite(site: SubscriptionSite): Boolean = RuleSite.isRuleApi(site.api)

    /** 取（或建）该站的规则引擎；ext 缺失/不可解析抛人话 RuleException。 */
    suspend fun engine(site: SubscriptionSite): RuleEngine {
        val dialect = RuleSite.dialectOf(site.api)
            ?: ruleFail("此站不是 XBPQ/XYQ 规则站")
        val cacheKey = site.id + "|" + dialect.name + "|" +
            SubscriptionParser.hash(site.extend + "|" + site.headers.toSortedMap()).take(16)
        cache[cacheKey]?.takeIf { System.currentTimeMillis() < it.expiresAtMs }
            ?.let { return it.engine }
        val configBase = runCatching { subscriptions.config(site).url }
            .getOrDefault(site.resourceBaseUrl)
        val rule = loadRule(site, configBase)
        val encoding = rule.optString("编码").ifBlank { rule.optString("网页编码格式") }
        val fetch: RuleFetch = { url, headers, postBody ->
            fetchPage(site, configBase, url, headers, postBody, encoding)
        }
        val engine: RuleEngine = when (dialect) {
            RuleDialect.XBPQ -> {
                if (rule.optString("分类url").isBlank()) {
                    ruleFail("XBPQ 规则缺少分类地址，无法按规则运行")
                }
                XbpqEngine(rule, configBase, fetch)
            }
            RuleDialect.XYQ -> {
                if (rule.optString("分类链接").isBlank() && rule.optString("分类名称").isBlank()) {
                    ruleFail("XYQ 规则缺少分类链接，无法按规则运行")
                }
                XyqEngine(rule, configBase, fetch)
            }
        }
        // 优化23：满额先清过期条目，仍满才全清。旧版一到 32 直接
        // clear()，其余 31 个热引擎陪葬，下一轮逐站重建（含规则拉取）。
        if (cache.size >= 32) {
            val now = System.currentTimeMillis()
            cache.entries.removeAll { now >= it.value.expiresAtMs }
            if (cache.size >= 32) cache.clear()
        }
        cache[cacheKey] = CachedEngine(engine, System.currentTimeMillis() + CACHE_TTL_MS)
        return engine
    }

    private suspend fun loadRule(site: SubscriptionSite, configBase: String): JSONObject {
        val rule = when (val ext = site.ext) {
            is JSONObject -> JSONObject(ext.toString())
            is String -> {
                val text = ext.trim()
                when {
                    text.isEmpty() -> ruleFail("此站没有带规则（ext 为空），无法按规则运行")
                    text.startsWith("{") -> parseRuleJson(text)
                    text.startsWith("clan://", true) || text.startsWith("file:", true) ->
                        ruleFail("规则指向本地文件，已拒绝读取")
                    else -> {
                        val url = requireHttpUrl(
                            resolveRuleUrl(configBase, text), "规则文件地址",
                        )
                        val page = fetchPage(site, configBase, url, emptyMap(), null, "")
                        parseRuleJson(page.text)
                    }
                }
            }
            else -> ruleFail("此站没有带可解析的规则，无法按规则运行")
        }
        normalizeAliases(rule)
        return rule
    }

    /** XYQBiu 英文键变体 → XYQ 中文键（已有中文键时不覆盖）。 */
    private fun normalizeAliases(rule: JSONObject) {
        val aliases = mapOf(
            "class_url" to "分类链接", "class_name" to "分类名称",
            "class_value" to "分类名称替换词", "cat_mode" to "分类截取模式",
            "search_url" to "搜索链接", "home_url" to "首页推荐链接",
        )
        for ((english, chinese) in aliases) {
            if (rule.has(english) && !rule.has(chinese)) {
                rule.put(chinese, rule.opt(english))
            }
        }
    }

    private suspend fun fetchPage(
        site: SubscriptionSite,
        configBase: String,
        url: String,
        headers: Map<String, String>,
        postBody: String?,
        encoding: String,
    ): RulePage {
        requireHttpUrl(url)
        val merged = site.headers + headers
        var lastError: IOException? = null
        // 有限重试：网络异常重试一次，HTTP 状态错误不重试（403/404 重试无意义）。
        repeat(2) { attempt ->
            try {
                return execute(configBase, url, merged, postBody, encoding)
            } catch (error: CancellationException) {
                throw error
            } catch (error: RuleException) {
                throw error
            } catch (error: IOException) {
                lastError = error
                if (attempt == 1) {
                    ruleFail("规则抓页失败：网络连接不上，请检查网络后重试")
                }
            }
        }
        throw lastError ?: RuleException("规则抓页失败，请稍后重试")
    }

    private suspend fun execute(
        configBase: String,
        startUrl: String,
        mergedHeaders: Map<String, String>,
        postBody: String?,
        encoding: String,
    ): RulePage {
        var url = startUrl
        var body = postBody
        repeat(MAX_REDIRECTS + 1) { hop ->
            val headers = SubscriptionParser.scopedHeaders(
                configBase.ifBlank { startUrl }, url, mergedHeaders,
            )
            val (page, target, toGet) = executeOnce(url, headers, body, encoding)
            if (page != null) return page
            if (hop == MAX_REDIRECTS) ruleFail("源站跳转次数过多")
            url = requireHttpUrl(
                resolveRuleUrl(url, target ?: ruleFail("源站跳转无效")), "跳转地址",
            )
            if (toGet) body = null
        }
        ruleFail("源站跳转次数过多")
    }

    // 单次请求；返回（页面, 重定向目标, 是否改 GET），三者只居其一。
    private suspend fun executeOnce(
        url: String,
        headers: Map<String, String>,
        postBody: String?,
        encoding: String,
    ): Triple<RulePage?, String?, Boolean> {
        val builder = Request.Builder().url(url)
        headers.forEach { (key, value) -> builder.header(key, value) }
        if (postBody != null) {
            val form = FormBody.Builder()
            postBody.split('&').forEach { pair ->
                val parts = pair.split('=', limit = 2)
                if (parts.isNotEmpty() && parts[0].isNotBlank()) {
                    form.add(parts[0], parts.getOrNull(1).orEmpty())
                }
            }
            builder.post(form.build())
        }
        val call = http.newCall(builder.build())
        val response = suspendCancellableCoroutine<Response> { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                }
                override fun onResponse(call: Call, response: Response) {
                    continuation.resume(response) { _, value, _ -> value.close() }
                }
            })
        }
        return withContext(Dispatchers.IO) {
            response.use { value ->
                if (value.code in setOf(301, 302, 303, 307, 308)) {
                    return@use Triple(
                        null,
                        value.header("Location") ?: ruleFail("源站跳转无效"),
                        value.code in setOf(301, 302, 303),
                    )
                }
                if (!value.isSuccessful) {
                    ruleFail(
                        when (value.code) {
                            403 -> "源站拒绝访问（403），规则抓不到页面"
                            404 -> "源站页面不存在（404），规则可能已失效"
                            else -> "源站返回错误（${value.code}），规则抓页失败"
                        },
                    )
                }
                val body = value.body ?: ruleFail("源站返回为空，规则抓页失败")
                val bytes = body.byteStream().use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        if (out.size() + count > MAX_PAGE_BYTES) {
                            ruleFail("源站页面过大，已停止抓取")
                        }
                        out.write(buffer, 0, count)
                    }
                    out.toByteArray()
                }
                val charsetName = encoding.ifBlank {
                    body.contentType()?.charset()?.name().orEmpty()
                }
                val charset = runCatching { Charset.forName(charsetName) }
                    .getOrDefault(Charsets.UTF_8)
                Triple(RulePage(String(bytes, charset), value.request.url.toString()), null, false)
            }
        }
    }

    private companion object {
        const val CACHE_TTL_MS = 30 * 60 * 1000L
        const val MAX_PAGE_BYTES = 4 * 1024 * 1024
        const val MAX_REDIRECTS = 5
    }
}

/**
 * 规则先行回退 jar 的统一分发（用户拍板口径）：
 * 规则成功且核心非空用规则；规则抛错/核心为空且有 spider 回退 jar；
 * 无 spider 时规则错误给人话、合法空（搜索无结果等）按空返回；
 * 两条都失败抛人话汇总。取消异常不回退、不吞。
 */
suspend fun <T> ruleFirst(
    site: SubscriptionSite,
    coreEmpty: (T) -> Boolean,
    emptyIsLegit: Boolean,
    ruleCall: suspend () -> T,
    jarCall: suspend () -> T,
): T {
    val hasSpider = site.spider.isNotBlank()
    // Result 区分「调用失败」与「成功但值为 null」（detail 返回 Vod?），
    // 否则 null 会绕过 coreEmpty 判定并在 !! 处 NPE，既不回退也不人话。
    var ruleResult: Result<T>? = null
    var ruleError: RuleException? = null
    try {
        ruleResult = Result.success(ruleCall())
    } catch (error: CancellationException) {
        throw error
    } catch (error: RuleException) {
        ruleError = error
    } catch (error: YingzhouException) {
        ruleError = RuleException(error.message ?: "规则运行失败")
    } catch (error: Exception) {
        // 规则层未预料异常也只当规则失败处理并回退，不带类名示人。
        ruleError = RuleException("规则运行失败，可能是规则与源站页面对不上")
    }
    val empty = ruleResult?.let { coreEmpty(it.getOrThrow()) } ?: false
    return when (decideRuleOutcome(ruleError != null, empty, hasSpider, emptyIsLegit)) {
        RuleOutcome.USE_RULE, RuleOutcome.EMPTY_OK -> ruleResult!!.getOrThrow()
        RuleOutcome.RULE_ERROR -> throw YingzhouException(
            "${site.name}：${ruleError?.message ?: "规则没有提取到内容"}",
        )
        RuleOutcome.FALLBACK_JAR -> try {
            jarCall()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            throw combinedRuleJarError(
                site.name,
                ruleError?.message ?: "规则没有提取到内容",
                error,
            )
        }
    }
}

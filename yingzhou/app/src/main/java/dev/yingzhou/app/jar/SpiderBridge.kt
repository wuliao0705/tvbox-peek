package dev.yingzhou.app.jar

import com.github.catvod.crawler.Spider
import com.github.catvod.crawler.SpiderApi
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.util.Collections
import java.util.IdentityHashMap

/**
 * Shared host-side spider bridge semantics (FongMi/PeekPro compatible):
 * unimplemented or blank content results are empty results, not failures.
 */
object SpiderBridge {
    const val MAX_RESULT_BYTES = 8 * 1024 * 1024

    /** Blank/null spider output (classic CatVodSpider default) parses as an empty object.
     *  数组/注释/尾逗号/字符串化 JSON 与 CMS/T4 同口径打捞（TvBoxJson.parseWireJson），
     *  spider 回 "null" 或裸数组此前整站报「JAR 失败」。 */
    fun parseResult(raw: String?): JSONObject {
        val text = raw.orEmpty()
        require(text.length <= MAX_RESULT_BYTES) { "JAR JSON响应过大" }
        if (text.isBlank()) return JSONObject()
        return dev.yingzhou.app.subscription.TvBoxJson.parseWireJson(text, emptyAsObject = true)
    }

    /** FongMi proxy default: a plain 404 triple instead of an exception. */
    fun proxyNotFound(): Array<Any> = arrayOf(404, "text/plain", ByteArrayInputStream(ByteArray(0)))

    /**
     * Bind siteKey + host API on the loaded spider and propagate both to any
     * inner spider it delegates to. Guard-packaged jars create the real spider
     * inside the outer class constructor and forward every content call to it;
     * without propagation the inner spider sees an empty siteKey and a null
     * spiderApi even though the host bound the outer instance.
     */
    fun bindHost(spider: Any, siteKey: String, api: SpiderApi) {
        val visited = Collections.newSetFromMap(IdentityHashMap<Any, Boolean>())
        bind(spider, siteKey, api, visited, depth = 0)
    }

    private fun bind(spider: Any, siteKey: String, api: SpiderApi, visited: MutableSet<Any>, depth: Int) {
        if (depth > 4 || !visited.add(spider)) return
        runCatching { spider.javaClass.getField("siteKey").set(spider, siteKey) }
        if (spider is Spider) runCatching { spider.initApi(api) }
        var type: Class<*>? = spider.javaClass
        while (type != null && type != Any::class.java) {
            for (field in type.declaredFields) {
                if (java.lang.reflect.Modifier.isStatic(field.modifiers)) continue
                if (!Spider::class.java.isAssignableFrom(field.type)) continue
                val inner = runCatching {
                    field.isAccessible = true
                    field.get(spider)
                }.getOrNull() ?: continue
                if (inner !== spider) bind(inner, siteKey, api, visited, depth + 1)
            }
            type = type.superclass
        }
    }
}

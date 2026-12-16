package dev.yingzhou.app.jar

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

data class JarProxyResponse(val status: Int, val mime: String, val body: InputStream,
    val headers: Map<String, String> = emptyMap())

/** Exact instance binding: never dispatch a request to whichever JAR ran most recently. */
object JarProxyRegistry {
    private val handlers = ConcurrentHashMap<String, (Map<String, String>) -> Array<*>?>()
    fun bind(sourceKey: String, handler: (Map<String, String>) -> Array<*>?): ((Map<String, String>) -> Array<*>?)? = handlers.put(sourceKey, handler)
    fun canHandle(sourceKey: String): Boolean = handlers.containsKey(sourceKey)
    fun unbind(sourceKey: String) { handlers.remove(sourceKey) }
    /** 条件解绑：旧持有者不得删掉同 key 的新绑定。 */
    fun unbind(sourceKey: String, handler: (Map<String, String>) -> Array<*>?) { handlers.remove(sourceKey, handler) }
    fun normalize(url: String, sourceKey: String, gatewayBase: String): String {
        if (url.isBlank()) return url
        val uri = runCatching { URI(url) }.getOrNull()
        val localProxy = uri?.host in setOf("127.0.0.1", "localhost", "0.0.0.0") && uri?.path == "/proxy"
        if (!url.startsWith("proxy://") && !localProxy) return url
        require(gatewayBase.isNotBlank()) { "JAR本机代理尚未就绪" }
        val query = if (url.startsWith("proxy://")) url.removePrefix("proxy://").removePrefix("?") else uri?.rawQuery.orEmpty()
        val fields = query.split('&').filter { it.isNotBlank() && !it.substringBefore('=').equals("sourceKey", true) }
        return "$gatewayBase/proxy?" + (fields + "sourceKey=${URLEncoder.encode(sourceKey, "UTF-8")}").joinToString("&")
    }
    @JvmOverloads fun dispatch(sourceKey: String, params: Map<String, String>, headers: Map<String, String> = emptyMap(), method: String = "GET"): JarProxyResponse {
        val callback = handlers[sourceKey] ?: error("JAR代理实例已过期，请重新加载站点")
        val forwarded = HashMap(params)
        forwarded["method"] = method
        headers.forEach { (k,v) -> forwarded["header.$k"] = v }
        headers.entries.firstOrNull { it.key.equals("range", true) }?.let { forwarded["Range"] = it.value; forwarded["range"] = it.value }
        val result = callback(forwarded) ?: error("JAR代理返回空值")
        require(result.size >= 3) { "JAR代理响应结构无效" }
        val status = result[0].toString().toIntOrNull() ?: error("JAR代理状态码无效")
        require(status in 100..599) { "JAR代理状态码超界" }
        val body = when (val value = result[2]) {
            is InputStream -> value
            is ByteArray -> ByteArrayInputStream(value)
            is String -> ByteArrayInputStream(value.toByteArray())
            else -> error("JAR代理正文类型不支持")
        }
        val responseHeaders = (result.getOrNull(3) as? Map<*, *>)?.entries?.associate { it.key.toString() to it.value.toString() }.orEmpty()
        return JarProxyResponse(status, result[1]?.toString() ?: "application/octet-stream", body, responseHeaders)
    }
}

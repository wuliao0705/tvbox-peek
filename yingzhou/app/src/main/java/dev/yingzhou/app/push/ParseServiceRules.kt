package dev.yingzhou.app.push

// 作者：无聊
/**
 * 订阅 parses 的纯规则（可单测）：ext.flag 匹配与尝试顺序。
 *
 * TVBox parses 形态：{name,type,url,ext:{flag:[平台标识...],header:{...}}}。
 * type=1 JSON 解析接口，type=0 网页解析（需嗅探）。带 flag 的解析只服务对应
 * 平台线路（如 qq/youku）；旧逻辑不看 flag 挨个试，无关解析白等超时，
 * 还可能把别平台的解析结果误当直链。
 */
object ParseServiceRules {

    data class Service(
        val name: String,
        val url: String,
        val type: Int,
        val flags: List<String> = emptyList(),
        val headers: Map<String, String> = emptyMap(),
    ) {
        val isJson: Boolean get() = type == 1
    }

    /** flag 匹配：解析未声明 flag 视为通用；声明了则须与线路名互含（忽略大小写）。 */
    fun flagMatches(service: Service, lineFlag: String): Boolean {
        if (service.flags.isEmpty()) return true
        val flag = lineFlag.trim().lowercase()
        if (flag.isBlank()) return false
        return service.flags.any { declared ->
            val d = declared.trim().lowercase()
            // 单字 flag（如 "q"）子串匹配会误吞所有线路，只认全等；
            // 双向子串保留 qq线/qq 形态，但要求短边至少 2 字符。
            d.isNotBlank() && (d == flag ||
                (minOf(d.length, flag.length) >= 2 && (d in flag || flag in d)))
        }
    }

    /**
     * 尝试顺序：先 JSON 解析（快失败快换），其中 flag 匹配的排前；
     * 通用（无 flag）的次之；flag 明确不匹配的 JSON 解析只在没有可用
     * JSON 解析时才垫底试（线路名可能不是平台标识，留一线机会但不抢跑）。
     * 网页解析（嗅探慢）只取第一个 flag 匹配或通用的。
     */
    fun ordered(services: List<Service>, lineFlag: String, maxJson: Int = 4): Pair<List<Service>, Service?> {
        // 空 url 解析试了必失败；重复 url+type 只试一次，别白等超时。
        val usable = services.filter { it.url.isNotBlank() }
            .distinctBy { it.type to it.url.trim() }
        val json = usable.filter { it.isJson }
        val matched = json.filter { flagMatches(it, lineFlag) && it.flags.isNotEmpty() }
        val generic = json.filter { it.flags.isEmpty() }
        val mismatched = json.filter { it.flags.isNotEmpty() && !flagMatches(it, lineFlag) }
        val jsonOrder = (matched + generic).ifEmpty { mismatched }.take(maxJson.coerceAtLeast(0))
        // type=2 是 Parallel/Sequence 等扩展解析入口，不能当网页解析嗅探；只认 type=0。
        val web = usable.filter { it.type == 0 }
            .sortedBy { if (it.flags.isNotEmpty() && flagMatches(it, lineFlag)) 0 else 1 }
            .firstOrNull { flagMatches(it, lineFlag) || it.flags.isEmpty() }
        return jsonOrder to web
    }

    /** 解析接口目标地址：{url} 占位替换，否则尾拼编码后的原地址。 */
    fun targetUrl(serviceUrl: String, pageUrl: String, encode: (String) -> String): String = when {
        serviceUrl.contains("{url}") -> serviceUrl.replace("{url}", encode(pageUrl))
        serviceUrl.endsWith("=") || serviceUrl.endsWith("?") || serviceUrl.endsWith("&") ||
            serviceUrl.endsWith("/") -> serviceUrl + encode(pageUrl)
        // 裸接口地址没带参数名：补 ?url=，否则拼成 https://jx/x<编码> 必 404。
        '?' !in serviceUrl -> serviceUrl + "?url=" + encode(pageUrl)
        else -> serviceUrl + "&url=" + encode(pageUrl)
    }
}

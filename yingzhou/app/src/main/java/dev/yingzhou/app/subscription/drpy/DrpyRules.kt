package dev.yingzhou.app.subscription.drpy

import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.data.VodClass
import java.net.URLEncoder

// drpy/JS 源运行器可做部分（优化23 大改待办）：经典 drpy 规则
// （var rule = {host,url,searchUrl,class_name,一级,二级,搜索,推荐,预处理}）
// 字符串选择器形态 + 同步 request() 的函数形态，Rhino + jsoup 可跑。
// drpyS/drpy2 的 async/await、cheerio、ES module 形态 Rhino 跑不了，
// 识别后明示不支持，不假装能播（见 unsupportedFeature）。
// 本文件纯逻辑；引擎见 DrpyEngine，仓库接线见 DrpySourceRepository。

object DrpyRules {

    /** 一级/搜索选择器串：列表选择器;标题;图片;备注;链接（字段可空、可为 js:）。 */
    data class ListSpec(
        val listSelector: String,
        val title: String = "",
        val pic: String = "",
        val remarks: String = "",
        val link: String = "",
        val content: String = "",
    )

    fun parseListSpec(raw: String): ListSpec? {
        val parts = raw.split(";").map { it.trim() }
        if (parts.isEmpty() || parts[0].isBlank()) return null
        return ListSpec(
            listSelector = parts[0],
            title = parts.getOrElse(1) { "" },
            pic = parts.getOrElse(2) { "" },
            remarks = parts.getOrElse(3) { "" },
            link = parts.getOrElse(4) { "" },
            content = parts.getOrElse(5) { "" },
        )
    }

    /**
     * drpy URL 模板：fyclass=分类 id、fypage=页码、fyid=详情 id、
     * **=搜索词、fyfilter=筛选串；模板可带 [..] 可选段（第 1 页省略段内
     * 内容的常见写法 `[/fyclass/fypage.html]` 反之），按 drpy 口径：
     * 页码为 1 时去掉方括号段、其余页保留段内并去括号。
     * 相对模板以 host 拼接。
     */
    fun buildUrl(
        template: String,
        host: String,
        fyclass: String = "",
        fypage: Int = 1,
        fyid: String = "",
        keyword: String = "",
        fyfilter: String = "",
    ): String {
        var url = template.trim()
        url = Regex("""\[([^\]]*)]""").replace(url) { m ->
            if (fypage <= 1) "" else m.groupValues[1]
        }
        url = url.replace("fyclass", fyclass)
            .replace("fypage", fypage.toString())
            .replace("fyid", fyid)
            .replace("fyfilter", fyfilter)
            .replace("**", URLEncoder.encode(keyword, "UTF-8").replace("+", "%20"))
        if (url.startsWith("http://") || url.startsWith("https://")) return url
        val base = host.trimEnd('/')
        return when {
            url.isBlank() -> base
            url.startsWith("/") -> base + url
            base.isBlank() -> url
            else -> "$base/$url"
        }
    }

    /** class_name/class_url 以 & 分隔一一对应；url 缺省用 name 当 id。 */
    fun parseClasses(className: String, classUrl: String): List<VodClass> {
        val names = className.split("&").map { it.trim() }.filter { it.isNotEmpty() }
        val urls = classUrl.split("&").map { it.trim() }
        return names.mapIndexed { i, name ->
            VodClass(typeId = urls.getOrElse(i) { "" }.ifBlank { name }, typeName = name)
        }
    }

    /** 选择器字段：`css&&attr` 取属性、`css&&Text` 取文本、无 && 取文本。 */
    data class FieldSpec(val selector: String, val attr: String)

    fun parseField(raw: String): FieldSpec {
        val idx = raw.lastIndexOf("&&")
        if (idx < 0) return FieldSpec(raw.trim(), "Text")
        return FieldSpec(
            raw.substring(0, idx).trim(),
            raw.substring(idx + 2).trim().ifBlank { "Text" },
        )
    }

    /** 二级 desc 串：备注;年份;地区;演员;导演（drpy 固定顺序，字段可空）。 */
    fun applyDesc(vod: Vod, descParts: List<String>): Vod = vod.copy(
        vodRemarks = descParts.getOrElse(0) { "" }.ifBlank { vod.vodRemarks },
        vodYear = descParts.getOrElse(1) { "" },
        vodArea = descParts.getOrElse(2) { "" },
        vodActor = descParts.getOrElse(3) { "" },
        vodDirector = descParts.getOrElse(4) { "" },
    )

    /**
     * 播放 lazy 结果：drpy play 的 lazy 可返回直链字符串，或
     * {parse:0/1,url,header} 对象串（引擎已 JSON 化）。
     * 返回 (url, parse, headerJson)。
     */
    fun parseLazyResult(raw: String): Triple<String, Int, String> {
        val text = raw.trim()
        if (!text.startsWith("{")) return Triple(text, 0, "")
        val obj = runCatching { org.json.JSONObject(text) }.getOrNull()
            ?: return Triple(text, 0, "")
        val url = obj.optString("url")
        val parse = obj.optInt("parse", 0)
        val header = obj.opt("header")?.takeUnless { it === org.json.JSONObject.NULL }
            ?.let { if (it is org.json.JSONObject) it.toString() else it.toString() }
            .orEmpty()
        return Triple(url, parse, header)
    }

    /** 直链判定：常见流媒体/视频后缀或 parse=0 的 http 链。 */
    fun looksDirectPlayable(url: String): Boolean {
        val path = url.substringBefore('?').lowercase()
        return listOf(".m3u8", ".mp4", ".mkv", ".flv", ".avi", ".mov", ".ts", ".webm")
            .any { path.endsWith(it) }
    }

    /**
     * Rhino 跑不了的形态识别：async/await、cheerio、ES module import、
     * drpyS 的 __jsEvalReturn/模块导出。命中返回人话原因，未命中 null。
     */
    fun unsupportedFeature(script: String): String? {
        val code = stripCommentsAndStrings(script)
        return when {
            Regex("""\basync\s+function\b|\basync\s*\(""").containsMatchIn(code) ||
                Regex("""\bawait\s+""").containsMatchIn(code) ->
                "这是 drpyS 异步 JS 源，映舟 JS 运行器暂不支持 async/await，请换同接口的经典 drpy/py/CMS 版本"
            "cheerio" in code ->
                "这是依赖 cheerio 的 JS 源，映舟 JS 运行器暂不支持，请换同接口的经典 drpy/py/CMS 版本"
            Regex("""^\s*import\s+""", RegexOption.MULTILINE).containsMatchIn(code) ||
                "export default" in code || "__jsEvalReturn" in code ->
                "这是模块化 JS 源（drpy2/drpyS），映舟 JS 运行器暂不支持，请换同接口的经典 drpy/py/CMS 版本"
            "var rule" !in script && "rule =" !in script && "rule=" !in script ->
                "没找到 drpy 的 rule 定义，这个 JS 文件不是经典 drpy 源"
            else -> null
        }
    }

    /** 粗剥注释与字符串，避免正文里的 async/cheerio 字样误判。 */
    fun stripCommentsAndStrings(script: String): String {
        val out = StringBuilder(script.length)
        var i = 0
        while (i < script.length) {
            val c = script[i]
            val next = script.getOrNull(i + 1)
            when {
                c == '/' && next == '/' -> {
                    while (i < script.length && script[i] != '\n') i++
                }
                c == '/' && next == '*' -> {
                    i += 2
                    while (i + 1 < script.length && !(script[i] == '*' && script[i + 1] == '/')) i++
                    i = minOf(i + 2, script.length)
                }
                c == '"' || c == '\'' || c == '`' -> {
                    val quote = c; i++
                    while (i < script.length && script[i] != quote) {
                        if (script[i] == '\\') i++
                        i++
                    }
                    i++
                    out.append("\"\"")
                }
                else -> { out.append(c); i++ }
            }
        }
        return out.toString()
    }

    /** 相对链接补全（封面/详情 id/播放链）：以页面 URL 为基准。 */
    fun resolve(base: String, value: String): String {
        val v = value.trim()
        if (v.isBlank() || v.startsWith("http://") || v.startsWith("https://") ||
            v.startsWith("data:") || v.startsWith("magnet:")) return v
        return runCatching { java.net.URI(base).resolve(v).toString() }.getOrDefault(v)
    }

    /** 从详情链接抽 fyid：drpy 二级靠 url 模板 fyid 回填，id 存整链最稳。 */
    fun detailIdFromLink(link: String): String = link.trim()
}

package dev.yingzhou.app.subscription

import org.json.JSONArray
import org.json.JSONObject
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import javax.xml.parsers.DocumentBuilderFactory

/**
 * CMS type=0 XML 基础解析（MacCMS rss 结构）：
 * rss>class>ty[id]、rss>list[page,pagecount,pagesize,recordcount]>video>字段、
 * video>dl>dd[flag] 播放地址。映射成与 JSON CMS 相同的 JSONObject 形状，
 * 复用 TvBoxJson 的 home/page/list。纯 JVM 可测；禁用 DOCTYPE/外部实体防 XXE。
 * 编码由 XML prolog 声明决定（常见 UTF-8/GBK），直接喂字节给解析器。
 */
object CmsXml {
    fun looksLikeXml(bytes: ByteArray): Boolean {
        val head = String(bytes, 0, minOf(bytes.size, 2048), Charsets.UTF_8)
            .trimStart().removePrefix("\uFEFF").trimStart()
        // 注释/DOCTYPE 在 rss 根之前时也认（此前误走 JSON 解析整站失败）。
        return head.startsWith("<?xml") || head.startsWith("<rss", true) ||
            ((head.startsWith("<!--") || head.startsWith("<!DOCTYPE", true)) &&
                head.contains("<rss", true))
    }

    fun toJson(bytes: ByteArray): JSONObject {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            isExpandEntityReferences = false
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            runCatching { setXIncludeAware(false) }
        }
        val builder = factory.newDocumentBuilder().apply {
            setEntityResolver { _, _ -> throw IllegalArgumentException("不允许外部XML实体") }
        }
        val document = builder.parse(ByteArrayInputStream(bytes))
        val root = document.documentElement ?: throw IllegalArgumentException("XML 没有根节点")

        // 根下多一层包裹（rss>data>list 等）时按标签名找首个 class/list。
        fun find(name: String): Element? = root.child(name)
            ?: (root.getElementsByTagName(name).item(0) as? Element)
        val classes = JSONArray()
        find("class")?.children("ty")?.forEach { ty ->
            classes.put(JSONObject()
                .put("type_id", ty.getAttribute("id").orEmpty())
                .put("type_name", ty.textContent.orEmpty().trim())
                .put("vod_tag", ty.getAttribute("vod_tag").orEmpty()
                    .ifBlank { ty.getAttribute("tag").orEmpty() }))
        }

        val listNode = find("list")
        val videos = JSONArray()
        listNode?.children("video")?.take(2000)?.forEach { video ->
            val flags = mutableListOf<String>()
            val urls = mutableListOf<String>()
            video.child("dl")?.children("dd")?.forEach { dd ->
                val flag = dd.getAttribute("flag").orEmpty().ifBlank { "播放" }
                val url = dd.textContent.orEmpty().trim()
                if (url.isNotBlank()) { flags += flag; urls += url }
            }
            videos.put(JSONObject()
                .put("vod_id", video.text("id"))
                .put("vod_name", video.text("name"))
                .put("vod_pic", video.text("pic"))
                .put("type_name", video.text("type"))
                .put("vod_remarks", video.text("remarks").ifBlank { video.text("note") })
                .put("vod_year", video.text("year"))
                .put("vod_area", video.text("area"))
                .put("vod_actor", video.text("actor"))
                .put("vod_director", video.text("director"))
                .put("vod_content", video.text("des"))
                .put("vod_play_from", flags.joinToString("$$$"))
                .put("vod_play_url", urls.joinToString("$$$"))
                .put("vod_tag", video.text("vod_tag")))
        }

        return JSONObject()
            .put("class", classes)
            .put("list", videos)
            .put("page", listNode?.getAttribute("page")?.toIntOrNull() ?: 1)
            .put("pagecount", listNode?.getAttribute("pagecount")?.toIntOrNull() ?: 0)
            .put("total", listNode?.getAttribute("recordcount")?.toIntOrNull() ?: videos.length())
            .put("limit", listNode?.getAttribute("pagesize")?.toIntOrNull() ?: videos.length())
    }

    private fun Element.child(name: String): Element? =
        children(name).firstOrNull()

    private fun Element.children(name: String): List<Element> {
        val nodes = getElementsByTagName(name)
        // 只取直属子节点，避免 video 内的同名标签串扰
        return (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }
            .filter { it.parentNode === this }
    }

    private fun Element.text(name: String): String =
        child(name)?.textContent.orEmpty().trim()
}

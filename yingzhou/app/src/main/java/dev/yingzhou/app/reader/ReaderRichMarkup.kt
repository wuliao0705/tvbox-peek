package dev.yingzhou.app.reader

import dev.yingzhou.app.player.PlaybackItem
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser
import java.net.URI
import java.net.URLDecoder
import android.util.Base64

/** Only source-owned, pre-mapped scripts survive. Nothing in this document is executable HTML. */
internal data class ReaderRichDocument(
    val body: String,
    val scripts: Map<String, String>,
    val images: Map<String, String>,
    /** UTF-16 length of sanitized DOM text, not the plain-text reader's original string. */
    val textLength: Int,
)

internal object ReaderRichMarkup {
    private const val MAX_HTML = 2_000_000
    private const val MAX_SCRIPT = 100_000
    // One action per paragraph bubble plus the chapter-end card last: a
    // 512 cap left long chapters with a visible but unclickable 本章说 card.
    // Total script bytes stay bounded by MAX_HTML / the actions payload.
    private const val MAX_ACTIONS = 2048
    private val tags = setOf("p", "div", "span", "br", "hr", "h1", "h2", "h3", "h4", "h5", "h6",
        "b", "strong", "i", "em", "u", "s", "small", "sup", "sub", "blockquote", "pre", "code",
        "ul", "ol", "li", "dl", "dt", "dd", "a", "button", "img", "figure", "figcaption",
        "table", "thead", "tbody", "tfoot", "tr", "td", "th", "ruby", "rt", "rp", "font", "center")
    private val css = setOf("display", "width", "height", "max-width", "max-height", "min-width", "min-height",
        "margin", "margin-left", "margin-right", "margin-top", "margin-bottom", "padding", "padding-left",
        "padding-right", "padding-top", "padding-bottom", "text-align", "text-indent", "vertical-align",
        "white-space", "color", "background-color", "font-weight", "font-style", "text-decoration", "border",
        "border-radius", "border-color", "border-width", "border-style", "border-collapse")
    private val svgTags = setOf("svg", "g", "path", "rect", "circle", "ellipse", "line", "polyline", "polygon",
        "text", "tspan", "defs", "lineargradient", "radialgradient", "stop", "clippath", "mask", "title", "desc")
    private val svgAttrs = setOf("xmlns", "width", "height", "viewbox", "preserveaspectratio", "d", "x", "y", "x1", "y1",
        "x2", "y2", "cx", "cy", "r", "rx", "ry", "points", "fill", "fill-opacity", "fill-rule", "stroke",
        "stroke-width", "stroke-opacity", "stroke-linecap", "stroke-linejoin", "opacity", "transform", "font-family",
        "font-size", "font-weight", "text-anchor", "dominant-baseline", "offset", "stop-color", "stop-opacity", "id")

    fun prepare(rawHtml: String, actions: String = "", baseUrl: String = ""): ReaderRichDocument {
        require(rawHtml.length <= MAX_HTML) { "富正文超过本地阅读上限" }
        val document = Jsoup.parse(rawHtml)
        document.outputSettings().prettyPrint(false)
        document.select("script,iframe,frame,frameset,object,embed,applet,link,meta,base,style,noscript,template,form,input,textarea,select,video,audio,source,track").remove()
        val scripts = linkedMapOf<String, String>()
        val scriptIds = HashMap<String, String>()
        val images = linkedMapOf<String, String>()
        fun register(script: String): String? {
            if (script.isBlank() || script.length > MAX_SCRIPT) return null
            scriptIds[script]?.let { return it }
            if (scripts.size >= MAX_ACTIONS) return null
            val id = "a${scripts.size}"; scripts[id] = script; scriptIds[script] = id; return id
        }
        val declared = try { JSONArray(actions) } catch (_: Exception) { JSONArray() }
        val declaredScripts = (0 until minOf(declared.length(), MAX_ACTIONS)).mapNotNull {
            declared.optJSONObject(it)?.optString("script")?.takeIf { code -> code.isNotBlank() && code.length <= MAX_SCRIPT }
        }.toSet()
        val body = document.body()
        for (element in body.getAllElements().toList().drop(1)) {
            if (element.parent() == null) continue
            if (element.normalName() !in tags) { element.unwrap(); continue }
            var script = ""
            val annotation = element.textNodes().firstOrNull { "@onclick:" in it.wholeText }
            if (annotation != null) {
                val original = annotation.wholeText
                script = original.substringAfter("@onclick:").trim()
                annotation.text(original.substringBefore("@onclick:").trimEnd())
            }
            val originalHref = element.attr("href")
            if (script.isEmpty() && originalHref.startsWith("@onclick:")) script = originalHref.removePrefix("@onclick:").trim()
            if (script.isEmpty() && originalHref.startsWith("javascript:", true)) script = originalHref.substring(11)
            if (script.isEmpty() && element.attr("onclick") in declaredScripts) script = element.attr("onclick")
            val originalSource = element.attr("src")
            val sourceParts = splitOptions(originalSource)
            val options = sourceParts.second
            if (script.isEmpty()) script = options?.optString("click").orEmpty()
            if (script.isEmpty() && element.normalName() == "img") {
                for (i in 0 until minOf(declared.length(), MAX_ACTIONS)) {
                    val action = declared.optJSONObject(i) ?: continue
                    if (action.optString("image").isNotEmpty() && action.optString("image") == sourceParts.first) {
                        script = action.optString("script"); break
                    }
                }
            }
            val safeStyle = cleanStyle(element.attr("style"))
            val keep = element.attributes().asList().filter { it.key.lowercase() in setOf("alt", "title", "colspan", "rowspan", "dir", "lang") }
                .associate { it.key.lowercase() to it.value.take(1000) }
            val fontColor = element.attr("color").takeIf { it.matches(Regex("#[0-9a-fA-F]{3,8}|[a-zA-Z]{1,20}")) }
            element.clearAttributes()
            keep.forEach { (k, v) -> element.attr(k, v) }
            if (safeStyle.isNotEmpty()) element.attr("style", safeStyle)
            if (fontColor != null) element.attr("color", fontColor)
            if (element.normalName() == "button") element.attr("type", "button")
            if (element.normalName() == "img") {
                val source = safeImage(sourceParts.first, baseUrl)
                if (source == null) {
                    element.replaceWith(TextNode(element.attr("alt").ifBlank { "[图片不可用]" })); continue
                }
                if (source.startsWith("data:")) element.attr("src", source)
                else {
                    val id = images.entries.firstOrNull { it.value == source }?.key ?: "i${images.size}".also { images[it] = source }
                    // Only app code later supplies the image bytes. WebView never receives a network URL.
                    element.attr("data-yz-image", id)
                }
                val full = options?.optString("style").equals("FULL", true)
                val inline = options?.optString("style").equals("text", true)
                element.attr("class", if (full) "yz-full" else if (inline) "yz-inline" else "yz-image")
                val width = options?.optString("width").orEmpty()
                if (width.matches(Regex("(?:[1-9][0-9]{0,3}(?:px|%)?|(?:0?\\.[0-9]{1,3})?em)"))) {
                    val normalized = if (width.all(Char::isDigit)) width + "px" else width
                    element.attr("style", element.attr("style") + ";width:" + normalized)
                }
            }
            register(script)?.let { id ->
                element.attr("data-yz-action", id).attr("role", "button").attr("tabindex", "0")
                if (!element.hasAttr("title")) element.attr("title", "查看书源评论")
            }
        }
        pruneEmptyBlocks(body)
        fun textSize(element: Element): Int = element.childNodes().sumOf {
            when (it) { is TextNode -> it.wholeText.length; is Element -> textSize(it); else -> 0 }
        }
        return ReaderRichDocument(body.html(), scripts.toMap(), images.toMap(), textSize(body))
    }

    private val emptyBlockTags = setOf("p", "div", "li", "blockquote", "h1", "h2", "h3", "h4", "h5", "h6",
        "figcaption", "figure", "dt", "dd", "center", "pre", "ul", "ol", "dl")
    private val visibleKeepTags = setOf("img", "table", "hr", "svg", "button")

    private fun hasVisibleContent(element: Element): Boolean {
        if (element.hasAttr("data-yz-action")) return true
        val text = StringBuilder()
        fun walk(node: Element) {
            for (child in node.childNodes()) when (child) {
                is TextNode -> text.append(child.wholeText)
                is Element -> walk(child)
                else -> Unit
            }
        }
        walk(element)
        if (TextPagination.hasVisibleText(text.toString())) return true
        return element.getAllElements().any {
            it !== element && (it.normalName() in visibleKeepTags || it.hasAttr("data-yz-action"))
        }
    }

    /**
     * Empty blocks (<p><br></p>, whitespace-only divs, ...) still take a line plus
     * margins in the paged WebView, so a run of them becomes blank pages. Drop
     * leading/trailing runs entirely and keep at most one consecutive empty block
     * between real content as paragraph spacing. Blocks carrying an image, table,
     * rule or a mapped action are content, never pruned. Runs bottom-up so nested
     * wrappers collapse once their children are gone. Whitespace text nodes are
     * left alone to keep rich-offset drift as small as the deletion allows.
     */
    private fun pruneEmptyBlocks(body: Element) {
        for (parent in body.getAllElements().asReversed()) {
            if (parent.parent() == null && parent !== body) continue
            // Leaf blocks are pruned as a whole by their parent; descending into
            // them first would strip the <br> from a kept spacer (<p><br></p>).
            if (parent !== body && parent.normalName() in setOf("p", "h1", "h2", "h3", "h4", "h5", "h6", "figcaption", "dt", "dd", "pre")) continue
            val children = parent.childNodes().toList()
            if (children.none { it is Element }) continue
            fun emptyBlock(node: org.jsoup.nodes.Node): Boolean =
                node is Element && node.normalName() in emptyBlockTags && !hasVisibleContent(node)
            fun spacer(node: org.jsoup.nodes.Node): Boolean = when (node) {
                is Element -> node.normalName() == "br" || emptyBlock(node)
                is TextNode -> !TextPagination.hasVisibleText(node.wholeText)
                else -> true
            }
            var index = 0
            while (index < children.size) {
                if (!spacer(children[index])) { index++; continue }
                var end = index
                while (end < children.size && spacer(children[end])) end++
                val run = children.subList(index, end)
                val empties = run.filter { emptyBlock(it) }
                val breaks = run.filter { it is Element && it.normalName() == "br" }
                if (empties.isNotEmpty() || breaks.isNotEmpty()) {
                    val interior = index > 0 && end < children.size
                    // Interior runs keep one spacer (empty block preferred); edge runs keep none.
                    val keep = if (interior) empties.firstOrNull() ?: breaks.first() else null
                    for (node in run) {
                        if (node === keep) continue
                        if (node is Element && (emptyBlock(node) || node.normalName() == "br")) node.remove()
                    }
                }
                index = end
            }
        }
    }

    /** JSON suffix belongs to the source image protocol; never send it to the image decoder. */
    internal fun splitOptions(src: String): Pair<String, JSONObject?> {
        // Options may nest objects (headers:{...}) after click/style, so the
        // last ",{" is inside the suffix, not its start. Take the first
        // candidate whose whole suffix parses as one options object.
        var from = 0
        while (true) {
            val at = src.indexOf(",{", from)
            if (at < 0) return src to null
            val suffix = src.substring(at + 1).trim()
            if (suffix.endsWith("}")) {
                val options = try { JSONObject(suffix) } catch (_: Exception) { null }
                if (options != null && listOf("click", "style", "width", "headers", "header", "type")
                        .any { options.has(it) }) return src.substring(0, at) to options
            }
            from = at + 2
        }
    }

    private fun cleanStyle(style: String): String = style.split(';').mapNotNull {
        val key = it.substringBefore(':').trim().lowercase()
        val value = it.substringAfter(':', "").trim()
        // Viewport/percentage heights from source markup (min-height:100vh
        // wrappers, height:100% spacers) turn a whole paged column blank;
        // the reader owns column height, source blocks size to content.
        val viewportSized = key in setOf("height", "min-height", "max-height") &&
            (value.contains("vh", true) || value.contains('%') ||
                (value.removeSuffix("px").toIntOrNull() ?: 0) > 600)
        if (key !in css || viewportSized || value.length > 160 ||
            !value.matches(Regex("[a-zA-Z0-9#.,%() +\\-]*")) ||
            Regex("(?i)url|expression|var\\(|attr\\(|image|behavior|javascript").containsMatchIn(value)) null else "$key:$value"
    }.joinToString(";")

    private fun safeImage(value: String, baseUrl: String): String? {
        if (value.length > MAX_HTML || value.any { it.code < 32 }) return null
        if (value.startsWith("data:image/svg+xml", true)) return sanitizeSvg(value)
        if (Regex("(?i)^data:image/(png|jpeg|jpg|gif|webp|avif);base64,[A-Za-z0-9+/=\\s]+$").matches(value)) return value
        return try {
            val uri = URI(value).let { if (it.isAbsolute) it else URI(baseUrl).resolve(it) }
            if (uri.scheme?.lowercase() in setOf("https", "http", "proxy") && uri.rawUserInfo == null && uri.host != null) uri.toASCIIString() else null
        } catch (_: Exception) { null }
    }

    private fun sanitizeSvg(value: String): String? = try {
        val comma = value.indexOf(',')
        if (comma < 0) null else {
            val header = value.substring(0, comma)
            val raw = if (header.endsWith(";base64", true)) String(Base64.decode(value.substring(comma + 1), Base64.DEFAULT), Charsets.UTF_8)
                else URLDecoder.decode(value.substring(comma + 1).replace("+", "%2B"), "UTF-8")
            if (raw.length > MAX_HTML || "<!ENTITY" in raw.uppercase() || "<!DOCTYPE" in raw.uppercase()) null else {
                val svg = Jsoup.parse(raw, "", Parser.xmlParser()).children().firstOrNull { it.normalName() == "svg" }
                if (svg == null) null else {
                    for (element in svg.getAllElements().toList()) {
                        if (element.normalName() !in svgTags) { element.remove(); continue }
                        element.attributes().asList().forEach { a ->
                            if (a.key.lowercase() !in svgAttrs || Regex("(?i)url\\s*\\(|javascript:|https?:|data:").containsMatchIn(a.value)) element.removeAttr(a.key)
                        }
                    }
                    svg.attr("xmlns", "http://www.w3.org/2000/svg")
                    "data:image/svg+xml;base64," + Base64.encodeToString(svg.outerHtml().toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
                }
            }
        }
    } catch (_: Exception) { null }

    /** Decode only this book's authenticated declarative chapter token, never a chapter-name guess. */
    fun chapterBaseUrl(item: PlaybackItem): String {
        fun http(value: String): String? = try {
            val uri = URI(value)
            value.takeIf { uri.scheme in setOf("http", "https") && !uri.host.isNullOrBlank() && uri.rawUserInfo == null }
        } catch (_: Exception) { null }
        if (item.sourceKind == "LEGADO") try {
            val token = item.episodeToken
            require(token.length in 1..8192 && token.length % 4 != 1 && token.matches(Regex("[A-Za-z0-9_-]+")))
            val raw = Base64.decode(token, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
            require(Base64.encodeToString(raw, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING) == token)
            val row = JSONArray(String(raw, Charsets.UTF_8))
            require(row.length() in 3..5 && (0..2).all { row.get(it) is String })
            if (row.length() >= 4) require((3 until row.length()).all { row.get(it) is String })
            val hash = java.security.MessageDigest.getInstance("SHA-256").digest(item.vodId.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it.toInt() and 255) }.take(16)
            require(row.getString(0) == hash)
            http(splitOptions(row.getString(1)).first)?.let { return it }
        } catch (_: Exception) { /* Keep legacy source book URL as the relative-request base. */ }
        return http(item.episodeToken) ?: http(item.vodId).orEmpty()
    }

    /** Capture this once with the same PlaybackItem as the document; never consult current selection. */
    fun actionContext(item: PlaybackItem): Map<String, Any?> = mapOf(
        "baseUrl" to chapterBaseUrl(item), "sourceId" to item.sourceId, "bookId" to item.vodId,
        "chapterUrl" to chapterBaseUrl(item), "chapterToken" to item.episodeToken,
        "groupIndex" to item.groupIndex, "chapterIndex" to item.episodeIndex,
        "book" to mapOf("bookUrl" to item.vodId, "url" to item.vodId, "name" to item.title, "author" to item.vod.author),
        "chapter" to mapOf("url" to chapterBaseUrl(item), "title" to item.episodeName, "index" to item.episodeIndex),
    )
}

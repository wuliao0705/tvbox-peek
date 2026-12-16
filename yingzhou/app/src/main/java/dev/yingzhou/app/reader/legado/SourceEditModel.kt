package dev.yingzhou.app.reader.legado

import com.google.gson.GsonBuilder
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * Pure edit model for one Legado/Archive book source.
 *
 * The editor works on a flat path -> text map ("bookSourceName",
 * "ruleSearch.bookList", ...). Applying the map back onto the original JSON
 * preserves every unknown property (customButton, eventListener, future
 * fields) exactly; only the fields the editor knows about are set or removed.
 * The runtime engine is untouched.
 */
internal enum class SourceFieldKind { TEXT, LONG_TEXT, BOOLEAN, INTEGER }

internal data class SourceFieldSpec(
    val tab: String,
    val path: String,
    val label: String,
    val kind: SourceFieldKind = SourceFieldKind.TEXT,
    val hint: String = "",
)

internal object SourceEditModel {
    val tabs = listOf("基本", "搜索", "发现", "详情", "目录", "正文", "高级")

    private fun rule(tab: String, obj: String, vararg fields: Pair<String, String>) =
        fields.map { (key, label) ->
            SourceFieldSpec(tab, "$obj.$key", label, when (key) {
                in setOf("init", "preUpdateJs", "formatJs", "replaceRegex", "webJs",
                    "sourceRegex", "downloadUrls", "imageDecode", "subContent", "subRegex") ->
                    SourceFieldKind.LONG_TEXT
                "canReName" -> SourceFieldKind.BOOLEAN
                else -> SourceFieldKind.TEXT
            })
        }

    private val listFields = arrayOf(
        "bookList" to "书籍列表规则", "name" to "书名规则", "author" to "作者规则",
        "intro" to "简介规则", "kind" to "分类/标签规则", "lastChapter" to "最新章节规则",
        "updateTime" to "更新时间规则", "wordCount" to "字数规则",
        "bookUrl" to "详情页地址规则", "coverUrl" to "封面规则",
    )

    val fields: List<SourceFieldSpec> = listOf(
        SourceFieldSpec("基本", "bookSourceName", "书源名称"),
        SourceFieldSpec("基本", "bookSourceUrl", "书源地址", hint = "改地址会生成新的书源标识，书架旧条目仍指向原源"),
        SourceFieldSpec("基本", "bookSourceGroup", "分组", hint = "多个分组可用逗号分隔"),
        SourceFieldSpec("基本", "bookSourceType", "类型（0文字 1音频 2图片 3下载 4视频）", SourceFieldKind.INTEGER),
        SourceFieldSpec("基本", "bookSourceComment", "备注", SourceFieldKind.LONG_TEXT),
        SourceFieldSpec("基本", "enabled", "启用书源 enabled", SourceFieldKind.BOOLEAN),
        SourceFieldSpec("基本", "header", "请求头 header", SourceFieldKind.LONG_TEXT, "JSON 对象或 @js: 脚本"),
        SourceFieldSpec("基本", "loginUrl", "登录地址/脚本 loginUrl", SourceFieldKind.LONG_TEXT),
        SourceFieldSpec("基本", "loginUi", "登录界面 loginUi", SourceFieldKind.LONG_TEXT, "JSON 数组"),
        SourceFieldSpec("基本", "loginCheckJs", "登录校验 loginCheckJs", SourceFieldKind.LONG_TEXT),
        SourceFieldSpec("基本", "enabledCookieJar", "启用 CookieJar", SourceFieldKind.BOOLEAN),
        SourceFieldSpec("搜索", "searchUrl", "搜索地址 searchUrl", SourceFieldKind.LONG_TEXT, "可用 {{key}} {{page}} 占位"),
    ) + rule("搜索", "ruleSearch", *listFields,
        "checkKeyWord" to "校验关键词 checkKeyWord") + listOf(
        SourceFieldSpec("发现", "enabledExplore", "启用发现", SourceFieldKind.BOOLEAN),
        SourceFieldSpec("发现", "exploreUrl", "发现地址 exploreUrl", SourceFieldKind.LONG_TEXT),
    ) + rule("发现", "ruleExplore", *listFields) + rule("详情", "ruleBookInfo",
        "init" to "初始化 init", "name" to "书名规则", "author" to "作者规则",
        "intro" to "简介规则", "kind" to "分类/标签规则", "wordCount" to "字数规则",
        "lastChapter" to "最新章节规则", "updateTime" to "更新时间规则",
        "coverUrl" to "封面规则", "tocUrl" to "目录地址规则",
        "canReName" to "允许改名 canReName", "downloadUrls" to "下载地址 downloadUrls",
    ) + rule("目录", "ruleToc",
        // Section-contiguous order (目录脚本/目录规则/翻页): sectionsOf groups
        // by section, so interleaved sections would reorder the editor.
        "preUpdateJs" to "目录预处理 preUpdateJs", "formatJs" to "章节名格式化 formatJs",
        "chapterList" to "章节列表规则", "chapterName" to "章节名规则",
        "chapterUrl" to "章节地址规则", "isVip" to "VIP 标记规则",
        "isPay" to "付费标记 isPay",
        "isVolume" to "卷名标记规则", "updateTime" to "更新时间规则",
        "nextTocUrl" to "下一页目录规则",
    ) + rule("正文", "ruleContent",
        // Section-contiguous order (正文规则/正文处理/翻页), as above.
        // Section-contiguous: 正文规则 fields first, then 正文处理, then 翻页.
        "content" to "正文规则", "title" to "章节标题规则 title",
        "imageStyle" to "图片样式 imageStyle", "payAction" to "付费动作 payAction",
        "imageDecode" to "图片解码 imageDecode", "webJs" to "网页脚本 webJs",
        "sourceRegex" to "来源匹配 sourceRegex", "replaceRegex" to "净化规则 replaceRegex",
        "subContent" to "子内容 subContent", "subRegex" to "子内容净化 subRegex",
        "nextContentUrl" to "下一页正文规则",
    ) + listOf(
        SourceFieldSpec("高级", "jsLib", "JS 库 jsLib", SourceFieldKind.LONG_TEXT),
        SourceFieldSpec("高级", "coverDecodeJs", "封面解码 coverDecodeJs", SourceFieldKind.LONG_TEXT),
        SourceFieldSpec("高级", "bookUrlPattern", "详情地址匹配 bookUrlPattern", SourceFieldKind.LONG_TEXT),
        SourceFieldSpec("高级", "concurrentRate", "并发限制 concurrentRate", hint = "如 1000 或 10/60000"),
        SourceFieldSpec("高级", "weight", "权重 weight", SourceFieldKind.INTEGER),
        SourceFieldSpec("高级", "customOrder", "自定义排序 customOrder", SourceFieldKind.INTEGER),
        SourceFieldSpec("高级", "respondTime", "响应时间 respondTime", SourceFieldKind.INTEGER),
    )

    fun fieldsOf(tab: String): List<SourceFieldSpec> = fields.filter { it.tab == tab }

    /**
     * Archive-style field groups inside one tab: the edit page renders a
     * section header above each group instead of one flat field list, so
     * request/login fields, list rules and item rules stay visually apart.
     * Grouping is presentation only; field order and paths are unchanged.
     */
    fun sectionOf(spec: SourceFieldSpec): String = when (spec.tab) {
        "基本" -> when (spec.path) {
            "header" -> "请求"
            "loginUrl", "loginUi", "loginCheckJs" -> "登录"
            "enabledCookieJar" -> "会话"
            else -> "基本信息"
        }
        "搜索" -> when {
            spec.path == "searchUrl" -> "搜索入口"
            spec.path == "ruleSearch.bookList" -> "列表规则"
            else -> "条目规则"
        }
        "发现" -> when {
            spec.path in setOf("enabledExplore", "exploreUrl") -> "发现入口"
            spec.path == "ruleExplore.bookList" -> "列表规则"
            else -> "条目规则"
        }
        "详情" -> if (spec.path == "ruleBookInfo.init") "初始化" else "详情规则"
        "目录" -> when (spec.path) {
            "ruleToc.preUpdateJs", "ruleToc.formatJs" -> "目录脚本"
            "ruleToc.nextTocUrl" -> "翻页"
            else -> "目录规则"
        }
        "正文" -> when (spec.path) {
            "ruleContent.webJs", "ruleContent.sourceRegex", "ruleContent.replaceRegex",
            "ruleContent.imageDecode", "ruleContent.subContent", "ruleContent.subRegex" -> "正文处理"
            "ruleContent.nextContentUrl" -> "翻页"
            else -> "正文规则"
        }
        else -> when (spec.path) {
            "jsLib", "coverDecodeJs" -> "脚本库"
            "bookUrlPattern" -> "地址匹配"
            else -> "排序与限流"
        }
    }

    /** Sections of one tab in field order, each with its fields. */
    fun sectionsOf(tab: String): List<Pair<String, List<SourceFieldSpec>>> {
        // Consecutive runs, not groupBy: groupBy merges a section that
        // recurs after another one, silently reordering fields vs fieldsOf
        // (目录脚本/目录规则 interleaving did exactly that). Runs keep the
        // flatMap of sections identical to fieldsOf by construction.
        val sections = mutableListOf<Pair<String, MutableList<SourceFieldSpec>>>()
        for (spec in fieldsOf(tab)) {
            val section = sectionOf(spec)
            if (sections.lastOrNull()?.first == section) sections.last().second += spec
            else sections += section to mutableListOf(spec)
        }
        return sections
    }

    private fun elementText(element: JsonElement?): String = when {
        element == null || element.isJsonNull -> ""
        element.isJsonPrimitive && element.asJsonPrimitive.isString -> element.asString
        element.isJsonPrimitive -> element.asJsonPrimitive.toString()
        else -> GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(element)
    }

    /** Flatten the known fields of one source JSON object into editor text. */
    fun extract(json: String): Map<String, String> {
        val root = JsonParser.parseString(json).asJsonObject
        return fields.associate { spec ->
            val parts = spec.path.split('.')
            var node: JsonElement? = root
            for (part in parts) node = (node as? JsonObject)?.get(part)
            spec.path to elementText(node)
        }
    }

    /**
     * Apply editor text back onto [json]. Blank fields are removed (Legado
     * treats missing and empty the same); unknown properties survive.
     */
    fun apply(json: String, values: Map<String, String>): String {
        val root = JsonParser.parseString(json).asJsonObject
        for (spec in fields) {
            val raw = values[spec.path] ?: continue
            val value = if (spec.kind == SourceFieldKind.LONG_TEXT) raw else raw.trim()
            val parts = spec.path.split('.')
            var parent = root
            for (part in parts.dropLast(1)) {
                val next = parent.get(part)
                parent = if (next != null && next.isJsonObject) next.asJsonObject
                    else JsonObject().also { parent.add(part, it) }
            }
            val key = parts.last()
            when {
                value.isBlank() -> parent.remove(key)
                spec.kind == SourceFieldKind.BOOLEAN ->
                    parent.addProperty(key, value.equals("true", true))
                spec.kind == SourceFieldKind.INTEGER ->
                    value.toIntOrNull()?.let { parent.addProperty(key, it) }
                        ?: parent.addProperty(key, value)
                else -> {
                    // header/loginUi may be authored as raw JSON; keep them
                    // structured when they parse, plain text otherwise.
                    val structured = if (spec.path in setOf("header", "loginUi"))
                        runCatching { JsonParser.parseString(value) }.getOrNull()
                            ?.takeIf { it.isJsonObject || it.isJsonArray } else null
                    if (structured != null) parent.add(key, structured)
                    else parent.addProperty(key, value)
                }
            }
        }
        // Drop rule objects the edit emptied out entirely.
        for (obj in listOf("ruleSearch", "ruleExplore", "ruleBookInfo", "ruleToc", "ruleContent")) {
            val node = root.get(obj)
            if (node != null && node.isJsonObject && node.asJsonObject.size() == 0) root.remove(obj)
        }
        return root.toString()
    }

    data class Validation(val errors: List<String>, val warnings: List<String>) {
        val ok: Boolean get() = errors.isEmpty()
    }

    fun validate(values: Map<String, String>): Validation {
        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        val name = values["bookSourceName"].orEmpty().trim()
        if (name.length !in 1..256 || '\n' in name) errors += "书源名称需为 1–256 字且不含换行"
        val url = values["bookSourceUrl"].orEmpty().trim()
        if (url.length !in 1..4096 || url.any { it.isISOControl() }) errors += "书源地址无效（bookSourceUrl）"
        if (values["bookSourceGroup"].orEmpty().length > 512) errors += "分组过长"
        val type = values["bookSourceType"].orEmpty().trim()
        if (type.isNotBlank() && type !in setOf("0", "1", "2", "3", "4"))
            errors += "类型只能是 0文字、1音频、2图片、3下载、4视频"
        for (spec in fields) {
            val value = values[spec.path].orEmpty().trim()
            if (value.isBlank()) continue
            when (spec.kind) {
                SourceFieldKind.INTEGER ->
                    if (value.toIntOrNull() == null) errors += "「${spec.label}」需为整数"
                SourceFieldKind.BOOLEAN ->
                    if (!value.equals("true", true) && !value.equals("false", true))
                        errors += "「${spec.label}」只能填 true 或 false"
                else -> Unit
            }
        }
        val header = values["header"].orEmpty().trim()
        if (header.startsWith("{") && runCatching { JsonParser.parseString(header) }
                .getOrNull()?.isJsonObject != true) errors += "请求头 header 不是有效的 JSON 对象"
        val loginUi = values["loginUi"].orEmpty().trim()
        if (loginUi.startsWith("[") && runCatching { JsonParser.parseString(loginUi) }
                .getOrNull()?.isJsonArray != true) errors += "登录界面 loginUi 不是有效的 JSON 数组"
        val searchUrl = values["searchUrl"].orEmpty().trim()
        val exploreUrl = values["exploreUrl"].orEmpty().trim()
        if (searchUrl.isBlank() && exploreUrl.isBlank())
            warnings += "未填搜索地址与发现地址，此源将无法搜索和发现"
        if (searchUrl.isNotBlank() && values["ruleSearch.bookList"].isNullOrBlank())
            warnings += "有搜索地址但缺搜索书籍列表规则"
        if (exploreUrl.isNotBlank() && values["ruleExplore.bookList"].isNullOrBlank())
            warnings += "有发现地址但缺发现书籍列表规则"
        if (values["ruleContent.content"].isNullOrBlank())
            warnings += "未填正文规则，打开章节可能无内容"
        val rate = values["concurrentRate"].orEmpty().trim()
        if (rate.isNotBlank() && !rate.matches(Regex("""\d+(/\d+)?""")))
            warnings += "并发限制 concurrentRate 格式应为 1000 或 10/60000"
        for (path in listOf("weight", "respondTime", "customOrder")) {
            val n = values[path].orEmpty().trim().toIntOrNull()
            if (n != null && n < 0) warnings += "「$path」为负数，排序时将排在最前/最后"
        }
        return Validation(errors, warnings)
    }

    /**
     * Safe export file name (without extension) for the document picker: path
     * separators and characters common providers reject become '_', leading
     * dots/spaces are dropped, and the result is never blank or over-long.
     */
    fun exportFileName(name: String): String {
        val cleaned = name.map { ch ->
            if (ch in "/\\:*?\"<>|" || ch.isISOControl()) '_' else ch
        }.joinToString("").trim().trimStart('.').trim()
        return cleaned.take(60).trimEnd('.', ' ').ifBlank { "书源" }
    }

    fun pretty(json: String): String =
        GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
            .toJson(JsonParser.parseString(json))

    fun prettyArray(jsons: List<String>): String {
        val array = com.google.gson.JsonArray()
        jsons.forEach { array.add(JsonParser.parseString(it)) }
        return GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(array)
    }

    /**
     * A copy needs a distinct bookSourceUrl because the local id derives from
     * it. A fragment suffix keeps relative-URL resolution against the same
     * site intact while making the identity unique.
     */
    fun duplicate(json: String, existingUrls: Set<String>, existingNames: Set<String>): String {
        val root = JsonParser.parseString(json).asJsonObject
        val baseName = root.get("bookSourceName")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
        var name = "$baseName 副本"
        var n = 2
        while (name in existingNames) name = "$baseName 副本${n++}"
        root.addProperty("bookSourceName", name.take(256))
        val baseUrl = root.get("bookSourceUrl")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
        var url = "$baseUrl#yingzhou-copy"
        n = 2
        while (url in existingUrls) url = "$baseUrl#yingzhou-copy-${n++}"
        root.addProperty("bookSourceUrl", url)
        return root.toString()
    }
}

/** Group names in first-seen order with counts, for the filter chips. */
internal fun sourceGroupCounts(groups: List<String>): List<Pair<String, Int>> =
    groups.map { it.ifBlank { "未分组" } }.groupingBy { it }.eachCount()
        .entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }
            .thenBy { it.key }).map { it.key to it.value }

internal enum class SourceStatusFilter(val label: String) {
    ALL("全部"), ENABLED("已启用"), DISABLED("已停用"), JSON("JSON"), PYTHON("Python"), LOGIN("需登录")
}

internal fun sourceMatches(
    name: String, group: String, kind: String, enabled: Boolean, hasLogin: Boolean,
    query: String, groupFilter: String?, status: SourceStatusFilter,
): Boolean {
    if (groupFilter != null && group.ifBlank { "未分组" } != groupFilter) return false
    when (status) {
        SourceStatusFilter.ALL -> Unit
        SourceStatusFilter.ENABLED -> if (!enabled) return false
        SourceStatusFilter.DISABLED -> if (enabled) return false
        SourceStatusFilter.JSON -> if (kind != "LEGADO") return false
        SourceStatusFilter.PYTHON -> if (kind != "PYTHON") return false
        SourceStatusFilter.LOGIN -> if (!hasLogin) return false
    }
    val q = query.trim()
    return q.isEmpty() || name.contains(q, true) || group.contains(q, true) ||
        kind.contains(q, true) || (kind == "LEGADO" && "JSON".contains(q, true))
}

/** Target index for a drag of [from] by [offsetPx] over uniform [rowPx] rows. */
internal fun dragTargetIndex(from: Int, offsetPx: Float, rowPx: Float, count: Int): Int {
    if (count <= 0 || rowPx <= 0f) return from
    val steps = kotlin.math.round(offsetPx / rowPx).toInt()
    return (from + steps).coerceIn(0, count - 1)
}

internal fun <T> moved(list: List<T>, from: Int, to: Int): List<T> {
    if (from !in list.indices || to !in list.indices || from == to) return list
    return list.toMutableList().apply { add(to, removeAt(from)) }
}

package dev.yingzhou.app.reader.legado

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

// 作者：无聊
// 按源能力重构核心：只读书源定义 JSON + 详情信号，输出能力集，决定 UI 显隐。
// 纯函数：不执行源内 JS、不联网、不读凭据。实际已解析出的数据（章节/正文）
// 永远优先于这里的声明判定——能力集只管入口与分区显隐，不否决真实数据。
// 书评/段评/章评只认明确信号：定义里的 customButton 名称、带 review/comment
// 的规则键，或详情 actions 的标题/id 与 detailHtml 里 @onclick 按钮的标签；
// 备注/简介正文、脚本函数名里提到「书评/comment」不算（简介写「书评如潮」
// 不是书评入口）。
// 视频源与下载源不套书评，即使信号里出现评论字样也整组关闭。

/** bookSourceType 声明的媒体类型（0文字 1音频 2图片 3下载 4视频）；缺失按旧源惯例为文字。 */
enum class SourceMediaType(val label: String) {
    TEXT("文字"), AUDIO("音频"), IMAGE("图片/漫画"), DOWNLOAD("下载"), VIDEO("视频"), UNKNOWN("未知")
}

/** 详情页可展示字段（ruleBookInfo 声明；无详情规则时退回列表规则字段）。 */
enum class SourceDetailField {
    NAME, AUTHOR, INTRO, KIND, WORD_COUNT, LAST_CHAPTER, COVER, TOC_URL, UPDATE_TIME, DOWNLOAD_URLS
}

/** 详情页已拿到的明确信号：源给的 actions（JSON 串）与详情 HTML。 */
data class SourceDetailSignals(val actions: String = "", val detailHtml: String = "")

data class SourceCapabilities(
    val mediaType: SourceMediaType,
    /** 定义含 exploreUrl（与 [exploreEnabled] 分开，诊断要区分「没提供」和「被关掉」）。 */
    val exploreDeclared: Boolean,
    val exploreEnabled: Boolean,
    val search: Boolean,
    val login: Boolean,
    val loginForm: LoginForm,
    val bookInfo: Boolean,
    val toc: Boolean,
    val content: Boolean,
    val bookReview: Boolean,
    val paragraphReview: Boolean,
    val chapterReview: Boolean,
    val download: Boolean,
    val detailFields: Set<SourceDetailField>,
    /** 无 ruleBookInfo，详情字段来自搜索/发现列表规则（列表条目充当详情）。 */
    val detailFromList: Boolean = false,
    /** 有发现地址但无 ruleExplore.bookList，发现页借用搜索规则解析。 */
    val exploreBorrowsSearchRule: Boolean = false,
    /** ruleBookInfo 无 tocUrl，目录即详情页。 */
    val tocIsDetailPage: Boolean = false,
    /** 有章节列表但无 chapterUrl，单章/整页型目录。 */
    val singleChapterToc: Boolean = false,
    /** 音频/视频无正文规则，章节地址即媒体直链。 */
    val contentViaChapterUrl: Boolean = false,
    /** 定义 JSON 是否成功解析；false 时结构能力全关，仅详情信号仍生效。 */
    val parseOk: Boolean = true,
) {
    val explore: Boolean get() = exploreDeclared && exploreEnabled
    val anyReview: Boolean get() = bookReview || paragraphReview || chapterReview
}

object SourceCapability {

    /**
     * 解析一份书源定义。definitionJson 为 null/空白/坏 JSON 时不抛错：
     * 结构能力全关、媒体类型 UNKNOWN，但详情信号的书评判定照常
     * （Python 源等无 Legado 定义的源走这条，保持旧 reviewSupport 行为）。
     */
    fun parse(definitionJson: String?, detail: SourceDetailSignals = SourceDetailSignals()): SourceCapabilities {
        val root = definitionJson?.takeIf { it.isNotBlank() }?.let {
            runCatching { JsonParser.parseString(it) }.getOrNull()
                ?.takeIf { el -> el.isJsonObject }?.asJsonObject
        } ?: return SourceCapabilities(
            mediaType = SourceMediaType.UNKNOWN,
            exploreDeclared = false, exploreEnabled = false, search = false,
            login = false, loginForm = LoginForm.NONE,
            bookInfo = false, toc = false, content = false,
            bookReview = false, paragraphReview = false, chapterReview = false,
            download = false, detailFields = emptySet(), parseOk = false,
        ).withDetailReviews(detail)

        val mediaType = when (ReadingMediaTypes.sourceType(root.get("bookSourceType"))) {
            "0" -> SourceMediaType.TEXT
            "1" -> SourceMediaType.AUDIO
            "2" -> SourceMediaType.IMAGE
            "3" -> SourceMediaType.DOWNLOAD
            "4" -> SourceMediaType.VIDEO
            else -> SourceMediaType.UNKNOWN
        }

        val exploreDeclared = root.text("exploreUrl").isNotBlank()
        val exploreEnabled = root.bool("enabledExplore", default = true)
        val search = root.text("searchUrl").isNotBlank()

        val loginUrl = root.text("loginUrl")
        val loginUi = root.text("loginUi")
        val loginCheckJs = root.text("loginCheckJs")
        val login = loginUrl.isNotBlank() || loginUi.isNotBlank() || loginCheckJs.isNotBlank()
        val loginScript = listOf(loginUrl, loginUi, loginCheckJs, root.text("jsLib"))
            .joinToString("\n").lowercase()
        val loginForm = SourceCompatRules.loginForm(
            hasLoginUi = loginUi.isNotBlank(),
            hasLoginUrl = loginUrl.isNotBlank(),
            // 与 LoginFormRules 口径一致：loginCheckJs 本身即 Cookie 登录信号。
            usesCookie = root.bool("enabledCookieJar", default = false) || loginCheckJs.isNotBlank(),
            usesLocalStorageToken = "localstorage" in loginScript || "sessionstorage" in loginScript,
        )

        val info = root.rule("ruleBookInfo")
        val infoFields = info?.let { fieldsOf(it, INFO_FIELDS) }.orEmpty()
        val bookInfo = infoFields.isNotEmpty()
        // 详情页字段 = ruleBookInfo ∪ 列表规则（搜索+发现）：列表条目充当详情
        // 时作者/封面/更新时间等来自列表规则，withListing 也会把它们并入详情。
        // 只认详情规则会把源真实提供的字段误判为不支持而隐藏。
        val listFields = listOf("ruleSearch", "ruleExplore")
            .flatMap { name -> root.rule(name)?.let { fieldsOf(it, LIST_FIELDS) }.orEmpty() }
            .toSet()
        val detailFields = infoFields + listFields

        val tocRule = root.rule("ruleToc")
        val toc = tocRule?.text("chapterList")?.isNotBlank() == true
        val content = root.rule("ruleContent")?.text("content")?.isNotBlank() == true
        val download = mediaType == SourceMediaType.DOWNLOAD ||
            SourceDetailField.DOWNLOAD_URLS in detailFields

        val defined = definitionReviews(root)
        return SourceCapabilities(
            mediaType = mediaType,
            exploreDeclared = exploreDeclared,
            exploreEnabled = exploreEnabled,
            search = search,
            login = login,
            loginForm = loginForm,
            bookInfo = bookInfo,
            toc = toc,
            content = content,
            bookReview = defined.book,
            paragraphReview = defined.paragraph,
            chapterReview = defined.chapter,
            download = download,
            detailFields = detailFields,
            detailFromList = !bookInfo && listFields.isNotEmpty(),
            exploreBorrowsSearchRule = exploreDeclared &&
                root.rule("ruleExplore")?.text("bookList").isNullOrBlank(),
            tocIsDetailPage = bookInfo && SourceDetailField.TOC_URL !in detailFields,
            singleChapterToc = toc && tocRule?.text("chapterUrl").isNullOrBlank(),
            contentViaChapterUrl = !content && toc &&
                mediaType in setOf(SourceMediaType.AUDIO, SourceMediaType.VIDEO),
        ).withDetailReviews(detail)
    }

    private data class Reviews(val book: Boolean, val paragraph: Boolean, val chapter: Boolean)

    /** 合并详情信号并做媒体门控；段评成立则章评成立（与旧 reviewSupport 不变量一致）。 */
    private fun SourceCapabilities.withDetailReviews(detail: SourceDetailSignals): SourceCapabilities {
        if (mediaType == SourceMediaType.VIDEO || mediaType == SourceMediaType.DOWNLOAD) {
            return copy(bookReview = false, paragraphReview = false, chapterReview = false)
        }
        // 只看标签：actions 的 title/id/name/label 与 detailHtml 中
        // 「标签@onclick:脚本」的标签段。脚本正文与简介散文不算信号。
        val labels = (actionLabels(detail.actions) + onclickLabels(detail.detailHtml))
            .joinToString("\n").lowercase()
        // Explicit action labels from rich-text sources (e.g. 番茄共读):
        // detail intro button "💬 书籍讨论 评论与回复 ›@onclick:…" is the BOOK
        // discussion entry; chapter-end card is 本章说; paragraph bubbles 段评.
        // Scripts may carry the context base64-encoded (fq3Tap("<ctx>",java)
        // with {"mode":"book|chapter|paragraph",…}); decode long tokens and
        // honour that declared mode — still only source-given action signals.
        val modes = decodedActionModes(detail.actions)
        val paragraph = paragraphReview || "paragraph" in modes ||
            listOf("段评", "段落评论", "paragraph", "comment").any { it in labels }
        val book = bookReview || "book" in modes ||
            listOf("书评", "书籍讨论", "书籍评论", "本书记评论", "评论与回复",
                "review", "短评", "长评").any { it in labels }
        val chapter = chapterReview || paragraph || "chapter" in modes ||
            listOf("章评", "本章说", "章节互动", "章节讨论").any { it in labels }
        return copy(bookReview = book, paragraphReview = paragraph, chapterReview = chapter)
    }

    /** actions JSON 里每条的标签字段（title/id/name/label）；非 JSON 时不猜。 */
    private fun actionLabels(actions: String): List<String> {
        val array = runCatching { JsonParser.parseString(actions) }.getOrNull()
            ?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
        return array.flatMap { item ->
            when {
                item.isJsonObject -> listOf("title", "id", "name", "label")
                    .map { item.asJsonObject.text(it) }
                item.isJsonPrimitive && item.asJsonPrimitive.isString ->
                    listOf(item.asString)
                else -> emptyList()
            }
        }.filter { it.isNotBlank() }
    }

    /** detailHtml 里「标签@onclick:脚本」的标签段（标签在同一标签文本内）。 */
    private fun onclickLabels(html: String): List<String> {
        if ("@onclick:" !in html) return emptyList()
        return Regex("([^<>]{1,120})@onclick:").findAll(html)
            .map { it.groupValues[1].trim() }.filter { it.isNotBlank() }.toList()
    }

    /** 定义里的 customButton（名称+click 脚本）；详情页按源能力渲染入口。 */
    fun customButtons(definitionJson: String?): List<Pair<String, String>> {
        val root = definitionJson?.takeIf { it.isNotBlank() }?.let {
            runCatching { JsonParser.parseString(it) }.getOrNull()
                ?.takeIf { el -> el.isJsonObject }?.asJsonObject
        } ?: return emptyList()
        val element = root.get("customButton")
        val array = when {
            element == null || element.isJsonNull -> return emptyList()
            element.isJsonArray -> element.asJsonArray
            element.isJsonPrimitive && element.asJsonPrimitive.isString ->
                runCatching { JsonParser.parseString(element.asString) }.getOrNull()
                    ?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
            else -> return emptyList()
        }
        return array.mapNotNull { item ->
            val obj = item.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val name = obj.text("name").ifBlank { obj.text("title") }.trim()
            val click = obj.text("click").trim()
            if (name.isBlank() || click.isBlank()) null else name.take(60) to click
        }.distinctBy { it.first + "\u0000" + it.second }.take(20)
    }

    /**
     * 定义内的明确书评信号，只看两处：
     * 1) customButton 的按钮名（数组或 JSON 字符串形态，只认 name/title，不扫 click 脚本）；
     * 2) 顶层与各 rule 对象中键名带 review/comment/书评/段评/章评 且值非空的扩展键。
     * bookSourceComment、jsLib、规则正文里出现评论字样一律不算。
     */
    private fun definitionReviews(root: JsonObject): Reviews {
        var book = false
        var paragraph = false
        var chapter = false
        fun classify(name: String) {
            val key = name.lowercase()
            when {
                "段评" in key || "paragraph" in key -> paragraph = true
                "章评" in key || "chapter" in key && "comment" in key -> chapter = true
                "书评" in key || "短评" in key || "长评" in key || "review" in key -> book = true
                "comment" in key -> paragraph = true
            }
        }
        buttonNames(root.get("customButton")).forEach(::classify)
        val scopes = listOfNotNull(root, root.rule("ruleBookInfo"), root.rule("ruleToc"),
            root.rule("ruleContent"), root.rule("ruleSearch"), root.rule("ruleExplore"))
        for (scope in scopes) {
            for ((key, value) in scope.entrySet()) {
                // 标准字段 bookSourceComment 键名带 comment，但只是源备注，不是评论能力。
                if (key.equals("bookSourceComment", ignoreCase = true)) continue
                val lower = key.lowercase()
                val marked = listOf("review", "comment", "书评", "段评", "章评", "短评", "长评")
                    .any { it in lower }
                if (marked && value.nonBlank()) classify(key)
            }
        }
        return Reviews(book, paragraph, chapter)
    }

    /** Decode base64/base64url context tokens inside action scripts; collect declared "mode" values. */
    private fun decodedActionModes(actions: String): Set<String> {
        if (actions.isBlank()) return emptySet()
        val modes = mutableSetOf<String>()
        val token = Regex("[A-Za-z0-9_\\-+/]{24,}={0,2}")
        val mode = Regex("\"mode\"\\s*:\\s*\"(book|chapter|paragraph)\"")
        for (match in token.findAll(actions)) {
            val raw = match.value
            val decoded = runCatching {
                val padded = raw + "=".repeat((4 - raw.length % 4) % 4)
                String(java.util.Base64.getUrlDecoder().decode(padded), Charsets.UTF_8)
            }.getOrNull() ?: continue
            mode.findAll(decoded).forEach { modes += it.groupValues[1] }
        }
        return modes
    }

    private fun buttonNames(element: JsonElement?): List<String> {
        val array = when {
            element == null || element.isJsonNull -> return emptyList()
            element.isJsonArray -> element.asJsonArray
            element.isJsonPrimitive && element.asJsonPrimitive.isString ->
                runCatching { JsonParser.parseString(element.asString) }.getOrNull()
                    ?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
            else -> return emptyList()
        }
        return array.mapNotNull { item ->
            item.takeIf { it.isJsonObject }?.asJsonObject
                ?.let { it.text("name").ifBlank { it.text("title") } }
                ?.takeIf { it.isNotBlank() }
        }
    }

    private val INFO_FIELDS = mapOf(
        "name" to SourceDetailField.NAME,
        "author" to SourceDetailField.AUTHOR,
        "intro" to SourceDetailField.INTRO,
        "kind" to SourceDetailField.KIND,
        "wordCount" to SourceDetailField.WORD_COUNT,
        "lastChapter" to SourceDetailField.LAST_CHAPTER,
        "updateTime" to SourceDetailField.UPDATE_TIME,
        "coverUrl" to SourceDetailField.COVER,
        "tocUrl" to SourceDetailField.TOC_URL,
        "downloadUrls" to SourceDetailField.DOWNLOAD_URLS,
        "downloadUrl" to SourceDetailField.DOWNLOAD_URLS,
    )

    private val LIST_FIELDS = mapOf(
        "name" to SourceDetailField.NAME,
        "author" to SourceDetailField.AUTHOR,
        "intro" to SourceDetailField.INTRO,
        "kind" to SourceDetailField.KIND,
        "wordCount" to SourceDetailField.WORD_COUNT,
        "lastChapter" to SourceDetailField.LAST_CHAPTER,
        "coverUrl" to SourceDetailField.COVER,
        "updateTime" to SourceDetailField.UPDATE_TIME,
    )

    private fun fieldsOf(rule: JsonObject, mapping: Map<String, SourceDetailField>): Set<SourceDetailField> =
        mapping.entries.mapNotNullTo(linkedSetOf()) { (key, field) ->
            field.takeIf { rule.text(key).isNotBlank() }
        }

    private fun JsonObject.text(name: String): String =
        get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString.orEmpty()

    private fun JsonObject.rule(name: String): JsonObject? =
        get(name)?.takeIf { it.isJsonObject }?.asJsonObject

    /** 布尔字段兼容导出成字符串的源（"false"/"0"）。 */
    private fun JsonObject.bool(name: String, default: Boolean): Boolean {
        val value = get(name)?.takeIf { it.isJsonPrimitive }?.asJsonPrimitive ?: return default
        return when {
            value.isBoolean -> value.asBoolean
            value.isString -> value.asString.trim().lowercase() !in setOf("false", "0", "")
            value.isNumber -> value.asDouble != 0.0
            else -> default
        }
    }

    private fun JsonElement.nonBlank(): Boolean = when {
        isJsonNull -> false
        isJsonPrimitive && asJsonPrimitive.isString -> asString.isNotBlank()
        isJsonArray -> asJsonArray.size() > 0
        isJsonObject -> asJsonObject.size() > 0
        else -> true
    }
}

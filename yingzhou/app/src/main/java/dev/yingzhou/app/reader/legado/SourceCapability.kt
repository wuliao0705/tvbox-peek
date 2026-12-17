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
        // 逐标签分类（不拼成一坨）：一个标签只归一类，precedence 见
        // reviewKindOfLabel，避免「chapter comment」同时点亮段评+书评。
        val kinds = (actionLabels(detail.actions) + onclickLabels(detail.detailHtml))
            .mapNotNull { reviewKindOfLabel(it) }.toSet()
        // Explicit action labels from rich-text sources (e.g. 番茄共读):
        // detail intro button "💬 书籍讨论 评论与回复 ›@onclick:…" is the BOOK
        // discussion entry; chapter-end card is 本章说; paragraph bubbles 段评.
        // Scripts may carry the context base64-encoded (fq3Tap("<ctx>",java)
        // with {"mode":"book|chapter|paragraph",…}); decode long tokens and
        // honour that declared mode — still only source-given action signals.
        val modes = decodedActionModes(detail.actions)
        val paragraph = paragraphReview || "paragraph" in modes || "paragraph" in kinds
        val book = bookReview || "book" in modes || "book" in kinds
        val chapter = chapterReview || paragraph || "chapter" in modes || "chapter" in kinds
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

    /**
     * 定义里的 customButton（名称+click 脚本）；详情页按源能力渲染入口。
     * 形态兼容（288 源长尾）：数组[{name,click}]、JSON 字符串数组、
     * 布尔形态（customButton:true/"true"/1，Archive 原生字段——按钮名取
     * customButtonName/buttonName，缺省「书源功能」；click 取
     * customButtonClick/eventListener.click，缺省调用 jsLib 约定的
     * customButton()，源未定义时点按诚实失败不假装）、
     * 映射形态 {名称: click脚本|true}、字符串数组（仅名称，同布尔缺省 click）。
     * customButton:false/"false"/0 不出按钮。
     */
    fun customButtons(definitionJson: String?): List<Pair<String, String>> {
        val root = definitionJson?.takeIf { it.isNotBlank() }?.let {
            runCatching { JsonParser.parseString(it) }.getOrNull()
                ?.takeIf { el -> el.isJsonObject }?.asJsonObject
        } ?: return emptyList()
        val element = root.get("customButton")
        if (element == null || element.isJsonNull) return emptyList()
        val explicitClick = root.text("customButtonClick").trim()
            .ifBlank { root.rule("eventListener")?.text("click")?.trim().orEmpty() }
        val fallbackClick = explicitClick.ifBlank { "customButton()" }
        val explicitName = root.text("customButtonName").trim()
            .ifBlank { root.text("buttonName").trim() }
        val fallbackName = explicitName.ifBlank { "书源功能" }
        // 288 源实证：9 个 customButton:true 源全部只有布尔旗标（eventListener
        // 同为 true），无名字、无 click、jsLib/loginUrl 里也没有 customButton
        // 定义——真按钮都在 loginUi 里。旧逻辑给它们造「书源功能」幽灵按钮，
        // 点按必失败。布尔形态须有名字/click/脚本定义任一证据才出按钮。
        val scriptDefinesButton = listOf(root.text("jsLib"), root.text("loginUrl"))
            .any { Regex("""function\s+customButton\s*\(|customButton\s*[:=]\s*function""").containsMatchIn(it) }
        val boolFormHasEvidence = explicitClick.isNotBlank() || explicitName.isNotBlank() ||
            scriptDefinesButton
        fun truthy(el: JsonElement): Boolean? {
            if (!el.isJsonPrimitive) return null
            val p = el.asJsonPrimitive
            return when {
                p.isBoolean -> p.asBoolean
                p.isNumber -> p.asDouble != 0.0
                p.isString -> when (p.asString.trim().lowercase()) {
                    "true", "1", "yes" -> true
                    "false", "0", "no", "" -> false
                    else -> null
                }
                else -> null
            }
        }
        val buttons = mutableListOf<Pair<String, String>>()
        fun add(name: String, click: String) {
            val n = name.trim().take(60)
            val c = click.trim()
            if (n.isNotBlank() && c.isNotBlank()) buttons += n to c
        }
        fun fromArray(array: com.google.gson.JsonArray) {
            for (item in array) when {
                item.isJsonObject -> {
                    val obj = item.asJsonObject
                    // 条目级布尔：click:true 表示走约定处理函数。
                    val clickEl = obj.get("click")
                    val click = obj.text("click").trim()
                        .ifBlank { if (clickEl != null && truthy(clickEl) == true) fallbackClick else "" }
                    add(obj.text("name").ifBlank { obj.text("title") }, click)
                }
                item.isJsonPrimitive && item.asJsonPrimitive.isString ->
                    add(item.asString, fallbackClick)
                else -> Unit
            }
        }
        when {
            element.isJsonArray -> fromArray(element.asJsonArray)
            element.isJsonObject -> for ((name, value) in element.asJsonObject.entrySet()) {
                when {
                    value.isJsonPrimitive && value.asJsonPrimitive.isString &&
                        truthy(value) == null -> add(name, value.asString)
                    truthy(value) == true -> add(name, fallbackClick)
                    value.isJsonObject -> add(name,
                        value.asJsonObject.text("click").ifBlank { fallbackClick })
                    else -> Unit
                }
            }
            element.isJsonPrimitive && element.asJsonPrimitive.isString -> {
                val parsed = runCatching { JsonParser.parseString(element.asString) }.getOrNull()
                when {
                    parsed?.isJsonArray == true -> fromArray(parsed.asJsonArray)
                    truthy(element) == true && boolFormHasEvidence ->
                        add(fallbackName, fallbackClick)
                    else -> Unit
                }
            }
            truthy(element) == true && boolFormHasEvidence ->
                add(fallbackName, fallbackClick)
            else -> Unit
        }
        return buttons.distinctBy { it.first + "\u0000" + it.second }.take(20)
    }

    /**
     * 书源校验关键词：Archive 口径在 ruleSearch.checkKeyWord（搜索规则层），
     * 不是顶层。旧实现只读顶层导致绝大多数源恒回退「我的」。
     * ruleSearch 兼容对象与 JSON 字符串两种形态；顶层仅作旧源兼容兜底。
     * 缺失/空白返回空串，由校验入口决定缺省词。
     */
    fun checkKeyWord(definitionJson: String?): String {
        val root = definitionJson?.takeIf { it.isNotBlank() }?.let {
            runCatching { JsonParser.parseString(it) }.getOrNull()
                ?.takeIf { el -> el.isJsonObject }?.asJsonObject
        } ?: return ""
        val search = root.rule("ruleSearch") ?: root.text("ruleSearch").takeIf { it.isNotBlank() }?.let {
            runCatching { JsonParser.parseString(it) }.getOrNull()
                ?.takeIf { el -> el.isJsonObject }?.asJsonObject
        }
        val declared = search?.text("checkKeyWord")?.trim()?.takeIf { it.isNotEmpty() }
            ?: root.text("checkKeyWord").trim()
        // ++/-- 直达校验是完整 URL spec（哔哩哔哩 --https://…,{js} 约 150 字），
        // 按普通关键词截 64 字会把 spec 截断成坏地址；直达形态只做宽松上限。
        return if (directCheckSpec(declared) != null) declared.take(2048) else declared.take(64)
    }

    /**
     * checkKeyWord 直达形态：Archive 校验约定 `++<bookUrl>` 直接验详情/目录、
     * `--<tocUrl>` 直接验目录（288 源：中文万维 ++、51漫画 ++、哔哩哔哩 --）。
     * 返回去掉前缀的 spec，不是直达形态返回 null。拿这种串去搜索必然假阴性。
     */
    fun directCheckSpec(keyword: String): String? {
        val key = keyword.trim()
        if (!key.startsWith("++") && !key.startsWith("--")) return null
        val spec = key.substring(2).trim()
        return spec.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
    }

    /**
     * 校验判定用的匹配词：聚合源 checkKeyWord 带子源后缀（我的@番茄、
     * 我在精神病院学斩神@番茄小说）、类型前缀（#测试页面）、频道前缀
     * （+3系统炸了）或尾冒号（作者：），书名永远不含这些装饰，拿全串匹配
     * 必假阴性。搜索仍用原串（源脚本自己解析装饰），判定只用裸词。
     */
    fun checkMatchKey(keyword: String): String {
        var key = keyword.trim()
        directCheckSpec(key)?.let { return "" }
        key = key.substringBefore('@').trim()
        key = key.removePrefix("#").removePrefix("＃").trim()
        key = Regex("""^\+\d+""").replace(key, "").trim()
        key = key.trimEnd('：', ':', ' ').trim()
        return key
    }

    /** 定义声明的启用状态（enabled）；缺失默认启用，兼容布尔/字符串/数字形态。 */
    fun declaredEnabled(definitionJson: String?): Boolean {
        val root = definitionJson?.takeIf { it.isNotBlank() }?.let {
            runCatching { JsonParser.parseString(it) }.getOrNull()
                ?.takeIf { el -> el.isJsonObject }?.asJsonObject
        } ?: return true
        return root.bool("enabled", default = true)
    }

    data class SourceCheckVerdict(val ok: Boolean, val keyword: String, val summary: String)

    /**
     * 校验判定：用 checkKeyWord 搜到的结果里须有书名/作者命中关键词才算通过；
     * 有结果但全不命中多半是源返回推荐列表冒充搜索，判未通过并说明。
     * 关键词为空时只判有无结果。纯函数，不联网。
     */
    fun checkVerdict(keyword: String, resultNames: List<String>): SourceCheckVerdict {
        val key = keyword.trim()
        if (resultNames.isEmpty())
            return SourceCheckVerdict(false, key, "搜索「$key」未返回书籍，检查搜索规则或登录状态")
        // 判定匹配用裸词（去 @子源/#类型/+频道 装饰），展示仍用原串。
        val matchKey = checkMatchKey(key)
        if (matchKey.isEmpty())
            return SourceCheckVerdict(true, key, "搜索返回 ${resultNames.size} 本")
        val hit = resultNames.count { it.contains(matchKey, ignoreCase = true) }
        return if (hit > 0)
            SourceCheckVerdict(true, key, "搜索「$key」返回 ${resultNames.size} 本，$hit 本命中关键词")
        else
            SourceCheckVerdict(false, key,
                "搜索「$key」返回 ${resultNames.size} 本但无一命中关键词，疑似推荐列表冒充搜索结果")
    }

    /**
     * 定义内的明确书评信号，只看两处：
     * 1) customButton 的按钮名（数组或 JSON 字符串形态，只认 name/title，不扫 click 脚本）；
     * 2) 顶层与各 rule 对象中键名带 review/comment/书评/段评/章评 且值非空的扩展键。
     * bookSourceComment、jsLib、规则正文里出现评论字样一律不算。
     */
    /**
     * 单个标签/键名的评论分类唯一口径：book / chapter / paragraph / null。
     * precedence：段 > 章 > 书。复合词先判具体层级再判泛词——
     * chapterReview/chapter comment 是章评不是书评，paragraph review
     * 是段评不是书评，book comment 是书评不是段评；裸 comment 按段评
     * （段落气泡的惯例命名），裸 review 按书评。详情 actions 标签、
     * 定义键名、UI 动作行分类共用这一份，禁止各写一套。
     */
    fun reviewKindOfLabel(label: String): String? {
        val key = label.lowercase()
        return when {
            listOf("段评", "段落评论", "paragraph").any { it in key } -> "paragraph"
            listOf("本章说", "章评", "章节互动", "章节讨论", "chapter").any { it in key } ->
                if (listOf("comment", "review", "评", "说", "讨论", "互动").any { it in key })
                    "chapter" else null
            listOf("书评", "书籍讨论", "书籍评论", "本书记评论", "评论与回复",
                "短评", "长评", "讨论区", "book").any { it in key } ->
                if (listOf("comment", "review", "评", "讨论").any { it in key }) "book" else null
            "comment" in key -> "paragraph"
            "review" in key -> "book"
            else -> null
        }
    }

    private fun definitionReviews(root: JsonObject): Reviews {
        var book = false
        var paragraph = false
        var chapter = false
        fun classify(name: String) {
            when (reviewKindOfLabel(name)) {
                "paragraph" -> paragraph = true
                "chapter" -> chapter = true
                "book" -> book = true
            }
        }
        buttonNames(root.get("customButton")).forEach(::classify)
        // 布尔形态 customButton 的按钮名在 customButtonName/buttonName。
        listOf(root.text("customButtonName"), root.text("buttonName"))
            .filter { it.isNotBlank() }.forEach(::classify)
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
        if (element == null || element.isJsonNull) return emptyList()
        // 映射形态 {名称: click|true}：键即按钮名。
        if (element.isJsonObject) return element.asJsonObject.keySet()
            .filter { it.isNotBlank() }
        val array = when {
            element.isJsonArray -> element.asJsonArray
            element.isJsonPrimitive && element.asJsonPrimitive.isString ->
                runCatching { JsonParser.parseString(element.asString) }.getOrNull()
                    ?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
            else -> return emptyList()
        }
        return array.mapNotNull { item ->
            when {
                item.isJsonObject -> item.asJsonObject
                    .let { it.text("name").ifBlank { it.text("title") } }
                item.isJsonPrimitive && item.asJsonPrimitive.isString -> item.asString
                else -> null
            }?.takeIf { it.isNotBlank() }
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

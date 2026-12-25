package io.legado.app.ui.main

/**
 * 映舟阅读字阶（优化55 路E，学微信读书层级排版，去 Archive 化）：
 * 安静页面、封面优先、标题层级一眼分明——页题 > 详情书名 > 大卡书名 >
 * 分节头 > 书名行 > 正文 > 元信息 > 角标，行高随字号成比例留白。
 * 书架/发现/详情/目录/正文菜单/书源总览共用这一套，不再各页散写 sp。
 * 纯逻辑可单测；数字只定层级，不编造任何书籍数据。
 */
object YingzhouReaderType {

    /** 页题（书源管理等整页标题）。 */
    const val PAGE_TITLE_SP = 18f
    /** 详情海报头书名。 */
    const val DETAIL_TITLE_SP = 22f
    const val DETAIL_TITLE_LINE_SP = 28f
    /** 继续阅读/今日货架大卡书名。 */
    const val HERO_TITLE_SP = 17f
    const val HERO_TITLE_LINE_SP = 23f
    /** 正文菜单顶栏书名。 */
    const val MENU_TITLE_SP = 16f
    /** 分节头（全部书籍/为你发现/卷标题）。 */
    const val SECTION_SP = 15f
    const val SECTION_LINE_SP = 20f
    /** 书名行/目录章名/最近使用书名。 */
    const val BOOK_TITLE_SP = 14.5f
    const val BOOK_TITLE_LINE_SP = 19f
    /** 封面网格书名（封面下两行）。 */
    const val GRID_TITLE_SP = 13.5f
    const val GRID_TITLE_LINE_SP = 17f
    /** 正文/搜索输入。 */
    const val BODY_SP = 13.5f
    /** 简介预览：小一号但行高放宽，读着不挤。 */
    const val INTRO_SP = 12.5f
    const val INTRO_LINE_SP = 18f
    /** 页副题/分节标签/菜单动作标签。 */
    const val SUBTITLE_SP = 12f
    /** 作者·来源·进度等元信息一行。 */
    const val META_SP = 11.5f
    /** 眉标/角标（继续阅读/今日货架）。 */
    const val CAPTION_SP = 10.5f
    /** 书源总览状态主数字。 */
    const val STAT_SP = 24f

    /** 封面宽高比（宽/高），书架与发现网格统一。 */
    const val COVER_ASPECT = 0.75f

    /** 字阶从大到小严格递减，防以后改一处把层级改塌。 */
    fun hierarchyOrdered(): Boolean {
        val scale = listOf(
            STAT_SP, DETAIL_TITLE_SP, PAGE_TITLE_SP, HERO_TITLE_SP, MENU_TITLE_SP,
            SECTION_SP, BOOK_TITLE_SP, GRID_TITLE_SP, INTRO_SP, META_SP, CAPTION_SP
        )
        return scale.zipWithNext().all { (a, b) -> a > b }
    }

    /**
     * 元信息一行：去空白、去重、按原序以「 · 」连接。
     * 源没给的字段不占位、不编造（作者/字数/状态同此口径）。
     */
    fun metaLine(parts: List<String?>): String = parts
        .map { it?.trim().orEmpty() }
        .filter { it.isNotEmpty() }
        .distinct()
        .joinToString(" · ")

    /** 简介预览清洗：折叠连续空白与空行，首尾去净，卡内三行不被空行吃掉。 */
    fun cleanIntro(raw: String?): String = raw.orEmpty()
        .replace(Regex("\\s+"), " ")
        .trim()
}

package dev.yingzhou.app.reader

import dev.yingzhou.app.data.ContentKind

// 作者：无聊
// 详情/试读语义纯规则（学 Archive notShelf 思路、独立重写，不含 GPL 代码）：
// 试读不入架；只有用户明确「加入书架」才转正；退出提示以退出当刻查书架的结果
// 为准，不信进入阅读时携带的旧 notShelf 标记。UI/存储只读这里的结论。

/** 书架在场状态：书架未加载完时是 UNKNOWN，此时不许下「未在架」结论。 */
enum class ShelfPresence { ON_SHELF, NOT_SHELF, UNKNOWN }

object TrialReadRules {

    /** 以查书架为准：loaded=false 时一律 UNKNOWN，避免加载竞态误报试读。 */
    fun presence(shelfLoaded: Boolean, onShelfExact: Boolean): ShelfPresence = when {
        !shelfLoaded -> ShelfPresence.UNKNOWN
        onShelfExact -> ShelfPresence.ON_SHELF
        else -> ShelfPresence.NOT_SHELF
    }

    fun isTrial(presence: ShelfPresence): Boolean = presence == ShelfPresence.NOT_SHELF

    /**
     * 阅读进度是否写回书架记录：只有已在架的书才写。
     * 试读（NOT_SHELF/UNKNOWN）绝不因读过就自动入架——转正只走明确加入。
     * 视频条目不属于阅读书架，恒不写。
     */
    fun shouldRecordShelfProgress(kind: ContentKind, presence: ShelfPresence): Boolean =
        kind != ContentKind.VIDEO && presence == ShelfPresence.ON_SHELF

    /** 明确加入才转正：加入动作本身不受试读状态限制，但书架未加载时不许写。 */
    fun canPromote(shelfLoaded: Boolean, alreadyOnShelf: Boolean, busy: Boolean): Boolean =
        shelfLoaded && !alreadyOnShelf && !busy

    /**
     * 退出阅读时是否提示「加入书架」。
     * 门控以退出当刻查书架为准（[presenceNow]），进入时携带的标记不作数：
     * 中途已加入（含在详情页加入）则不再提示；书架未加载完不提示（宁可漏提示
     * 不可误提示已在架的书）；没真正读过章节不提示；同一会话只提示一次。
     */
    fun shouldPromptOnExit(
        presenceNow: ShelfPresence,
        readSomething: Boolean,
        promptedAlready: Boolean,
    ): Boolean = presenceNow == ShelfPresence.NOT_SHELF && readSomething && !promptedAlready

    /** 退出试读的处置：提示加入书架，或静默退出（已在架/没读过/已提示过/书架未加载）。 */
    enum class ExitDecision { PROMPT_ADD_TO_SHELF, EXIT_SILENTLY }

    fun exitDecision(
        presenceNow: ShelfPresence,
        readSomething: Boolean,
        promptedAlready: Boolean,
    ): ExitDecision = if (shouldPromptOnExit(presenceNow, readSomething, promptedAlready))
        ExitDecision.PROMPT_ADD_TO_SHELF else ExitDecision.EXIT_SILENTLY
}

/** 详情更多菜单的纯判定：哪些低频项可见/可用、复制什么。 */
object DetailMoreMenuRules {

    enum class TocUrl { SAME_AS_BOOK, DECLARED_UNAVAILABLE, NOT_APPLICABLE }

    data class MenuState(
        /** 可复制的书 URL；源只给不透明 id 时为 null，菜单项禁用并说明。 */
        val bookUrl: String?,
        /** 可复制的目录 URL；仅目录即详情页时与书 URL 相同才有值。 */
        val tocUrl: String?,
        val tocUrlKind: TocUrl,
        /** 编辑信息/改分组只对已在架的书开放（落盘在书架记录上）。 */
        val canEditInfo: Boolean,
        val canChangeGroup: Boolean,
        /** 本书章节缓存清理只在有目录（有章节标识可定位缓存文件）时可用。 */
        val canClearCache: Boolean,
    )

    /**
     * 从源给的书籍标识里取可公开复制的 URL：只认 http/https；
     * Legado 规格尾部的 `,{...}` 请求选项（含请求头）绝不带进剪贴板；
     * 不透明 id、含空白/控制符的一律返回 null，不猜地址。
     */
    fun copyableUrl(raw: String): String? {
        val base = raw.trim().substringBefore(",{").trim()
        if (base.isEmpty() || base.any { it.isWhitespace() || Character.isISOControl(it) }) return null
        val lower = base.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return null
        val host = base.substringAfter("://").substringBefore('/').substringBefore('?')
        if (host.isBlank() || '@' in host) return null
        return base
    }

    /**
     * @param tocIsDetailPage 源声明无 tocUrl、目录即详情页（SourceCapability 判定）
     * @param tocDeclared 源声明了 tocUrl 规则但运行时未把解析值透传到详情数据
     */
    fun menu(
        bookId: String,
        tocIsDetailPage: Boolean,
        tocDeclared: Boolean,
        onShelf: Boolean,
        chapterCount: Int,
    ): MenuState {
        val bookUrl = copyableUrl(bookId)
        val kind = when {
            tocIsDetailPage -> TocUrl.SAME_AS_BOOK
            tocDeclared -> TocUrl.DECLARED_UNAVAILABLE
            else -> TocUrl.NOT_APPLICABLE
        }
        return MenuState(
            bookUrl = bookUrl,
            tocUrl = if (kind == TocUrl.SAME_AS_BOOK) bookUrl else null,
            tocUrlKind = kind,
            canEditInfo = onShelf,
            canChangeGroup = onShelf,
            canClearCache = chapterCount > 0,
        )
    }

    /** 编辑信息校验：书名必填并限长；作者/简介可空、限长；控制符剔除。返回 null 表示不合法。 */
    fun editedInfo(name: String, author: String, intro: String): Triple<String, String, String>? {
        fun clean(text: String, max: Int): String =
            text.filter { !Character.isISOControl(it) || it == '\n' }.trim().take(max)
        val cleanName = clean(name, 120).replace("\n", " ")
        if (cleanName.isBlank()) return null
        return Triple(cleanName, clean(author, 80).replace("\n", " "), clean(intro, 4000))
    }
}

/**
 * 详情/目录双状态机（学 Archive 五态+代次校验逻辑、独立重写）：
 * 详情与目录各自独立加载，目录失败只影响目录区，不连坐详情；
 * 代次不符的迟到结果一律丢弃，防刷新/换书竞态串话。
 */
enum class DetailLoadState { NOT_LOADED, LOADING, READY, EMPTY, ERROR }

object DetailTocStateRules {
    /** 迟到结果是否可采纳：代次必须与当前请求一致。 */
    fun accept(generation: Int, currentGeneration: Int): Boolean = generation == currentGeneration

    /** 目录状态判定：有章节 READY；加载中 LOADING；失败且无缓存 ERROR；成功无章 EMPTY。 */
    fun tocState(loading: Boolean, chapterCount: Int, error: String, hasCachedToc: Boolean): DetailLoadState = when {
        chapterCount > 0 -> DetailLoadState.READY
        loading -> DetailLoadState.LOADING
        error.isNotBlank() && !hasCachedToc -> DetailLoadState.ERROR
        error.isNotBlank() -> DetailLoadState.READY
        else -> DetailLoadState.EMPTY
    }

    /** 详情状态判定：拿到详情 READY；失败无详情 ERROR（目录错误不进这里）。 */
    fun detailState(loading: Boolean, hasDetail: Boolean, detailError: String): DetailLoadState = when {
        hasDetail -> DetailLoadState.READY
        loading -> DetailLoadState.LOADING
        detailError.isNotBlank() -> DetailLoadState.ERROR
        else -> DetailLoadState.NOT_LOADED
    }

    /** 目录区是否显示独立重试：目录失败/为空且不在加载中（详情照常展示）。 */
    fun tocRetryVisible(state: DetailLoadState): Boolean =
        state == DetailLoadState.ERROR || state == DetailLoadState.EMPTY
}

package dev.yingzhou.app.ui.upgrade20261224

/**
 * 播放五形态规格（总案第二节对照表）。
 * 差异只在画布比例、信息密度与核心手势；统一骨架见 [PlayerSkeleton]。
 */

/** 内容大类（与 data 层 ContentKind 区分命名，避免同名混淆）。 */
enum class PlaybackContentKind { LONG_VIDEO, SHORT_DRAMA, LIVE, MUSIC }

/** 五种播放形态。 */
enum class PlaybackForm {
    /** 长视频有 TMDB/豆瓣元数据（匹配可信）。 */
    LONG_VIDEO_RICH,

    /** 长视频无元数据（原生版）：同画布同位置，不摆空评分栏。 */
    LONG_VIDEO_NATIVE,

    /** 短剧：竖幅封面预览、竖屏沉浸起播，不走 TMDB。 */
    SHORT_DRAMA,

    /** 直播：频道预览可滚走，滚动权归频道列表。 */
    LIVE,

    /** 音乐：正方封面或专辑字版，队列为核心。 */
    MUSIC,
}

/** 画布比例形态。 */
enum class CanvasRatio {
    LANDSCAPE_16_9,
    PORTRAIT_9_16,
    SQUARE_1_1,

    /** 直播预览：页顶可滚走，不长期占上半屏。 */
    LIVE_PREVIEW_SCROLLABLE,
}

/** 各形态核心手势。 */
enum class CoreGesture {
    TAP_CONTROLS,
    VERTICAL_SWIPE_EPISODE,
    CHANNEL_LIST_SCROLL,
    QUEUE_SWIPE,
}

/** 信息密度档位。 */
enum class InfoDensity { RICH, STANDARD, DENSE, MINIMAL }

/**
 * 单一形态的布局规格。
 *
 * @param usesMetadataEnhancement 是否走 TMDB/豆瓣增强层（短剧/直播/音乐为 false）。
 * @param showsSocialColumn 是否摆社交按钮列（点赞/评论等）：五形态一律 false，
 *        不编点赞评论播放量（总案第三节第 6 条）。
 * @param immersiveOnPlay 起播后是否进入沉浸态（藏导航壳，轻点调出）。
 * @param canvasScrollsAway 画布是否随列表滚走（仅直播为 true）。
 * @param episodeListDense 集表是否密集排布（短剧）。
 */
data class FormLayoutSpec(
    val form: PlaybackForm,
    val canvas: CanvasRatio,
    val infoDensity: InfoDensity,
    val coreGesture: CoreGesture,
    val usesMetadataEnhancement: Boolean,
    val showsSocialColumn: Boolean,
    val immersiveOnPlay: Boolean,
    val canvasScrollsAway: Boolean,
    val episodeListDense: Boolean,
)

object PlaybackForms {

    fun spec(form: PlaybackForm): FormLayoutSpec = when (form) {
        PlaybackForm.LONG_VIDEO_RICH -> FormLayoutSpec(
            form = form,
            canvas = CanvasRatio.LANDSCAPE_16_9,
            infoDensity = InfoDensity.RICH,
            coreGesture = CoreGesture.TAP_CONTROLS,
            usesMetadataEnhancement = true,
            showsSocialColumn = false,
            immersiveOnPlay = true,
            canvasScrollsAway = false,
            episodeListDense = false,
        )
        PlaybackForm.LONG_VIDEO_NATIVE -> FormLayoutSpec(
            form = form,
            canvas = CanvasRatio.LANDSCAPE_16_9,
            infoDensity = InfoDensity.STANDARD,
            coreGesture = CoreGesture.TAP_CONTROLS,
            usesMetadataEnhancement = false,
            showsSocialColumn = false,
            immersiveOnPlay = true,
            canvasScrollsAway = false,
            episodeListDense = false,
        )
        PlaybackForm.SHORT_DRAMA -> FormLayoutSpec(
            form = form,
            canvas = CanvasRatio.PORTRAIT_9_16,
            infoDensity = InfoDensity.DENSE,
            coreGesture = CoreGesture.VERTICAL_SWIPE_EPISODE,
            usesMetadataEnhancement = false,
            showsSocialColumn = false,
            immersiveOnPlay = true,
            canvasScrollsAway = false,
            episodeListDense = true,
        )
        PlaybackForm.LIVE -> FormLayoutSpec(
            form = form,
            canvas = CanvasRatio.LIVE_PREVIEW_SCROLLABLE,
            infoDensity = InfoDensity.STANDARD,
            coreGesture = CoreGesture.CHANNEL_LIST_SCROLL,
            usesMetadataEnhancement = false,
            showsSocialColumn = false,
            immersiveOnPlay = false,
            canvasScrollsAway = true,
            episodeListDense = false,
        )
        PlaybackForm.MUSIC -> FormLayoutSpec(
            form = form,
            canvas = CanvasRatio.SQUARE_1_1,
            infoDensity = InfoDensity.MINIMAL,
            coreGesture = CoreGesture.QUEUE_SWIPE,
            usesMetadataEnhancement = false,
            showsSocialColumn = false,
            immersiveOnPlay = false,
            canvasScrollsAway = false,
            episodeListDense = false,
        )
    }

    /**
     * 由内容大类与元数据可信度决定形态。
     * 长视频仅在匹配可信（见 MetadataFallback.metadataTrusted）时进丰富版，
     * 匹配不可信自动退原生版，不硬贴（总案第二节）。
     * 短剧/直播/音乐与元数据无关，永不因 TMDB 命中改变形态。
     */
    fun resolve(kind: PlaybackContentKind, metadataTrusted: Boolean): PlaybackForm = when (kind) {
        PlaybackContentKind.LONG_VIDEO ->
            if (metadataTrusted) PlaybackForm.LONG_VIDEO_RICH else PlaybackForm.LONG_VIDEO_NATIVE
        PlaybackContentKind.SHORT_DRAMA -> PlaybackForm.SHORT_DRAMA
        PlaybackContentKind.LIVE -> PlaybackForm.LIVE
        PlaybackContentKind.MUSIC -> PlaybackForm.MUSIC
    }

    /** 是否允许发起 TMDB/豆瓣查询：仅长视频；短剧不走 TMDB 猜条目前置流程。 */
    fun shouldQueryMetadata(kind: PlaybackContentKind): Boolean =
        kind == PlaybackContentKind.LONG_VIDEO

    /** 五形态全集（验收逐一走通时遍历用）。 */
    val allForms: List<PlaybackForm> = PlaybackForm.entries.toList()
}

package dev.yingzhou.app.ui.upgrade20261224

/**
 * 点视频后的导航策略（已接线）。
 *
 * 哥哥拍板（2026-12-24）：点视频直接进入播放并起播，取代优化 54
 * 「先预览再起播」；详情预览不删，保留为次入口（播放页「详情预览」
 * 钮、收藏/历史点开、深链详情）。文件夹条目仍进文件夹列表，不起播。
 * 接线落点：AppNavigation.openVod（卡片统一分发）+ PlayerOverview
 * 详情预览钮；判定纯逻辑见 [SkeletonWiring.decideTap]。
 */
enum class VideoTapNavigation {
    /** 拍板口径：直达播放界面并自动起播（续播集/首个可播集由播放器决策）。 */
    DIRECT_TO_PLAYER,

    /** 优化 54 旧口径：先预览，再起播。仅保留枚举供对照，不再是默认。 */
    PREVIEW_FIRST,
}

object NavigationPolicy20261224 {

    /** 冲突已拍板：false 表示总案与优化 54 口径已统一为直达起播。 */
    const val CONFLICT_PENDING_DECISION: Boolean = false

    /** 拍板说明（报告与接线方引用同一句，避免口径漂移）。 */
    const val DECISION_NOTE: String =
        "哥哥拍板:点视频直接进入播放起播,取代优化54先预览;详情预览保留入口。"

    /** 兼容旧引用名：内容已是拍板结论，不再是待拍板冲突。 */
    const val CONFLICT_NOTE: String = DECISION_NOTE

    /** 生效策略：直达播放起播。 */
    val defaultPolicy: VideoTapNavigation = VideoTapNavigation.DIRECT_TO_PLAYER

    /** 解析生效策略：有明确入参用入参，否则用拍板默认。 */
    fun resolve(decided: VideoTapNavigation?): VideoTapNavigation = decided ?: defaultPolicy

    /**
     * 是否需要明确点播放才起播：直达口径下点卡即起播，为 false；
     * 旧预览口径与详情预览页内仍需点播放/选集，为 true。
     */
    fun requiresExplicitPlayToStart(policy: VideoTapNavigation): Boolean =
        policy != VideoTapNavigation.DIRECT_TO_PLAYER

    /** 点卡是否自动起播（与 [requiresExplicitPlayToStart] 互补）。 */
    fun autoplayOnTap(policy: VideoTapNavigation): Boolean =
        !requiresExplicitPlayToStart(policy)

    /** 是否存在强制独立详情页中转：直达策略下为 false。 */
    fun hasForcedDetailTransit(policy: VideoTapNavigation): Boolean =
        policy != VideoTapNavigation.DIRECT_TO_PLAYER

    /** 详情预览入口是否保留：恒 true（播放页钮/收藏历史/深链）。 */
    fun detailPreviewEntryRetained(): Boolean = true

    /** 本轮是否已改动导航接线：已接（AppNavigation.openVod 直达播放）。 */
    fun wiringChangedInThisRound(): Boolean = true
}

package dev.yingzhou.app.ui.upgrade20261224

/**
 * 五形态骨架接线判定（纯逻辑，页面只读结果不各写一份）。
 *
 * 接线面：AppNavigation 点卡分发、VideoPlayerPage/PlayerOverview
 * 播放下半区、DetailScreen 详情预览、PlayerEpisodePanel 选集、
 * 首页简介行数、搜索区高度、设置行高下限。
 * 未接面（短剧/直播/音乐专区自有页、根底栏动态挂载）见施工报告，
 * 不在此冒充已统一。
 */
object SkeletonWiring {

    // ---- 点卡分发：直达起播 / 文件夹 / 详情预览 ----

    enum class TapIntent {
        /** 首页/搜索/榜单/文件夹子条目卡片点按。 */
        CARD,

        /** 明确的详情预览入口（播放页钮、收藏/历史点开、深链）。 */
        DETAIL_ENTRY,

        /** 继续播放（历史续播/桌面快捷）。 */
        CONTINUE,

        /** 选集点按（详情预览或播放页内）。 */
        EPISODE,
    }

    enum class TapDestination { PLAYER, DETAIL, FOLDER }

    data class TapDecision(
        val destination: TapDestination,
        /** 到达后是否自动起播（播放器进页即 open/accept）。 */
        val autoplay: Boolean,
        /** 详情预览入口是否仍可达（直达后靠播放页钮等次入口）。 */
        val detailPreviewRetained: Boolean,
    )

    /**
     * 点按判定（2026-12-26 哥哥定）：点视频先进入选择界面不直接
     * 播放——卡片/详情入口进沉浸选择页（封面形态、剧名徽章简介、
     * 继续播放/播放按钮、选集），点播放键或选集才播；继续播放与
     * 选集点按是明确播放意图，直达起播；文件夹恒进列表不起播。
     */
    fun decideTap(intent: TapIntent, isFolder: Boolean): TapDecision = when {
        isFolder -> TapDecision(TapDestination.FOLDER, autoplay = false,
            detailPreviewRetained = true)
        intent == TapIntent.CARD || intent == TapIntent.DETAIL_ENTRY ->
            TapDecision(TapDestination.DETAIL,
                autoplay = false, detailPreviewRetained = true)
        else -> TapDecision(TapDestination.PLAYER, autoplay = true,
            detailPreviewRetained = NavigationPolicy20261224.detailPreviewEntryRetained())
    }

    // ---- 内容大类与形态 ----

    /**
     * 由站点字段判内容大类。顺序：直播 > 音乐 > 短剧 > 长视频，
     * 与 TitleDetailRules.shouldSkipTmdbMatch 的跳过类目对齐；
     * sourceKind 为直播源标记（LIVE）时直接判直播，不猜标题。
     */
    fun contentKind(
        typeName: String,
        vodClass: String,
        contentType: String,
        remarks: String,
        sourceKind: String = "",
    ): PlaybackContentKind {
        if (sourceKind.trim().equals("LIVE", ignoreCase = true)) {
            return PlaybackContentKind.LIVE
        }
        val text = listOf(typeName, vodClass, contentType, remarks)
            .joinToString(" ").lowercase()
        return when {
            listOf("直播", "综艺直播", "体育直播").any { it in text } ->
                PlaybackContentKind.LIVE
            listOf("音乐", "演唱会", "mv").any { it in text } ->
                PlaybackContentKind.MUSIC
            listOf("短剧", "漫剧", "真人短剧", "ai剧", "微短剧", "竖屏剧")
                .any { it in text } -> PlaybackContentKind.SHORT_DRAMA
            else -> PlaybackContentKind.LONG_VIDEO
        }
    }

    /**
     * 形态判定：元数据可信才进丰富版；短剧/直播/音乐不因元数据改变
     * 形态（[PlaybackForms.resolve] 已保证），此处再挡一层——非长视频
     * 即使传入 trusted=true 也不走增强。
     */
    fun formFor(
        typeName: String,
        vodClass: String,
        contentType: String,
        remarks: String,
        sourceKind: String = "",
        metadataTrusted: Boolean = false,
    ): PlaybackForm {
        val kind = contentKind(typeName, vodClass, contentType, remarks, sourceKind)
        val trusted = metadataTrusted && PlaybackForms.shouldQueryMetadata(kind)
        return PlaybackForms.resolve(kind, trusted)
    }

    /** 骨架槽位顺序（五形态一致，页面按此排布下半区）。 */
    fun skeletonSlots(form: PlaybackForm): List<SkeletonSlot> =
        PlayerSkeleton.skeletonOrder(form)

    /** 外部元数据区（评分/剧照/预告等）是否可展示：仅丰富版。 */
    fun showsExternalMetadata(form: PlaybackForm): Boolean =
        PlaybackForms.spec(form).usesMetadataEnhancement

    // ---- 选集 / 源 / 上下集（转调骨架规则，页面不重算） ----

    /** 选集预览窗：当前集居中钳制，超容露出全部选集入口。 */
    fun episodeWindow(total: Int, currentIndex: Int, visibleCount: Int):
        PlayerSkeleton.EpisodeRowWindow =
        PlayerSkeleton.episodeRowWindow(total, currentIndex, visibleCount)

    /** 源数量超横滑容量时需要全部线路面板入口。 */
    fun sourcePanelEntryVisible(total: Int, visibleCount: Int = 4): Boolean =
        PlayerSkeleton.sourcePanelNeeded(total, visibleCount)

    /**
     * 上下集大按钮状态：入参是可播集索引（跳过无地址集后），
     * null 表示该方向无可播集——按钮禁用不消失，标签带集号。
     */
    data class PrevNextButtons(
        val prevEnabled: Boolean,
        val nextEnabled: Boolean,
        val prevLabel: String,
        val nextLabel: String,
        val heightDp: Int,
    )

    fun prevNextButtons(prevPlayableIndex: Int?, nextPlayableIndex: Int?): PrevNextButtons =
        PrevNextButtons(
            prevEnabled = prevPlayableIndex != null,
            nextEnabled = nextPlayableIndex != null,
            prevLabel = prevPlayableIndex?.let { "上一集 第${it + 1}集" } ?: "上一集",
            nextLabel = nextPlayableIndex?.let { "下一集 第${it + 1}集" } ?: "下一集",
            heightDp = UiTokens20261224.primaryActionHeightDp(
                UiTokens20261224.PRIMARY_ACTION_MAX_DP),
        )

    // ---- 首页 / 搜索 / 设置规格落点 ----

    /** 首页卡简介行数上限（定稿两行；主题显式 one/none 由调用方先行）。 */
    fun homeSynopsisMaxLines(): Int = PageSpecs.homeSpec().synopsisMaxLines

    /** 搜索区高度（dp）：搜索页大搜索框下限。 */
    fun searchZoneDp(): Int = PageSpecs.searchSpec().searchZoneDp

    /** 设置行高下限（dp）：规格下限与既有列表流 70 取大，不缩水。 */
    fun settingsRowMinDp(existingDp: Int): Int =
        maxOf(PageSpecs.settingsSpec().rowMinDp, existingDp)
}

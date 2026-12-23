package dev.yingzhou.app.ui.detail

/**
 * 优化09：详情页点播走哪条播放路径的纯判定。
 *
 * 旧口径把跨源条目（搜索/榜单找源结果，searchTarget != null）一律
 * 赶去独立播放页，播放后下半区换成选集/推荐/搜索另一套呈现，与
 * 播放前详情页不一致（用户录屏反馈）；站源直达则内联在详情页顶部
 * 播放、下方延续同一套详情。跨源不能内联的旧理由是 origin 快照
 * 靠导航交接——交接本身与内联并不冲突：起播前把快照（vod 换成
 * 详情页已取到的详情，保证线路/集索引与详情页一致）offer 给播放器
 * 即可，内联 PlayerScreen 的 vm.open 同样会 take 到。
 *
 * 统一后：只认用户开关 detailInlinePlay，找源与直达进播放后一致；
 * 关内联时两条路径都走独立播放页（下半区已整合详情区块）。
 */
internal object DetailPlaybackRouteRules {

    enum class Route { INLINE, STANDALONE }

    fun route(inlinePlayEnabled: Boolean, crossSource: Boolean): Route =
        if (inlinePlayEnabled) Route.INLINE else Route.STANDALONE

    /**
     * 优化54 导航顺序：点视频一律先进详情预览（介绍/选集），
     * 用户点播放键或选集才起播；进页绝不自动内联起播。
     * 旧口径站源直达进页自动起播、返回才见预览，顺序反了。
     * 内联开关只决定点播后在详情顶部展开还是进独立播放页。
     */
    fun autoInlineOnEnter(inlinePlayEnabled: Boolean, crossSource: Boolean): Boolean =
        false
}

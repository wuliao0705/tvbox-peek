package dev.yingzhou.app.ui.player

import android.content.Context
import dev.yingzhou.app.data.getStringSafe

/**
 * 播放界面两种样式（设置-播放源「播放界面样式」切换）：
 *
 * - [IMMERSIVE] 一式：现有沉浸下半区（优化58/59 基础）——沉浸背景、
 *   滑动选集剧照卡、剧照/演员/推荐/豆瓣评分评论单流滚动。
 * - [TABBED] 二式：简介/推荐/搜索/资料四页签（资料 = TMDB 资料 +
 *   豆瓣评论 + 预览视频合一），图片点按放大，简介点按弹出不高
 *   的详情小界面，页签下方是与一式同组件的播放源 + 选集。
 *
 * 切换只换播放页下半区呈现：播放器实例、当前线路/集、进度都在
 * 分支之上（VideoPlayerPage / PlayerInfoPane 同一份状态），切样式
 * 不重建播放器、不调选集、不 seek，进度与选集原样保留。
 */
enum class PlayerInterfaceStyle(
    val label: String,
    val title: String,
    val hint: String,
) {
    IMMERSIVE(
        "一式", "一式 · 沉浸",
        "沉浸背景单流滚动：滑动选集、剧照、演员、推荐与豆瓣评分评论一页看完",
    ),
    TABBED(
        "二式", "二式 · 页签",
        "简介/推荐/搜索/资料四页签：图片点按放大，简介点按弹出详情小界面，下方播放源与选集",
    ),
}

/** 二式四页签，顺序即页签栏顺序，不随数据有无增删（空态在页内说明）。 */
enum class PlayerStyleTwoTab(val label: String) {
    OVERVIEW("简介"),
    RECOMMEND("推荐"),
    SEARCH("搜索"),
    MATERIAL("资料"),
}

/** 二式「资料」页签合一的三块外部资料，顺序即页内顺序。 */
enum class PlayerMaterialSection(val label: String) {
    TMDB("TMDB 资料"),
    DOUBAN_COMMENTS("豆瓣评论"),
    TRAILERS("预览视频"),
}

object PlayerInterfaceStyleRules {

    /** 存量用户默认一式：不装新版就换脸，未设置/未知值一律落一式。 */
    val DEFAULT: PlayerInterfaceStyle = PlayerInterfaceStyle.IMMERSIVE

    /**
     * 解析落盘值。认枚举名与一式/二式别名（防手改/旧实验值），
     * 其余（含 null/空白/未知）落默认一式，永不崩、永不空样式。
     */
    fun parse(stored: String?): PlayerInterfaceStyle =
        when (stored?.trim()?.lowercase()) {
            "tabbed", "style_two", "style2", "2", "二式" -> PlayerInterfaceStyle.TABBED
            "immersive", "style_one", "style1", "1", "一式" -> PlayerInterfaceStyle.IMMERSIVE
            else -> DEFAULT
        }

    /** 落盘只写枚举名，解析别名只是读侧宽容。 */
    fun storedValue(style: PlayerInterfaceStyle): String = style.name

    /** 二式页签全集（固定四页签）。 */
    val tabs: List<PlayerStyleTwoTab> = PlayerStyleTwoTab.entries.toList()

    /** 恢复页签：未知/缺失落简介页，不落空白页。 */
    fun resolveTab(storedName: String?): PlayerStyleTwoTab =
        PlayerStyleTwoTab.entries.firstOrNull { it.name == storedName }
            ?: PlayerStyleTwoTab.OVERVIEW

    /**
     * 「资料」页签实际展示的区块：外部资料门关闭（短剧等跳过类目，
     * 与一式 showExternal 同口径）时整页不露外部数据；门开时只摆
     * 真有数据的块，空块不占位、不编造。顺序固定 TMDB → 豆瓣
     * 评论 → 预览视频。
     */
    fun materialSections(
        showExternal: Boolean,
        hasTmdb: Boolean,
        commentCount: Int,
        reviewCount: Int,
        trailerCount: Int,
    ): List<PlayerMaterialSection> {
        if (!showExternal) return emptyList()
        return buildList {
            if (hasTmdb) add(PlayerMaterialSection.TMDB)
            if (commentCount > 0 || reviewCount > 0) {
                add(PlayerMaterialSection.DOUBAN_COMMENTS)
            }
            if (trailerCount > 0) add(PlayerMaterialSection.TRAILERS)
        }
    }

    /** 简介小界面高度上限比例：不高——最多占屏高 42%。 */
    const val SYNOPSIS_SHEET_MAX_FRACTION = 0.42f

    /** 简介小界面高度上限 dp：大屏也不长成半屏详情页。 */
    const val SYNOPSIS_SHEET_MAX_DP = 420

    /**
     * 简介小界面实际高度上限（dp）：屏高比例与绝对上限取小；
     * 屏高未知/异常（≤0）时用绝对上限，内容在界面内滚动。
     */
    fun synopsisSheetMaxHeightDp(screenHeightDp: Int): Int {
        if (screenHeightDp <= 0) return SYNOPSIS_SHEET_MAX_DP
        val byFraction = (screenHeightDp * SYNOPSIS_SHEET_MAX_FRACTION).toInt()
        return byFraction.coerceIn(240, SYNOPSIS_SHEET_MAX_DP)
    }

    /** 图片画廊候选清洗：去空白、去重保序（同图多来源只留一张）。 */
    fun galleryImages(candidates: List<String>): List<String> {
        val seen = mutableSetOf<String>()
        return candidates.map { it.trim() }
            .filter { it.isNotBlank() && seen.add(it) }
    }

    /**
     * 放大查看下标钳制：负数是「未打开」哨兵（初始 -1、关闭回 -1），
     * 必须原样保留为 -1，绝不能钳成 0——否则二式下半区一挂载就
     * 自动弹出全屏海报，把视频面和控件整个盖住（0.16.41 真机
     * 「换了页签播放后播放界面只是图片了」）。空画廊同样 -1；
     * 正向越界钳到尾不循环。
     */
    fun clampZoomIndex(index: Int, size: Int): Int =
        if (size <= 0 || index < 0) -1 else index.coerceAtMost(size - 1)

    /** 放大查看翻页：到首/尾停住不绕回（与剧照查看器同口径）；未打开时翻页仍未打开。 */
    fun zoomIndexStep(index: Int, size: Int, delta: Int): Int =
        if (size <= 0 || index < 0) -1
        else (index + delta).coerceIn(0, size - 1)

    /** 捏合放大倍率钳制：1 倍为原图，最高 4 倍，NaN 落 1 倍。 */
    fun clampZoomScale(scale: Float): Float =
        if (scale.isNaN()) 1f else scale.coerceIn(1f, 4f)

    /** 双击放大目标倍率：已放大回原图，未放大到 2.5 倍。 */
    fun doubleTapZoomScale(current: Float): Float =
        if (clampZoomScale(current) > 1.01f) 1f else 2.5f

    /** 选集区显隐：单集单线路（电影）整区隐藏，多线路保留切换。 */
    fun episodeSectionVisible(episodeCount: Int, groupCount: Int): Boolean =
        episodeCount > 1 || groupCount > 1

    /** 切样式时原样带过去的播放选择（线路/集）；进度在播放器里，不经此手。 */
    data class PlaybackSelection(val group: Int, val episode: Int)

    /**
     * 两种样式共用同一份选择：只做越界钳制（切集瞬间旧索引、
     * 线路集数变化），绝不因样式不同重置到第一集/第一条线路。
     * 无线路时落 (0, 0)，UI 据空数据自隐藏选集区。
     */
    fun preservedSelection(
        group: Int,
        episode: Int,
        episodeCounts: List<Int>,
    ): PlaybackSelection {
        if (episodeCounts.isEmpty()) return PlaybackSelection(0, 0)
        val safeGroup = group.coerceIn(0, episodeCounts.lastIndex)
        val count = episodeCounts[safeGroup]
        val safeEpisode = if (count <= 0) 0 else episode.coerceIn(0, count - 1)
        return PlaybackSelection(safeGroup, safeEpisode)
    }
}

/**
 * 播放界面样式落盘：与 PlaybackDisplayPreferences 同一偏好文件、
 * 独立键，只读写自己这一键——播放页功能面板整写显示选项时
 * 不会把样式冲掉，设置页切样式也不碰其他播放偏好。
 */
class PlayerInterfaceStyleStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun read(): PlayerInterfaceStyle = PlayerInterfaceStyleRules.parse(
        runCatching { prefs.getStringSafe(KEY, null) }.getOrNull(),
    )

    fun write(style: PlayerInterfaceStyle) {
        prefs.edit()
            .putString(KEY, PlayerInterfaceStyleRules.storedValue(style))
            .apply()
    }

    companion object {
        const val PREFS_NAME = "playback-display-v1"
        const val KEY = "player-interface-style-v1"
    }
}

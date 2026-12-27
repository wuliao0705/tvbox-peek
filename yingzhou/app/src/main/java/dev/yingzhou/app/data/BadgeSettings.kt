package dev.yingzhou.app.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 徽章设置（2026-12-25 徽章全显示）：分组开关 / 单枚开关 / 置顶 /
 * 分级标识 / 样式 / 排列 / 大小 / 每行枚数 / 无识别隐藏 / 多组同时匹配。
 * 每一项都真接渲染：关分组或关单枚对应徽章真隐藏，置顶真排最前，
 * 样式/大小/排列/每行由共享 BadgeRow 消费。只显示真实识别到的，
 * 无数据不编造、不摆空徽章（hideWhenEmpty 关时才显「无徽章识别」占位）。
 */
enum class BadgeRatingSystem(val title: String) {
    TAIWAN("台湾分级"), US("美国分级"), NONE("不显示");

    companion object {
        fun of(name: String?): BadgeRatingSystem =
            entries.firstOrNull { it.name == name } ?: TAIWAN
    }
}

enum class BadgeStyle(val title: String) {
    GLASS("液态玻璃"), SOLID("实心"), OUTLINE("描边");

    companion object {
        fun of(name: String?): BadgeStyle =
            entries.firstOrNull { it.name == name } ?: GLASS
    }
}

enum class BadgeLayout(val title: String) {
    SINGLE_ROW("单排"), DOUBLE_ROW("双排"), CAROUSEL("轮播");

    companion object {
        fun of(name: String?): BadgeLayout =
            entries.firstOrNull { it.name == name } ?: DOUBLE_ROW
    }
}

/** 徽章分组：设置页整组开关，顺序即默认排列优先级。 */
enum class BadgeGroup(val title: String) {
    SCORE("评分"), RESOLUTION("分辨率"), HDR("HDR"), CODEC("编码"),
    AUDIO("音频"), SUBTITLE("字幕语言"), ORIGIN("产地"),
    INFO("年份时长"), RATING("评级"), STATUS("状态来源");

    companion object {
        fun of(name: String): BadgeGroup? = entries.firstOrNull { it.name == name }
    }
}

/**
 * 单枚徽章种类：设置页逐枚开关/置顶的稳定 id。
 * 动态文案（产地名/分级名/评分数/集数）各占一种，开关管整类。
 */
enum class BadgeKind(val group: BadgeGroup, val title: String) {
    DOUBAN_SCORE(BadgeGroup.SCORE, "豆瓣评分"),
    TMDB_SCORE(BadgeGroup.SCORE, "TMDB评分"),
    SITE_SCORE(BadgeGroup.SCORE, "站内评分"),
    K8(BadgeGroup.RESOLUTION, "8K"),
    K4(BadgeGroup.RESOLUTION, "4K"),
    K2(BadgeGroup.RESOLUTION, "2K"),
    P1080(BadgeGroup.RESOLUTION, "1080P"),
    P720(BadgeGroup.RESOLUTION, "720P"),
    P480(BadgeGroup.RESOLUTION, "480P"),
    HD(BadgeGroup.RESOLUTION, "高清"),
    SD(BadgeGroup.RESOLUTION, "标清"),
    DOLBY_VISION(BadgeGroup.HDR, "杜比视界"),
    HDR10_PLUS(BadgeGroup.HDR, "HDR10+"),
    HDR10(BadgeGroup.HDR, "HDR10"),
    HDR(BadgeGroup.HDR, "HDR"),
    HLG(BadgeGroup.HDR, "HLG"),
    HDR_VIVID(BadgeGroup.HDR, "HDR Vivid"),
    H265(BadgeGroup.CODEC, "H.265"),
    H264(BadgeGroup.CODEC, "H.264"),
    AV1(BadgeGroup.CODEC, "AV1"),
    VP9(BadgeGroup.CODEC, "VP9"),
    MKV(BadgeGroup.CODEC, "MKV"),
    ATMOS(BadgeGroup.AUDIO, "杜比全景声"),
    DOLBY(BadgeGroup.AUDIO, "Dolby"),
    DTSX(BadgeGroup.AUDIO, "DTS:X"),
    DTS(BadgeGroup.AUDIO, "DTS"),
    EAC3(BadgeGroup.AUDIO, "DDP"),
    AC3(BadgeGroup.AUDIO, "AC3"),
    MP3(BadgeGroup.AUDIO, "MP3"),
    OPUS(BadgeGroup.AUDIO, "Opus"),
    TRUEHD(BadgeGroup.AUDIO, "TrueHD"),
    AAC(BadgeGroup.AUDIO, "AAC"),
    FLAC(BadgeGroup.AUDIO, "FLAC"),
    CH_7_1(BadgeGroup.AUDIO, "7.1声道"),
    CH_5_1(BadgeGroup.AUDIO, "5.1声道"),
    CH_2_0(BadgeGroup.AUDIO, "2.0声道"),
    STEREO(BadgeGroup.AUDIO, "立体声"),
    ZH_SUB(BadgeGroup.SUBTITLE, "中字"),
    EN_SUB(BadgeGroup.SUBTITLE, "英字"),
    BILINGUAL(BadgeGroup.SUBTITLE, "双语"),
    MANDARIN(BadgeGroup.SUBTITLE, "国语"),
    CANTONESE(BadgeGroup.SUBTITLE, "粤语"),
    JAPANESE(BadgeGroup.SUBTITLE, "日语"),
    KOREAN(BadgeGroup.SUBTITLE, "韩语"),
    ENGLISH(BadgeGroup.SUBTITLE, "英语"),
    THAI(BadgeGroup.SUBTITLE, "泰语"),
    FRENCH(BadgeGroup.SUBTITLE, "法语"),
    NO_SUB(BadgeGroup.SUBTITLE, "无字幕"),
    EMBEDDED_SUB(BadgeGroup.SUBTITLE, "内嵌字幕"),
    HARD_SUB(BadgeGroup.SUBTITLE, "硬字幕"),
    ORIGIN(BadgeGroup.ORIGIN, "产地"),
    YEAR(BadgeGroup.INFO, "年份"),
    DURATION(BadgeGroup.INFO, "时长"),
    GENRE(BadgeGroup.INFO, "类型"),
    HFR(BadgeGroup.RESOLUTION, "高帧率"),
    BIT10(BadgeGroup.HDR, "10bit"),
    IMAX(BadgeGroup.STATUS, "IMAX"),
    PLATFORM(BadgeGroup.STATUS, "平台"),
    RATING_TW(BadgeGroup.RATING, "台湾分级"),
    RATING_US(BadgeGroup.RATING, "美国分级"),
    EPISODES(BadgeGroup.STATUS, "集数"),
    FINISHED(BadgeGroup.STATUS, "完结"),
    UPDATING(BadgeGroup.STATUS, "更新中"),
    REMUX(BadgeGroup.STATUS, "原盘"),
    WEB(BadgeGroup.STATUS, "Web"),
    PREVIEW(BadgeGroup.STATUS, "预告"),
    EARLY(BadgeGroup.STATUS, "抢先版"),
    CAM(BadgeGroup.STATUS, "枪版"),
    UNCUT(BadgeGroup.STATUS, "未删减"),
    DIRECTORS_CUT(BadgeGroup.STATUS, "导演剪辑版"),
    EXTENDED(BadgeGroup.STATUS, "加长版"),
    RESTORED(BadgeGroup.STATUS, "修复版"),
    THREE_D(BadgeGroup.STATUS, "3D"),
    EXCLUSIVE(BadgeGroup.STATUS, "独家"),
    PREMIERE(BadgeGroup.STATUS, "首播"),
    SHORT_DRAMA(BadgeGroup.STATUS, "短剧");

    companion object {
        fun of(name: String): BadgeKind? = entries.firstOrNull { it.name == name }
        fun ofGroup(group: BadgeGroup): List<BadgeKind> =
            entries.filter { it.group == group }
    }
}

/** 一枚已识别徽章：种类（管开关/置顶/分组）+ 真实文案。 */
data class MediaBadge(val kind: BadgeKind, val label: String)

data class BadgeSettings(
    val ratingSystem: BadgeRatingSystem = BadgeRatingSystem.TAIWAN,
    val style: BadgeStyle = BadgeStyle.GLASS,
    val layout: BadgeLayout = BadgeLayout.DOUBLE_ROW,
    /** 徽章字号 px（设置滑杆），钳 9..16，BadgeRow 按 sp 消费。 */
    val sizePx: Int = 11,
    /** 每行最多枚数，钳 1..8；只管分行，不截断总数（全显示）。 */
    val perRow: Int = 4,
    val hideWhenEmpty: Boolean = true,
    /** 多组同时匹配：开=各分组徽章一起显示；关=只显优先级最高的一组。 */
    val multiPack: Boolean = true,
    /** 已关闭的分组（整组隐藏）。 */
    val disabledGroups: Set<BadgeGroup> = emptySet(),
    /** 已关闭的单枚种类。 */
    val disabledKinds: Set<BadgeKind> = emptySet(),
    /** 置顶种类，按此顺序排在所有徽章最前。 */
    val pinnedKinds: List<BadgeKind> = emptyList(),
) {
    fun normalized(): BadgeSettings = copy(
        sizePx = sizePx.coerceIn(9, 16), perRow = perRow.coerceIn(1, 8),
        pinnedKinds = pinnedKinds.distinct())

    fun isGroupEnabled(group: BadgeGroup): Boolean = group !in disabledGroups

    fun isKindEnabled(kind: BadgeKind): Boolean =
        kind.group !in disabledGroups && kind !in disabledKinds &&
            when (kind) {
                BadgeKind.RATING_TW -> ratingSystem == BadgeRatingSystem.TAIWAN
                BadgeKind.RATING_US -> ratingSystem == BadgeRatingSystem.US
                else -> true
            }

    /**
     * 过滤+排序一列已识别徽章：关组/关单枚/分级体系不符真隐藏；
     * 多组关时只留优先级最高组；置顶按 pinnedKinds 顺序排最前，
     * 其余按分组→种类默认序。同种类同文案只留一枚（多平台等动态文案可多枚）。
     */
    fun arrange(badges: List<MediaBadge>): List<MediaBadge> {
        var kept = badges.filter { isKindEnabled(it.kind) }
            .distinctBy { it.kind to it.label }
        if (!multiPack && kept.isNotEmpty()) {
            val top = kept.minOf { it.kind.group.ordinal }
            kept = kept.filter { it.kind.group.ordinal == top }
        }
        val pinRank = pinnedKinds.withIndex().associate { it.value to it.index }
        return kept.sortedWith(compareBy(
            { pinRank[it.kind] ?: Int.MAX_VALUE },
            { it.kind.group.ordinal }, { it.kind.ordinal }))
    }

    /** 文案列去重保序（不再按每行截断：每行只管分行，全显示）。 */
    fun apply(badges: List<String>): List<String> = badges.distinct()

    /** 按排列分行：单排/轮播一行横滑全显，双排按每行枚数分行全显。 */
    fun rows(badges: List<String>): List<List<String>> {
        val all = apply(badges)
        if (all.isEmpty()) return emptyList()
        return when (layout) {
            BadgeLayout.SINGLE_ROW, BadgeLayout.CAROUSEL -> listOf(all)
            BadgeLayout.DOUBLE_ROW -> all.chunked(normalized().perRow)
        }
    }

    fun rowVisible(badges: List<String>): Boolean =
        badges.isNotEmpty() || !hideWhenEmpty

    companion object {
        val DEFAULT = BadgeSettings()
    }
}

/**
 * 进程内当前徽章设置：设置页写入即同步，徽章渲染处读它。
 * Compose 快照状态，改开关后已显示的卡片立即重组真隐藏/真显示。
 */
object BadgeSettingsState {
    var current: BadgeSettings by mutableStateOf(BadgeSettings.DEFAULT)
}

class BadgeSettingsStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("badge-settings", Context.MODE_PRIVATE)

    fun read(): BadgeSettings = BadgeSettings(
        ratingSystem = BadgeRatingSystem.of(prefs.getStringSafe("rating", null)),
        style = BadgeStyle.of(prefs.getStringSafe("style", null)),
        layout = BadgeLayout.of(prefs.getStringSafe("layout", null)),
        sizePx = prefs.getIntSafe("sizePx", 11),
        perRow = prefs.getIntSafe("perRow", 4),
        hideWhenEmpty = prefs.getBooleanSafe("hideWhenEmpty", true),
        multiPack = prefs.getBooleanSafe("multiPack", true),
        disabledGroups = decodeNames(prefs.getStringSafe("disabledGroups", null))
            .mapNotNull { BadgeGroup.of(it) }.toSet(),
        disabledKinds = decodeNames(prefs.getStringSafe("disabledKinds", null))
            .mapNotNull { BadgeKind.of(it) }.toSet(),
        pinnedKinds = decodeNames(prefs.getStringSafe("pinnedKinds", null))
            .mapNotNull { BadgeKind.of(it) },
    ).normalized().also { BadgeSettingsState.current = it }

    fun write(value: BadgeSettings) {
        val v = value.normalized()
        prefs.edit()
            .putString("rating", v.ratingSystem.name)
            .putString("style", v.style.name)
            .putString("layout", v.layout.name)
            .putInt("sizePx", v.sizePx).putInt("perRow", v.perRow)
            .putBoolean("hideWhenEmpty", v.hideWhenEmpty)
            .putBoolean("multiPack", v.multiPack)
            .putString("disabledGroups", v.disabledGroups.joinToString(",") { it.name })
            .putString("disabledKinds", v.disabledKinds.joinToString(",") { it.name })
            .putString("pinnedKinds", v.pinnedKinds.joinToString(",") { it.name })
            .apply()
        BadgeSettingsState.current = v
    }

    private fun decodeNames(raw: String?): List<String> =
        raw.orEmpty().split(",").map { it.trim() }.filter { it.isNotEmpty() }
}

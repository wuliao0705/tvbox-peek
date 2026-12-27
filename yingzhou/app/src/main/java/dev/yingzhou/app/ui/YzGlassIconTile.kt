package dev.yingzhou.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 全 App 功能按键图标（2026-12-25 哥哥定）：各功能按键用彩色渐变
 * 圆角图标块 + 白色图形，每功能对应固定配色、语义准确，不再是
 * 单纯线性 SVG 灰图标，也不再靠标题哈希随机凑色。
 *
 * 唯一真源是 [YzIconKind] 配色表：功能 → 字形 + 起始色相（渐变
 * 恒 +28° 相邻色相）+ 饱和/明度。页面只传 kind（或旧 seed/glyph，
 * 由 [YzGlassIconPalette.kindOf] 按别名表归位），不再各绘一套图标座、
 * 不再各挑颜色。未知功能才回退确定性哈希色，保证同入口永远同色。
 *
 * 尺寸令牌 [YzIconTileSize]：紧凑 28（播放行动行/底栏选中）/
 * 标准 32（首页功能行）/ 行座 34（设置入口）/ 大 44（宫格入口）/
 * 主视觉 52。白色图形恒为块宽 52%，等比不拉伸。
 * 选中态（active）：满饱和 + 白色内描边加粗 + 同色光晕，静态
 * 一眼可辨，不靠动效；禁用态降饱和降透明，图形仍可认。
 */
enum class YzIconKind(
    val glyph: String,
    val label: String,
    val startHue: Float,
    val saturation: Float = .78f,
    val lightness: Float = .55f,
) {
    // 首页功能行八键（频率序）：蓝/青绿/橙/玫红/绿/蓝紫/青/翠绿，互不撞色。
    SEARCH("search", "搜索", 212f),
    FILTER("funnel", "筛选", 174f),
    HISTORY("timer", "历史", 32f),
    FAVORITES("heart", "收藏", 340f),
    REFRESH("refresh", "刷新", 146f),
    INTERFACE("interfaces", "接口", 258f),
    PUSH("push", "推送", 196f),
    PY_SHELF("bookshelf", "书阁", 122f),

    // 底栏与区块入口。
    HOME("home", "主页", 222f),
    SETTINGS("settings", "设置", 232f, saturation = .55f),
    PLUGIN("plug", "插件", 276f),
    BOOK("book", "阅读", 96f),
    LIVE("live", "直播", 8f),
    MUSIC("headphones", "音乐", 292f),
    DRAMA("film", "短剧", 318f),
    COMPASS("compass", "发现", 176f),
    BOOKMARK("bookmark", "书签", 44f),
    SOURCE("source", "书源", 152f),
    // 站源/接口类型（哥哥 2026-12-26：各个站源、接口、py 图标难看，
    // 全 App 同口径）：类型靠色相+角标双区分，不再一律灰 </>。
    PY_SOURCE("code", "Python 站源", 140f),
    JS_SOURCE("code", "JavaScript 站源", 46f),
    HTTP_SOURCE("globe", "HTTP 站源", 196f),
    LINK("link", "链接接口", 258f),
    CODE("code", "脚本", 168f),

    // 设置入口行：与 SettingsCatalog 一一对应，语义色固定。
    THEME("palette", "主题个性化", 308f),
    PLAYBACK("equalizer", "播放内核", 204f),
    TMDB("film", "TMDB 增强", 42f),
    DANMAKU("danmaku", "弹幕", 326f),
    BADGE("label", "徽章", 48f),
    CATEGORY("grid", "分类", 164f),
    CACHE("storage", "缓存", 190f, saturation = .62f),
    INCOGNITO("eye-off", "无痕模式", 248f, saturation = .48f, lightness = .50f),
    BACKUP("cloud-sync", "备份与恢复", 158f),
    UPDATE("download", "应用更新", 134f),
    LOGS("logs", "调试日志", 24f, saturation = .62f),

    // 播放功能键：行动行与功能面板共用同一配色。
    EPISODES("list", "选集", 216f),
    SPEED("speed", "倍速", 18f),
    TIMER("timer", "定时", 262f),
    MORE("more", "更多", 220f, saturation = .38f),
    FULLSCREEN("fullscreen", "全屏", 238f),
    KERNEL("kernel", "内核", 188f),
    INFO("info", "播放数据", 206f),
    RATIO("crop", "画面比例", 182f),
    LOCK("lock", "锁定", 36f),
    SUBTITLE("subtitle", "字幕", 268f),
    SPEAKER("speaker", "声音", 28f),
    SKIP("fast", "跳过片头片尾", 96f),
    ORDER("repeat", "播放顺序", 172f),
    HD("hd", "视频轨", 200f),
    PIP("corner", "画中画", 286f),

    // 通用动作。
    DOWNLOAD("download", "下载", 142f),
    UPLOAD("upload", "上传", 200f),
    DELETE("delete", "删除", 356f),
    SHARE("share", "分享", 186f),
    CLOUD("cloud-sync", "网盘", 198f),
    SHIELD("shield", "安全", 150f),
    USER("user", "我的", 224f),
    CALENDAR("calendar", "日历", 14f),
    CHART("chart", "榜单", 128f),
    FOLDER("folder", "文件夹", 40f),
    IMAGE("image", "图片", 300f),
    FONT("font-size", "字号", 282f, saturation = .60f),
    CONTRAST("contrast", "日夜", 240f, saturation = .58f),
    GLOBE("globe", "网络", 194f),
    COPY("copy", "复制", 210f, saturation = .58f),
    SEND("send", "发送", 202f),
    MIC("mic", "语音", 332f),
    CHECK("check-circle", "完成", 140f),
    ;

    /** 渐变色相对：起始色相 → +28° 相邻色相（全表统一，液态不撞色）。 */
    val endHue: Float get() = startHue + YzGlassIconPalette.GRADIENT_SPAN
}

/** 图标块尺寸令牌（dp）：调用方按场景选档，不再手写新尺寸。 */
object YzIconTileSize {
    /** 紧凑：播放行动行、底栏选中、行内小键。 */
    val compact = 28.dp
    /** 标准：首页功能行八键。 */
    val standard = 32.dp
    /** 行座：设置入口行、插件行。 */
    val rowSeat = 34.dp
    /** 大：宫格快捷入口。 */
    val large = 44.dp
    /** 主视觉：空态/详情头图旁功能座。 */
    val hero = 52.dp
    /** 白色图形占块宽比例，全档统一。 */
    const val GLYPH_RATIO = .52f
}

object YzGlassIconPalette {
    /** 渐变色相跨度：相邻色相，起点到终点恒 +28°。 */
    const val GRADIENT_SPAN = 28f

    /** 色相对（起始色相, 结束色相）。 */
    data class HuePair(val startHue: Float, val endHue: Float)

    // 别名表：入口 key / 字形名 / 中文标题 → 功能种类。旧调用方传
    // seed=标题 或 glyph 名时靠它归位到固定配色，不再哈希凑色。
    private val ALIASES: Map<String, YzIconKind> = buildMap {
        for (kind in YzIconKind.entries) {
            put(kind.name.lowercase(), kind)
            put(kind.label.lowercase(), kind)
            // 字形名只在未被更具体的种类占用时登记（timer 先给历史，
            // 定时靠中文别名；download 先给更新，下载靠中文别名）。
            if (kind.glyph !in this) put(kind.glyph, kind)
        }
        putAll(mapOf(
            "搜索" to YzIconKind.SEARCH, "search" to YzIconKind.SEARCH,
            "筛选" to YzIconKind.FILTER, "funnel" to YzIconKind.FILTER,
            "filter" to YzIconKind.FILTER,
            "历史" to YzIconKind.HISTORY, "观看历史" to YzIconKind.HISTORY,
            "history" to YzIconKind.HISTORY,
            "收藏" to YzIconKind.FAVORITES, "heart" to YzIconKind.FAVORITES,
            "favorite" to YzIconKind.FAVORITES,
            "刷新" to YzIconKind.REFRESH, "refresh" to YzIconKind.REFRESH,
            "接口" to YzIconKind.INTERFACE, "配置管理" to YzIconKind.INTERFACE,
            "interfaces" to YzIconKind.INTERFACE, "grid" to YzIconKind.CATEGORY,
            "推送" to YzIconKind.PUSH, "push" to YzIconKind.PUSH,
            "书阁" to YzIconKind.PY_SHELF, "py书架" to YzIconKind.PY_SHELF, "py 书架" to YzIconKind.PY_SHELF,
        "py-shelf" to YzIconKind.PY_SHELF,
            "bookshelf" to YzIconKind.PY_SHELF, "书架" to YzIconKind.PY_SHELF,
            "py-shelf" to YzIconKind.PY_SHELF,
            "主页" to YzIconKind.HOME, "home" to YzIconKind.HOME,
            "设置" to YzIconKind.SETTINGS, "settings" to YzIconKind.SETTINGS,
            "插件" to YzIconKind.PLUGIN, "插件仓库" to YzIconKind.PLUGIN,
            "插件中心" to YzIconKind.PLUGIN, "plug" to YzIconKind.PLUGIN,
            "阅读" to YzIconKind.BOOK, "book" to YzIconKind.BOOK,
            "直播" to YzIconKind.LIVE, "live" to YzIconKind.LIVE,
            "音乐" to YzIconKind.MUSIC, "headphones" to YzIconKind.MUSIC,
            "短剧" to YzIconKind.DRAMA, "导入源" to YzIconKind.DRAMA,
            "发现" to YzIconKind.COMPASS, "compass" to YzIconKind.COMPASS,
            "追剧" to YzIconKind.BOOKMARK, "bookmark" to YzIconKind.BOOKMARK,
            "书源" to YzIconKind.SOURCE, "source" to YzIconKind.SOURCE,
            "python" to YzIconKind.PY_SOURCE, "py" to YzIconKind.PY_SOURCE,
            "python 站源" to YzIconKind.PY_SOURCE, "py站源" to YzIconKind.PY_SOURCE,
            "javascript" to YzIconKind.JS_SOURCE, "js" to YzIconKind.JS_SOURCE,
            "drpy" to YzIconKind.JS_SOURCE,
            "http" to YzIconKind.HTTP_SOURCE, "http 接口" to YzIconKind.HTTP_SOURCE,
            "http 站源" to YzIconKind.HTTP_SOURCE, "globe" to YzIconKind.HTTP_SOURCE,
            "链接" to YzIconKind.LINK, "link" to YzIconKind.LINK,
            "脚本" to YzIconKind.CODE, "code" to YzIconKind.CODE,
            "主题" to YzIconKind.THEME, "主题个性化" to YzIconKind.THEME,
            "palette" to YzIconKind.THEME, "外观" to YzIconKind.THEME,
            "播放内核" to YzIconKind.PLAYBACK, "播放源" to YzIconKind.PLAYBACK, "equalizer" to YzIconKind.PLAYBACK,
            "tmdb" to YzIconKind.TMDB, "tmdb 增强" to YzIconKind.TMDB,
            "弹幕" to YzIconKind.DANMAKU, "danmaku" to YzIconKind.DANMAKU,
            "danmaku-off" to YzIconKind.DANMAKU,
            "徽章" to YzIconKind.BADGE, "label" to YzIconKind.BADGE,
            "分类" to YzIconKind.CATEGORY,
            "缓存" to YzIconKind.CACHE, "storage" to YzIconKind.CACHE,
            "无痕模式" to YzIconKind.INCOGNITO, "eye-off" to YzIconKind.INCOGNITO,
            "备份与恢复" to YzIconKind.BACKUP, "备份" to YzIconKind.BACKUP,
            "应用更新" to YzIconKind.UPDATE, "更新" to YzIconKind.UPDATE,
            "调试日志" to YzIconKind.LOGS, "日志" to YzIconKind.LOGS,
            "logs" to YzIconKind.LOGS,
            "选集" to YzIconKind.EPISODES, "list" to YzIconKind.EPISODES,
            "倍速" to YzIconKind.SPEED, "speed" to YzIconKind.SPEED,
            "定时" to YzIconKind.TIMER, "定时关闭" to YzIconKind.TIMER,
            "更多" to YzIconKind.MORE, "more" to YzIconKind.MORE,
            "全屏" to YzIconKind.FULLSCREEN, "fullscreen" to YzIconKind.FULLSCREEN,
            "fullscreen-exit" to YzIconKind.FULLSCREEN,
            "内核" to YzIconKind.KERNEL, "kernel" to YzIconKind.KERNEL,
            "播放数据" to YzIconKind.INFO, "info" to YzIconKind.INFO,
            "画面比例" to YzIconKind.RATIO, "crop" to YzIconKind.RATIO,
            "锁定" to YzIconKind.LOCK, "lock" to YzIconKind.LOCK,
            "unlock" to YzIconKind.LOCK,
            "字幕" to YzIconKind.SUBTITLE, "subtitle" to YzIconKind.SUBTITLE,
            "跳过片头片尾" to YzIconKind.SKIP, "fast" to YzIconKind.SKIP,
            "播放顺序" to YzIconKind.ORDER, "repeat" to YzIconKind.ORDER,
            "视频轨选择" to YzIconKind.HD, "hd" to YzIconKind.HD,
            "画中画" to YzIconKind.PIP, "corner" to YzIconKind.PIP,
            "长按加速" to YzIconKind.SPEED, "touch" to YzIconKind.SPEED,
            "重载视频" to YzIconKind.REFRESH, "播放信息" to YzIconKind.INFO,
            "视频书签" to YzIconKind.BOOKMARK, "音轨选择" to YzIconKind.SPEAKER,
            "解码与缓冲" to YzIconKind.KERNEL, "字幕样式" to YzIconKind.FONT,
            "font" to YzIconKind.FONT, "重新加载弹幕" to YzIconKind.DANMAKU,
            "声音" to YzIconKind.SPEAKER, "speaker" to YzIconKind.SPEAKER,
            "下载" to YzIconKind.DOWNLOAD,
            "上传" to YzIconKind.UPLOAD, "upload" to YzIconKind.UPLOAD,
            "删除" to YzIconKind.DELETE, "delete" to YzIconKind.DELETE,
            "分享" to YzIconKind.SHARE, "share" to YzIconKind.SHARE,
            "网盘" to YzIconKind.CLOUD, "cloud-sync" to YzIconKind.CLOUD,
            "cloud-off" to YzIconKind.CLOUD,
            "安全" to YzIconKind.SHIELD, "shield" to YzIconKind.SHIELD,
            "我的" to YzIconKind.USER, "user" to YzIconKind.USER,
            "日历" to YzIconKind.CALENDAR, "calendar" to YzIconKind.CALENDAR,
            "榜单" to YzIconKind.CHART, "chart" to YzIconKind.CHART,
            "文件夹" to YzIconKind.FOLDER, "folder" to YzIconKind.FOLDER,
            "图片" to YzIconKind.IMAGE, "image" to YzIconKind.IMAGE,
            "字号" to YzIconKind.FONT, "font-size" to YzIconKind.FONT,
            "日夜" to YzIconKind.CONTRAST, "contrast" to YzIconKind.CONTRAST,
            "网络" to YzIconKind.GLOBE, "globe" to YzIconKind.GLOBE,
            "复制" to YzIconKind.COPY, "copy" to YzIconKind.COPY,
            "发送" to YzIconKind.SEND, "send" to YzIconKind.SEND,
            "语音" to YzIconKind.MIC, "mic" to YzIconKind.MIC,
            "完成" to YzIconKind.CHECK, "check-circle" to YzIconKind.CHECK,
            "play" to YzIconKind.PLAYBACK, "play-circle" to YzIconKind.PLAYBACK,
            "layers" to YzIconKind.DANMAKU, "download" to YzIconKind.UPDATE,
            "timer" to YzIconKind.HISTORY, "film" to YzIconKind.DRAMA,
        ))
    }

    // 标题含关键词时的归位顺序：长词/具体词在前，避免「播放内核」被
    // 「播放」抢、「主题个性化」被「个性」抢。只对中文标题生效。
    private val KEYWORDS: List<Pair<String, YzIconKind>> = listOf(
        "书阁" to YzIconKind.PY_SHELF, "py书架" to YzIconKind.PY_SHELF, "py 书架" to YzIconKind.PY_SHELF,
        "py-shelf" to YzIconKind.PY_SHELF,
        "配置管理" to YzIconKind.INTERFACE, "插件" to YzIconKind.PLUGIN,
        "主题" to YzIconKind.THEME, "外观" to YzIconKind.THEME,
        "播放内核" to YzIconKind.PLAYBACK, "播放源" to YzIconKind.PLAYBACK, "播放数据" to YzIconKind.INFO,
        "弹幕" to YzIconKind.DANMAKU, "徽章" to YzIconKind.BADGE,
        "分类" to YzIconKind.CATEGORY, "缓存" to YzIconKind.CACHE,
        "无痕" to YzIconKind.INCOGNITO, "备份" to YzIconKind.BACKUP,
        "更新" to YzIconKind.UPDATE, "日志" to YzIconKind.LOGS,
        "搜索" to YzIconKind.SEARCH, "筛选" to YzIconKind.FILTER,
        "收藏" to YzIconKind.FAVORITES, "历史" to YzIconKind.HISTORY,
        "刷新" to YzIconKind.REFRESH, "接口" to YzIconKind.INTERFACE,
        "推送" to YzIconKind.PUSH, "书架" to YzIconKind.PY_SHELF,
        "书源" to YzIconKind.SOURCE, "选集" to YzIconKind.EPISODES,
        "倍速" to YzIconKind.SPEED, "定时" to YzIconKind.TIMER,
        "全屏" to YzIconKind.FULLSCREEN, "内核" to YzIconKind.KERNEL,
        "比例" to YzIconKind.RATIO, "字幕" to YzIconKind.SUBTITLE,
        "下载" to YzIconKind.DOWNLOAD, "上传" to YzIconKind.UPLOAD,
        "删除" to YzIconKind.DELETE, "分享" to YzIconKind.SHARE,
        "网盘" to YzIconKind.CLOUD, "直播" to YzIconKind.LIVE,
        "音乐" to YzIconKind.MUSIC, "短剧" to YzIconKind.DRAMA,
        "阅读" to YzIconKind.BOOK, "发现" to YzIconKind.COMPASS,
        "设置" to YzIconKind.SETTINGS, "主页" to YzIconKind.HOME,
    )

    /** seed/glyph/标题 → 功能种类；认不出返回 null（走哈希兜底色）。 */
    fun kindOf(raw: String?): YzIconKind? {
        val normalized = raw?.trim()?.lowercase().orEmpty()
        if (normalized.isEmpty()) return null
        ALIASES[normalized]?.let { return it }
        // filled 变体与本体同色（底栏选中实心字形不换色）。
        if (normalized.endsWith("-filled")) {
            ALIASES[normalized.removeSuffix("-filled")]?.let { return it }
        }
        return KEYWORDS.firstOrNull { (word, _) -> word in normalized }?.second
    }

    // 哈希兜底色相带：避开纯红警告感与灰色，覆盖蓝/青/绿/橙/粉/紫。
    private val HUES = floatArrayOf(
        212f, 188f, 158f, 96f, 38f, 16f, 338f, 288f, 258f, 232f,
    )

    /**
     * seed → 色相对：先按语义表归位（每功能固定配色），认不出才
     * FNV-1a 确定性哈希（同入口永远同色、跨进程稳定）。空 seed
     * 落搜索蓝（主功能色）。
     */
    fun huePair(seed: String): HuePair {
        kindOf(seed)?.let { return HuePair(it.startHue, it.endHue) }
        val normalized = seed.trim().lowercase()
        if (normalized.isEmpty()) {
            val start = YzIconKind.SEARCH.startHue
            return HuePair(start, start + GRADIENT_SPAN)
        }
        var hash = 0x811c9dc5.toInt()
        for (ch in normalized) {
            hash = hash xor ch.code
            hash *= 0x01000193
        }
        val start = HUES[(hash and Int.MAX_VALUE) % HUES.size]
        return HuePair(start, start + GRADIENT_SPAN)
    }
}

/**
 * 彩色渐变圆角图标块 + 白色图形。kind 优先（固定配色+默认字形），
 * 旧调用传 glyph+seed 时按别名表归位；两者都给时 glyph 决定图形、
 * kind/seed 决定配色。active=选中/开启态，enabled=false 降饱和。
 */
@Composable
fun YzGlassIconTile(
    glyph: String? = null,
    seed: String = "",
    modifier: Modifier = Modifier,
    size: Dp = YzIconTileSize.rowSeat,
    active: Boolean = false,
    enabled: Boolean = true,
    kind: YzIconKind? = null,
    contentDescription: String? = null,
) {
    val dark = LocalThemeDark.current
    val resolvedKind = kind ?: remember(seed, glyph) {
        YzGlassIconPalette.kindOf(seed) ?: YzGlassIconPalette.kindOf(glyph)
    }
    val pair = remember(seed, resolvedKind) {
        if (resolvedKind != null) {
            YzGlassIconPalette.HuePair(resolvedKind.startHue, resolvedKind.endHue)
        } else {
            YzGlassIconPalette.huePair(seed.ifBlank { glyph.orEmpty() })
        }
    }
    val shape = RoundedCornerShape(size * 0.30f)
    val baseSaturation = resolvedKind?.saturation ?: .78f
    val baseLightness = resolvedKind?.lightness ?: .55f
    val saturation = when {
        !enabled -> baseSaturation * .35f
        active -> (baseSaturation + .08f).coerceAtMost(.92f)
        dark -> baseSaturation * .94f
        // 浅色主题（奶油纸页等）饱和略提、明度压一档：旧版亮顶
        // 渐变到 .68 明度，白图形在黄绿/青块上发白看不清。
        else -> (baseSaturation + .04f).coerceAtMost(.92f)
    }
    val lightness = when {
        !enabled -> if (dark) .38f else .62f
        dark -> baseLightness - .03f
        else -> baseLightness - .07f
    }
    val start = Color.hsl(pair.startHue % 360f, saturation, lightness)
    val end = Color.hsl(pair.endHue % 360f, saturation, (lightness - .09f).coerceAtLeast(.05f))
    Box(
        modifier
            .size(size)
            .then(
                if (active && enabled) Modifier.shadow(
                    10.dp, shape, clip = false,
                    ambientColor = start.copy(alpha = .50f),
                    spotColor = start.copy(alpha = .50f),
                ) else Modifier,
            )
            .clip(shape)
            .background(
                // 三停点斜向液态渐变：亮顶→本体→深底，全 App 图标同口径。
                Brush.linearGradient(
                    listOf(
                        Color.hsl((pair.startHue - 14f + 360f) % 360f, saturation,
                            (lightness + .13f).coerceAtMost(.78f))
                            .copy(alpha = if (active) .98f else .92f),
                        start.copy(alpha = if (active) .98f else .90f),
                        end.copy(alpha = if (active) .96f else .86f),
                    ),
                ),
            )
            .border(
                if (active) 1.5.dp else 1.dp,
                Brush.linearGradient(
                    listOf(
                        Color.White.copy(
                            alpha = if (active) .90f else if (dark) .50f else .70f),
                        Color.White.copy(alpha = .12f),
                        start.copy(alpha = .35f),
                    ),
                ),
                shape,
            )
            .alpha(if (enabled) 1f else .75f),
        contentAlignment = Alignment.Center,
    ) {
        // 左上液态高光：椭圆白光晕压在底色上、图形之下。
        Box(
            Modifier
                .fillMaxSize()
                .offset(x = (-size * 0.22f), y = (-size * 0.30f))
                .clip(RoundedCornerShape(percent = 50))
                .background(
                    Brush.radialGradient(
                        listOf(Color.White.copy(alpha = .36f), Color.Transparent),
                    ),
                ),
        )
        // 底缘同色微光：液态玻璃下沿反光，与左上高光成对。
        Box(
            Modifier
                .fillMaxSize()
                .offset(x = size * 0.18f, y = size * 0.34f)
                .clip(RoundedCornerShape(percent = 50))
                .background(
                    Brush.radialGradient(
                        listOf(end.copy(alpha = .45f), Color.Transparent),
                    ),
                ),
        )
        val resolvedGlyph = glyph ?: resolvedKind?.glyph
        if (resolvedGlyph != null) {
            SvgIcon(
                resolvedGlyph, contentDescription,
                Modifier.size(size * YzIconTileSize.GLYPH_RATIO),
                tint = Color.White.copy(alpha = if (enabled) 1f else .80f),
            )
        }
    }
}

/**
 * 站源/接口图标座：彩色液态玻璃块 + 类型角标（PY/JS/HTTP/链接/文件），
 * 选中满饱和同色光晕 + 右上对勾小徽标。自定义站源、配置管理接口、
 * 书源/音源/直播源列表共用，类型一眼分清（哥哥 2026-12-26）。
 */
@Composable
fun YzSourceIconTile(
    kind: YzIconKind,
    badge: String? = null,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    active: Boolean = false,
    enabled: Boolean = true,
) {
    Box(modifier.size(size)) {
        YzGlassIconTile(kind = kind, size = size, active = active, enabled = enabled)
        if (!badge.isNullOrBlank()) {
            Box(
                Modifier.align(Alignment.BottomEnd)
                    .offset(x = 3.dp, y = 3.dp)
                    .clip(RoundedCornerShape(percent = 50))
                    .background(Color.Black.copy(alpha = .55f))
                    .border(1.dp, Color.White.copy(alpha = .55f),
                        RoundedCornerShape(percent = 50))
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            ) {
                Text(badge, fontSize = 7.5.sp, lineHeight = 9.sp,
                    fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1)
            }
        }
        if (active) {
            Box(
                Modifier.align(Alignment.TopEnd)
                    .offset(x = 4.dp, y = (-4).dp)
                    .size(16.dp)
                    .clip(RoundedCornerShape(percent = 50))
                    .background(MaterialTheme.colorScheme.primary)
                    .border(1.5.dp, Color.White.copy(alpha = .85f),
                        RoundedCornerShape(percent = 50)),
                contentAlignment = Alignment.Center,
            ) {
                SvgIcon("check", "当前使用", Modifier.size(10.dp),
                    tint = MaterialTheme.colorScheme.onPrimary)
            }
        }
    }
}

/**
 * 带标签功能键（图标块上、文字下）：首页功能行与宫格入口共用。
 * 标签完整显示（单行省略只兜极端长名）、选中态图标块 active +
 * 标签主色加粗 + 语义 selected，三重信号不靠单一颜色。
 * 触控槽由调用方 modifier 定宽，本组件保证高 ≥52dp。
 */
@Composable
fun YzFunctionKey(
    kind: YzIconKind,
    label: String,
    modifier: Modifier = Modifier,
    a11y: String = label,
    glyph: String? = null,
    selected: Boolean = false,
    enabled: Boolean = true,
    tileSize: Dp = YzIconTileSize.standard,
    onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    val labelInk = when {
        !enabled -> c.onSurfaceVariant.copy(alpha = .38f)
        selected -> c.primary
        // 标签走主文字色：次级色压玻璃/壁纸/轮播底时发淡（浅色主题尤甚）。
        else -> c.onSurface
    }
    Column(
        modifier.heightIn(min = 52.dp)
            .clip(RoundedCornerShape(12.dp))
            .then(if (enabled) Modifier.yzPressScale(source, .92f) else Modifier)
            .clickable(
                interactionSource = source, indication = null,
                role = Role.Button, enabled = enabled, onClick = onClick,
            )
            .semantics {
                this.selected = selected
                contentDescription = a11y
            }
            .padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Top,
    ) {
        YzGlassIconTile(
            glyph = glyph, kind = kind, size = tileSize,
            active = selected, enabled = enabled,
        )
        Spacer(Modifier.height(3.dp))
        Text(
            label, fontSize = 11.sp, lineHeight = 13.sp, color = labelInk,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
        )
    }
}

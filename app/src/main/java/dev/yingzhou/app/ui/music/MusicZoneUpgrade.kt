package dev.yingzhou.app.ui.music
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

/**
 * 音乐区逐页升级规则（2026-12-25）：今日主打/歌单/榜单/歌曲行/播放控制
 * 分布的纯逻辑，与一种主题令牌同值（页边16/卡距9、圆角12–14 对称、
 * 图标20线性）。只排布真实歌曲/歌单字段，不编播放量/音质/时长。
 */
internal object MusicZoneUpgrade {
    const val ICON_DP = 20
    const val CARD_RADIUS_DP = 14
    const val COVER_RADIUS_DP = 12
    const val CONTROL_RADIUS_DP = 12

    /**
     * 今日主打卡高：随屏宽收放，窄机不再占近半屏（旧固定368dp），
     * 宽屏封顶332dp，个人三入口仍并入卡底。
     */
    fun heroHeightDp(widthDp: Int): Int = when {
        widthDp <= 0 -> 300
        widthDp < 380 -> 288
        widthDp < 600 -> 316
        else -> 332
    }

    /** 发现页区块顺序：主打→歌单→榜单→推荐→最近，空区块由调用方跳过。 */
    fun discoverSections(hasSheets: Boolean, hasCharts: Boolean,
        hasRecommend: Boolean, hasHistory: Boolean): List<String> = buildList {
        add("hero")
        if (hasSheets) add("sheets")
        if (hasCharts) add("charts")
        if (hasRecommend) add("recommend")
        if (hasHistory) add("history")
    }

    /** 歌曲行元信息：歌手→专辑→来源→音质，去重去空；时长单独右置不混入。 */
    fun songRowMeta(artist: String, album: String, source: String,
        metaText: String, qualityLabel: String): String =
        listOf(artist, album, source, metaText, qualityLabel)
            .map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(" · ")

    /** 榜单名次层级：前三强调、其余弱化；名次文案两位补零。 */
    fun rankLabel(rank: Int): String = rank.coerceAtLeast(1).toString().padStart(2, '0')
    fun rankEmphasized(rank: Int): Boolean = rank in 1..3

    /** 歌单卡元信息：来源+真实首数；首数未知不显示。 */
    fun playlistMeta(source: String, songCount: Int): String =
        listOf(source.trim(), if (songCount > 0) "$songCount 首" else "")
            .filter { it.isNotEmpty() }.distinct().joinToString(" · ")

    /** 迷你条控制分布：上一首/播放暂停（主）/下一首，点条身进详情。 */
    fun miniBarControls(): List<String> = listOf("previous", "play-pause", "next")

    /** 歌曲行右侧动作：时长→更多→收藏（收藏最靠拇指缘）。 */
    fun songRowActions(hasDuration: Boolean): List<String> = buildList {
        if (hasDuration) add("duration")
        add("more"); add("favorite")
    }

    /** 彩色图标块配色（每功能自己配色，语义准确）：渐变起止 ARGB。 */
    fun iconPalette(icon: String): Pair<Long, Long> = when (icon) {
        "search" -> 0xFF3B82F6L to 0xFF2563EBL
        "favorite", "favorite-filled", "heart", "heart-filled" -> 0xFFF43F5EL to 0xFFE11D48L
        "history" -> 0xFF8B5CF6L to 0xFF7C3AEDL
        "settings" -> 0xFF64748BL to 0xFF475569L
        "play", "play-circle" -> 0xFFF2C572L to 0xFFE59B4AL
        "pause" -> 0xFFF59E0BL to 0xFFD97706L
        "calendar" -> 0xFF14B8A6L to 0xFF0D9488L
        "refresh" -> 0xFF06B6D4L to 0xFF0891B2L
        "add" -> 0xFF22C55EL to 0xFF16A34AL
        "more" -> 0xFF94A3B8L to 0xFF64748BL
        "down", "download" -> 0xFF0EA5E9L to 0xFF0284C7L
        "switch", "undo" -> 0xFFF97316L to 0xFFEA580CL
        "book", "library" -> 0xFFF59E0BL to 0xFFB45309L
        "music-note", "headphones" -> 0xFFA855F7L to 0xFF9333EAL
        "live" -> 0xFFEF4444L to 0xFFDC2626L
        "folder" -> 0xFFEAB308L to 0xFFCA8A04L
        "filter" -> 0xFF6366F1L to 0xFF4F46E5L
        "chart" -> 0xFF10B981L to 0xFF059669L
        "list", "grid" -> 0xFF38BDF8L to 0xFF0284C7L
        "moon" -> 0xFF334155L to 0xFF1E293BL
        "sun" -> 0xFFFACC15L to 0xFFF59E0BL
        "palette" -> 0xFFEC4899L to 0xFFDB2777L
        "font" -> 0xFF78716CL to 0xFF57534EL
        "previous", "next" -> 0xFF818CF8L to 0xFF6366F1L
        "equalizer" -> 0xFF34D399L to 0xFF10B981L
        "film" -> 0xFFFB7185L to 0xFFE11D48L
        "compass" -> 0xFF2DD4BFL to 0xFF0D9488L
        "check", "check-circle" -> 0xFF4ADE80L to 0xFF22C55EL
        "close", "delete" -> 0xFFF87171L to 0xFFEF4444L
        "arrow" -> 0xFF7DD3FCL to 0xFF38BDF8L
        "sort" -> 0xFFA78BFAL to 0xFF8B5CF6L
        "cloud-sync" -> 0xFF60A5FAL to 0xFF3B82F6L
        "link" -> 0xFF22D3EEL to 0xFF06B6D4L
        "edit" -> 0xFFFBBF24L to 0xFFF59E0BL
        "bookmark" -> 0xFFFB923CL to 0xFFF97316L
        "danmaku" -> 0xFF38BDF8L to 0xFF818CF8L
        "touch" -> 0xFF2DD4BFL to 0xFF14B8A6L
        "user" -> 0xFF93C5FDL to 0xFF60A5FAL
        "storage" -> 0xFF94A3B8L to 0xFF475569L
        "contrast" -> 0xFFE2E8F0L to 0xFF94A3B8L
        "number" -> 0xFFA3E635L to 0xFF65A30DL
        "unfold" -> 0xFFF472B6L to 0xFFEC4899L
        "expand", "collapse" -> 0xFFCBD5E1L to 0xFF94A3B8L
        "drag" -> 0xFFA8A29EL to 0xFF78716CL
        "eye", "eye-off" -> 0xFF67E8F9L to 0xFF22D3EEL
        "code" -> 0xFF4ADE80L to 0xFF16A34AL
        "copy", "push" -> 0xFF93C5FDL to 0xFF3B82F6L
        "alert" -> 0xFFFBBF24L to 0xFFEF4444L
        "fullscreen-exit" -> 0xFFCBD5E1L to 0xFF64748BL
        "source" -> 0xFFF2C572L to 0xFFB45309L
        else -> 0xFF94A3B8L to 0xFF64748BL
    }

    /** 滑动动效统一口径：入场错峰30ms封顶8项、横滑吸附、关动效全停。 */
    const val STAGGER_STEP_MS = 30
    const val STAGGER_MAX_ITEMS = 8
    const val ENTER_MS = 250
    fun staggerDelayMs(index: Int, reducedMotion: Boolean): Int =
        if (reducedMotion) 0 else index.coerceIn(0, STAGGER_MAX_ITEMS) * STAGGER_STEP_MS
    fun motionEnabled(reducedMotion: Boolean): Boolean = !reducedMotion
}

/**
 * 彩色渐变圆角图标块+白色图形（哥哥2026-12-25）：每功能自己配色，
 * 不是单纯线性SVG；触控座由调用方给≥48dp，本块36dp/圆角12。
 */
@androidx.compose.runtime.Composable
internal fun MusicIconTile(icon: String, description: String? = null,
    sizeDp: Int = 36, modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier) {
    val (start, end) = MusicZoneUpgrade.iconPalette(icon)
    androidx.compose.foundation.layout.Box(
        modifier.size(sizeDp.dp)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
            .background(androidx.compose.ui.graphics.Brush.linearGradient(
                listOf(androidx.compose.ui.graphics.Color(start),
                    androidx.compose.ui.graphics.Color(end))))
            .border(1.dp, androidx.compose.ui.graphics.Color.White.copy(alpha = .28f),
                androidx.compose.foundation.shape.RoundedCornerShape(12.dp)),
        contentAlignment = androidx.compose.ui.Alignment.Center) {
        // 顶部高光：液态玻璃感，不靠阴影堆层级。
        androidx.compose.foundation.layout.Box(
            androidx.compose.ui.Modifier.matchParentSize()
                .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(
                    androidx.compose.ui.graphics.Color.White.copy(alpha = .22f),
                    androidx.compose.ui.graphics.Color.Transparent))))
        androidx.compose.material3.Icon(dev.yingzhou.app.ui.appGlyph(icon), description,
            androidx.compose.ui.Modifier.size(20.dp),
            tint = androidx.compose.ui.graphics.Color.White)
    }
}

/** 入场错峰：淡入+上移8dp，系统关动效（rememberYzReducedMotion）直接落位。 */
@androidx.compose.runtime.Composable
internal fun androidx.compose.ui.Modifier.musicEnterStagger(index: Int): androidx.compose.ui.Modifier {
    val reduced = dev.yingzhou.app.ui.rememberYzReducedMotion()
    if (reduced) return this
    val progress = androidx.compose.runtime.remember(index) {
        androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(index) {
        kotlinx.coroutines.delay(MusicZoneUpgrade.staggerDelayMs(index, false).toLong())
        progress.animateTo(1f, dev.yingzhou.app.ui.YzMotion.enter(MusicZoneUpgrade.ENTER_MS))
    }
    return this.graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * 8.dp.toPx()
    }
}

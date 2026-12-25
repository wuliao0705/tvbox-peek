package dev.yingzhou.app.ui.live
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

/**
 * 直播区逐页升级规则（2026-12-25）：分类/频道卡/当前播放/线路分布的纯逻辑，
 * 与一种主题令牌同值（页边16/卡距9、圆角12–14 对称、图标20线性）。
 * 只排布真实 EPG/线路数，不编频道号/节目/清晰度。
 */
internal object LiveZoneUpgrade {
    const val ICON_DP = 20
    const val CARD_RADIUS_DP = 14
    const val CHIP_RADIUS_DP = 12
    const val LOGO_RADIUS_DP = 12

    /** 分类片文案：名称+真实计数；计数为0不显示假数字。 */
    fun categoryLabel(name: String, count: Int): String =
        if (count > 0) "$name $count" else name

    /** 线路动作：多线路才出现并带真实条数，单线路不摆无用键。 */
    fun lineActionLabel(lines: Int): String? =
        if (lines > 1) "$lines 线路" else null

    /**
     * 频道卡区块顺序：台标行（台名/元信息/收藏）→当前/下一节目→底行动作。
     * 无 EPG 时节目区收起为一行提示，不留大片空白。
     */
    fun channelCardSections(hasProgramme: Boolean, lines: Int, removable: Boolean): List<String> =
        buildList {
            add("head")
            add(if (hasProgramme) "now-next" else "no-epg")
            add("actions")
            if (lines > 1) add("lines")
            if (removable) add("remove")
        }

    /** 频道卡底行动作分布：移除弱化最左，节目单/线路靠右拇指区。 */
    fun channelCardActions(lines: Int, removable: Boolean): List<String> = buildList {
        if (removable) add("remove")
        add("programme")
        if (lines > 1) add("lines")
    }

    /** 正在播横幅动作顺序：主播放→节目单→切回上一个；无数据的动作不出现。 */
    fun bannerActions(hasPlay: Boolean, hasProgramme: Boolean, hasSwitchBack: Boolean): List<String> =
        buildList {
            if (hasPlay) add("play")
            if (hasProgramme) add("programme")
            if (hasSwitchBack) add("switch-back")
        }

    /** 节目进度比例：起止未知或未开始返回 null，不画假进度。 */
    fun programmeProgress(nowMillis: Long, startMillis: Long, stopMillis: Long): Float? =
        if (stopMillis <= startMillis || nowMillis < startMillis) null
        else ((nowMillis - startMillis).toFloat() / (stopMillis - startMillis)).coerceIn(0f, 1f)

    /** 当前/下一节目文案层级：当前行加时刻，下一行弱化；无节目如实提示。 */
    fun nowNextLines(nowTitle: String?, nextTitle: String?): List<String> = when {
        nowTitle.isNullOrBlank() && nextTitle.isNullOrBlank() -> listOf("暂无节目信息")
        nowTitle.isNullOrBlank() -> listOf("下一档 $nextTitle")
        nextTitle.isNullOrBlank() -> listOf(nowTitle)
        else -> listOf(nowTitle, "下一档 $nextTitle")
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
internal fun LiveIconTile(icon: String, description: String? = null,
    sizeDp: Int = 36, modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier) {
    val (start, end) = LiveZoneUpgrade.iconPalette(icon)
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
internal fun androidx.compose.ui.Modifier.liveEnterStagger(index: Int): androidx.compose.ui.Modifier {
    val reduced = dev.yingzhou.app.ui.rememberYzReducedMotion()
    if (reduced) return this
    val progress = androidx.compose.runtime.remember(index) {
        androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(index) {
        kotlinx.coroutines.delay(LiveZoneUpgrade.staggerDelayMs(index, false).toLong())
        progress.animateTo(1f, dev.yingzhou.app.ui.YzMotion.enter(LiveZoneUpgrade.ENTER_MS))
    }
    return this.graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * 8.dp.toPx()
    }
}

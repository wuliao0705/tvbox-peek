package dev.yingzhou.app.ui.reader
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

/**
 * 阅读区逐页升级规则（2026-12-25）：布局/卡片/文字/功能分布的纯逻辑，
 * 与一种主题令牌同值（底070B12/面101826/暖金F2C572、页边16/卡距9、
 * 圆角12–14、图标20线性同规格）。只排布真实字段，不编进度/评分/更新。
 */
internal object ReaderZoneUpgrade {
    const val ICON_DP = 20
    const val COVER_RADIUS_DP = 12
    const val CARD_RADIUS_DP = 14
    const val CONTROL_RADIUS_DP = 12

    /** 书架状态徽章：有更新/置顶从书名前缀里拆出来做独立徽章，书名保持干净可扫读。 */
    fun shelfBadges(hasUpdate: Boolean, pinned: Boolean): List<String> = buildList {
        if (hasUpdate) add("有更新")
        if (pinned) add("置顶")
    }

    /** 阅读进度：已知总章数才算比例；未知返回 null（不编百分比）。 */
    fun readingProgress(chapterIndex: Int, knownChapters: Int): Float? =
        if (knownChapters <= 0) null
        else ((chapterIndex + 1).toFloat() / knownChapters).coerceIn(0f, 1f)

    fun progressLabel(chapterIndex: Int, knownChapters: Int): String {
        val p = readingProgress(chapterIndex, knownChapters) ?: return ""
        return "已读 ${chapterIndex + 1} / $knownChapters 章 · ${(p * 100).toInt()}%"
    }

    /** 继续阅读卡是否显示进度条：有真实总章数才显示。 */
    fun continueShowsProgress(knownChapters: Int): Boolean = knownChapters > 0

    /**
     * 发现双列卡封面角标：已在书架与多源数压封面角，不再占标题下方整行，
     * 双列卡高对齐；两者都有时在架优先左上、多源右下（由调用方分置）。
     */
    fun discoveryCoverBadges(onShelf: Boolean, sourceCountLabel: String): Pair<String, String> =
        (if (onShelf) "已在书架" else "") to sourceCountLabel.trim()

    /** 发现卡元信息一行：作者在前、事实在后、去重去空，源没给的不占位。 */
    fun discoveryMeta(author: String, fact: String, latest: String, updateTime: String): String =
        listOf(author, fact, latest.takeIf { it.isNotBlank() }?.let { "更新 · $it" } ?: updateTime)
            .map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(" · ")

    /**
     * 书源行第二行元信息顺序：类型→分组→主机→登录→权重→响应→发现状态。
     * 状态徽章与此行同排，书名独占第一行不再被状态挤压。
     */
    fun sourceRowMeta(type: String, group: String, host: String?, hasLogin: Boolean,
        weight: Int?, respondTimeMs: Long?, exploreOff: Boolean, enabled: Boolean): String =
        buildList {
            add(type); add(group.ifBlank { "未分组" })
            host?.takeIf { it.isNotBlank() }?.let { add(it) }
            if (hasLogin) add("需登录")
            weight?.takeIf { it != 0 }?.let { add("权重$it") }
            respondTimeMs?.let { add("${it}ms") }
            if (exploreOff) add("发现已关")
            if (!enabled) add("已停用")
        }.filter { it.isNotBlank() }.distinct().joinToString(" · ")

    /** 书源行右侧动作：只留开关+更多（编辑已在更多菜单内，不再三键挤行）。 */
    fun sourceRowActions(selecting: Boolean, sorting: Boolean): List<String> = when {
        sorting -> listOf("drag")
        selecting -> listOf("check")
        else -> listOf("switch", "more")
    }

    /** 书籍详情底栏动作顺序与权重：加入书架次级、开始/继续阅读主行动（更宽）。 */
    fun detailActionWeights(stack: Boolean): Pair<Float, Float> =
        if (stack) 1f to 1f else 0.85f to 1.15f

    /** 正文底栏功能分组：上行阅读设置、下行导航与朗读（拇指高频在下）。 */
    fun inkToolRows(images: Boolean): List<List<String>> =
        if (images) listOf(listOf("目录", "跳页", "阅读方式", "收藏"))
        else listOf(
            listOf("搜索", "自动", "夜间", "主题"),
            listOf("目录", "朗读", "界面", "设置"),
        )

    /** 正文顶栏动作：返回/换线/刷新/缓存/更多，低频全进更多。 */
    fun inkTopActions(hasLines: Boolean): List<String> =
        if (hasLines) listOf("back", "switch", "refresh", "download", "more")
        else listOf("back", "refresh", "download", "more")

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
internal fun ReaderIconTile(icon: String, description: String? = null,
    sizeDp: Int = 36, modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier) {
    val (start, end) = ReaderZoneUpgrade.iconPalette(icon)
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
internal fun androidx.compose.ui.Modifier.readerEnterStagger(index: Int): androidx.compose.ui.Modifier {
    val reduced = dev.yingzhou.app.ui.rememberYzReducedMotion()
    if (reduced) return this
    val progress = androidx.compose.runtime.remember(index) {
        androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(index) {
        kotlinx.coroutines.delay(ReaderZoneUpgrade.staggerDelayMs(index, false).toLong())
        progress.animateTo(1f, dev.yingzhou.app.ui.YzMotion.enter(ReaderZoneUpgrade.ENTER_MS))
    }
    return this.graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * 8.dp.toPx()
    }
}

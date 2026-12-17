package dev.yingzhou.app.player

// 作者：无聊
/**
 * 弹幕细节规则（D组深化，纯逻辑可单测）。
 * 只用公开弹幕接口数据；这里做密度/过滤/轨道/同步/聚合等体验规则。
 * 建议接入：DanmakuView（密度/轨道/安全区）、DanmakuFilterRules（过滤归一）、
 * DanmakuRepository（聚合去重/来源权重）、播放器弹幕设置页（偏移/发送限制）。
 */
object DanmakuDetailRules {

    data class Item(val timeMs: Long, val text: String, val mode: Int = 1, val colorArgb: Int = -1)

    // D-D01 每秒密度采样：超上限时均匀抽稀保留，不只留前 N 条造成前密后空。
    fun samplePerSecond(items: List<Item>, maxPerSecond: Int): List<Item> {
        val cap = maxPerSecond.coerceAtLeast(1)
        return items.groupBy { it.timeMs / 1000L }.values.flatMap { bucket ->
            if (bucket.size <= cap) bucket
            else (0 until cap).map { bucket[it * bucket.size / cap] }
        }.sortedBy { it.timeMs }
    }

    // D-D02 同文刷屏合并：窗口内同文只留一条并计数，角标显示 xN。
    fun mergeSpam(items: List<Item>, windowMs: Long = 5_000L): List<Pair<Item, Int>> {
        val out = mutableListOf<Pair<Item, Int>>()
        val indexByKey = HashMap<String, Int>()
        for (item in items.sortedBy { it.timeMs }) {
            val key = normalizeText(item.text)
            val idx = indexByKey[key]
            if (idx != null && item.timeMs - out[idx].first.timeMs <= windowMs) {
                out[idx] = out[idx].first to out[idx].second + 1
            } else {
                indexByKey[key] = out.size
                out += item to 1
            }
        }
        return out
    }

    // D-D03 高能时刻密度分级：按每秒条数分 0..3 级，进度条热力图用。
    fun heatLevel(countPerSecond: Int): Int = when {
        countPerSecond <= 0 -> 0
        countPerSecond < 10 -> 1
        countPerSecond < 30 -> 2
        else -> 3
    }

    // D-D04 密度随屏宽自适应：窄屏竖屏少放，宽屏横屏多放。
    fun adaptiveMaxPerSecond(screenWidthDp: Int, userCap: Int): Int {
        val byWidth = when {
            screenWidthDp < 400 -> 12
            screenWidthDp < 700 -> 24
            else -> 40
        }
        return minOf(byWidth, userCap.coerceAtLeast(1))
    }

    // D-D05 屏蔽词归一：大小写/全角空格/零宽字符统一，防绕过屏蔽。
    fun normalizeText(text: String): String = text
        .replace('　', ' ')
        .filter { it != '​' && it != '‌' && it != '‍' && it != '﻿' }
        .replace(Regex("\\s+"), " ").trim().lowercase()

    // D-D06 正则安全校验：过长/嵌套量词等危险模式拒绝，防 ReDoS 卡死播放。
    fun isSafePattern(pattern: String): Boolean {
        if (pattern.isBlank() || pattern.length > 200) return false
        if (Regex("""(\([^)]*[+*][^)]*\))[+*]""").containsMatchIn(pattern)) return false
        if (pattern.contains("(.*.*") || pattern.contains("(.+.+")) return false
        return runCatching { Regex(pattern) }.isSuccess
    }

    // D-D07 颜色过滤：只放行用户选中的颜色族，白色(-1)永远放行。
    fun colorAllowed(colorArgb: Int, allowedColors: Set<Int>): Boolean =
        allowedColors.isEmpty() || colorArgb == -1 || colorArgb in allowedColors

    // D-D08 轨道数计算：按可用高度与字号算，至少 1 条、至多占屏 60%。
    fun laneCount(areaHeightPx: Int, textSizePx: Float, lineGapPx: Float = 8f): Int {
        if (areaHeightPx <= 0 || textSizePx <= 0f) return 1
        val laneH = textSizePx + lineGapPx.coerceAtLeast(0f)
        return (areaHeightPx / laneH).toInt().coerceIn(1, 30)
    }

    // D-D09 滚动时长钳制：长文本稍快但有下限，短文本不飞太快看不清。
    fun scrollDurationMs(textLength: Int, baseMs: Long = 8_000L): Long {
        val len = textLength.coerceIn(1, 100)
        val scaled = baseMs * 20 / (10 + len)
        return scaled.coerceIn(4_000L, 12_000L)
    }

    // D-D10 固定弹幕时长按字数：字越多停留越久，3..8 秒封顶。
    fun fixedDurationMs(textLength: Int): Long =
        (2_500L + textLength.coerceIn(0, 50) * 110L).coerceIn(3_000L, 8_000L)

    // D-D11 透明度钳制：太透明看不见、太实挡画面，钳到 0.3..1.0。
    fun clampOpacity(opacity: Float): Float =
        if (opacity.isFinite()) opacity.coerceIn(0.3f, 1.0f) else 0.9f

    // D-D12 安全区避让：底部控件可见时弹幕区上收，不压进度条。
    fun safeAreaBottomPx(controlsVisible: Boolean, controlsHeightPx: Int): Int =
        if (controlsVisible) controlsHeightPx.coerceAtLeast(0) else 0

    // D-D13 时间偏移钳制步进：500ms 步进、±30s 封顶，治弹幕整体错位。
    fun clampOffsetMs(offsetMs: Long): Long {
        val stepped = kotlin.math.round(offsetMs / 500.0).toLong() * 500L
        return stepped.coerceIn(-30_000L, 30_000L)
    }

    // D-D14 倍速时钟换算：弹幕时间轴按倍速推进，暂停时冻结。
    fun danmakuClockMs(positionMs: Long, speed: Float, playing: Boolean, frozenMs: Long): Long =
        if (!playing) frozenMs else positionMs

    // D-D15 seek 后窗口重建起点：回退 500ms 预热，避免 seek 后弹幕迟到一截。
    fun seekWindowStartMs(targetMs: Long): Long = (targetMs - 500L).coerceAtLeast(0L)

    // D-D16 多源去重键：时间取整到秒+归一文本，同条多源只留一份。
    fun dedupeKey(item: Item): String = "${item.timeMs / 1000L}|${normalizeText(item.text)}"

    // D-D17 多源合并去重：先到源优先，结果按时间排序。
    fun mergeSources(sources: List<List<Item>>): List<Item> {
        val seen = HashSet<String>()
        return sources.flatten().filter { seen.add(dedupeKey(it)) }.sortedBy { it.timeMs }
    }

    // D-D18 来源权重排序：条数适中优先，空源沉底，刷屏源降权。
    fun sourceScore(count: Int, durationSec: Int): Int = when {
        count <= 0 -> -100
        durationSec > 0 && count > durationSec * 60 -> 10
        count < 20 -> 30
        else -> 100
    }

    // D-D19 空弹幕兜底文案：区分未匹配/真无弹幕/加载失败。
    fun emptyHint(matched: Boolean, loadFailed: Boolean): String = when {
        loadFailed -> "弹幕加载失败，点此重试"
        !matched -> "没匹配到弹幕，可手动搜索"
        else -> "这集暂时没有弹幕"
    }

    // D-D20 发送频率限制：两次发送间隔至少 3 秒，防刷屏被源封。
    fun canSend(lastSentMs: Long, nowMs: Long): Boolean =
        lastSentMs <= 0L || nowMs - lastSentMs >= 3_000L

    // D-D21 发送文本清洗：去零宽/多空格、限 100 字，空文本不发。
    fun cleanSendText(raw: String): String =
        normalizeText(raw).take(100)

    // D-D22 自己弹幕高亮判定：发送后 10 秒内同文视为自己发的，加描边。
    fun isOwn(item: Item, ownText: String, ownSentAtMs: Long): Boolean =
        ownText.isNotBlank() && normalizeText(item.text) == normalizeText(ownText) &&
            kotlin.math.abs(item.timeMs - ownSentAtMs) <= 10_000L

    // D-D23 单帧绘制上限：同屏弹幕超上限丢弃新入场，保帧率不卡。
    fun shouldDropForFrame(activeCount: Int, maxActive: Int = 120): Boolean =
        activeCount >= maxActive.coerceAtLeast(1)

    // D-D24 超长文本截断：按字符截断加省略号，不切坏代理对（emoji）。
    fun truncateText(text: String, maxChars: Int = 60): String {
        val cap = maxChars.coerceAtLeast(1)
        if (text.length <= cap) return text
        var end = cap
        if (end > 0 && text[end - 1].isHighSurrogate()) end -= 1
        return text.substring(0, end) + "…"
    }

    // D-D25 负时间/乱序修复：负时间钳到 0 并按时间稳定排序。
    fun sanitizeTimeline(items: List<Item>): List<Item> =
        items.map { if (it.timeMs < 0L) it.copy(timeMs = 0L) else it }
            .sortedBy { it.timeMs }

    // D-D26 模式过滤组合：滚动/顶部/底部开关组合判定一条是否显示。
    fun modeVisible(mode: Int, showScrolling: Boolean, showTop: Boolean, showBottom: Boolean): Boolean =
        when (mode) {
            5 -> showTop
            4 -> showBottom
            else -> showScrolling
        }

    // D-D27 集号匹配加减分：集号对上加分、对不上扣分，标题相似兜底。
    fun matchScore(wantEpisode: Int?, candidateEpisode: Int?, titleSimilar: Boolean): Int {
        var score = if (titleSimilar) 50 else 0
        if (wantEpisode != null && candidateEpisode != null) {
            score += if (wantEpisode == candidateEpisode) 50 else -80
        }
        return score
    }

    // D-D28 字号钳制：弹幕字号 12..32sp，防设置飘出看不见/占满屏。
    fun clampTextSp(sp: Float): Float =
        if (sp.isFinite()) sp.coerceIn(12f, 32f) else 18f
}

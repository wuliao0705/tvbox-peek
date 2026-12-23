package dev.yingzhou.app.player

// 作者：无聊
// 优化55：吸收 Koreplay 类播放器的跳过机制（只学机制，不抄代码/文案/界面）：
// ① 片头/片尾按剧保存、跨集共用；② 自动跳前 5 秒倒计时、用户可取消；
// ③ 播到 85% 标记看过（时长 >= 60 秒才算）；④ 手动/智能来源区分。
//
// 与现有模块的分工（不重复造判定）：
// - SkipSegmentRules：单段标记/立即跳/旧序列化，本文件复用其 SkipKind、
//   SkipSegment 与长度口径（MIN_SEGMENT_MS / MAX_INTRO_END_MS）。
// - SegmentPlaybackPolicy：分类三档模式；本文件产物可转 SkipSegment 喂给它。
// - ChapterSkipRules：章节标题智能识别，产物经 fromSmartSegment 入智能槽位。
// - advanced/SkipSegments：秒数版片头/片尾设置，与本文件互不替代。
// - DramaDetailRules.countsAsWatched：短剧「记历史」口径（3 秒/过半），
//   与本文件「85% 标记看过」是两回事，不要混用。
// 纯规则层：无 Android 依赖，nowMs 由上层喂单调钟（如 elapsedRealtime）。

/** 跳过标记来源：用户亲手标的 vs 智能识别（章节/指纹等自动检出）。 */
enum class SkipSource { MANUAL, SMART }

/** 片头标记：绝对区间 [startMs, endMs)，各集片头位置基本一致，直接共用。 */
data class IntroMark(val startMs: Long, val endMs: Long, val source: SkipSource) {
    val isValid: Boolean
        get() = startMs >= 0 && endMs > startMs &&
            endMs - startMs >= SkipSegmentRules.MIN_SEGMENT_MS &&
            endMs <= SkipSegmentRules.MAX_INTRO_END_MS
}

/**
 * 片尾标记：只存尾长 tailMs（距结尾多久开始跳），不存绝对位置。
 * 各集总时长常差几秒到几十秒，存绝对位置跨集会错位；按尾长换算自动对齐。
 */
data class OutroMark(val tailMs: Long, val source: SkipSource) {
    val isValid: Boolean get() = tailMs >= SkipSegmentRules.MIN_SEGMENT_MS
}

/** 某集时长下换算出的可跳段，带来源供 UI 标注（手动标记/智能识别）。 */
data class ResolvedSkip(val segment: SkipSegment, val source: SkipSource) {
    val kind: SkipKind get() = segment.kind
}

/**
 * 一部剧的跳过配置（seriesKey = 源 + 剧名等稳定键，与 SeriesSkipConfig 同口径）。
 * 手动与智能分槽位保存：生效取手动优先；智能更新永不覆盖手动；
 * 清掉手动后自动回落到智能，不会把智能识别结果一起丢掉。
 */
data class ShowSkipProfile(
    val seriesKey: String,
    val manualIntro: IntroMark? = null,
    val smartIntro: IntroMark? = null,
    val manualOutro: OutroMark? = null,
    val smartOutro: OutroMark? = null,
    val autoSkip: Boolean = true,
) {
    val isUsable: Boolean get() = seriesKey.isNotBlank()

    fun effectiveIntro(): IntroMark? =
        manualIntro?.takeIf { it.isValid } ?: smartIntro?.takeIf { it.isValid }

    fun effectiveOutro(): OutroMark? =
        manualOutro?.takeIf { it.isValid } ?: smartOutro?.takeIf { it.isValid }

    /** 写入一个标记：只替换同来源同类的槽位，另一来源原样保留。 */
    fun withIntro(mark: IntroMark): ShowSkipProfile =
        if (!mark.isValid) this
        else if (mark.source == SkipSource.MANUAL) copy(manualIntro = mark)
        else copy(smartIntro = mark)

    fun withOutro(mark: OutroMark): ShowSkipProfile =
        if (!mark.isValid) this
        else if (mark.source == SkipSource.MANUAL) copy(manualOutro = mark)
        else copy(smartOutro = mark)

    /** 清除某来源的标记；清手动后智能槽位仍在，effective 自动回落。 */
    fun without(kind: SkipKind, source: SkipSource): ShowSkipProfile = when {
        kind == SkipKind.INTRO && source == SkipSource.MANUAL -> copy(manualIntro = null)
        kind == SkipKind.INTRO -> copy(smartIntro = null)
        source == SkipSource.MANUAL -> copy(manualOutro = null)
        else -> copy(smartOutro = null)
    }

    /**
     * 按本集时长换算可跳段（跨集共用的落点：同一 profile 喂不同集时长）。
     * 时长未知（<=0，直播/未就绪）时片尾无法换算只给片头；
     * 片头须在结尾前留出正片，片尾起点须过半程（防尾长标错吞正片）；
     * 两段重叠时保留手动段、同来源保留片头，另一段丢弃，宁漏跳不误跳。
     */
    fun resolve(durationMs: Long): List<ResolvedSkip> {
        val intro = effectiveIntro()?.takeIf { durationMs <= 0 || it.endMs < durationMs }
            ?.let { ResolvedSkip(SkipSegment(SkipKind.INTRO, it.startMs, it.endMs), it.source) }
        val outro = effectiveOutro()?.takeIf { durationMs > 0 }
            ?.let { mark ->
                val start = durationMs - mark.tailMs
                if (start >= durationMs / 2 && start > 0)
                    ResolvedSkip(SkipSegment(SkipKind.OUTRO, start, durationMs), mark.source)
                else null
            }
        if (intro != null && outro != null && intro.segment.endMs > outro.segment.startMs) {
            return listOf(
                if (outro.source == SkipSource.MANUAL && intro.source != SkipSource.MANUAL)
                    outro else intro
            )
        }
        return listOfNotNull(intro, outro).sortedBy { it.segment.startMs }
    }
}

/** 倒计时取消原因，供上层决定是否抑制本集内再次触发。 */
enum class SkipCancelReason { USER, SEEKED_OUT, EPISODE_CHANGED, DISABLED }

/**
 * 一次进行中的跳过倒计时（不可变状态机，tick/cancel 返回新状态）。
 * sessionKey 绑定「剧 + 集 + 类别 + 段起点」：本集取消后不再反复弹，
 * 下一集 key 不同、同一 profile 照常触发。
 */
data class SkipCountdown(
    val sessionKey: String,
    val kind: SkipKind,
    val source: SkipSource,
    val targetMs: Long,
    val startedAtMs: Long,
    val deadlineMs: Long,
    val state: State = State.RUNNING,
    val cancelReason: SkipCancelReason? = null,
) {
    enum class State { RUNNING, CANCELLED, FIRED }

    sealed interface Tick {
        /** 还在倒计时，remainingSeconds 为 UI 显示的整秒（向上取整，5..1）。 */
        data class Waiting(val remainingMs: Long, val remainingSeconds: Int) : Tick
        /** 到点，应跳到 targetMs；只发一次，之后 tick 返回 Done。 */
        data class Fire(val targetMs: Long, val kind: SkipKind, val source: SkipSource) : Tick
        /** 已取消，永不触发。 */
        data class Cancelled(val reason: SkipCancelReason?) : Tick
        /** 已触发过，不要重复跳。 */
        data object Done : Tick
    }

    /** 距触发剩余毫秒；时钟回拨时钳到总长，不出现负数或超长。 */
    fun remainingMs(nowMs: Long): Long = when (state) {
        State.RUNNING -> (deadlineMs - nowMs).coerceIn(0, deadlineMs - startedAtMs)
        else -> 0L
    }

    fun tick(nowMs: Long): Pair<SkipCountdown, Tick> = when (state) {
        State.CANCELLED -> this to Tick.Cancelled(cancelReason)
        State.FIRED -> this to Tick.Done
        State.RUNNING ->
            if (nowMs >= deadlineMs)
                copy(state = State.FIRED) to Tick.Fire(targetMs, kind, source)
            else {
                val remain = remainingMs(nowMs)
                this to Tick.Waiting(remain, ((remain + 999) / 1000).toInt().coerceAtLeast(1))
            }
    }

    /** 取消倒计时；已触发的取消无效（跳已经发生，不假装能撤回）。 */
    fun cancel(reason: SkipCancelReason = SkipCancelReason.USER): SkipCountdown =
        if (state == State.RUNNING) copy(state = State.CANCELLED, cancelReason = reason) else this
}

object SkipCountdownRules {
    /** 自动跳前倒计时：5 秒，给用户看清并取消的机会。 */
    const val COUNTDOWN_MS = 5_000L
    /** 段内剩余不足 1 秒就不起倒计时：跳过去省的时间还不如提示本身。 */
    const val MIN_REMAINING_SEGMENT_MS = 1_000L
    /** 标记看过阈值：播到时长的 85%。 */
    const val WATCHED_PERCENT = 85
    /** 时长不足 60 秒不标记看过（预告/花絮/短集不算看过正片）。 */
    const val MIN_WATCHED_DURATION_MS = 60_000L

    /** 来源的 UI 文案：让用户分清这段是自己标的还是机器猜的。 */
    fun sourceLabel(source: SkipSource): String =
        if (source == SkipSource.MANUAL) "手动标记" else "智能识别"

    // ---- 标记构造（校验口径复用 SkipSegmentRules，不另立一套） ----

    /** 用户在片头结束处一键标记：片头 = 0..当前位置。 */
    fun manualIntroAt(positionMs: Long): IntroMark? =
        SkipSegmentRules.markIntro(positionMs)
            ?.let { IntroMark(it.startMs, it.endMs, SkipSource.MANUAL) }

    /** 用户在片尾开始处一键标记：存尾长，跨集按各集时长换算。 */
    fun manualOutroAt(positionMs: Long, durationMs: Long): OutroMark? =
        SkipSegmentRules.markOutro(positionMs, durationMs)
            ?.let { OutroMark(durationMs - it.startMs, SkipSource.MANUAL) }

    /**
     * 智能识别段（章节/指纹等）转标记入智能槽位。
     * 片尾段须知本集时长才能换尾长；时长未知或段不合口径返回 null。
     */
    fun smartMark(segment: SkipSegment, durationMs: Long): Pair<IntroMark?, OutroMark?> =
        when (segment.kind) {
            SkipKind.INTRO -> IntroMark(segment.startMs, segment.endMs, SkipSource.SMART)
                .takeIf { it.isValid } to null
            SkipKind.OUTRO -> {
                val end = if (segment.endMs == Long.MAX_VALUE) durationMs else segment.endMs
                val tail = end - segment.startMs
                null to OutroMark(tail, SkipSource.SMART)
                    .takeIf { durationMs > 0 && segment.startMs >= durationMs / 2 && it.isValid }
            }
        }

    /** 把智能识别段并入 profile（只动智能槽位，手动标记不受影响）。 */
    fun mergeSmart(
        profile: ShowSkipProfile,
        segments: List<SkipSegment>,
        durationMs: Long,
    ): ShowSkipProfile = segments.fold(profile) { acc, segment ->
        val (intro, outro) = smartMark(segment, durationMs)
        var next = acc
        if (intro != null) next = next.withIntro(intro)
        if (outro != null) next = next.withOutro(outro)
        next
    }

    // ---- 按剧保存共用（纯 Map 变换，落盘由上层用 encode/decode） ----

    /** seriesKey 规范化：只去首尾空白，大小写敏感（源 id 不能擅自折叠）。 */
    fun normalizeKey(seriesKey: String): String = seriesKey.trim()

    fun upsert(
        profiles: Map<String, ShowSkipProfile>,
        profile: ShowSkipProfile,
    ): Map<String, ShowSkipProfile> {
        val key = normalizeKey(profile.seriesKey)
        if (key.isEmpty()) return profiles
        return profiles + (key to profile.copy(seriesKey = key))
    }

    fun forShow(
        profiles: Map<String, ShowSkipProfile>,
        seriesKey: String,
    ): ShowSkipProfile? = profiles[normalizeKey(seriesKey)]

    /**
     * 序列化（单行，存 SharedPreferences 即可），带 v1 版本头与旧
     * SkipSegmentRules.encode 格式区分，来源随标记一起保存：
     * v1|auto|手动片头起-止|智能片头起-止|手动片尾长|智能片尾长
     */
    fun encode(profile: ShowSkipProfile): String {
        fun intro(m: IntroMark?) = if (m != null && m.isValid) "${m.startMs}-${m.endMs}" else ""
        fun outro(m: OutroMark?) = if (m != null && m.isValid) "${m.tailMs}" else ""
        return listOf(
            "v1", if (profile.autoSkip) "1" else "0",
            intro(profile.manualIntro), intro(profile.smartIntro),
            outro(profile.manualOutro), outro(profile.smartOutro),
        ).joinToString("|")
    }

    fun decode(seriesKey: String, raw: String): ShowSkipProfile {
        val key = normalizeKey(seriesKey)
        val parts = raw.split('|')
        if (parts.getOrNull(0) != "v1") return ShowSkipProfile(key)
        fun intro(i: Int, source: SkipSource): IntroMark? {
            val p = parts.getOrNull(i)?.split('-') ?: return null
            if (p.size != 2) return null
            val a = p[0].toLongOrNull() ?: return null
            val b = p[1].toLongOrNull() ?: return null
            return IntroMark(a, b, source).takeIf { it.isValid }
        }
        fun outro(i: Int, source: SkipSource): OutroMark? =
            parts.getOrNull(i)?.toLongOrNull()
                ?.let { OutroMark(it, source) }?.takeIf { it.isValid }
        return ShowSkipProfile(
            seriesKey = key,
            manualIntro = intro(2, SkipSource.MANUAL),
            smartIntro = intro(3, SkipSource.SMART),
            manualOutro = outro(4, SkipSource.MANUAL),
            smartOutro = outro(5, SkipSource.SMART),
            autoSkip = parts.getOrNull(1) != "0",
        )
    }

    // ---- 5 秒倒计时 ----

    fun sessionKey(
        seriesKey: String,
        episodeKey: String,
        kind: SkipKind,
        segmentStartMs: Long,
    ): String = "${normalizeKey(seriesKey)}|${episodeKey.trim()}|${kind.name}|$segmentStartMs"

    /**
     * 当前位置命中可跳段时起倒计时，不命中/不应跳返回 null：
     * autoSkip 关、本集已取消过该段（sessionKey 在 cancelledKeys）、
     * 段内剩余 < 1 秒都不起。倒计时长 = min(5 秒, 段内剩余)，
     * 保证到点不晚于段尾，不会倒计时没走完片头先播完了还硬跳。
     */
    fun startCountdown(
        profile: ShowSkipProfile,
        episodeKey: String,
        positionMs: Long,
        durationMs: Long,
        nowMs: Long,
        cancelledKeys: Set<String> = emptySet(),
    ): SkipCountdown? {
        if (!profile.isUsable || !profile.autoSkip || positionMs < 0) return null
        val hit = profile.resolve(durationMs)
            .firstOrNull { positionMs >= it.segment.startMs && positionMs < it.segment.endMs }
            ?: return null
        val remainingSegment = hit.segment.endMs - positionMs
        if (remainingSegment < MIN_REMAINING_SEGMENT_MS) return null
        val key = sessionKey(profile.seriesKey, episodeKey, hit.kind, hit.segment.startMs)
        if (key in cancelledKeys) return null
        val countdownMs = minOf(COUNTDOWN_MS, remainingSegment)
        return SkipCountdown(
            sessionKey = key,
            kind = hit.kind,
            source = hit.source,
            targetMs = hit.segment.endMs,
            startedAtMs = nowMs,
            deadlineMs = nowMs + countdownMs,
        )
    }

    /**
     * 倒计时期间用户拖出段外（或拖回段前）应取消：他已经用行动表态不跳。
     * 段按当前集时长重新换算，换算不出同类段同样取消。
     */
    fun shouldCancelForPosition(
        countdown: SkipCountdown,
        profile: ShowSkipProfile,
        positionMs: Long,
        durationMs: Long,
    ): Boolean {
        if (countdown.state != SkipCountdown.State.RUNNING) return false
        val segment = profile.resolve(durationMs)
            .firstOrNull { it.kind == countdown.kind }?.segment ?: return true
        return positionMs < segment.startMs || positionMs >= segment.endMs
    }

    // ---- 85% 标记看过 ----

    /** 看过阈值位置（向上取整，恰好 85% 算看过）；时长 < 60 秒返回 null。 */
    fun watchedThresholdMs(durationMs: Long): Long? =
        if (durationMs < MIN_WATCHED_DURATION_MS) null
        else (durationMs * WATCHED_PERCENT + 99) / 100

    /**
     * 是否标记看过：时长 >= 60 秒且位置达到 85%。
     * 时长未知/直播（<=0）永不标记；位置超过时长（播完上报）算看过。
     */
    fun isWatched(positionMs: Long, durationMs: Long): Boolean {
        val threshold = watchedThresholdMs(durationMs) ?: return false
        return positionMs >= threshold
    }
}

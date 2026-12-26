package dev.yingzhou.app.ui.player

// 作者：无聊
/**
 * 优化41 播放页视频区控件重做纯规则，可单测。
 *
 * 结构口径（对照主流播放器的长处，不照抄任何一家版式）：
 * - 控件边缘锚定、无面板无描边药丸：顶栏一行、中央三键、底部
 *   「进度行 + 行动行」两行，靠上下渐变压暗带与文字阴影保证
 *   亮画面上可读，画面中央不糊、不被玻璃舱占满。
 * - 层级只靠尺寸与一处强调色：播放键唯一实心大圆，上下集实心
 *   大图标加半透明暗盘，进度已播段与「开着的状态」用主题强调色，
 *   其余一律白字无底——开/关一眼可辨，不再只靠透明度差。
 * - 时间合并在进度条左侧（已播 / 总长），进度条吃满剩余宽度，
 *   拖动行程更长、落点更准；总长未知（直播/未就绪）只显已播，
 *   不编造总时长。
 */
object PlayerControlsRules {

    enum class Mode { COMPACT, PORTRAIT, FULLSCREEN }

    /** 紧凑规格（2026-12-25 全页设计升级）：反馈气泡字号不超 titleLarge 档，
     *  编码徽章高/字号与详情角标同档，图标只用 20/22 两档不混 21/23/24。 */
    const val FEEDBACK_SP = 17
    const val SEEK_HINT_SP = 15
    const val BADGE_HEIGHT_DP = 18
    const val BADGE_SP = 10
    const val TOP_ICON_DP = 22

    /** 内核小下拉（哥哥 2026-12-26）：点顶栏内核名只弹锚定小筛选，
     *  不跳转页面/不弹整页对话框；比参考图再小一档，宽 148、
     *  每项 40 高，四档总高约 168dp，贴右上不遮画面中央。 */
    const val KERNEL_DROPDOWN_WIDTH_DP = 148
    const val KERNEL_DROPDOWN_ITEM_DP = 40
    const val KERNEL_DROPDOWN_SP = 13

    /** 各档尺寸（dp/sp 整数，UI 层转 .dp/.sp）。 */
    data class Metrics(
        val horizontalPadding: Int,
        val topBarHeight: Int,
        val titleSp: Int,
        val playDisc: Int,
        val playIcon: Int,
        val skipTarget: Int,
        val skipIcon: Int,
        val centerGap: Int,
        val progressRowHeight: Int,
        val actionRowHeight: Int,
        val bottomPadding: Int,
        val scrimTop: Int,
        val scrimBottom: Int,
        val actionIcon: Int,
        val actionLabelSp: Int,
    ) {
        /** 顶栏+进度+行动的固定占用高（中央键浮在剩余空间正中）。 */
        val chromeHeight: Int get() = topBarHeight + progressRowHeight + actionRowHeight
    }

    /**
     * 档位判定：全屏恒 FULLSCREEN；竖屏可用高 <300dp（16:9 小窗
     * 约 210dp、折叠/分屏更矮）走 COMPACT 收紧中央键与行高，
     * 其余 PORTRAIT。availableHeightDp 为扣安全区后的可用高。
     */
    fun mode(fullscreen: Boolean, availableHeightDp: Float): Mode = when {
        fullscreen -> Mode.FULLSCREEN
        availableHeightDp < 300f -> Mode.COMPACT
        else -> Mode.PORTRAIT
    }

    fun metrics(mode: Mode): Metrics = when (mode) {
        // 竖屏小窗：中央键收一号、行高收紧，但行动行触控高不低于 48。
        Mode.COMPACT -> Metrics(
            horizontalPadding = 2, topBarHeight = 44, titleSp = 12,
            playDisc = 48, playIcon = 18, skipTarget = 48, skipIcon = 18,
            centerGap = 16, progressRowHeight = 44, actionRowHeight = 48,
            bottomPadding = 2, scrimTop = 76, scrimBottom = 104,
            actionIcon = 20, actionLabelSp = 13,
        )
        Mode.PORTRAIT -> Metrics(
            horizontalPadding = 2, topBarHeight = 48, titleSp = 13,
            playDisc = 48, playIcon = 20, skipTarget = 48, skipIcon = 20,
            centerGap = 20, progressRowHeight = 48, actionRowHeight = 48,
            bottomPadding = 4, scrimTop = 88, scrimBottom = 116,
            actionIcon = 20, actionLabelSp = 13,
        )
        // 横屏全屏：左上返回/剧名/徽章贴最边上（哥哥 2026-12-26，
        // 横屏一样），边距只留 4；中央键与间距放大防误触。
        Mode.FULLSCREEN -> Metrics(
            horizontalPadding = 4, topBarHeight = 52, titleSp = 14,
            playDisc = 52, playIcon = 22, skipTarget = 52, skipIcon = 22,
            centerGap = 24, progressRowHeight = 48, actionRowHeight = 52,
            bottomPadding = 4, scrimTop = 96, scrimBottom = 132,
            actionIcon = 20, actionLabelSp = 13,
        )
    }

    /** 进度比例：总长未知/位置越界时钳制，不出现负宽或溢出。 */
    fun progressFraction(positionMs: Long, durationMs: Long): Float =
        if (durationMs > 0) {
            (positionMs.toDouble() / durationMs).toFloat().coerceIn(0f, 1f)
        } else {
            0f
        }

    /** 拖动比例 → 目标位置 ms，比例钳制在 [0,1]。 */
    fun seekPosition(fraction: Float, durationMs: Long): Long =
        (fraction.coerceIn(0f, 1f).toDouble() * durationMs.coerceAtLeast(0)).toLong()

    /**
     * 进度行左侧时间文案：总长已知显「已播 / 总长」，未知只显已播
     * （不拿 00:00 冒充总长）。format 由 UI 注入既有 clock 口径。
     */
    fun timePairLabel(positionMs: Long, durationMs: Long, format: (Long) -> String): String =
        if (durationMs > 0) "${format(positionMs)} / ${format(durationMs)}"
        else format(positionMs)

    /** 拖动预览相对位移：0 不显；<60 秒显秒，≥60 秒显 m:ss。 */
    fun seekDeltaLabel(deltaMs: Long): String {
        val seconds = deltaMs / 1000
        if (seconds == 0L) return ""
        val sign = if (seconds > 0) "+" else "-"
        val abs = kotlin.math.abs(seconds)
        return if (abs < 60) "$sign${abs}秒"
        else "$sign${abs / 60}:${(abs % 60).toString().padStart(2, '0')}"
    }

    /** 顶栏副行（集名 · 分辨率）：空项剔除，全空返回空串由 UI 隐藏整行。 */
    fun metaLine(episodeName: String?, resolution: String): String =
        listOfNotNull(episodeName?.trim()?.takeIf { it.isNotBlank() },
            resolution.trim().takeIf { it.isNotBlank() }).joinToString("  ·  ")

    /** 顶栏右侧时钟/电量小字：同上，空项剔除。 */
    fun clockBatteryLine(clock: String, battery: String): String =
        listOf(clock.trim(), battery.trim()).filter { it.isNotBlank() }
            .joinToString("  ·  ")

    /** 倍速非 1x 才算「开着的状态」，键面走强调色。 */
    fun speedActive(speed: Float): Boolean =
        speed.isFinite() && kotlin.math.abs(speed - 1f) > 0.01f

    /**
     * 主题强调色在压暗带上的提亮比例：日间主题 primary 偏深，
     * 直接压在视频上会糊；按相对亮度分档混白，夜间亮色不混。
     * luminance 取 Color.luminance()（0..1）。
     */
    fun accentLightenFraction(luminance: Float): Float = when {
        luminance < 0.12f -> 0.55f
        luminance < 0.25f -> 0.40f
        luminance < 0.40f -> 0.20f
        else -> 0f
    }

    // ---- 2026-12-23 知名播放器对照后补齐的纯规则（学长处不照抄） ----
    // 对照口径见 ~/workspace/yingzhou/播放界面按键布局优化报告-20261223.md：
    // 缓冲段（YouTube/Netflix/B站都有）、剩余时长（Netflix/Infuse）、
    // 双击累加（YouTube/B站）、横滑进度（B站/爱奇艺）、顶栏信息按档
    // 收放（竖屏不挤片名）、显隐节奏（播放中自动隐、暂停常显）。

    /** 缓冲比例：总长未知为 0；不小于已播比例（缓冲段恒在已播段右侧）。 */
    fun bufferedFraction(bufferedMs: Long, durationMs: Long, playedFraction: Float): Float =
        if (durationMs > 0) {
            (bufferedMs.toDouble() / durationMs).toFloat()
                .coerceIn(playedFraction.coerceIn(0f, 1f), 1f)
        } else {
            0f
        }

    /** 剩余时长文案「-12:34」：总长未知返回空串，不编造。 */
    fun remainingLabel(positionMs: Long, durationMs: Long, format: (Long) -> String): String =
        if (durationMs > 0) "-${format((durationMs - positionMs).coerceAtLeast(0))}" else ""

    /** 时钟/电量只在全屏出现：竖屏小窗顶栏让给片名与内核/数据键。 */
    fun showClockBattery(mode: Mode): Boolean = mode == Mode.FULLSCREEN

    /** 徽章行只在非紧凑档单独成行：竖屏小窗高约 202dp，顶栏+徽章行+
     *  中央盘+进度+行动行必然超高重叠（真机截图橙圈）；紧凑档徽章
     *  并入顶栏副行文字，信息不丢、不占行。 */
    fun showBadgeRow(mode: Mode): Boolean = mode != Mode.COMPACT

    /** 中央盘面视觉直径（触控 target 不变）：紧凑档盘面收小一号，
     *  与徽章并行后整套 chrome 装进 202dp 小窗不重叠。 */
    /** 中央三键盘面同等小尺寸（哥哥 2026-12-26：不能一大一小、
     *  遮挡太多）：暂停/前集/后集恒同直径小盘（36/40/44），
     *  触控 target 仍 ≥48；其余键全贴上下左右边缘，中间只留三键。 */
    fun centerDiscDp(mode: Mode, play: Boolean): Int = when (mode) {
        Mode.COMPACT -> 36
        Mode.PORTRAIT -> 40
        Mode.FULLSCREEN -> 44
    }

    /** 紧凑档 chrome 视觉总高预算：顶栏+中央盘+进度+行动 ≤202。 */
    fun compactChromeVisualHeight(): Int {
        val m = metrics(Mode.COMPACT)
        return m.topBarHeight + centerDiscDp(Mode.COMPACT, true) +
            m.progressRowHeight + m.actionRowHeight + m.bottomPadding
    }

    /** 剩余时长只在非紧凑档出现：小窗进度条行程优先，不被两端时间夹短。 */
    fun showRemaining(mode: Mode): Boolean = mode != Mode.COMPACT

    /** 双击单步秒数与累加上限（同侧连点累加，封顶防一次跳过头）。 */
    const val DOUBLE_TAP_STEP_SECONDS = 10
    const val DOUBLE_TAP_MAX_SECONDS = 90
    const val DOUBLE_TAP_ACCUMULATE_WINDOW_MS = 900L

    /**
     * 双击累加：同侧且距上次 ≤900ms 则在原累加值上 +10（封顶 90），
     * 换侧或超时重置为单步 10。side 为 -1/1（中间播放暂停不走这里）。
     */
    fun accumulatedDoubleTapSeconds(
        previousSide: Int, previousSeconds: Int, side: Int, elapsedSinceLastMs: Long,
    ): Int =
        if (side != 0 && side == previousSide &&
            elapsedSinceLastMs in 0..DOUBLE_TAP_ACCUMULATE_WINDOW_MS &&
            previousSeconds > 0
        ) {
            (previousSeconds + DOUBLE_TAP_STEP_SECONDS)
                .coerceAtMost(DOUBLE_TAP_MAX_SECONDS)
        } else {
            DOUBLE_TAP_STEP_SECONDS
        }

    /**
     * 双击实际位移（带符号 ms）：贴近片头/片尾时按真实可跳距离钳制，
     * 提示文案显示实际秒数，不拿名义 10 秒冒充只跳了 3 秒。
     */
    fun actualDoubleTapDeltaMs(positionMs: Long, durationMs: Long, side: Int, seconds: Int): Long {
        val nominal = side.coerceIn(-1, 1).toLong() * seconds.coerceAtLeast(0) * 1000L
        val target = (positionMs + nominal).let {
            if (durationMs > 0) it.coerceIn(0L, durationMs) else it.coerceAtLeast(0L)
        }
        return target - positionMs
    }

    /** 双击提示文案：方向与实际秒数写明，如「快进 20 秒 »」。 */
    fun doubleTapHintLabel(side: Int, actualDeltaMs: Long): String {
        val seconds = (kotlin.math.abs(actualDeltaMs) + 500) / 1000
        return if (side < 0) "« 快退 $seconds 秒" else "快进 $seconds 秒 »"
    }

    /**
     * 横滑进度全宽映射秒数：片越长一屏滑得越远（短片精细、长片高效），
     * 分档与主流播放器「按时长缩放」同理，数值自定不照抄。
     */
    fun swipeFullWidthSeconds(durationMs: Long): Int = when {
        durationMs <= 5 * 60_000L -> 30
        durationMs <= 30 * 60_000L -> 120
        durationMs <= 2 * 60 * 60_000L -> 300
        else -> 600
    }

    /** 横滑目标位置：起点 + 横滑占屏宽比例 × 全宽秒数，钳制在片内。 */
    fun swipeSeekTargetMs(startMs: Long, dragFractionOfWidth: Float, durationMs: Long): Long {
        if (durationMs <= 0) return startMs.coerceAtLeast(0)
        val delta = (dragFractionOfWidth.toDouble() *
            swipeFullWidthSeconds(durationMs) * 1000).toLong()
        return (startMs + delta).coerceIn(0L, durationMs)
    }

    /** 拖动预览气泡中心比例钳制：气泡跟拇指走，但不探出屏幕两端。 */
    fun previewBubbleCenterFraction(fraction: Float): Float =
        fraction.coerceIn(0.14f, 0.86f)

    /**
     * 控件自动隐藏延迟（优化58 路3 分场景，AI 设计裁决）：
     * 播放中 4 秒、暂停 8 秒无操作隐藏（暂停读简介/看画面不被
     * 控件常占，点画面即回）；拖动/横滑/长按加速中不隐藏（-1）。
     */
    fun autoHideDelayMs(
        playing: Boolean, dragging: Boolean, swipeSeeking: Boolean, boosting: Boolean,
    ): Long = when {
        dragging || swipeSeeking || boosting -> -1L
        playing -> 4000L
        else -> 8000L
    }

    /** 长按倍速是否真的加速：目标倍速不高于当前倍速时不装作在加速。 */
    fun boostEffective(holdSpeed: Float, currentSpeed: Float): Boolean =
        holdSpeed.isFinite() && currentSpeed.isFinite() && holdSpeed > currentSpeed + 0.01f

    // ---- 优化55 路C 横竖屏控件层级/手势/动效（Keenable 调研纳入）----
    // 学长处不照抄：Netflix 控件克制+大触控+拖动预览、YouTube 熟悉
    // 手势位置不乱动（双击三分区/左亮右音/横滑进度/长按加速全保留
    // 原位）、Infuse 玻璃极简与起播淡入、B站观看页简化控件；
    // Material3 Expressive：尺寸/动效走令牌不写裸值、空间动效
    // spring 可轻微过冲、效果动效（淡入淡出）不过冲、每屏一 hero
    // （中央播放盘唯一实心大圆，其余无底）。

    /** 显面键序令牌：中央与行动行位置恒定，横竖只变尺寸不变序。 */
    val centerKeyOrder = listOf("prev-episode", "play-pause", "next-episode")
    // 更多恒右上角、选集恒左下角（哥哥 2026-12-26 定）；
    // 切换播放源/播放信息不显示在播放区，收进更多面板。
    val actionKeyOrder = listOf(
        "episodes", "seek-back-10", "seek-forward-10",
        "danmaku", "speed", "fullscreen")

    /** 横竖屏键位分工（哥哥 2026-12-26：横竖要有区别）：
     *  竖屏下半区是信息区、视频窗窄，底边只留高频
     *  选集(左下)/-10s/+10s/弹幕/倍速/全屏，更多恒右上角，
     *  无侧键、无时钟电量，字幕/定时/比例/锁屏收进更多面板。
     *  横屏全屏宽度够、四边锚定：顶左返回+剧名徽章、顶右更多
     *  +时钟电量，左边中比例、右边中锁屏，底边左组同竖屏，
     *  右组补字幕/定时（真回调）再倍速/退出，两组贴左右边界
     *  中间留空。内核/播放信息/音轨等低频仍收更多面板。 */
    val topRightKeyOrder = listOf("more")
    val sideKeyOrder = listOf("ratio", "lock-controls")
    val fullscreenBottomKeyOrder = listOf(
        "episodes", "seek-back-10", "seek-forward-10", "danmaku",
        "subtitle", "timer", "speed", "exit-fullscreen",
    )
    /** 底边左组键数：选集/-10/+10/弹幕贴左边界，其余贴右。 */
    const val FULLSCREEN_BOTTOM_LEFT_KEYS = 4

    /** 一级平面键（横屏按哥哥 2026-12-26 点名补齐弹幕等必要键，
     *  不再套旧「最多 7 个」上限把必要功能藏进面板；低频收更多）。 */
    fun planeKeys(fullscreen: Boolean): List<String> = if (fullscreen) {
        topRightKeyOrder + sideKeyOrder + fullscreenBottomKeyOrder
    } else {
        listOf("back") + topRightKeyOrder + actionKeyOrder
    }

    /** 竖屏底边六键（选集/-10/+10/弹幕/倍速/全屏）总宽约 380dp+：
     *  窄竖屏选集键只显「选集」不带集名，否则末位全屏键被挤出屏；
     *  当前集名在顶栏副行与选集面板里都有，不丢信息。横屏宽够显全。 */
    fun compactEpisodeDockLabel(widthDp: Float, fullscreen: Boolean): Boolean =
        !fullscreen && widthDp < 430f

    /**
     * 内核键图标显隐：横屏全屏/宽竖屏图标+内核名；窄竖屏（<400dp）
     * 只显内核名，把宽度还给片名——键面状态不丢、触控高不降。
     * 内核切换与播放信息不显示在播放区（哥哥 2026-12-26），在更多面板内；此规则仅面板内核行图标口径。
     */
    fun kernelShowsIcon(mode: Mode, widthDp: Float): Boolean =
        mode == Mode.FULLSCREEN || widthDp >= 400f

    /**
     * 手势起始带：控件可见时，顶栏带与底部进度/行动带不启动
     * 竖滑亮度音量/横滑进度（防在键区附近拖动误触手势）；控件
     * 隐藏时全屏都是手势区（沉浸态手感不变）；锁定恒不启动。
     * 高度太矮（chrome 占满）时不设禁区，免得手势无处下手。
     * yDp/heightDp 为视频区内坐标（dp）。
     */
    fun gestureStartAllowed(
        yDp: Float, heightDp: Float, mode: Mode,
        controlsVisible: Boolean, locked: Boolean,
    ): Boolean {
        if (locked) return false
        if (!controlsVisible) return true
        val m = metrics(mode)
        val bottomBand = m.progressRowHeight + m.actionRowHeight + m.bottomPadding
        if (heightDp <= m.topBarHeight + bottomBand + 48f) return true
        return yDp >= m.topBarHeight && yDp <= heightDp - bottomBand
    }

    /** 进度拇指/轨道尺寸令牌：拖动时放大一档，松手回落。 */
    fun seekThumbDp(active: Boolean): Int = if (active) 18 else 14
    fun seekTrackDp(active: Boolean): Int = if (active) 5 else 3

    // 动效令牌：入场略慢于退场（退场不拖沓）；空间位移 spring
    // 阻尼 <1 轻微过冲，淡入淡出 tween 不过冲。
    const val CHROME_ENTER_MS = 180
    const val CHROME_EXIT_MS = 140
    const val CHROME_SPRING_DAMPING = 0.85f
    const val CHROME_SPRING_STIFFNESS = 420f
    const val FEEDBACK_ENTER_MS = 160
    const val SEEK_SIZE_MS = 120

    /** 控件层入场上移量：屏高 1/24，封顶 28dp，不整层大滑。 */
    fun chromeSlideOffsetDp(heightDp: Float): Float =
        (heightDp / 24f).coerceIn(0f, 28f)
}

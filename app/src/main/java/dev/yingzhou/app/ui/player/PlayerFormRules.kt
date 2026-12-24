package dev.yingzhou.app.ui.player

// 作者：无聊
/**
 * 优化58 路1 形态地基纯规则，可单测。
 *
 * 旧形态只有一个 fullscreen 布尔且绑死横屏：竖版视频（短剧 9:16）
 * 点「全屏」被迫转横屏 + 大黑边，竖屏容器比例还封顶 4:5 永远不满屏；
 * 应用内返回 = 停播退出，没有「返回落悬浮小窗续播」这一档。
 *
 * 本规则把形态拆成枚举，控件档位/方向/系统栏/下半区显隐/返回链
 * 全部挂在枚举上（审计横切问题 3）：
 * - [PlayerForm.INLINE] 详情顶部内联小窗（下半区是详情列表）；
 * - [PlayerForm.PORTRAIT] 独立播放页竖屏分屏（视频 + 信息区）；
 * - [PlayerForm.PORTRAIT_FULLSCREEN] 竖屏全屏沉浸：藏系统栏但保持
 *   竖屏方向，竖版视频满屏，简介/选集走弹层（不显下半区）；
 * - [PlayerForm.LANDSCAPE_FULLSCREEN] 横屏全屏（旧 fullscreen 行为）；
 * - [PlayerForm.MINI] 应用内悬浮小窗续播（可拖拽吸附/关闭/放大）；
 * - [PlayerForm.PIP] 系统画中画（离开 App，保留既有入口与自动进入）。
 *
 * 全屏目标按真实视频比例决定，不靠「短剧」标签：竖版进竖屏全屏、
 * 横版进横屏全屏；比例未知（未出画）沿用旧行为进横屏，出画后
 * 用户再点全屏即按真实比例走。用户手动退出全屏回基础形态，
 * 本会话不自动跳回（不做比例驱动的自动形态切换，只响应点按）。
 */
object PlayerFormRules {

    enum class PlayerForm {
        INLINE, PORTRAIT, PORTRAIT_FULLSCREEN, LANDSCAPE_FULLSCREEN, MINI, PIP;

        /** 全屏沉浸档（竖/横）：视频满屏、藏系统栏、不显下半区。 */
        val isFullscreen: Boolean
            get() = this == PORTRAIT_FULLSCREEN || this == LANDSCAPE_FULLSCREEN
    }

    /** 方向要求（UI 层映射 ActivityInfo 常量，纯规则不引 Android）。 */
    enum class Orientation { PORTRAIT, SENSOR_LANDSCAPE, UNSPECIFIED }

    /** 返回链动作：面板 > 退全屏 > 落小窗 > 真退出。 */
    enum class BackAction { CLOSE_PANEL, EXIT_FULLSCREEN, TO_MINI, EXIT }

    /** 小窗会话与服务当前条目的关系处置。 */
    enum class MiniSessionAction { KEEP, SYNC_EPISODE, CLEAR }

    /**
     * 竖版判定：宽高比 < 1 即竖版（含 4:5、3:4 这类竖版但非 9:16
     * 的画幅——转横屏只会更小，竖屏全屏满宽才是最大画面）。
     * 比例未知/非法返回 false（按横版旧行为处理）。
     */
    fun isPortraitVideo(aspect: Float?): Boolean =
        aspect != null && aspect.isFinite() && aspect > 0f && aspect < 1f

    /** 点「全屏」进哪一档：竖版竖屏全屏，其余横屏全屏。 */
    fun fullscreenTarget(aspect: Float?): PlayerForm =
        if (isPortraitVideo(aspect)) PlayerForm.PORTRAIT_FULLSCREEN
        else PlayerForm.LANDSCAPE_FULLSCREEN

    /** 基础形态：内联宿主回 INLINE，独立播放页回 PORTRAIT。 */
    fun baseForm(inline: Boolean): PlayerForm =
        if (inline) PlayerForm.INLINE else PlayerForm.PORTRAIT

    /**
     * 全屏键切换：非全屏按比例进全屏档；已全屏退回基础形态。
     * MINI/PIP 不走此键（小窗放大回播放页、PiP 由系统收回），
     * 原样返回防误切换。
     */
    fun toggleFullscreen(form: PlayerForm, inline: Boolean, aspect: Float?): PlayerForm =
        when {
            form.isFullscreen -> baseForm(inline)
            form == PlayerForm.INLINE || form == PlayerForm.PORTRAIT ->
                fullscreenTarget(aspect)
            else -> form
        }

    /** 各形态方向：只有横屏全屏转横，竖屏全屏明确锁竖不跟传感器翻。 */
    fun orientation(form: PlayerForm): Orientation = when (form) {
        PlayerForm.LANDSCAPE_FULLSCREEN -> Orientation.SENSOR_LANDSCAPE
        PlayerForm.PIP -> Orientation.UNSPECIFIED
        else -> Orientation.PORTRAIT
    }

    /** 系统栏：全屏两档藏栏沉浸；PiP 由系统窗口管，不强改。 */
    fun hideSystemBars(form: PlayerForm): Boolean = form.isFullscreen

    /** 下半区信息（简介/选集预览）：只有独立竖屏分屏档显示。 */
    fun showInfoPane(form: PlayerForm): Boolean = form == PlayerForm.PORTRAIT

    /**
     * 视频容器比例钳制：内联/分屏档封顶 4:5 防竖版视频把详情顶出
     * 屏外（旧口径保留）；全屏两档不钳——容器满屏，竖版视频按真实
     * 比例满宽呈现，不再被 0.8 下限压扁留边。比例未知回 16:9 占位
     * 不跳版。MINI/PIP 容器由小窗尺寸定，同样不钳。
     */
    fun containerAspect(form: PlayerForm, videoAspect: Float?): Float {
        val aspect = videoAspect?.takeIf { it.isFinite() && it > 0f }
            ?: return 16f / 9f
        return if (form == PlayerForm.INLINE || form == PlayerForm.PORTRAIT) {
            aspect.coerceIn(0.8f, 16f / 9f)
        } else {
            aspect
        }
    }

    /**
     * 能否落小窗续播：必须已有服务条目在播/可播。播放已结束、
     * 正在报错（失败遮罩要用户处置）时返回应真退出，不把失败态
     * 藏进小窗。暂停态允许落小窗（续播意图明确，点开即播）。
     */
    fun canMinimize(hasItem: Boolean, ended: Boolean, hasProblem: Boolean): Boolean =
        hasItem && !ended && !hasProblem

    /**
     * 形态版落小窗判定（优化59 路C 补齐）：只有独立播放页竖屏
     * 分屏档返回才落悬浮小窗。内联宿主（详情顶部）返回是退详情，
     * 不许被小窗劫走（旧接线 canMini 没查 inline，内联返回会误落
     * 小窗）；全屏档返回先退全屏回分屏，下一级返回再落小窗。
     */
    fun canMinimize(
        form: PlayerForm, hasItem: Boolean, ended: Boolean, hasProblem: Boolean,
    ): Boolean = form == PlayerForm.PORTRAIT &&
        canMinimize(hasItem, ended, hasProblem)

    /**
     * 返回链：功能面板/选集弹层开着先关面板；全屏先退全屏回基础
     * 形态（不直接落小窗，一级一级退）；基础形态且可小窗时落
     * 悬浮小窗续播；否则真退出（停播）。内联宿主不提供小窗
     * （canMini=false，详情返回链不变）。
     */
    fun backAction(
        form: PlayerForm,
        panelOpen: Boolean,
        canMini: Boolean,
    ): BackAction = when {
        panelOpen -> BackAction.CLOSE_PANEL
        form.isFullscreen -> BackAction.EXIT_FULLSCREEN
        canMini && (form == PlayerForm.PORTRAIT || form == PlayerForm.INLINE) ->
            BackAction.TO_MINI
        else -> BackAction.EXIT
    }

    // ---- 应用内悬浮小窗尺寸/吸附（设计裁决：宽 220–280dp 保比例，
    // 竖屏约 180×320dp，边距 12dp，吸附最近安全边）----

    const val MINI_MARGIN_DP = 12f
    const val MINI_LANDSCAPE_WIDTH_DP = 256f
    const val MINI_PORTRAIT_WIDTH_DP = 180f
    const val MINI_MAX_HEIGHT_DP = 340f
    const val MINI_MIN_WIDTH_DP = 132f

    data class MiniSize(val widthDp: Float, val heightDp: Float)

    /**
     * 小窗尺寸：按真实比例保形。竖版宽 180dp（9:16 → 320dp 高），
     * 横版宽 256dp（16:9 → 144dp 高）；高超上限时按高反算宽，
     * 宽不超屏宽减双边距、不低于最小宽（控件三键要放得下）。
     * 比例未知按 16:9。
     */
    fun miniSize(aspect: Float?, screenWidthDp: Float): MiniSize {
        val ratio = aspect?.takeIf { it.isFinite() && it > 0f } ?: (16f / 9f)
        var width = if (isPortraitVideo(ratio)) MINI_PORTRAIT_WIDTH_DP
            else MINI_LANDSCAPE_WIDTH_DP
        width = width.coerceAtMost((screenWidthDp - MINI_MARGIN_DP * 2).coerceAtLeast(MINI_MIN_WIDTH_DP))
        var height = width / ratio
        if (height > MINI_MAX_HEIGHT_DP) {
            height = MINI_MAX_HEIGHT_DP
            width = (height * ratio).coerceAtLeast(MINI_MIN_WIDTH_DP)
            height = width / ratio
        }
        return MiniSize(width, height)
    }

    data class MiniOffset(val xDp: Float, val yDp: Float)

    /**
     * 拖拽松手吸附：x 吸到最近的左右安全边（边距 12dp），
     * y 钳在上下安全边内不吸（停在哪算哪，只防探出屏外）。
     * bottomInsetDp 为底栏/手势条避让（宿主传入，默认 0）。
     */
    fun snapMini(
        xDp: Float, yDp: Float, size: MiniSize,
        screenWidthDp: Float, screenHeightDp: Float,
        bottomInsetDp: Float = 0f,
    ): MiniOffset {
        val left = MINI_MARGIN_DP
        val right = (screenWidthDp - size.widthDp - MINI_MARGIN_DP)
            .coerceAtLeast(left)
        val centerX = xDp + size.widthDp / 2f
        val snappedX = if (centerX <= screenWidthDp / 2f) left else right
        val maxY = (screenHeightDp - size.heightDp - MINI_MARGIN_DP - bottomInsetDp)
            .coerceAtLeast(MINI_MARGIN_DP)
        return MiniOffset(snappedX, yDp.coerceIn(MINI_MARGIN_DP, maxY))
    }

    /** 拖拽中钳制：不许把小窗拖出屏外（松手吸附前也看得见）。 */
    fun clampMiniDrag(
        xDp: Float, yDp: Float, size: MiniSize,
        screenWidthDp: Float, screenHeightDp: Float,
        bottomInsetDp: Float = 0f,
    ): MiniOffset = MiniOffset(
        xDp.coerceIn(0f, (screenWidthDp - size.widthDp).coerceAtLeast(0f)),
        yDp.coerceIn(0f, (screenHeightDp - size.heightDp - bottomInsetDp).coerceAtLeast(0f)),
    )

    /**
     * 小窗会话处置：服务无条目（已停播/被关）→ 清会话不留空窗；
     * 同源同片换集（自动下一集）→ 同步集信息续显；换了别的片
     * （用户从别处起了新播放，内联/独立页接管）→ 清旧小窗会话，
     * 不停新播放（新宿主拥有它）。
     */
    fun miniSessionAction(
        sessionSourceId: String, sessionVodId: String,
        serviceSourceId: String?, serviceVodId: String?,
    ): MiniSessionAction = when {
        serviceVodId.isNullOrBlank() -> MiniSessionAction.CLEAR
        serviceSourceId == sessionSourceId && serviceVodId == sessionVodId ->
            MiniSessionAction.SYNC_EPISODE
        else -> MiniSessionAction.CLEAR
    }
}

package dev.yingzhou.app.ui.player

import kotlin.math.abs

// 作者：无聊
// 优化41 播放页重做·功能区：纯规则层。面板/弹窗只负责渲染与回调，
// 当前值文案、选中判定、定时状态归类都在这里，保证「键面显当前值」
// 与真实状态同源、且可单测。原则：拿不到的当前值不编——例如分钟
// 定时只剩倒计时文案，无法反推当初选的 15/30/60，快捷档就不亮。

internal object FunctionPanelRules {

    /** 画面比例三档，顺序与 PlaybackDisplayOptions.resizeMode 一致。 */
    val ratioLabels = listOf("适应", "裁切填满", "拉伸")

    /** 优化49 分组列表顺序固定：单列滚动，不再用页签藏功能。 */
    val groupLabels = listOf("播放", "画面", "声音字幕", "屏显", "弹幕")

    /** 四宫格可展开编辑的三项；弹幕宫格直接开关，不展开。 */
    enum class QuickPanel { SPEED, RATIO, TIMER }

    /** 点同一宫格收起、点另一宫格切换，保证编辑区同时只开一个。 */
    fun toggleQuickPanel(current: QuickPanel?, tapped: QuickPanel): QuickPanel? =
        if (current == tapped) null else tapped

    fun ratioLabel(resizeMode: Int): String =
        ratioLabels[resizeMode.coerceIn(0, ratioLabels.lastIndex)]

    /** 常用区倍速一键档；更细/更极端的走自定义对话框（0.25～8）。 */
    val speedQuickChoices = listOf(.75f, 1f, 1.25f, 1.5f, 2f)

    /** 浮点倍速选中判定：容差内算同一档，避免 1.2500001 不亮。 */
    fun isSpeedSelected(current: Float, choice: Float): Boolean =
        current.isFinite() && choice.isFinite() && abs(current - choice) < .001f

    /** 当前倍速是否落在快捷档之外（自定义档应亮起提示）。 */
    fun isCustomSpeed(current: Float): Boolean =
        current.isFinite() && speedQuickChoices.none { isSpeedSelected(current, it) }

    /** 定时快捷档（分钟）；「播完本集」是独立模式，不在此列。 */
    val timerQuickMinutes = listOf(15, 30, 60)

    enum class TimerState { OFF, COUNTDOWN, END_OF_EPISODE }

    /**
     * 由上层给的 timerLabel 归类。文案契约来自
     * PlaybackBehaviorRules.sleepTimerLabel：未设置 / 播完本集 / m:ss 倒计时。
     * 认不出的文案按未设置处理，绝不假装已设定。
     */
    fun timerState(timerLabel: String): TimerState = when {
        timerLabel == "播完本集" -> TimerState.END_OF_EPISODE
        Regex("""\d+:\d{2}""").matches(timerLabel.trim()) -> TimerState.COUNTDOWN
        else -> TimerState.OFF
    }

    /** 定时键面值：未设置直说，倒计时/播完本集原样透传。 */
    fun timerValueLabel(timerLabel: String): String =
        if (timerState(timerLabel) == TimerState.OFF) "未设置" else timerLabel.trim()


    /**
     * 定时快捷档选中：分钟档靠服务保存的所选分钟数判定（倒计时文案
     * 反推不出当初选的档）；自定义分钟不在快捷档内就不亮任何一档，
     * 当前值由状态舱倒计时明说。播完本集亮末档。
     */
    fun timerQuickSelectedIndex(timerLabel: String, selectedMinutes: Int): Int =
        when (timerState(timerLabel)) {
            TimerState.END_OF_EPISODE -> timerQuickMinutes.size
            TimerState.COUNTDOWN -> timerQuickMinutes.indexOf(selectedMinutes)
            TimerState.OFF -> -1
        }

    /** 当前内核短标签（面板行值/弹窗标题共用，不编造）。 */
    fun kernelDisplayLabel(kernelId: String): String = when (kernelId.lowercase()) {
        "mpv" -> "MPV"
        "ijk" -> "IJK"
        "auto" -> "自动"
        else -> "Media3"
    }

    /** 跳过片头片尾行值：双 0 明说未设置，不摆「0 秒 / 0 秒」。 */
    fun skipValueLabel(introSeconds: Int, outroSeconds: Int): String =
        if (introSeconds <= 0 && outroSeconds <= 0) "未设置"
        else "片头 ${introSeconds.coerceAtLeast(0)} 秒 / 片尾 ${outroSeconds.coerceAtLeast(0)} 秒"

    /**
     * 轨道行当前值：只认真实轨道状态。IJK/MPV 适配层不暴露轨道表，
     * 明说不提供（不冒充无轨道）；Media3 无轨明说无可用轨道；
     * 固定轨与自动选中分开标注，视频轨自动档叫自适应。
     */
    fun trackStateLabel(kernelId: String, availableCount: Int,
        selectedLabel: String, pinned: Boolean, disabled: Boolean,
        automaticLabel: String = "自动"): String = when {
        kernelId.lowercase() !in setOf("exo", "exo-media3") -> "该内核不提供轨道列表"
        availableCount <= 0 -> "无可用轨道"
        disabled -> "已关闭"
        pinned -> if (selectedLabel.isBlank()) "已固定" else "已固定 · $selectedLabel"
        selectedLabel.isBlank() -> automaticLabel
        else -> "$automaticLabel · $selectedLabel"
    }

    /** 内核当前判定：exo 与 exo-media3 是同一内核的两个 id，别名等价。 */
    fun isCurrentKernel(capabilityId: String, currentId: String): Boolean =
        capabilityId == currentId ||
            (capabilityId == "exo" && currentId == "exo-media3") ||
            (capabilityId == "exo-media3" && currentId == "exo")

    /** 内核行副文案：停用/未就绪说清原因，可用时透传能力说明。 */
    fun kernelDetail(enabled: Boolean, available: Boolean, detail: String): String = when {
        !enabled -> "内核插件已停用，在插件中心启用后可选"
        !available -> "运行依赖暂未就绪"
        else -> detail
    }

    /** 倍速对话框输入框初值：1.0 显示成 1，1.25 原样，不带多余零。 */
    fun speedInputText(value: Float): String =
        if (!value.isFinite()) "1"
        else "%.2f".format(java.util.Locale.ROOT, value).trimEnd('0').trimEnd('.')

    /**
     * 弹幕聚合状态一行：开关、启用地址、协议全是真实值；
     * 未保存地址时明说暂用本机口，不装作已连上远程。
     */
    fun danmakuAggregateLabel(enabled: Boolean, activeLabel: String,
        protocolLabel: String, localHost: String): String = when {
        !enabled -> "已关闭 · 开启后按片名集号自动匹配"
        activeLabel.isBlank() -> "已启用 · 未保存地址，暂用本机 $localHost"
        else -> "已启用 · $activeLabel · $protocolLabel"
    }
}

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

    /** 优化47 五页签（回 0.16.37 形态）：顺序固定，面板与单测同源。 */
    val tabLabels = listOf("播放", "画面", "声音字幕", "屏显", "弹幕")
    fun tabIndex(raw: Int): Int = raw.coerceIn(0, tabLabels.lastIndex)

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
     * 面板头状态摘要：倍速 · 比例 · 弹幕 · 定时，四项全是真实当前值，
     * 打开面板不用滚动就知道现在什么状态。
     */
    fun summaryLine(speedLabel: String, resizeMode: Int, danmakuOn: Boolean,
        timerLabel: String): String {
        val timer = when (timerState(timerLabel)) {
            TimerState.OFF -> "定时未设"
            TimerState.END_OF_EPISODE -> "播完本集关闭"
            TimerState.COUNTDOWN -> "定时 ${timerLabel.trim()}"
        }
        return "$speedLabel · ${ratioLabel(resizeMode)} · " +
            "弹幕${if (danmakuOn) "开" else "关"} · $timer"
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

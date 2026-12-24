package dev.yingzhou.app.ui.upgrade20261224

/**
 * 去色可认验收规则（总案第一节第 1 条、验收第 1 条）：
 * 去色截图仍能认出在看什么、从哪播、播到哪集、下一步按哪里，才算升级。
 * 纯判定层：输入为页面自查信号，输出通过与否及缺项清单。
 */
object GrayscaleAcceptance {

    /**
     * 页面去色信号。全部以文字/结构表达，不靠颜色单独传意：
     * - hasTitleText：标题文字可见（在看什么）
     * - hasSourceLabel：来源/线路标识可见（从哪播）
     * - hasEpisodeLabel：当前集号文字可见（播到哪集；直播为频道名、音乐为曲名）
     * - hasPrimaryActionLabel：主操作带文字标签（下一步按哪里）
     * - reliesOnColorOnly：任一关键状态只靠颜色区分（违规项）
     */
    data class GrayscaleSignals(
        val hasTitleText: Boolean,
        val hasSourceLabel: Boolean,
        val hasEpisodeLabel: Boolean,
        val hasPrimaryActionLabel: Boolean,
        val reliesOnColorOnly: Boolean = false,
    )

    data class GrayscaleVerdict(
        val pass: Boolean,
        val missing: List<String>,
    )

    /** 验收清单（真机去色截图逐条核对用）。 */
    fun checklist(): List<String> = listOf(
        "去色后能认出在看什么（标题文字）",
        "去色后能认出从哪播（来源/线路标识）",
        "去色后能认出播到哪集（集号/频道/曲名文字）",
        "去色后能认出下一步按哪里（主操作文字标签）",
        "关键状态不只靠颜色区分（高亮带文字或描边）",
        "评分带来源与量纲，缺失项收起不留空位",
        "无编造点赞/评论/播放量",
    )

    /** 判定：四项可认且不只靠颜色才通过；缺项逐条列出。 */
    fun evaluate(signals: GrayscaleSignals): GrayscaleVerdict {
        val missing = mutableListOf<String>()
        if (!signals.hasTitleText) missing += "标题文字不可认"
        if (!signals.hasSourceLabel) missing += "来源标识不可认"
        if (!signals.hasEpisodeLabel) missing += "集号/频道/曲名不可认"
        if (!signals.hasPrimaryActionLabel) missing += "主操作标签不可认"
        if (signals.reliesOnColorOnly) missing += "关键状态只靠颜色区分"
        return GrayscaleVerdict(pass = missing.isEmpty(), missing = missing)
    }

    /**
     * 按形态给出集号位应承载的文字类型：
     * 长视频/短剧为集号，直播为频道名，音乐为曲名。
     */
    fun episodeSlotLabelKind(form: PlaybackForm): String = when (form) {
        PlaybackForm.LONG_VIDEO_RICH, PlaybackForm.LONG_VIDEO_NATIVE,
        PlaybackForm.SHORT_DRAMA -> "集号"
        PlaybackForm.LIVE -> "频道名"
        PlaybackForm.MUSIC -> "曲名"
    }
}

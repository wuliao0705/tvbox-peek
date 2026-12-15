package dev.yingzhou.app.gapfix

/**
 * 区块内容四态判定（纯逻辑）：防白屏的统一口径。
 *
 * 背景：影视/直播/短剧/音乐/TG/网盘/阅读各区块各自处理
 * 加载/空/错/有数据，常见事故是刷新失败把已有内容清空变白屏、
 * 或源返回空分类时整页空白无任何可点入口。
 * 规则：有旧数据时刷新失败/返回空都保留旧数据只给提示条；
 * 无数据时错误与空必须给出可点动作（重试/换源/去设置）。
 */
object ContentState {

    enum class Ui { LOADING, CONTENT, CONTENT_STALE, EMPTY, ERROR }

    data class Input(
        val loading: Boolean,
        val itemCount: Int,
        val hasError: Boolean,
        /** 是否曾经成功加载过（区分首次空与刷新后变空）。 */
        val everLoaded: Boolean = false,
    )

    data class Decision(
        val ui: Ui,
        /** 是否显示重试/换源等可点动作。 */
        val showActions: Boolean,
        /** 是否显示顶部提示条（旧数据仍在屏上时）。 */
        val showBanner: Boolean,
        val message: String,
    )

    fun decide(input: Input): Decision {
        val hasItems = input.itemCount > 0
        return when {
            hasItems && input.hasError ->
                Decision(Ui.CONTENT_STALE, showActions = true, showBanner = true,
                    message = "刷新失败，正在显示上次内容")
            hasItems ->
                Decision(Ui.CONTENT, showActions = false, showBanner = false, message = "")
            input.loading ->
                Decision(Ui.LOADING, showActions = false, showBanner = false, message = "加载中")
            input.hasError ->
                Decision(Ui.ERROR, showActions = true, showBanner = false,
                    message = "加载失败，可重试或换源")
            input.everLoaded ->
                Decision(Ui.EMPTY, showActions = true, showBanner = false,
                    message = "该源暂无内容，可换源或刷新")
            else ->
                Decision(Ui.EMPTY, showActions = true, showBanner = false,
                    message = "暂无内容，先添加接口/源")
        }
    }
}

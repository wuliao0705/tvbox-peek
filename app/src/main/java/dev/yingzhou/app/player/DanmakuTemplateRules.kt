package dev.yingzhou.app.player

import java.net.URLEncoder

/**
 * 弹幕设置（2026-12-24 预览核对补齐）纯逻辑：
 * 自定义 API 模板 {title}/{episode} 占位替换、屏蔽词解析、
 * 类型过滤（滚动/顶部/底部/彩色）与既有过滤规则的映射。
 * 显示/颜色/过滤改动即时生效，不重新加载弹幕；
 * 操作控件不影响弹幕滚动（既有 danmakuBehindControls 口径）。
 */
object DanmakuTemplateRules {
    /** 模板是否可用：http(s) 开头且含 {title} 占位（集数占位可选）。 */
    fun isValidTemplate(template: String): Boolean {
        val value = template.trim()
        return (value.startsWith("http://") || value.startsWith("https://")) &&
            "{title}" in value && value.none { it.isWhitespace() }
    }

    /** 展开模板：片名/集数 URL 编码后替换，集数缺失替换为空。 */
    fun expand(template: String, title: String, episode: String?): String {
        fun enc(v: String) = URLEncoder.encode(v, "UTF-8").replace("+", "%20")
        return template.trim()
            .replace("{title}", enc(title.trim()))
            .replace("{episode}", enc(episode?.trim().orEmpty()))
    }

    /** 屏蔽词输入解析：逗号/中文逗号/换行分隔，去空去重保序。 */
    fun parseBlockedWords(input: String): List<String> =
        input.split(',', '，', '\n', ';', '；')
            .map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    fun blockedWordsText(words: List<String>): String = words.joinToString("，")

    /**
     * 类型过滤四开关 → 既有 blockedModes（弹幕模式：1滚动 4底部 5顶部，
     * 彩色为颜色非模式，由显示层 useOriginalColors 承接，不进模式集）。
     */
    fun blockedModes(showScrolling: Boolean, showTop: Boolean,
        showBottom: Boolean): Set<Int> = buildSet {
        if (!showScrolling) add(1)
        if (!showBottom) add(4)
        if (!showTop) add(5)
    }
}

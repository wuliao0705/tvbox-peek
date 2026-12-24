package dev.yingzhou.app.data

import android.content.Context

/**
 * 徽章设置（2026-12-24 预览核对补齐）：分级标识 / 样式排版 / 大小 /
 * 每行最多 / 无识别隐藏 / 多包同时匹配。只显示真实识别到的，
 * 不编造分级；无识别时按开关隐藏徽章行，不摆空徽章。
 */
enum class BadgeRatingSystem(val title: String) {
    TAIWAN("台湾分级"), US("美国分级"), NONE("不显示");

    companion object {
        fun of(name: String?): BadgeRatingSystem =
            entries.firstOrNull { it.name == name } ?: TAIWAN
    }
}

enum class BadgeStyle(val title: String) {
    GLASS("液态玻璃"), SOLID("实心"), OUTLINE("描边");

    companion object {
        fun of(name: String?): BadgeStyle =
            entries.firstOrNull { it.name == name } ?: GLASS
    }
}

enum class BadgeLayout(val title: String) {
    SINGLE_ROW("单排"), DOUBLE_ROW("双排"), CAROUSEL("轮播");

    companion object {
        fun of(name: String?): BadgeLayout =
            entries.firstOrNull { it.name == name } ?: SINGLE_ROW
    }
}

data class BadgeSettings(
    val ratingSystem: BadgeRatingSystem = BadgeRatingSystem.TAIWAN,
    val style: BadgeStyle = BadgeStyle.GLASS,
    val layout: BadgeLayout = BadgeLayout.SINGLE_ROW,
    /** 徽章字号 px（预览滑杆），钳 9..16。 */
    val sizePx: Int = 11,
    /** 每行最多枚数，钳 1..8。 */
    val perRow: Int = 4,
    val hideWhenEmpty: Boolean = true,
    /** 多包同时匹配：开=已启用包一起识别去重，关=只用优先级最高的一包。 */
    val multiPack: Boolean = true,
) {
    fun normalized(): BadgeSettings = copy(
        sizePx = sizePx.coerceIn(9, 16), perRow = perRow.coerceIn(1, 8))

    /** 按每行上限截断并去重（保序）；无识别返回空，调用方按 hideWhenEmpty 隐藏整行。 */
    fun apply(badges: List<String>): List<String> =
        badges.distinct().take(normalized().perRow)

    fun rowVisible(badges: List<String>): Boolean =
        badges.isNotEmpty() || !hideWhenEmpty

    companion object {
        val DEFAULT = BadgeSettings()
    }
}

/** 进程内当前徽章设置：设置页写入即同步，徽章渲染处读它。 */
object BadgeSettingsState {
    @Volatile var current: BadgeSettings = BadgeSettings.DEFAULT
}

class BadgeSettingsStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("badge-settings", Context.MODE_PRIVATE)

    fun read(): BadgeSettings = BadgeSettings(
        ratingSystem = BadgeRatingSystem.of(prefs.getStringSafe("rating", null)),
        style = BadgeStyle.of(prefs.getStringSafe("style", null)),
        layout = BadgeLayout.of(prefs.getStringSafe("layout", null)),
        sizePx = prefs.getIntSafe("sizePx", 11),
        perRow = prefs.getIntSafe("perRow", 4),
        hideWhenEmpty = prefs.getBooleanSafe("hideWhenEmpty", true),
        multiPack = prefs.getBooleanSafe("multiPack", true),
    ).normalized().also { BadgeSettingsState.current = it }

    fun write(value: BadgeSettings) {
        val v = value.normalized()
        prefs.edit()
            .putString("rating", v.ratingSystem.name)
            .putString("style", v.style.name)
            .putString("layout", v.layout.name)
            .putInt("sizePx", v.sizePx).putInt("perRow", v.perRow)
            .putBoolean("hideWhenEmpty", v.hideWhenEmpty)
            .putBoolean("multiPack", v.multiPack).apply()
        BadgeSettingsState.current = v
    }
}

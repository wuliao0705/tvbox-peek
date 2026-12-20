package dev.yingzhou.app.reader

import android.content.Context
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import dev.yingzhou.app.themes.ThemeColors
import dev.yingzhou.app.themes.ThemeLibrary
import dev.yingzhou.app.ui.appearance.AppearanceStore
import dev.yingzhou.app.ui.applyAccentColorScheme
import dev.yingzhou.app.ui.yingzhouThemeColorScheme
import java.util.Calendar
import java.util.Locale

// 作者：无聊
// 阅读配色跟随投影：阅读是 Archive(Legado) 独立 Activity，读默认
// SharedPreferences 里的旧主题 prefs。此前只投影 themeMode，用户在
// Archive 里留下的旧主题色与映舟日夜混搭（深色下浅筛选条白字、白卡
// 白字、空书架黑字深底）。进阅读前把映舟当前活动主题的日/夜两套
// ColorScheme（与 Theme.kt 根主题同一口径：yingzhouThemeColorScheme
// + applyAccentColorScheme，customLight/customDark 同样解码）整套
// 写入 Archive 键，旧背景图残留一并清掉（壁纸 App 内已禁用，阅读
// 不带旧图）。键名/类型按 archive PreferKey 与 ThemeConfig.applyConfig
// 核实：colorPrimary 系（含 Night）是 Int，其余颜色是 #AARRGGBB
// 字符串（toThemeColorIntOrNull 接受），themeMode 是字符串。

object ArchiveThemeProjection {

    /** 把映舟当前外观投影到 Archive 默认 prefs；调用方负责兜底异常。 */
    fun apply(context: Context) {
        val appearance = AppearanceStore.get(context).state.value
        val library = ThemeLibrary.get(context).state.value
        val selected = library.themes.firstOrNull { it.key == library.active }?.manifest
        fun scheme(dark: Boolean): ColorScheme {
            val base = yingzhouThemeColorScheme(
                selected, dark,
                fallbackPalette = appearance.palette,
                customColors = ThemeColors.decode(
                    if (dark) appearance.customDark else appearance.customLight
                )
            )
            return applyAccentColorScheme(base, appearance.accent, dark)
        }
        val entries = prefsEntries(
            themeMode = appearance.themeMode,
            hourOfDay = Calendar.getInstance().get(Calendar.HOUR_OF_DAY),
            light = scheme(dark = false),
            dark = scheme(dark = true)
        )
        val editor = context
            .getSharedPreferences(context.packageName + "_preferences", Context.MODE_PRIVATE)
            .edit()
        for ((key, value) in entries) {
            when (value) {
                is Int -> editor.putInt(key, value)
                is String -> editor.putString(key, value)
                is Boolean -> editor.putBoolean(key, value)
            }
        }
        editor.apply()
    }

    /**
     * 纯键映射（可单测）：themeMode 沿用现有口径 light=1/dark=2/
     * schedule 按时（19 点至次日 7 点为夜）/其余（system）=0。
     * accent 取 primary：映舟选中态由 primary/secondaryContainer
     * 派生，且 applyAccentColorScheme 里 tertiary 本就等于 primary，
     * 两者一致时取 primary 不引入第二套强调色。
     */
    internal fun prefsEntries(
        themeMode: String,
        hourOfDay: Int,
        light: ColorScheme,
        dark: ColorScheme
    ): Map<String, Any> {
        val entries = LinkedHashMap<String, Any>()
        entries["themeMode"] = when (themeMode) {
            "light" -> "1"
            "dark" -> "2"
            "schedule" -> if (hourOfDay >= 19 || hourOfDay < 7) "2" else "1"
            else -> "0"
        }
        // 30 底栏夜航口径：悬浮玻璃胶囊、无额外搜索钮，覆盖旧偏好残留。
        entries["bottomBarLayoutMode"] = "floating"
        entries["bottomBarEffectMode"] = "glass"
        entries["floatingBottomBarHideSearch"] = true
        putScheme(entries, light, night = false)
        putScheme(entries, dark, night = true)
        return entries
    }

    private fun putScheme(entries: MutableMap<String, Any>, scheme: ColorScheme, night: Boolean) {
        // 日间键无后缀，夜间键后缀 Night；字体色后缀 _night（PreferKey 原样）。
        val suffix = if (night) "Night" else ""
        val fontSuffix = if (night) "_night" else ""
        entries["durThemeName$suffix"] = "映舟"
        entries["colorPrimary$suffix"] = scheme.primary.toArgb()
        entries["colorAccent$suffix"] = scheme.primary.toArgb()
        entries["colorBackground$suffix"] = scheme.background.toArgb()
        entries["colorBottomBackground$suffix"] = scheme.surface.toArgb()
        entries["ui_font_color$fontSuffix"] = scheme.onSurface.hex()
        entries["title_font_color$fontSuffix"] = scheme.onSurface.hex()
        entries["themeCardColor$suffix"] = scheme.surface.hex()
        entries["themeMutedColor$suffix"] = scheme.surfaceVariant.hex()
        entries["themeSearchFieldBackgroundColor$suffix"] = scheme.surfaceVariant.hex()
        entries["themeTabBackgroundColor$suffix"] = scheme.surfaceVariant.hex()
        entries["themeShelfColor$suffix"] = scheme.background.hex()
        // 背景图残留清掉：键名按 PreferKey（bookInfoBackgroundImage，
        // 不是 bookInfoBgImage），置空串与 ThemeConfig 无图时一致。
        entries["backgroundImage$suffix"] = ""
        entries["bookInfoBackgroundImage$suffix"] = ""
        entries["panelBackgroundImage$suffix"] = ""
        entries["panelBorderColor$suffix"] = ""
    }

    private fun Color.hex(): String =
        String.format(Locale.ROOT, "#%08X", toArgb())
}

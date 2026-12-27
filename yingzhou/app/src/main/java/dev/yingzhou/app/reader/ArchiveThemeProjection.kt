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
// 写入 Archive 键。映舟当前壁纸同步到阅读书架/发现/书源等主页面
// 背景（Archive backgroundImage 通道）；正文 Activity 本身 imageBg=false，
// 恒纯色纸面，不吃这张图。书籍详情/面板旧图残留仍清掉。键名/类型按 archive PreferKey 与 ThemeConfig.applyConfig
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
            bottomBarStyle = if (appearance.glassEnabled) appearance.bottomBarStyle else "minimal",
            bottomBarLabelMode = appearance.bottomBarLabelMode,
            bottomBarIconSize = appearance.bottomBarIconSize,
            bottomBarSelectedTile = appearance.bottomBarSelectedTile,
            hourOfDay = Calendar.getInstance().get(Calendar.HOUR_OF_DAY),
            // 阅读壁纸开关（壁纸页「阅读页用壁纸」）：关时不带图进阅读，
            // 书架/发现/书源回纯色；正文恒纯色不受此开关影响。
            wallpaperPath = appearance.activeWallpaperPath
                ?.takeIf { java.io.File(it).isFile }
                ?.takeIf { ReaderUiPreferences(context).useAppWallpaper },
            wallpaperOpacity = appearance.wallpaperOpacity,
            wallpaperBlur = appearance.wallpaperBlur,
            wallpaperScrim = appearance.wallpaperScrim,
            blockOpacity = appearance.blockOpacity,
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
        bottomBarStyle: String = "liquid",
        bottomBarLabelMode: String = "icon-text",
        bottomBarIconSize: String = "normal",
        bottomBarSelectedTile: Boolean = true,
        wallpaperPath: String? = null,
        wallpaperOpacity: Float = 1f,
        wallpaperBlur: Float = 0f,
        wallpaperScrim: Float = 0f,
        // 区块清晰度：有壁纸时烘进阅读卡/静默面颜色的 alpha（保底 .35
        // 与主 App 密集面同口径），阅读区块随滑杆透出壁纸；无壁纸恒实色。
        blockOpacity: Float = 1f,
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
        // 阅读底栏与主界面同一逻辑：悬浮 dock、无额外搜索钮；样式/显示方式/
        // 图标大小/选中彩色块全部跟随「底部导航栏」设计设置投影，不再恒液态。
        entries["bottomBarLayoutMode"] = "floating"
        entries["bottomBarEffectMode"] = when (bottomBarStyle) {
            "frosted" -> "frosted"
            "minimal" -> "solid"
            else -> "glass"
        }
        entries["yzBottomBarStyle"] =
            bottomBarStyle.takeIf { it in setOf("liquid", "frosted", "minimal") } ?: "liquid"
        entries["yzBottomBarLabelMode"] =
            bottomBarLabelMode.takeIf { it in setOf("icon-text", "icon", "text") } ?: "icon-text"
        entries["yzBottomBarIconSize"] =
            bottomBarIconSize.takeIf { it in setOf("small", "normal", "large") } ?: "normal"
        entries["yzBottomBarSelectedTile"] = bottomBarSelectedTile
        entries["floatingBottomBarHideSearch"] = true
        putScheme(entries, light, night = false, wallpaperPath,
            wallpaperOpacity, wallpaperBlur, wallpaperScrim, blockOpacity)
        putScheme(entries, dark, night = true, wallpaperPath,
            wallpaperOpacity, wallpaperBlur, wallpaperScrim, blockOpacity)
        return entries
    }

    private fun putScheme(
        entries: MutableMap<String, Any>, scheme: ColorScheme, night: Boolean,
        wallpaperPath: String?, wallpaperOpacity: Float,
        wallpaperBlur: Float, wallpaperScrim: Float, blockOpacity: Float
    ) {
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
        // 区块清晰度烘进卡/静默/搜索/页签面 alpha：阅读区块与主 App
        // 同滑杆透出壁纸；无壁纸（或阅读壁纸关）恒实色不改变旧观感。
        val blockAlpha = if (wallpaperPath == null) 1f
            else blockOpacity.coerceIn(.35f, 1f)
        entries["yzBlockAlpha$suffix"] = (blockAlpha * 100).toInt().coerceIn(0, 100)
        entries["themeCardColor$suffix"] = scheme.surface.copy(alpha = blockAlpha).hex()
        entries["themeMutedColor$suffix"] =
            scheme.surfaceVariant.copy(alpha = blockAlpha).hex()
        entries["themeSearchFieldBackgroundColor$suffix"] =
            scheme.surfaceVariant.copy(alpha = blockAlpha).hex()
        entries["themeTabBackgroundColor$suffix"] =
            scheme.surfaceVariant.copy(alpha = blockAlpha).hex()
        entries["themeShelfColor$suffix"] = scheme.background.hex()
        // 壁纸只进阅读主页面背景：书架/发现走 MainActivity 背景层，
        // 书源等子页走 BaseActivity decor 背景；正文 imageBg=false 纯色。
        // 日夜处理与映舟其它页同一口径（夜间压暗+黑遮罩+至少 6 模糊，
        // 日间白遮罩提亮），alpha/遮罩以 Int 百分比/ARGB 投影给 Archive。
        val treatment = dev.yingzhou.app.ui.appearance.wallpaperTreatment(
            night, wallpaperOpacity, wallpaperScrim, wallpaperBlur)
        entries["backgroundImage$suffix"] = wallpaperPath.orEmpty()
        entries["backgroundImage${suffix}Blurring"] =
            if (wallpaperPath == null) 0 else treatment.blur.toInt().coerceIn(0, 25)
        entries["backgroundImage${suffix}Crop"] = ""
        entries["yzWallpaperAlpha$suffix"] =
            if (wallpaperPath == null) 100 else (treatment.opacity * 100).toInt().coerceIn(0, 100)
        entries["yzWallpaperScrim$suffix"] = if (wallpaperPath == null) 0 else
            ((treatment.scrim * 255).toInt().coerceIn(0, 255) shl 24) or
                if (night) 0x000000 else 0xFFFFFF
        // 书籍详情/面板不带图，旧残留清掉。
        entries["bookInfoBackgroundImage$suffix"] = ""
        entries["panelBackgroundImage$suffix"] = ""
        entries["panelBorderColor$suffix"] = ""
        // 正文跟随色（17）：Archive 正文底/字色在 readConfig 预设里，
        // 此前不投影导致夜航紫外壳配出厂灰底（#3C3F43）正文。投影只写
        // 目标色，Archive 侧仅当当前预设仍是出厂色时才替换，用户自选
        // 正文色/背景图不被覆盖。日间向纸色靠拢护眼，夜间在主题底上
        // 再压深一档（深而不灰、保留主题色相），字色向底色柔化防眩光。
        val readBg = if (night) {
            blend(scheme.background, 0xFF000000, 0.18f)
        } else {
            blend(scheme.background, 0xFFF6EFE0, 0.45f)
        }
        val readText = blend(scheme.onSurface, readBg.toArgb().toLong(), if (night) 0.14f else 0.08f)
        entries["yzReadBg$suffix"] = readBg.hex()
        entries["yzReadText$suffix"] = readText.hex()
        entries["yzReadAccent$suffix"] = scheme.primary.hex()
    }

    private fun blend(color: Color, target: Long, amount: Float): Color = Color(
        dev.yingzhou.app.ui.appearance.blendInk(color.toArgb().toLong(), target, amount).toInt()
    )

    private fun Color.hex(): String =
        String.format(Locale.ROOT, "#%08X", toArgb())
}

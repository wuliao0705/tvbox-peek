package dev.yingzhou.app.reader

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 阅读配色投影键映射：类型/日夜后缀/清图残留与 Archive PreferKey 对齐。 */
class ArchiveThemeProjectionTest {
    private val light = lightColorScheme(
        primary = Color(0xFF2563EB), background = Color(0xFFF7F8FA),
        surface = Color(0xFFFFFFFF), surfaceVariant = Color(0xFFE8ECF2),
        onSurface = Color(0xFF14181F)
    )
    private val dark = darkColorScheme(
        primary = Color(0xFF8FB4FF), background = Color(0xFF10141A),
        surface = Color(0xFF1C2026), surfaceVariant = Color(0xFF2A3038),
        onSurface = Color(0xFFF2F4F8)
    )

    @Test fun themeModeMapping() {
        fun mode(themeMode: String, hour: Int) =
            ArchiveThemeProjection.prefsEntries(themeMode, hour, light = light, dark = dark)["themeMode"]
        assertEquals("1", mode("light", 23))
        assertEquals("2", mode("dark", 12))
        assertEquals("0", mode("system", 23))
        assertEquals("2", mode("schedule", 19))
        assertEquals("2", mode("schedule", 6))
        assertEquals("1", mode("schedule", 7))
        assertEquals("1", mode("schedule", 18))
    }

    @Test fun dayNightKeysTypesAndValues() {
        val entries = ArchiveThemeProjection.prefsEntries("dark", 12, light = light, dark = dark)
        // 主色四键是 Int（ThemeConfig.putPrefInt），accent 与 primary 一致。
        assertEquals(light.primary.toArgb(), entries["colorPrimary"])
        assertEquals(light.primary.toArgb(), entries["colorAccent"])
        assertEquals(light.background.toArgb(), entries["colorBackground"])
        assertEquals(light.surface.toArgb(), entries["colorBottomBackground"])
        assertEquals(dark.primary.toArgb(), entries["colorPrimaryNight"])
        assertEquals(dark.primary.toArgb(), entries["colorAccentNight"])
        assertEquals(dark.background.toArgb(), entries["colorBackgroundNight"])
        assertEquals(dark.surface.toArgb(), entries["colorBottomBackgroundNight"])
        // 扩展色与字体色是 #AARRGGBB 字符串。
        assertEquals("#FF14181F", entries["ui_font_color"])
        assertEquals("#FF14181F", entries["title_font_color"])
        assertEquals("#FFF2F4F8", entries["ui_font_color_night"])
        assertEquals("#FFF2F4F8", entries["title_font_color_night"])
        assertEquals("#FFFFFFFF", entries["themeCardColor"])
        assertEquals("#FFE8ECF2", entries["themeMutedColor"])
        assertEquals("#FFE8ECF2", entries["themeSearchFieldBackgroundColor"])
        assertEquals("#FFE8ECF2", entries["themeTabBackgroundColor"])
        assertEquals("#FFF7F8FA", entries["themeShelfColor"])
        assertEquals("#FF1C2026", entries["themeCardColorNight"])
        assertEquals("#FF2A3038", entries["themeMutedColorNight"])
        assertEquals("#FF2A3038", entries["themeSearchFieldBackgroundColorNight"])
        assertEquals("#FF2A3038", entries["themeTabBackgroundColorNight"])
        assertEquals("#FF10141A", entries["themeShelfColorNight"])
        assertEquals("映舟", entries["durThemeName"])
        assertEquals("映舟", entries["durThemeNameNight"])
    }

    @Test fun backgroundImageResidueCleared() {
        val entries = ArchiveThemeProjection.prefsEntries("system", 12, light = light, dark = dark)
        for (key in listOf(
            "backgroundImage", "backgroundImageNight",
            "bookInfoBackgroundImage", "bookInfoBackgroundImageNight",
            "panelBackgroundImage", "panelBackgroundImageNight",
            "panelBorderColor", "panelBorderColorNight"
        )) assertEquals(key, "", entries[key])
        // themeMode + 底栏 7 键 + 日/夜各 24 键（含 yzBlockAlpha），不多不少。
        assertEquals("floating", entries["bottomBarLayoutMode"])
        assertEquals("glass", entries["bottomBarEffectMode"])
        assertEquals("icon-text", entries["yzBottomBarLabelMode"])
        assertEquals("normal", entries["yzBottomBarIconSize"])
        assertEquals(true, entries["yzBottomBarSelectedTile"])
        assertEquals(true, entries["floatingBottomBarHideSearch"])
        assertEquals("liquid", entries["yzBottomBarStyle"])
        assertEquals(56, entries.size)
    }

    @Test fun bottomBarDesignProjection() {
        val frosted = ArchiveThemeProjection.prefsEntries(
            "dark", 12, light = light, dark = dark,
            bottomBarStyle = "frosted", bottomBarLabelMode = "icon",
            bottomBarIconSize = "large", bottomBarSelectedTile = false)
        assertEquals("frosted", frosted["bottomBarEffectMode"])
        assertEquals("icon", frosted["yzBottomBarLabelMode"])
        assertEquals("large", frosted["yzBottomBarIconSize"])
        assertEquals(false, frosted["yzBottomBarSelectedTile"])
        val minimal = ArchiveThemeProjection.prefsEntries(
            "dark", 12, light = light, dark = dark, bottomBarStyle = "minimal",
            bottomBarLabelMode = "bogus", bottomBarIconSize = "bogus")
        assertEquals("solid", minimal["bottomBarEffectMode"])
        assertEquals("icon-text", minimal["yzBottomBarLabelMode"])
        assertEquals("normal", minimal["yzBottomBarIconSize"])
    }

    @Test fun readBodyFollowColors() {
        val entries = ArchiveThemeProjection.prefsEntries("dark", 12, light = light, dark = dark)
        // 日间纸感：主题底向纸色混 45%，字色向底柔化 8%。
        assertEquals("#FFF7F4EE", entries["yzReadBg"])
        assertEquals("#FF262A30", entries["yzReadText"])
        assertEquals("#FF2563EB", entries["yzReadAccent"])
        // 夜间深而不灰：主题底压深 18% 保留色相，字色柔化 14% 防眩光。
        assertEquals("#FF0D1015", entries["yzReadBgNight"])
        assertEquals("#FFD2D4D8", entries["yzReadTextNight"])
        assertEquals("#FF8FB4FF", entries["yzReadAccentNight"])
    }

    @Test fun wallpaperProjectedToMainPagesOnly() {
        val entries = ArchiveThemeProjection.prefsEntries(
            "dark", 12, light = light, dark = dark,
            wallpaperPath = "/data/wallpaper.jpg",
            wallpaperOpacity = .78f, wallpaperBlur = 4f, wallpaperScrim = .12f,
            blockOpacity = .5f)
        // 书架/发现/书源背景日夜同图；夜间压暗+黑遮罩+模糊至少 6。
        assertEquals("/data/wallpaper.jpg", entries["backgroundImage"])
        assertEquals("/data/wallpaper.jpg", entries["backgroundImageNight"])
        assertEquals(78, entries["yzWallpaperAlpha"])
        assertEquals(56, entries["yzWallpaperAlphaNight"])
        assertEquals(4, entries["backgroundImageBlurring"])
        assertEquals(6, entries["backgroundImageNightBlurring"])
        // 正文/书籍详情/面板不带图（正文 Activity 另有 imageBg=false）。
        assertEquals("", entries["bookInfoBackgroundImage"])
        assertEquals("", entries["panelBackgroundImageNight"])
        // 区块清晰度 .5 烘进阅读卡色 alpha（0x80），日夜同值。
        assertEquals(50, entries["yzBlockAlpha"])
        assertEquals(50, entries["yzBlockAlphaNight"])
        assertTrue(entries["themeCardColor"] in setOf("#80FFFFFF", "#7FFFFFFF"))
        assertTrue(entries["themeCardColorNight"] in setOf("#801C2026", "#7F1C2026"))
        // 无壁纸时卡色恒实色、yzBlockAlpha=100，不改变旧观感。
        val plain = ArchiveThemeProjection.prefsEntries(
            "dark", 12, light = light, dark = dark, blockOpacity = .5f)
        assertEquals(100, plain["yzBlockAlpha"])
        assertEquals("#FFFFFFFF", plain["themeCardColor"])
        // 滑杆拉到最低，阅读卡保底 .35（0x59）防文字看不见。
        val floor = ArchiveThemeProjection.prefsEntries(
            "dark", 12, light = light, dark = dark,
            wallpaperPath = "/data/wallpaper.jpg", blockOpacity = .05f)
        assertEquals(35, floor["yzBlockAlpha"])
        assertEquals("#59FFFFFF", floor["themeCardColor"])
    }
}

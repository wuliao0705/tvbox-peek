package dev.yingzhou.app.reader

import android.content.Context
import dev.yingzhou.app.player.PlaybackItem
import dev.yingzhou.app.data.getBooleanSafe
import dev.yingzhou.app.data.getFloatSafe
import dev.yingzhou.app.data.getIntSafe
import dev.yingzhou.app.data.getStringSafe

/**
 * 阅读工具存储：书签（按书）、替换净化规则（全局）、舒适设置（全局）。
 * 键只用 sourceId+vodId 哈希，不落章节 token/URL/请求头。
 */
class ReaderToolsStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("reader_tools_v1", Context.MODE_PRIVATE)

    private fun bookKey(item: PlaybackItem): String {
        val raw = item.sourceId + "\u0000" + item.vodId
        return "bookmarks_" + dev.yingzhou.app.data.HashHex.sha256Hex(raw)
    }

    fun bookmarks(item: PlaybackItem): List<ReaderBookmark> =
        BookmarkRules.decode(prefs.getStringSafe(bookKey(item), null))

    fun saveBookmarks(item: PlaybackItem, list: List<ReaderBookmark>) {
        prefs.edit().putString(bookKey(item), BookmarkRules.encode(BookmarkRules.sorted(list))).apply()
    }

    var replaceRules: List<ReplaceRule>
        get() = ReplaceRules.decode(prefs.getStringSafe("replace_rules", null))
        set(value) { prefs.edit().putString("replace_rules", ReplaceRules.encode(value)).apply() }

    var comfort: ReaderComfortSettings
        get() = ReaderComfortSettings(
            followSystemBrightness = prefs.getBooleanSafe("comfort_follow_brightness", true),
            brightness = prefs.getFloatSafe("comfort_brightness", 0.7f),
            autoFlipEnabled = prefs.getBooleanSafe("comfort_auto_flip", false),
            volumeKeyPage = prefs.getBooleanSafe("comfort_volume_key_page", true),
            autoFlipSeconds = prefs.getIntSafe("comfort_auto_flip_seconds", 20),
            rulerEnabled = prefs.getBooleanSafe("comfort_ruler_enabled", false),
            rulerPosition = prefs.getFloatSafe(
                "comfort_ruler_position", ReadingRulerRules.DEFAULT_POSITION),
            rulerHeightDp = prefs.getIntSafe(
                "comfort_ruler_height_dp", ReadingRulerRules.DEFAULT_HEIGHT_DP),
        ).normalized()
        set(value) {
            val clean = value.normalized()
            prefs.edit()
                .putBoolean("comfort_follow_brightness", clean.followSystemBrightness)
                .putFloat("comfort_brightness", clean.brightness)
                .putBoolean("comfort_auto_flip", clean.autoFlipEnabled)
                .putBoolean("comfort_volume_key_page", clean.volumeKeyPage)
                .putInt("comfort_auto_flip_seconds", clean.autoFlipSeconds)
                .putBoolean("comfort_ruler_enabled", clean.rulerEnabled)
                .putFloat("comfort_ruler_position", clean.rulerPosition)
                .putInt("comfort_ruler_height_dp", clean.rulerHeightDp)
                .apply()
        }
}

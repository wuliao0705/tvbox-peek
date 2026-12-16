package dev.yingzhou.app.reader

import android.content.Context
import dev.yingzhou.app.player.PlaybackItem
import java.security.MessageDigest

/**
 * 阅读工具存储：书签（按书）、替换净化规则（全局）、舒适设置（全局）。
 * 键只用 sourceId+vodId 哈希，不落章节 token/URL/请求头。
 */
class ReaderToolsStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("reader_tools_v1", Context.MODE_PRIVATE)

    private fun bookKey(item: PlaybackItem): String {
        val raw = item.sourceId + "\u0000" + item.vodId
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return "bookmarks_" + digest.joinToString("") { "%02x".format(it.toInt() and 255) }
    }

    fun bookmarks(item: PlaybackItem): List<ReaderBookmark> =
        BookmarkRules.decode(prefs.getString(bookKey(item), null))

    fun saveBookmarks(item: PlaybackItem, list: List<ReaderBookmark>) {
        prefs.edit().putString(bookKey(item), BookmarkRules.encode(BookmarkRules.sorted(list))).apply()
    }

    var replaceRules: List<ReplaceRule>
        get() = ReplaceRules.decode(prefs.getString("replace_rules", null))
        set(value) { prefs.edit().putString("replace_rules", ReplaceRules.encode(value)).apply() }

    var comfort: ReaderComfortSettings
        get() = ReaderComfortSettings(
            followSystemBrightness = prefs.getBoolean("comfort_follow_brightness", true),
            brightness = prefs.getFloat("comfort_brightness", 0.7f),
            autoFlipEnabled = prefs.getBoolean("comfort_auto_flip", false),
            autoFlipSeconds = prefs.getInt("comfort_auto_flip_seconds", 20),
        ).normalized()
        set(value) {
            val clean = value.normalized()
            prefs.edit()
                .putBoolean("comfort_follow_brightness", clean.followSystemBrightness)
                .putFloat("comfort_brightness", clean.brightness)
                .putBoolean("comfort_auto_flip", clean.autoFlipEnabled)
                .putInt("comfort_auto_flip_seconds", clean.autoFlipSeconds)
                .apply()
        }
}

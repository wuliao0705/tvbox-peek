package dev.yingzhou.app.reader

import android.content.Context
import dev.yingzhou.app.player.PlaybackItem

/** Reader UI state only. No resolved URLs, original tokens or source payloads are persisted. */
class ReaderUiPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("reader_ui_v2", Context.MODE_PRIVATE)
    var useAppWallpaper: Boolean
        get() = prefs.getBoolean("use_app_wallpaper", true)
        set(value) { prefs.edit().putBoolean("use_app_wallpaper", value).apply() }
    var textPaged: Boolean
        get() = prefs.getBoolean("text_paged", true)
        set(value) { prefs.edit().putBoolean("text_paged", value).apply() }

    // A previous explicit theme (including blue-white) wins over the new paper default.
    private val legacy = context.applicationContext.getSharedPreferences("reader_progress_v1", Context.MODE_PRIVATE)
    fun initialSettings(store: ReaderProgressStore): ReaderProgressStore.Settings = store.settings().let {
        if (legacy.contains("theme")) it else it.copy(theme = 3)
    }
    var daylight: Int
        get() = prefs.getInt("daylight", 3)
        set(value) { if (!InkReaderRules.night(value)) prefs.edit().putInt("daylight", value).apply() }
    var speed: Int
        get() = prefs.getInt("scroll_dp", 32).coerceIn(12, 72)
        set(value) { prefs.edit().putInt("scroll_dp", value.coerceIn(12, 72)).apply() }
    internal var zones: List<InkAction>
        get() = InkReaderRules.parseZones(prefs.getString("zones", null)) ?: InkReaderRules.defaultZones
        set(value) {
            require(value.size == 9 && InkAction.MENU in value)
            prefs.edit().putString("zones", value.joinToString(",") { it.name }).apply()
        }

    fun textOffset(item: PlaybackItem): Int? {
        val stable = key(item)
        val old = "text_" + ReadingChapterIdentity.legacyHash(item)
        if (!prefs.contains(stable) && prefs.contains(old)) {
            prefs.edit().putInt(stable, prefs.getInt(old, 0)).putLong("time_$stable", System.currentTimeMillis()).apply()
        }
        return if (prefs.contains(stable)) prefs.getInt(stable, 0) else null
    }
    /** Called while the old shelf snapshot still contains the original token, indexes and extend. */
    fun migrateChapter(previous: PlaybackItem, current: PlaybackItem) {
        if (previous.sourceId != current.sourceId || previous.vodId != current.vodId ||
            !ReadingChapterIdentity.same(current.sourceKind, current.vodId, previous.episodeToken, current.episodeToken)) return
        val stable = ReadingChapterIdentity.stableHash(current)?.let { "text_$it" } ?: return
        if (prefs.contains(stable)) return
        val old = "text_" + ReadingChapterIdentity.legacyHash(previous)
        if (prefs.contains(old)) prefs.edit().putInt(stable, prefs.getInt(old, 0))
            .putLong("time_$stable", System.currentTimeMillis()).apply()
    }
    fun saveTextOffset(item: PlaybackItem, offset: Int) {
        val key = key(item)
        val edit = prefs.edit().putInt(key, offset.coerceAtLeast(0)).putLong("time_$key", System.currentTimeMillis())
        prefs.all.filterKeys { it.startsWith("time_text_") }.entries.sortedByDescending { it.value as? Long ?: 0L }
            .drop(499).forEach { edit.remove(it.key).remove(it.key.removePrefix("time_")) }
        edit.apply()
    }
    /** Rich DOM UTF-16 anchors have their own namespace; never migrate/write plain-text offsets. */
    fun richOffset(item: PlaybackItem): Int? {
        val key = "rich_" + ReadingChapterIdentity.storageHash(item)
        return if (prefs.contains(key)) prefs.getInt(key, 0).coerceAtLeast(0) else null
    }
    fun saveRichOffset(item: PlaybackItem, offset: Int) {
        val key = "rich_" + ReadingChapterIdentity.storageHash(item)
        val edit = prefs.edit().putInt(key, offset.coerceAtLeast(0)).putLong("time_$key", System.currentTimeMillis())
        prefs.all.filterKeys { it.startsWith("time_rich_") }.entries.sortedByDescending { it.value as? Long ?: 0L }
            .drop(499).forEach { edit.remove(it.key).remove(it.key.removePrefix("time_")) }
        edit.apply()
    }
    private fun key(item: PlaybackItem): String = "text_" + ReadingChapterIdentity.storageHash(item)
}

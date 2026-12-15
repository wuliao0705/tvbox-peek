package dev.yingzhou.app.reader

import android.content.Context
import dev.yingzhou.app.player.PlaybackItem

/** Reader-only position/settings store: never writes video history or LibraryStore. */
class ReaderProgressStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("reader_progress_v1", Context.MODE_PRIVATE)
    data class Position(val index: Int = 0, val offset: Int = 0)
    data class Settings(val size: Float = 20f, val spacing: Float = 1.8f, val theme: Int = 0, val serif: Boolean = true, val horizontal: Boolean = false)
    fun position(item: PlaybackItem): Position {
        val stable = key(item)
        val old = "p_" + ReadingChapterIdentity.legacyHash(item)
        if (!prefs.contains(stable) && prefs.contains(old)) {
            prefs.edit().putString(stable, prefs.getString(old, "0,0"))
                .putLong("time_$stable", System.currentTimeMillis()).apply()
        }
        val value = prefs.getString(stable, "0,0").orEmpty().split(',')
        return Position(value.getOrNull(0)?.toIntOrNull()?.coerceAtLeast(0) ?: 0, value.getOrNull(1)?.toIntOrNull()?.coerceAtLeast(0) ?: 0)
    }
    fun save(item: PlaybackItem, position: Position) {
        val key = key(item)
        val edit = prefs.edit().putString(key, "${position.index.coerceAtLeast(0)},${position.offset.coerceAtLeast(0)}")
            .putLong("time_$key", System.currentTimeMillis())
        // Bounded metadata; no source URL/token stored in plaintext.
        prefs.all.filterKeys { it.startsWith("time_p_") }.entries.sortedByDescending { it.value as? Long ?: 0L }
            .drop(499).forEach { edit.remove(it.key).remove(it.key.removePrefix("time_")) }
        edit.apply()
    }
    fun settings() = Settings(prefs.getFloat("font", 20f).coerceIn(14f, 34f), prefs.getFloat("line", 1.8f).coerceIn(1.2f, 2.5f),
        prefs.getInt("theme", 0).coerceIn(0, 7), prefs.getBoolean("serif", true), prefs.getBoolean("horizontal", false))
    fun save(s: Settings) { prefs.edit().putFloat("font", s.size).putFloat("line", s.spacing).putInt("theme", s.theme)
        .putBoolean("serif", s.serif).putBoolean("horizontal", s.horizontal).apply() }
    /** Preserve the old record and only fill an absent stable chapter key. */
    fun migrateChapter(previous: PlaybackItem, current: PlaybackItem) {
        if (previous.sourceId != current.sourceId || previous.vodId != current.vodId ||
            !ReadingChapterIdentity.same(current.sourceKind, current.vodId, previous.episodeToken, current.episodeToken)) return
        val stable = ReadingChapterIdentity.stableHash(current)?.let { "p_$it" } ?: return
        if (prefs.contains(stable)) return
        val old = "p_" + ReadingChapterIdentity.legacyHash(previous)
        if (prefs.contains(old)) prefs.edit().putString(stable, prefs.getString(old, "0,0"))
            .putLong("time_$stable", System.currentTimeMillis()).apply()
    }
    private fun key(item: PlaybackItem): String = "p_" + ReadingChapterIdentity.storageHash(item)
}

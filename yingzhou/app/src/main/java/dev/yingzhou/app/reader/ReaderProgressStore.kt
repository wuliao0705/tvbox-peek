package dev.yingzhou.app.reader

import android.content.Context
import dev.yingzhou.app.player.PlaybackItem
import dev.yingzhou.app.data.IncognitoMode
import dev.yingzhou.app.data.getBooleanSafe
import dev.yingzhou.app.data.getFloatSafe
import dev.yingzhou.app.data.getIntSafe
import dev.yingzhou.app.data.getStringSafe

/** Reader-only position/settings store: never writes video history or LibraryStore. */
class ReaderProgressStore internal constructor(private val prefs: android.content.SharedPreferences) {
    constructor(context: Context) : this(context.applicationContext.getSharedPreferences("reader_progress_v1", Context.MODE_PRIVATE))
    data class Position(val index: Int = 0, val offset: Int = 0)
    data class Settings(val size: Float = 19f, val spacing: Float = 1.65f, val theme: Int = 0, val serif: Boolean = true, val horizontal: Boolean = false,
        // 原生排版面板数值（截图口径）：段距/字距以 em 计，粗细 100-900，缩进以字计，边距为附加 dp。
        val paragraphSpacing: Float = 0.35f, val letterSpacing: Float = 0.02f, val fontWeight: Int = 415,
        val indent: Float = 2f, val marginDp: Float = 0f,
        val pageMode: String = ReaderPageMode.SLIDE.name, val pageSpeed: String = ReaderPageSpeed.STANDARD.name,
        val sharedLayout: Boolean = true, val infoVisible: Boolean = true) {
        val mode get() = ReaderPageMode.from(pageMode)
        val speed get() = ReaderPageSpeed.from(pageSpeed)
    }
    fun position(item: PlaybackItem): Position {
        val stable = key(item)
        val old = "p_" + ReadingChapterIdentity.legacyHash(item)
        if (!prefs.contains(stable) && prefs.contains(old)) {
            prefs.edit().putString(stable, prefs.getStringSafe(old, "0,0"))
                .putLong("time_$stable", System.currentTimeMillis()).apply()
        }
        val value = prefs.getStringSafe(stable, "0,0").orEmpty().split(',')
        return Position(value.getOrNull(0)?.toIntOrNull()?.coerceAtLeast(0) ?: 0, value.getOrNull(1)?.toIntOrNull()?.coerceAtLeast(0) ?: 0)
    }
    fun hasPosition(item: PlaybackItem): Boolean = prefs.contains(key(item)) ||
        prefs.contains("p_" + ReadingChapterIdentity.legacyHash(item))
    fun save(item: PlaybackItem, position: Position) {
        // 无痕模式：不记阅读进度（下方字号/排版 Settings 保存不受影响）。
        if (IncognitoMode.isEnabled) return
        val key = key(item)
        val edit = prefs.edit().putString(key, "${position.index.coerceAtLeast(0)},${position.offset.coerceAtLeast(0)}")
            .putLong("time_$key", System.currentTimeMillis())
        // Bounded metadata; no source URL/token stored in plaintext.
        prefs.all.filterKeys { it.startsWith("time_p_") }.entries.sortedByDescending { it.value as? Long ?: 0L }
            .drop(499).forEach { edit.remove(it.key).remove(it.key.removePrefix("time_")) }
        edit.apply()
    }
    fun settings() = ReaderUpgradeRules.clamp(Settings(prefs.getFloatSafe("font", 19f), prefs.getFloatSafe("line", 1.65f),
        prefs.getIntSafe("theme", 0), prefs.getBooleanSafe("serif", true), prefs.getBooleanSafe("horizontal", false),
        paragraphSpacing = prefs.getFloatSafe("para", 0.35f), letterSpacing = prefs.getFloatSafe("letter", 0.02f),
        fontWeight = prefs.getIntSafe("weight", 415), indent = prefs.getFloatSafe("indent", 2f),
        marginDp = prefs.getFloatSafe("margin", 0f),
        pageMode = prefs.getStringSafe("page_mode", ReaderPageMode.SLIDE.name) ?: ReaderPageMode.SLIDE.name,
        pageSpeed = prefs.getStringSafe("page_speed", ReaderPageSpeed.STANDARD.name) ?: ReaderPageSpeed.STANDARD.name,
        sharedLayout = prefs.getBooleanSafe("shared_layout", true), infoVisible = prefs.getBooleanSafe("info_visible", true)))
    fun save(s: Settings) { val v = ReaderUpgradeRules.clamp(s); prefs.edit().putFloat("font", v.size).putFloat("line", v.spacing).putInt("theme", v.theme)
        .putBoolean("serif", v.serif).putBoolean("horizontal", v.horizontal)
        .putFloat("para", v.paragraphSpacing).putFloat("letter", v.letterSpacing).putInt("weight", v.fontWeight)
        .putFloat("indent", v.indent).putFloat("margin", v.marginDp)
        .putString("page_mode", v.pageMode).putString("page_speed", v.pageSpeed)
        .putBoolean("shared_layout", v.sharedLayout).putBoolean("info_visible", v.infoVisible).apply() }

    /** 共用布局开=全局设置；关=按书独立存一份（首次以全局为底）。 */
    fun settingsFor(item: PlaybackItem): Settings {
        val global = settings()
        if (global.sharedLayout) return global
        return ReaderUpgradeRules.decode(prefs.getStringSafe(bookKey(item), null), global)
    }
    fun saveFor(item: PlaybackItem, s: Settings) {
        // 共用布局开关本身始终写全局，保证下次打开口径一致。
        prefs.edit().putBoolean("shared_layout", s.sharedLayout).apply()
        if (s.sharedLayout) save(s) else prefs.edit().putString(bookKey(item), ReaderUpgradeRules.encode(s)).apply()
    }
    private fun bookKey(item: PlaybackItem): String {
        val raw = item.sourceId + "\u0000" + item.vodId
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return "book_layout_" + digest.joinToString("") { "%02x".format(it.toInt() and 255) }.take(32)
    }
    /** Copy the whole page/index and pixel pair before the reader can save its initial position. */
    internal fun migrateChapter(plan: ReadingResumeRules.Migration) {
        val key = ReadingResumeRules.missingKeys(plan, listOf("p_"), prefs::contains).singleOrNull() ?: return
        val position = prefs.getStringSafe(key.from, null) ?: return
        prefs.edit().putString(key.to, position).putLong("time_${key.to}", System.currentTimeMillis()).apply()
    }
    private fun key(item: PlaybackItem): String = "p_" + ReadingChapterIdentity.storageHash(item)
}

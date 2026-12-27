package dev.yingzhou.app.reader

import android.content.Context
import dev.yingzhou.app.player.PlaybackItem
import dev.yingzhou.app.data.getBooleanSafe
import dev.yingzhou.app.data.getIntSafe
import dev.yingzhou.app.data.getStringSafe

/** Reader UI state only. No resolved URLs, original tokens or source payloads are persisted. */
class ReaderUiPreferences internal constructor(
    private val prefs: android.content.SharedPreferences,
    private val legacy: android.content.SharedPreferences,
) {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences("reader_ui_v2", Context.MODE_PRIVATE),
        context.applicationContext.getSharedPreferences("reader_progress_v1", Context.MODE_PRIVATE),
    )
    // 阅读正文恒纯色纸面、不吃壁纸；壁纸只进阅读主页面（书架/发现/
    // 书源）背景，见 ArchiveThemeProjection。此开关由壁纸页「阅读页
    // 用壁纸」控制、投影消费，默认开（与开关上线前行为一致）。
    var useAppWallpaper: Boolean
        get() = prefs.getBooleanSafe("use_app_wallpaper", true)
        set(value) { prefs.edit().putBoolean("use_app_wallpaper", value).apply() }

    var textPaged: Boolean
        get() = prefs.getBooleanSafe("text_paged", true)
        set(value) { prefs.edit().putBoolean("text_paged", value).apply() }

    /** Archive-style reading mode: fast / paragraph-comment / co-read. Source support varies. */
    var readingMode: ReadingMode
        get() = ReadingMode.from(prefs.getStringSafe("reading_mode", null))
        set(value) { prefs.edit().putString("reading_mode", value.name).apply() }

    /** Left discovery filter rail visibility; null means follow the Archive default. */
    var discoveryRail: Boolean?
        get() = if (prefs.contains("discovery_rail")) prefs.getBooleanSafe("discovery_rail", true) else null
        set(value) {
            val edit = prefs.edit()
            if (value == null) edit.remove("discovery_rail") else edit.putBoolean("discovery_rail", value)
            edit.apply()
        }

    /** 发现页双列书卡开关：跨重启保留，不只活在进程内存里。 */
    var discoveryTwoColumns: Boolean
        get() = prefs.getBooleanSafe("discovery_two_columns", false)
        set(value) { prefs.edit().putBoolean("discovery_two_columns", value).apply() }

    var searchHistory: List<String>
        get() = parseSearchHistory(prefs.getStringSafe("search_history", null))
        set(value) { prefs.edit().putString("search_history",
            sanitizeSearchHistory(value).joinToString("\n")).apply() }

    fun recordSearch(keyword: String) {
        val text = sanitizeSearchHistory(listOf(keyword)).firstOrNull() ?: return
        searchHistory = listOf(text) + searchHistory.filter { !it.equals(text, ignoreCase = true) }
    }

    // A previous explicit theme (including blue-white) wins over the new paper default.
    fun initialSettings(store: ReaderProgressStore): ReaderProgressStore.Settings = store.settings().let {
        if (legacy.contains("theme")) it else it.copy(theme = 3)
    }
    var daylight: Int
        get() = prefs.getIntSafe("daylight", 3).takeIf { it in 0..11 && !InkReaderRules.night(it) } ?: 3
        set(value) { if (value in 0..11 && !InkReaderRules.night(value)) prefs.edit().putInt("daylight", value).apply() }
    var speed: Int
        get() = prefs.getIntSafe("scroll_dp", 32).coerceIn(12, 72)
        set(value) { prefs.edit().putInt("scroll_dp", value.coerceIn(12, 72)).apply() }
    internal var zones: List<InkAction>
        get() = InkReaderRules.parseZones(prefs.getStringSafe("zones", null)) ?: InkReaderRules.defaultZones
        set(value) {
            require(value.size == 9 && InkAction.MENU in value)
            prefs.edit().putString("zones", value.joinToString(",") { it.name }).apply()
        }

    fun textOffset(item: PlaybackItem): Int? {
        val stable = key(item)
        val old = "text_" + ReadingChapterIdentity.legacyHash(item)
        if (!prefs.contains(stable) && prefs.contains(old)) {
            prefs.edit().putInt(stable, prefs.getIntSafe(old, 0).coerceAtLeast(0)).putLong("time_$stable", System.currentTimeMillis()).apply()
        }
        return if (prefs.contains(stable)) prefs.getIntSafe(stable, 0).coerceAtLeast(0) else null
    }
    /** Plain text and DOM anchors have independent destinations. An existing zero is intentional. */
    internal fun migrateChapter(plan: ReadingResumeRules.Migration) {
        val keys = ReadingResumeRules.missingKeys(plan, listOf("text_", "rich_"), prefs::contains)
        if (keys.isEmpty()) return
        val edit = prefs.edit()
        for (key in keys) {
            edit.putInt(key.to, prefs.getIntSafe(key.from, 0)).putLong("time_${key.to}", System.currentTimeMillis())
        }
        edit.apply()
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
        val old = "rich_" + ReadingChapterIdentity.legacyHash(item)
        if (!prefs.contains(key) && prefs.contains(old)) {
            prefs.edit().putInt(key, prefs.getIntSafe(old, 0).coerceAtLeast(0)).putLong("time_$key", System.currentTimeMillis()).apply()
        }
        return if (prefs.contains(key)) prefs.getIntSafe(key, 0).coerceAtLeast(0) else null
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

/** 阅读模式偏好；段评/共读是否可用取决于书源是否提供对应数据。 */
enum class ReadingMode(val label: String, val hint: String) {
    FAST("快读", "只看正文，翻页最轻"),
    COMMENT("段评互动", "正文旁显示段落评论（书源支持时）"),
    COREAD("神评共读", "与他人共读与神评（书源支持时）");
    companion object {
        fun from(raw: String?): ReadingMode = entries.firstOrNull { it.name == raw } ?: FAST
    }
}

internal fun parseSearchHistory(raw: String?): List<String> =
    sanitizeSearchHistory(raw.orEmpty().split('\n'))

/** 搜索历史清洗唯一口径：压平换行（存储按行分隔）、单条≤80 且不截断代理对、大小写不敏感去重、≤20 条。 */
internal fun sanitizeSearchHistory(items: List<String>): List<String> =
    items.map { it.replace(Regex("[\\r\\n]+"), " ").trim() }
        .map { s -> if (s.length <= 80) s else s.substring(0, if (Character.isHighSurrogate(s[79])) 79 else 80) }
        .filter { it.isNotEmpty() }
        .distinctBy { it.lowercase(java.util.Locale.ROOT) }
        .take(20)

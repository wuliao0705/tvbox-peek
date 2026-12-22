package dev.yingzhou.app.ui.home

// 作者：无聊
import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import dev.yingzhou.app.data.getStringSafe

/** Small persistence boundary also permits JVM tests without an Android runtime. */
internal interface HomeThemePersistence {
    fun readCurrent(): String?
    fun readLegacy(): List<String>
    fun writeCurrent(json: String)
    fun writeDurable(json: String): Boolean { writeCurrent(json); return true }

    /**
     * 旧默认布局一次性迁移标记（见 HomeLayoutSpec.migrateLegacyDefault）。
     * 标记存布局 JSON 之外：JSON 会被主题导出严格校验，不能加字段。
     * 默认实现不落盘——迁移后布局本身已是 cinema，二次初始化不会
     * 再命中旧默认对，标记只是防止用户重选 portrait/224 后被再迁。
     */
    fun readCinemaMigrated(): Boolean = false
    fun writeCinemaMigrated() {}
}

/** One process-wide observable store. Updating presentation never reloads content. */
class HomeThemeStore internal constructor(private val persistence: HomeThemePersistence) {
    private val mutable = MutableStateFlow(HomeLayoutSpec())
    val state: StateFlow<HomeLayoutSpec> = mutable.asStateFlow()

    init {
        val current = persistence.readCurrent()
        val parsed = HomeLayoutSpec.parseOrNull(current)
        val stored = parsed ?: persistence.readLegacy().firstNotNullOfOrNull(HomeLayoutSpec::parseOrNull)
            ?: HomeLayoutSpec()
        // 存量旧默认（portrait/224）一次性迁到 cinema 主打骨架；显式
        // 设置（其他轮播/改过高度/无轮播）原样保留。标记落盘后永不
        // 二次迁移，用户重选 portrait/224 是显式选择，必须尊重。
        val migrated = if (persistence.readCinemaMigrated()) stored
            else HomeLayoutSpec.migrateLegacyDefault(stored)
        mutable.value = migrated
        // Preserve an unrecognized future schema until the user deliberately edits it.
        val future = runCatching { JSONObject(current.orEmpty()).optInt("schemaVersion", 1) > 2 }.getOrDefault(false)
        if (!future && (parsed == null || migrated != stored)) {
            persistence.writeCurrent(migrated.toJson())
        }
        if (!future) persistence.writeCinemaMigrated()
    }

    @Synchronized
    fun update(transform: (HomeLayoutSpec) -> HomeLayoutSpec) {
        val next = transform(mutable.value).normalized()
        if (next == mutable.value) return
        // SharedPreferences.apply updates its in-memory map immediately; disk work is queued by Android.
        persistence.writeCurrent(next.toJson())
        mutable.value = next
    }

    /** Theme transactions publish only after a confirmed durable write, even if state is unchanged. */
    @Synchronized
    fun applyThemeDurably(layout: HomeLayoutSpec): Boolean {
        val next = layout.normalized()
        if (!persistence.writeDurable(next.toJson())) return false
        mutable.value = next
        return true
    }

    fun applyPreset(id: String) {
        val preset = HomeThemeOptions.presets.firstOrNull { it.id == id } ?: return
        update { preset.layout }
    }
    fun reset() = update { HomeLayoutSpec() }

    companion object {
        @Volatile private var instance: HomeThemeStore? = null
        fun get(context: Context): HomeThemeStore = instance ?: synchronized(this) {
            instance ?: HomeThemeStore(PreferencesPersistence(context.applicationContext)).also { instance = it }
        }
    }
}

private class PreferencesPersistence(context: Context) : HomeThemePersistence {
    private val preferences = context.getSharedPreferences("home_appearance", Context.MODE_PRIVATE)
    private val legacy = context.getSharedPreferences("home_layout", Context.MODE_PRIVATE)
    override fun readCurrent(): String? = preferences.getStringSafe("layout_v2", null)
    override fun readLegacy(): List<String> = listOfNotNull(
        preferences.getStringSafe("layout_v1", null), preferences.getStringSafe("home_layout", null),
        legacy.getStringSafe("home_layout", null), legacy.getStringSafe("layout_v1", null), legacy.getStringSafe("spec", null),
    )
    override fun writeCurrent(json: String) { preferences.edit().putString("layout_v2", json).apply() }
    override fun writeDurable(json: String): Boolean = preferences.edit().putString("layout_v2", json).commit()
    override fun readCinemaMigrated(): Boolean =
        runCatching { preferences.getBoolean("layout_cinema_migrated", false) }.getOrDefault(false)
    override fun writeCinemaMigrated() {
        preferences.edit().putBoolean("layout_cinema_migrated", true).apply()
    }
}

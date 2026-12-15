package dev.yingzhou.app.ui.home

// 作者：无聊
import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/** Small persistence boundary also permits JVM tests without an Android runtime. */
internal interface HomeThemePersistence {
    fun readCurrent(): String?
    fun readLegacy(): List<String>
    fun writeCurrent(json: String)
    fun writeDurable(json: String): Boolean { writeCurrent(json); return true }
}

/** One process-wide observable store. Updating presentation never reloads content. */
class HomeThemeStore internal constructor(private val persistence: HomeThemePersistence) {
    private val mutable = MutableStateFlow(HomeLayoutSpec())
    val state: StateFlow<HomeLayoutSpec> = mutable.asStateFlow()

    init {
        val current = persistence.readCurrent()
        val parsed = HomeLayoutSpec.parseOrNull(current)
        val migrated = parsed ?: persistence.readLegacy().firstNotNullOfOrNull(HomeLayoutSpec::parseOrNull)
            ?: HomeLayoutSpec()
        mutable.value = migrated
        // Preserve an unrecognized future schema until the user deliberately edits it.
        val future = runCatching { JSONObject(current.orEmpty()).optInt("schemaVersion", 1) > 2 }.getOrDefault(false)
        if (parsed == null && !future) persistence.writeCurrent(migrated.toJson())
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
    override fun readCurrent(): String? = preferences.getString("layout_v2", null)
    override fun readLegacy(): List<String> = listOfNotNull(
        preferences.getString("layout_v1", null), preferences.getString("home_layout", null),
        legacy.getString("home_layout", null), legacy.getString("layout_v1", null), legacy.getString("spec", null),
    )
    override fun writeCurrent(json: String) { preferences.edit().putString("layout_v2", json).apply() }
    override fun writeDurable(json: String): Boolean = preferences.edit().putString("layout_v2", json).commit()
}

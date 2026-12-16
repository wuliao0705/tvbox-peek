package dev.yingzhou.app.recommendation

import android.content.Context

/** Credentials stay in app-private preferences, never in public catalogue cache files. */
class DiscoverPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("discover_preferences_v1", Context.MODE_PRIVATE)
    fun read(): DiscoverConfig = DiscoverConfig(
        enabled = prefs.getBoolean("enabled", true), token = prefs.getString("token", "").orEmpty(),
        apiBase = prefs.getString("apiBase", "https://api.themoviedb.org").orEmpty(),
        imageBase = prefs.getString("imageBase", "https://image.tmdb.org/t/p").orEmpty(),
        region = prefs.getString("region", "CN").orEmpty(), inlinePlayer = prefs.getBoolean("inlinePlayer", true),
    )
    fun write(config: DiscoverConfig) {
        prefs.edit().putBoolean("enabled", config.enabled).putString("token", config.token.trim())
            .putString("apiBase", config.apiBase.trim().trimEnd('/'))
            .putString("imageBase", config.imageBase.trim().trimEnd('/'))
            .putString("region", config.region.trim().uppercase())
            .putBoolean("inlinePlayer", config.inlinePlayer).apply()
    }

    /** 推荐找源范围选择（范围名/勾选接口/勾选站源/单选站源/仅快速），下次进详情直接沿用。 */
    data class SourceScopeSelection(
        val scope: String = "", val groupIds: Set<String> = emptySet(),
        val sourceIds: Set<String> = emptySet(), val singleSourceId: String = "",
        val quickOnly: Boolean = false,
    )

    fun readSourceScope(): SourceScopeSelection = SourceScopeSelection(
        scope = prefs.getString("sourceScope", "").orEmpty(),
        groupIds = prefs.getStringSet("sourceScopeGroups", emptySet()).orEmpty().toSet(),
        sourceIds = prefs.getStringSet("sourceScopeSources", emptySet()).orEmpty().toSet(),
        singleSourceId = prefs.getString("sourceScopeSingle", "").orEmpty(),
        quickOnly = prefs.getBoolean("sourceScopeQuick", false),
    )

    fun writeSourceScope(value: SourceScopeSelection) {
        prefs.edit().putString("sourceScope", value.scope)
            .putStringSet("sourceScopeGroups", value.groupIds)
            .putStringSet("sourceScopeSources", value.sourceIds)
            .putString("sourceScopeSingle", value.singleSourceId)
            .putBoolean("sourceScopeQuick", value.quickOnly).apply()
    }
}

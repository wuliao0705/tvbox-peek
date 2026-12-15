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
}

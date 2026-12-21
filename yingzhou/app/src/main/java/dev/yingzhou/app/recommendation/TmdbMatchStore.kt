package dev.yingzhou.app.recommendation

import android.content.Context
import dev.yingzhou.app.data.getStringSafe
import dev.yingzhou.app.data.getStringSetSafe

/** 手动匹配覆盖：tmdbId>0 指定条目；tmdbId=-1 解除匹配（不再自动匹配）。 */
data class TmdbMatchOverride(val tmdbId: Int, val mediaType: String = "")

/** TMDB 手动搜索候选（真实搜索结果，不编造）。 */
data class TmdbCandidate(
    val tmdbId: Int, val mediaType: String, val title: String,
    val originalTitle: String = "", val year: String = "",
    val poster: String = "", val rating: String = "",
)

/**
 * 06 智能分流记忆：手动匹配覆盖按 sourceId+vodId 存（不串同名条目），
 * 「此源不再提示」按 sourceId 存。只存匹配关系，不存任何凭据。
 */
class TmdbMatchStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("tmdb_match_v1", Context.MODE_PRIVATE)

    private fun key(sourceId: String, vodId: String) = "ov\u0000$sourceId\u0000$vodId"

    fun override(sourceId: String, vodId: String): TmdbMatchOverride? {
        if (sourceId.isBlank() || vodId.isBlank()) return null
        val raw = prefs.getStringSafe(key(sourceId, vodId), null) ?: return null
        val parts = raw.split("|")
        val id = parts.getOrNull(0)?.toIntOrNull() ?: return null
        if (id == 0 || id < -1) return null
        val media = parts.getOrNull(1).orEmpty()
        if (id > 0 && media != "movie" && media != "tv") return null
        return TmdbMatchOverride(id, media)
    }

    fun setOverride(sourceId: String, vodId: String, override: TmdbMatchOverride?) {
        if (sourceId.isBlank() || vodId.isBlank()) return
        prefs.edit().apply {
            if (override == null) remove(key(sourceId, vodId))
            else putString(key(sourceId, vodId), "${override.tmdbId}|${override.mediaType}")
        }.apply()
    }

    fun noPrompt(sourceId: String): Boolean =
        sourceId.isNotBlank() && prefs.getStringSetSafe("noPrompt", mutableSetOf<String>())?.contains(sourceId) == true

    fun setNoPrompt(sourceId: String) {
        if (sourceId.isBlank()) return
        val next = (prefs.getStringSetSafe("noPrompt", mutableSetOf<String>()) ?: emptySet()) + sourceId
        prefs.edit().putStringSet("noPrompt", next).apply()
    }
}

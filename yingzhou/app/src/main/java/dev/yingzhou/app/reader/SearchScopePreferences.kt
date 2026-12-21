package dev.yingzhou.app.reader

import android.content.Context
import dev.yingzhou.app.data.getStringSafe

/**
 * 搜索范围持久化：只存全部/分组两态。单源是临时态，
 * [save] 收到单源直接不写，旧范围保留、下次进入搜索页恢复。
 */
class SearchScopePreferences(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("reading_search_scope_v1", Context.MODE_PRIVATE)

    fun load(): SearchScope = decodePersistedSearchScope(prefs.getStringSafe(KEY, null))

    fun save(scope: SearchScope) {
        val encoded = encodePersistedSearchScope(scope) ?: return
        prefs.edit().putString(KEY, encoded).apply()
    }

    private companion object { const val KEY = "scope" }
}

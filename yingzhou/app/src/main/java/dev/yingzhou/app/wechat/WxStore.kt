package dev.yingzhou.app.wechat

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import dev.yingzhou.app.data.getStringSafe

// 作者：无聊

/** 公众号收藏与文章收藏（普通偏好，无凭据）。 */
class WxStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("wx_channels_v1", Context.MODE_PRIVATE)

    @Synchronized
    fun accounts(): List<WxAccount> = decode(prefs.getStringSafe(KEY_ACCOUNTS, "[]")) { o ->
        val biz = o.optString("biz")
        if (biz.isBlank()) null else WxAccount(
            biz, o.optString("name"), o.optString("avatar"), o.optLong("addedAt"),
        )
    }

    @Synchronized
    fun upsertAccount(account: WxAccount) {
        if (account.biz.isBlank()) return
        val now = if (account.addedAt > 0) account.addedAt else System.currentTimeMillis()
        val merged = listOf(account.copy(addedAt = now)) +
            accounts().filterNot { it.biz == account.biz }
        save(KEY_ACCOUNTS, merged.take(MAX)) { a ->
            JSONObject().put("biz", a.biz).put("name", a.name)
                .put("avatar", a.avatar).put("addedAt", a.addedAt)
        }
    }

    @Synchronized
    fun removeAccount(biz: String) =
        save(KEY_ACCOUNTS, accounts().filterNot { it.biz == biz }) { a ->
            JSONObject().put("biz", a.biz).put("name", a.name)
                .put("avatar", a.avatar).put("addedAt", a.addedAt)
        }

    @Synchronized
    fun articles(): List<WxArticle> = decode(prefs.getStringSafe(KEY_ARTICLES, "[]")) { o ->
        val url = o.optString("url")
        if (url.isBlank()) null else WxArticle(
            ref = WxArticleRef(
                o.optString("biz"), o.optString("mid"),
                o.optString("idx"), o.optString("sn"), url,
            ),
            title = o.optString("title"), accountName = o.optString("account"),
            cover = o.optString("cover"), addedAt = o.optLong("addedAt"),
        )
    }

    @Synchronized
    fun upsertArticle(article: WxArticle) {
        val now = if (article.addedAt > 0) article.addedAt else System.currentTimeMillis()
        val key = article.ref.canonicalUrl
        val merged = listOf(article.copy(addedAt = now)) +
            articles().filterNot { it.ref.canonicalUrl == key }
        save(KEY_ARTICLES, merged.take(MAX)) { a ->
            JSONObject().put("url", a.ref.url).put("biz", a.ref.biz)
                .put("mid", a.ref.mid).put("idx", a.ref.idx).put("sn", a.ref.sn)
                .put("title", a.title).put("account", a.accountName)
                .put("cover", a.cover).put("addedAt", a.addedAt)
        }
    }

    @Synchronized
    fun removeArticle(canonicalUrl: String) =
        save(KEY_ARTICLES, articles().filterNot { it.ref.canonicalUrl == canonicalUrl }) { a ->
            JSONObject().put("url", a.ref.url).put("biz", a.ref.biz)
                .put("mid", a.ref.mid).put("idx", a.ref.idx).put("sn", a.ref.sn)
                .put("title", a.title).put("account", a.accountName)
                .put("cover", a.cover).put("addedAt", a.addedAt)
        }

    private fun <T> decode(raw: String?, map: (JSONObject) -> T?): List<T> {
        val arr = runCatching { JSONArray(raw ?: "[]") }.getOrDefault(JSONArray())
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(map) }
    }

    private fun <T> save(key: String, items: List<T>, encode: (T) -> JSONObject) {
        val arr = JSONArray()
        items.forEach { arr.put(encode(it)) }
        prefs.edit().putString(key, arr.toString()).apply()
    }

    private companion object {
        const val KEY_ACCOUNTS = "accounts"
        const val KEY_ARTICLES = "articles"
        const val MAX = 200
    }
}

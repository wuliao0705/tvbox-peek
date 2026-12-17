package dev.yingzhou.app.convenience

import android.content.Context

// 作者：无聊
// 区块编辑布局持久化 + 动态板块「最近出现 key」记录（供编辑页列出可排项）。

class SectionEditStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("section_edit_v1", Context.MODE_PRIVATE)

    fun read(page: String): SectionLayout =
        SectionLayout.decode(prefs.getString("layout:$page", "").orEmpty())

    fun write(page: String, layout: SectionLayout) {
        prefs.edit().putString("layout:$page", layout.encode()).apply()
    }

    fun reset(page: String) {
        prefs.edit().remove("layout:$page").apply()
    }

    /** 页面渲染时登记当前动态 key，编辑页据此列出；合并保序、上限防膨胀。 */
    fun noteSeen(page: String, keys: List<String>) {
        val clean = keys.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (clean.isEmpty()) return
        val previous = seen(page)
        val merged = (clean + previous).distinct().take(MAX_SEEN)
        if (merged != previous) {
            prefs.edit().putString("seen:$page", merged.joinToString(SEP)).apply()
        }
    }

    fun seen(page: String): List<String> =
        prefs.getString("seen:$page", "").orEmpty()
            .split(SEP).map { it.trim() }.filter { it.isNotBlank() }.distinct()

    private companion object {
        const val SEP = "\u0001"
        const val MAX_SEEN = 80
    }
}

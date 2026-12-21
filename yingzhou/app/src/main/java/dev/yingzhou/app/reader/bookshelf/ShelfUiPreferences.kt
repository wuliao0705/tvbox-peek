package dev.yingzhou.app.reader.bookshelf

import android.content.Context
import dev.yingzhou.app.data.getBooleanSafe
import dev.yingzhou.app.data.getStringSafe

/** 书架视图偏好：布局/排序/分组跨重启保留；分组失效由 UI 按现存分组回退全部。 */
class ShelfUiPreferences(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("reading_shelf_ui_v1", Context.MODE_PRIVATE)

    var grid: Boolean
        get() = prefs.getBooleanSafe("grid", false)
        set(value) { prefs.edit().putBoolean("grid", value).apply() }

    var sort: ShelfSort
        get() = ShelfSort.entries.firstOrNull { it.name == prefs.getStringSafe("sort", null) }
            ?: ShelfSort.RECENT
        set(value) { prefs.edit().putString("sort", value.name).apply() }

    /** 上次选的分组名；"全部"存空串。 */
    var group: String
        get() = prefs.getStringSafe("group", "").orEmpty()
        set(value) { prefs.edit().putString("group", value).apply() }
}

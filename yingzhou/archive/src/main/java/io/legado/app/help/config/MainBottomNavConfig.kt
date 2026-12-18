package io.legado.app.help.config

import androidx.annotation.DrawableRes
import androidx.annotation.IdRes
import androidx.annotation.Keep
import androidx.annotation.StringRes
import io.legado.app.R
import io.legado.app.constant.PreferKey
import io.legado.app.utils.GSON
import io.legado.app.utils.defaultSharedPreferences
import io.legado.app.utils.fromJsonArray
import io.legado.app.utils.getPrefBoolean
import io.legado.app.utils.getPrefString
import io.legado.app.utils.putPrefString
import splitties.init.appCtx

object MainBottomNavConfig {

    const val KEY_BOOKSHELF = "bookshelf"
    const val KEY_DISCOVERY = "discovery"
    const val KEY_RSS = "rss"
    const val KEY_READ_RECORD = "readRecord"
    const val KEY_MY = "my"
    const val KEY_BOOK_SOURCE = "bookSource"
    const val KEY_HOME = "home"

    @Keep
    data class ItemState(
        val key: String,
        val visible: Boolean = true
    )

    data class ItemSpec(
        val key: String,
        @StringRes val titleRes: Int,
        @IdRes val menuId: Int,
        @DrawableRes val iconRes: Int,
        val fragmentId: Int,
        val lockedVisible: Boolean = false
    )

    // 映舟阅读瘦身（09）：底栏固定四键 书架/发现/书源管理/返回主页。
    // RSS/阅读记录/我的入口删除（代码保留，旧 prefs 键由 normalize 过滤）；
    // 书源管理与返回主页不是 Pager 页，fragmentId 5/6 仅作标识，点击由 MainActivity 处理。
    val specs = listOf(
        ItemSpec(KEY_BOOKSHELF, R.string.bookshelf, R.id.menu_bookshelf, R.drawable.ic_bottom_books, 0, true),
        ItemSpec(KEY_DISCOVERY, R.string.discovery, R.id.menu_discovery, R.drawable.ic_bottom_explore, 1, true),
        ItemSpec(KEY_BOOK_SOURCE, R.string.book_source_manage, R.id.menu_book_source, R.drawable.ic_cfg_source, 5, true),
        ItemSpec(KEY_HOME, R.string.return_home, R.id.menu_return_home, R.drawable.ic_arrow_back, 6, true)
    )

    val defaultItems: List<ItemState>
        get() = specs.map { ItemState(it.key, true) }

    fun items(): List<ItemState> {
        val prefs = appCtx.defaultSharedPreferences
        val stored = appCtx.getPrefString(PreferKey.mainBottomNavItems)
        val raw = if (stored.isNullOrBlank()) {
            legacyInitialItems()
        } else {
            GSON.fromJsonArray<ItemState>(stored).getOrDefault(defaultItems)
        }
        val normalized = normalize(raw)
        if (stored.isNullOrBlank() || normalized != raw) {
            save(normalized)
        } else if (!prefs.contains(PreferKey.mainBottomNavItems)) {
            save(normalized)
        }
        return normalized
    }

    fun visibleItems(): List<ItemState> {
        return items().filter { item ->
            item.visible || spec(item.key)?.lockedVisible == true
        }
    }

    fun save(items: List<ItemState>) {
        appCtx.putPrefString(PreferKey.mainBottomNavItems, GSON.toJson(normalize(items)))
    }

    fun spec(key: String): ItemSpec? {
        return specs.firstOrNull { it.key == key }
    }

    fun specForMenuId(@IdRes menuId: Int): ItemSpec? {
        return specs.firstOrNull { it.menuId == menuId }
    }

    fun specForFragmentId(fragmentId: Int): ItemSpec? {
        return specs.firstOrNull { it.fragmentId == fragmentId }
    }

    fun isVisible(key: String): Boolean {
        return visibleItems().any { it.key == key }
    }

    private fun normalize(items: List<ItemState>): List<ItemState> {
        val byKey = items
            .filter { state -> specs.any { it.key == state.key } }
            .distinctBy { it.key }
            .associateBy { it.key }
        val orderedKeys = buildList {
            items.forEach { state ->
                if (state.key !in this && specs.any { it.key == state.key }) {
                    add(state.key)
                }
            }
            specs.forEach { spec ->
                if (spec.key !in this) add(spec.key)
            }
        }
        return orderedKeys.mapNotNull { key ->
            val spec = spec(key) ?: return@mapNotNull null
            val visible = if (spec.lockedVisible) {
                true
            } else {
                byKey[key]?.visible ?: true
            }
            ItemState(key, visible)
        }
    }

    private fun legacyInitialItems(): List<ItemState> {
        val prefs = appCtx.defaultSharedPreferences
        fun legacyVisible(prefKey: String, defaultValue: Boolean): Boolean {
            return if (prefs.contains(prefKey)) {
                appCtx.getPrefBoolean(prefKey, defaultValue)
            } else {
                true
            }
        }
        return specs.map { ItemState(it.key, true) }
    }
}

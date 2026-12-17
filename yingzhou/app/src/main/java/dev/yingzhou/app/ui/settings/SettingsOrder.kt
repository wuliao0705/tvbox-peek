package dev.yingzhou.app.ui.settings

import android.content.Context

/**
 * 设置六大分类排序：用户可上下移动分类，顺序持久化。
 * 纯逻辑 normalize/move 可单测；旧版区块 key 迁移到所属分类，
 * 未知 key 丢弃、缺失分类补到末尾。
 */
object SettingsOrder {
    val DEFAULT = listOf("content", "playback", "appearance", "tools", "data", "about")

    /** 旧版首屏区块 -> 新分类（logs/update 归关于，cache/backup 归数据）。 */
    private val LEGACY = mapOf(
        "logs" to "about", "update" to "about", "cache" to "data", "backup" to "data")

    fun normalize(saved: List<String>): List<String> {
        val known = saved.map { LEGACY[it] ?: it }.filter { it in DEFAULT }.distinct()
        return known + DEFAULT.filter { it !in known }
    }

    fun move(order: List<String>, key: String, delta: Int): List<String> {
        val list = normalize(order).toMutableList()
        val index = list.indexOf(key)
        if (index < 0) return list
        val target = (index + delta).coerceIn(0, list.lastIndex)
        if (target == index) return list
        list.removeAt(index); list.add(target, key)
        return list
    }

    fun label(key: String): String =
        SettingsCatalog.category(key)?.title ?: key
}

class SettingsOrderStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("settings_order", Context.MODE_PRIVATE)

    fun read(): List<String> = SettingsOrder.normalize(
        // 类型损坏时 getString 抛 ClassCast，设置页不能因此打不开。
        runCatching { prefs.getString("order", "") }.getOrNull().orEmpty()
            .split(',').filter { it.isNotBlank() })

    fun write(order: List<String>) {
        prefs.edit().putString("order", SettingsOrder.normalize(order).joinToString(",")).apply()
    }
}

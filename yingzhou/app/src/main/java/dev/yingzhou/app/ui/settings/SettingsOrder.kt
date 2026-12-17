package dev.yingzhou.app.ui.settings

import android.content.Context

/**
 * 「我的/设置」界面区块排序：用户可上下移动区块，顺序持久化。
 * 纯逻辑 normalize/move 可单测；未知区块丢弃、缺失区块补到末尾。
 */
object SettingsOrder {
    val DEFAULT = listOf("content", "logs", "cache", "backup", "update")

    fun normalize(saved: List<String>): List<String> {
        val known = saved.filter { it in DEFAULT }.distinct()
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

    fun label(key: String): String = when (key) {
        "content" -> "内容与播放"; "logs" -> "日志"; "cache" -> "缓存"
        "backup" -> "数据备份"; "update" -> "更新与关于"; else -> key
    }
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

package dev.yingzhou.app.plugin

// 作者：无聊
// 优化25 UI 插槽注册表：启用插件的插槽声明汇总成宿主可渲染的入口。
// 停用即消失、卸载即消失；同插槽多插件按 order→名称稳定排序，
// bottom_bar 限额防底栏挤爆（超额的进溢出，宿主只渲染前 N 个）。
// 重置后底栏只主页+设置，五区块（阅读/音乐/直播/导入源/插件中心）
// 全靠插件长出，故 bottom_bar 上限 5（主页+五区块+设置=7 键封顶）。

data class PluginSlotEntry(
    val pluginId: String,
    val pluginName: String,
    val slot: String,
    val title: String,
    val icon: String,
    val order: Int,
)

object PluginSlots {
    /** 各插槽宿主渲染上限；超出部分保留在注册表但不渲染（管理页可见计数）。 */
    val SLOT_LIMITS = mapOf(
        "bottom_bar" to 5, "home_card" to 6, "home_shelf" to 4, "settings" to 8,
        "detail_action" to 4, "player_action" to 4, "search_source" to 8,
    )

    fun resolve(plugins: List<InstalledPlugin>): Map<String, List<PluginSlotEntry>> =
        plugins.filter { it.enabled }
            .flatMap { plugin ->
                val entries = plugin.manifest.slots.map { decl ->
                    PluginSlotEntry(plugin.manifest.id, plugin.manifest.name,
                        decl.slot, decl.title, decl.icon, decl.order)
                }
                // 优化34：功能区块动态挂底栏；已声明 bottom_bar 插槽时不重复。
                val zone = plugin.manifest.zone
                if (zone != null && entries.none { it.slot == "bottom_bar" })
                    entries + PluginSlotEntry(plugin.manifest.id, plugin.manifest.name,
                        "bottom_bar", zone.title, zone.icon, zone.order)
                else entries
            }
            .groupBy { it.slot }
            .mapValues { (_, entries) ->
                entries.sortedWith(compareBy({ it.order }, { it.pluginName }, { it.pluginId }))
            }

    /** 宿主实际渲染的条目（套限额）。 */
    fun visible(plugins: List<InstalledPlugin>, slot: String): List<PluginSlotEntry> =
        resolve(plugins)[slot].orEmpty().take(SLOT_LIMITS[slot] ?: 8)

    fun totalCount(plugins: List<InstalledPlugin>): Int =
        resolve(plugins).values.sumOf { it.size }
}

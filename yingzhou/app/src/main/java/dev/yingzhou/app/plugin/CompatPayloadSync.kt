package dev.yingzhou.app.plugin

import android.content.Context
import dev.yingzhou.app.reader.legado.LegadoStore
import dev.yingzhou.app.reader.legado.parseReadingJson
import dev.yingzhou.app.subscription.SubscriptionRepository
import dev.yingzhou.app.themes.ThemeLibrary
import org.json.JSONObject

// 作者：无聊
// 接线施工（2026-12-24 路A）：数据型载荷落盘同步。插件本体（清单+
// payload 原文）落 PluginStore，启用后按 dataKind 同步到对应仓：
// - interface/TVBox：复用 InterfacePluginBridge（订阅仓，configId 属主）；
// - book_source：LegadoStore 书源库（merge/setEnabled/deleteMany）；
// - theme：ThemeLibrary 主题库（importText 落盘，不自动应用）；
// - haikuo_rule / py 源 / 普通脚本：payload 在插件目录，区块/插槽由
//   PluginSlots/ZoneModules 注册（PluginStore.save 已 bump 注册表），
//   海阔引擎运行时未接（见施工报告未接线项），不在此假装同步。
//
// 属主对账：同步前已存在的书源/主题不算插件属主，停用/卸载只摘
// 插件自己带进来的那份（KV 记 owned），不误删用户原有数据。
// 单个插件失败只记 errors 不中断其余（与接口桥同口径）。

object CompatPayloadSync {
    private const val KV_OWNED_IDS = "compatOwnedIds"
    private const val KV_THEME_KEY = "compatThemeKey"
    private const val KV_THEME_OWNED = "compatThemeOwned"

    data class SyncResult(
        val summary: String,
        val errors: Map<String, String>,
    )

    /**
     * 全量对账同步：安装/启停/卸载/回退后调用。[forcePluginIds] 为
     * 本次刚启用/刚安装的插件（书源强制置启用、接口强制重同步）。
     */
    suspend fun sync(
        store: PluginStore,
        context: Context,
        subscriptions: SubscriptionRepository,
        forcePluginIds: Set<String> = emptySet(),
    ): SyncResult {
        val errors = linkedMapOf<String, String>()
        val notes = mutableListOf<String>()

        val interfaceResult = runCatching {
            InterfacePluginBridge.sync(store, subscriptions, forcePluginIds)
        }.onFailure { errors["接口同步"] = it.message ?: "接口同步失败" }
            .getOrNull()
        if (interfaceResult != null && interfaceResult.summary.isNotBlank())
            notes += interfaceResult.summary

        for (plugin in store.list()) {
            val m = plugin.manifest
            runCatching {
                when (m.dataKind) {
                    "book_source" -> syncBookSource(
                        store, plugin, force = m.id in forcePluginIds)
                        ?.let { notes += it }
                    "theme" -> syncTheme(store, context, plugin)
                        ?.let { notes += it }
                    else -> Unit
                }
            }.onFailure { errors[m.name] = it.message ?: "同步失败" }
        }
        if (errors.isNotEmpty())
            notes += "同步失败 ${errors.size} 个（${errors.values.first()}）"
        return SyncResult(notes.joinToString(" · "), errors)
    }

    /**
     * 卸载前摘除该插件同步出去的数据（须在 PluginStore.remove 前调用，
     * remove 会删 KV 与 payload，属主记录随之消失）。接口包由 sync 的
     * 期望集对账在 remove 后自动摘除，不在此处理。
     */
    suspend fun beforeRemove(
        store: PluginStore,
        context: Context,
        plugin: InstalledPlugin,
    ): String {
        val m = plugin.manifest
        return runCatching {
            when (m.dataKind) {
                "book_source" -> {
                    val owned = ownedIds(store, m.id)
                    val removed = if (owned.isEmpty()) 0
                        else LegadoStore.deleteMany(owned)
                    if (removed > 0) "已从书源库摘除 $removed 条" else ""
                }
                "theme" -> removeTheme(store, context, plugin)
                else -> ""
            }
        }.getOrElse { "同步摘除失败：${it.message}" }
    }

    // ---- 书源 ----

    private fun ownedIds(store: PluginStore, pluginId: String): Set<String> =
        store.kv(pluginId)[KV_OWNED_IDS]
            ?.split(',')?.filter { it.isNotBlank() }?.toSet().orEmpty()

    private suspend fun syncBookSource(
        store: PluginStore,
        plugin: InstalledPlugin,
        force: Boolean,
    ): String? {
        val m = plugin.manifest
        val rows = parseReadingJson(store.scriptText(m.id)).rows
        val rowIds = rows.map { it.source.id }.toSet()
        val owned = ownedIds(store, m.id).toMutableSet()
        if (!plugin.enabled) {
            val targets = owned intersect rowIds
            val changed = if (targets.isEmpty()) 0
                else LegadoStore.setEnabled(targets, false)
            return if (changed > 0) "书源「${m.name}」已停用同步" else null
        }
        val before = LegadoStore.entries().keys
        LegadoStore.merge(rows, group = "", keepNames = true)
        // 本次新带进来的才记属主；原已存在的同址书源不归插件管。
        val newlyOwned = rowIds - before
        if (newlyOwned.isNotEmpty()) {
            owned += newlyOwned
            val kv = store.kv(m.id)
            store.saveKv(m.id, kv + (KV_OWNED_IDS to owned.joinToString(",")))
        }
        if (force) {
            val targets = owned intersect rowIds
            if (targets.isNotEmpty()) LegadoStore.setEnabled(targets, true)
        }
        return if (newlyOwned.isNotEmpty())
            "书源「${m.name}」已同步进阅读书源库" else null
    }

    // ---- 主题 ----

    private fun themePayloadId(payload: String): String =
        runCatching { JSONObject(payload).optString("id").trim() }
            .getOrDefault("")

    private suspend fun syncTheme(
        store: PluginStore,
        context: Context,
        plugin: InstalledPlugin,
    ): String? {
        val m = plugin.manifest
        val library = ThemeLibrary.get(context)
        library.awaitLoaded()
        val payload = store.scriptText(m.id)
        val payloadId = themePayloadId(payload)
        if (!plugin.enabled) {
            // 停用插件主题：正套用着就恢复默认，不删主题文件（再启用装回）。
            val active = library.state.value.themes
                .firstOrNull { it.key == library.state.value.active }
            if (active != null && payloadId.isNotBlank() &&
                active.manifest.id == payloadId) {
                library.deactivate()
                return "主题「${m.name}」已停用，恢复默认主题"
            }
            return null
        }
        val existing = library.state.value.themes.firstOrNull {
            payloadId.isNotBlank() && it.manifest.id == payloadId &&
                it.manifest.version == m.version
        }
        val kv = store.kv(m.id)
        if (existing != null) {
            if (kv[KV_THEME_KEY] != existing.key) {
                // 主题库里已有同 id 同版：记 key 但不夺属主（卸载不删它）。
                store.saveKv(m.id, kv + (KV_THEME_KEY to existing.key) +
                    (KV_THEME_OWNED to (kv[KV_THEME_OWNED] ?: "0")))
            }
            return null
        }
        val imported = library.importText(payload)
        store.saveKv(m.id, kv + (KV_THEME_KEY to imported.key) +
            (KV_THEME_OWNED to "1"))
        return "主题「${m.name}」已同步进主题库（在主题页应用）"
    }

    private suspend fun removeTheme(
        store: PluginStore,
        context: Context,
        plugin: InstalledPlugin,
    ): String {
        val m = plugin.manifest
        val kv = store.kv(m.id)
        val key = kv[KV_THEME_KEY].orEmpty()
        val owned = kv[KV_THEME_OWNED] == "1"
        val library = ThemeLibrary.get(context)
        library.awaitLoaded()
        val payloadId = runCatching { themePayloadId(store.scriptText(m.id)) }
            .getOrDefault("")
        val active = library.state.value.themes
            .firstOrNull { it.key == library.state.value.active }
        if (active != null && payloadId.isNotBlank() &&
            active.manifest.id == payloadId) library.deactivate()
        if (owned && key.isNotBlank()) {
            library.remove(key)
            return "主题「${m.name}」已从主题库摘除"
        }
        return ""
    }
}

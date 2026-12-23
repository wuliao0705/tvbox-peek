package dev.yingzhou.app.plugin

import dev.yingzhou.app.subscription.SubscriptionParser
import dev.yingzhou.app.subscription.SubscriptionRepository
import org.json.JSONArray
import org.json.JSONObject

// 作者：无聊
// 接口/站点插件化：内置接口与站点也可以由插件模式进行。接口包/站点包是
// 数据插件（type=interface + content 声明），与功能区块插件同一插件中心、
// 同一文件/链接导入校验、同一启停/更新/回退；区别只在启用后的落点——
// 由本桥同步进订阅仓成为一份接口配置，站点随之出现在站点列表与搜索，
// 停用/卸载即摘除。接口管理与历史回滚不另造一套，仍走订阅仓链路：
// 同步覆盖前订阅仓自动存快照（每配置最近 5 份），回滚入口不变。

object InterfacePluginRules {
    /** 插件接口在订阅仓的稳定配置 id；与手动导入的 hash id 不撞。 */
    const val CONFIG_ID_PREFIX = "yzplugin-"

    fun configId(pluginId: String): String =
        CONFIG_ID_PREFIX + SubscriptionParser.hash(pluginId).take(20)

    fun isInterfacePlugin(manifest: YzPluginManifest): Boolean =
        manifest.type == YzPluginType.INTERFACE && manifest.content != null

    fun isPluginConfigId(configId: String): Boolean = configId.startsWith(CONFIG_ID_PREFIX)

    /** 中心/确认弹窗共用的一行说明（真值，不编站点数）。 */
    fun contentSummary(manifest: YzPluginManifest): String {
        val c = manifest.content ?: return ""
        val kind = if (c.kind == "site") "站点包" else "接口包"
        val source = if (c.configUrl.isNotBlank()) "链接拉取配置" else "内嵌配置"
        val scope = if (c.siteKeys.isEmpty()) "全部站点"
            else "只含 ${c.siteKeys.size} 个站点"
        val builtin = if (c.builtin) " · 内置预置" else ""
        return "$kind · $source · $scope$builtin（启用后站点进列表与搜索，停用即摘除）"
    }

    /**
     * 内嵌配置安装前校验：能解析、站点非空、siteKeys 全部对得上。
     * 失败抛 IllegalArgumentException 中文说明（PluginPackage.read 统一拒装）。
     */
    fun validateEmbedded(manifest: YzPluginManifest, configText: String) {
        val parsed = runCatching {
            SubscriptionParser.parse("plugin://" + manifest.id, configText, manifest.name)
        }.getOrElse { throw IllegalArgumentException("接口包内嵌配置无效：${it.message}") }
        require(parsed.sites.isNotEmpty()) { "接口包内嵌配置没有站点" }
        val keys = manifest.content?.siteKeys.orEmpty()
        if (keys.isNotEmpty()) {
            val have = parsed.sites.map { it.key }.toSet()
            val missing = keys.filter { it !in have }
            require(missing.isEmpty()) {
                "站点包声明的站点在配置里不存在：${missing.joinToString()}"
            }
        }
    }

    /**
     * 站点包过滤：只留 siteKeys 的站点，其余配置字段（spider/lives 等）原样保留。
     * siteKeys 为空原样返回。过滤后为空或配置无 sites 数组直接报错，
     * 不把空接口同步进订阅仓。
     */
    fun filterConfig(configText: String, siteKeys: List<String>): String {
        if (siteKeys.isEmpty()) return configText
        val root = runCatching { JSONObject(configText) }.getOrElse {
            throw IllegalArgumentException("接口配置不是 JSON 对象，无法按站点过滤")
        }
        val sites = root.optJSONArray("sites")
            ?: throw IllegalArgumentException("接口配置没有 sites 数组，无法按站点过滤")
        val keep = siteKeys.toSet()
        val filtered = JSONArray()
        val found = mutableSetOf<String>()
        for (i in 0 until sites.length()) {
            val site = sites.optJSONObject(i) ?: continue
            val key = site.optString("key").trim()
            if (key in keep) { filtered.put(site); found += key }
        }
        require(filtered.length() > 0) { "站点包过滤后没有站点，已拒绝同步" }
        val missing = siteKeys.filter { it !in found }
        require(missing.isEmpty()) { "站点包声明的站点在配置里不存在：${missing.joinToString()}" }
        return root.put("sites", filtered).toString()
    }

    data class SyncPlan(
        /** 应同步进订阅仓的启用中接口插件（configId -> 插件）。 */
        val toSync: Map<String, InstalledPlugin>,
        /** 应从订阅仓摘除的插件配置 id（停用/卸载/已非接口包）。 */
        val toRemove: List<String>,
    )

    /** 纯逻辑同步计划：期望集=启用中的接口插件，现有集=订阅仓里的插件配置。 */
    fun syncPlan(plugins: List<InstalledPlugin>, existingConfigIds: Collection<String>): SyncPlan {
        val desired = plugins.filter { it.enabled && isInterfacePlugin(it.manifest) }
            .associateBy { configId(it.manifest.id) }
        val existingPluginConfigs = existingConfigIds.filter { isPluginConfigId(it) }
        return SyncPlan(
            toSync = desired,
            toRemove = existingPluginConfigs.filter { it !in desired.keys },
        )
    }
}

/**
 * 同步桥：把启用中的接口插件落进订阅仓、把停用/卸载的摘掉。
 * 内容未变的跳过（插件 KV 记上次同步哈希），避免每次进中心都重拉链接配置；
 * 插件升级/回退后哈希变化自动重同步，订阅仓覆盖前存历史快照。
 * 单个插件失败只记入结果不中断其余插件（旧配置由订阅仓保留）。
 */
object InterfacePluginBridge {
    private const val KV_SYNC_HASH = "interfaceSyncHash"

    data class SyncResult(val synced: List<String>, val removed: List<String>,
        val skipped: List<String>, val errors: Map<String, String>) {
        val summary: String get() = buildString {
            if (synced.isNotEmpty()) append("已同步接口 ${synced.size} 个")
            if (removed.isNotEmpty()) append(
                (if (isNotEmpty()) " · " else "") + "已摘除 ${removed.size} 个")
            if (errors.isNotEmpty()) append(
                (if (isNotEmpty()) " · " else "") +
                    "失败 ${errors.size} 个（${errors.values.first()}）")
        }
    }

    suspend fun sync(store: PluginStore, repo: SubscriptionRepository,
        forcePluginIds: Set<String> = emptySet()): SyncResult {
        repo.awaitLoaded()
        val plugins = store.list()
        val plan = InterfacePluginRules.syncPlan(plugins, repo.all().map { it.id })
        val synced = mutableListOf<String>()
        val skipped = mutableListOf<String>()
        val errors = linkedMapOf<String, String>()
        for ((configId, plugin) in plan.toSync) {
            val manifest = plugin.manifest
            val content = manifest.content ?: continue
            runCatching {
                val rawText = if (content.configUrl.isNotBlank()) {
                    String(PluginRuntime.httpGetBytes(content.configUrl,
                        maxBytes = dev.yingzhou.app.subscription.SubscriptionDocument.MAX_BYTES),
                        Charsets.UTF_8)
                } else store.scriptText(manifest.id)
                val filtered = InterfacePluginRules.filterConfig(rawText, content.siteKeys)
                val hash = PluginPackage.sha256(filtered.toByteArray(Charsets.UTF_8))
                val kv = store.kv(manifest.id)
                val exists = repo.all().any { it.id == configId }
                if (exists && kv[KV_SYNC_HASH] == hash && manifest.id !in forcePluginIds) {
                    skipped += manifest.name
                } else {
                    val baseUrl = content.configUrl.ifBlank { "plugin://" + manifest.id }
                    repo.importPluginConfig(configId, manifest.name,
                        "plugin://" + manifest.id, baseUrl,
                        filtered.toByteArray(Charsets.UTF_8))
                    store.saveKv(manifest.id, kv + (KV_SYNC_HASH to hash))
                    synced += manifest.name
                }
            }.onFailure { errors[manifest.name] = it.message ?: "同步失败" }
        }
        val removed = mutableListOf<String>()
        for (configId in plan.toRemove) {
            runCatching { repo.remove(configId) }
                .onSuccess { removed += configId }
                .onFailure { errors[configId] = it.message ?: "摘除失败" }
        }
        return SyncResult(synced, removed, skipped, errors)
    }
}

/**
 * 内置接口预置为内置插件的种子表：随包种子只在未安装时装入，
 * 用户停用/卸载后不被种子逻辑重新装回（卸载后下次启动会再种子，
 * 停用则保留停用态）。当前无预置接口（PresetInterfaces 已撤，
 * 不内置接口清单），种子表为空；以后加内置接口只往这里加插件包 JSON，
 * 不再写死进接口管理。
 */
object BuiltinInterfacePlugins {
    val seedPackagesJson: List<String> = emptyList()

    fun seed(store: PluginStore, appVersion: String): Int {
        var installed = 0
        val have = store.list().map { it.manifest.id }.toSet()
        for (json in seedPackagesJson) {
            val pkg = runCatching {
                PluginPackage.read(json.toByteArray(Charsets.UTF_8), appVersion)
            }.getOrNull() ?: continue
            if (pkg.manifest.id in have) continue
            if (!InterfacePluginRules.isInterfacePlugin(pkg.manifest)) continue
            if (pkg.manifest.content?.builtin != true) continue
            runCatching { store.install(pkg) }.onSuccess { installed++ }
        }
        return installed
    }
}

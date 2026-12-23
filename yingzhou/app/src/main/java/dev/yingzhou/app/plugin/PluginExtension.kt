package dev.yingzhou.app.plugin

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

// 作者：无聊
// 扩展点注册核心：宿主位（首页货架/详情动作/播放动作/搜索源/底栏
// 区块/设置项）共用 PluginSlots 注册表，本文件补三件事——
// 1) 即时增删：PluginRegistry 版本流，安装/启停/卸载/回退即 bump，
//    各宿主位 collect 后立刻重算，不等回前台；
// 2) 插件间数据：共享 KV（sharedKeys 白名单+属主写、他人只读）；
// 3) 插件间事件：publishes/subscribes 主题白名单，发布后宿主把事件
//    推给已启用订阅者的 on_event 能力（深度/条数/载荷钳制防环）。
// 玩功能不内置堆：新玩法以插件形态挂 home_shelf/player_action 等
// 扩展点长出来，宿主只提供注册、上下文与原生渲染。

/** 插件注册表版本流：任何安装/启停/卸载/回退都递增，宿主位即时增删。 */
object PluginRegistry {
    private val _version = MutableStateFlow(0L)
    val version: StateFlow<Long> = _version.asStateFlow()
    fun bump() { _version.value += 1 }
}

/** 共享数据条目：属主插件写入，声明同键的其它插件只读。 */
data class PluginSharedEntry(
    val ownerId: String,
    val value: String,
    val updatedAt: Long = 0L,
)

/** 一次插件调用期间发布的事件（宿主在调用结束后投递）。 */
data class PluginEvent(
    val topic: String,
    val payloadJson: String,
    val fromPluginId: String,
)

/**
 * 插件间互操作会话：运行时 yz.shared / yz.events 的宿主侧。
 * 由 PluginBusHost 按调用插件的清单声明生成，越权直接抛错明示。
 */
interface PluginInterop {
    fun sharedGet(key: String): String?
    fun sharedSet(key: String, value: String)
    fun sharedRemove(key: String)
    /** 当前可读共享键快照（Python 桥传参用）。 */
    fun sharedSnapshot(): Map<String, String>
    fun publish(topic: String, payloadJson: String)
}

object PluginExtensionRules {
    const val MAX_SHARED_VALUE = 4096
    const val MAX_EVENT_PAYLOAD = 4096
    const val MAX_EVENTS_PER_CALL = 8
    const val MAX_EVENT_DEPTH = 3
    const val MAX_SHELF_ITEMS = 20
    const val MAX_SEARCH_ITEMS = 30

    fun canUseInterop(m: YzPluginManifest): Boolean =
        "inter_plugin" in YzPluginManifestRules.effectivePermissions(m)

    /** 共享键可读：有 inter_plugin 权限且键在声明白名单内。 */
    fun canReadShared(m: YzPluginManifest, key: String): Boolean =
        canUseInterop(m) && key in m.sharedKeys

    /** 共享键可写：可读且（无属主或自己是属主），防他人覆盖劫持。 */
    fun canWriteShared(
        m: YzPluginManifest, key: String, existing: PluginSharedEntry?,
    ): Boolean = canReadShared(m, key) &&
        (existing == null || existing.ownerId == m.id)

    fun canPublish(m: YzPluginManifest, topic: String): Boolean =
        canUseInterop(m) && topic in m.publishes

    /** 事件订阅者：已启用、非发布者本人、声明订阅+权限+on_event 能力。 */
    fun subscribers(
        plugins: List<InstalledPlugin>, event: PluginEvent,
    ): List<InstalledPlugin> = plugins.filter { plugin ->
        plugin.enabled && plugin.manifest.id != event.fromPluginId &&
            canUseInterop(plugin.manifest) &&
            event.topic in plugin.manifest.subscribes &&
            "on_event" in plugin.manifest.capabilities
    }

    /** on_event 入参：主题/载荷/来源/深度，载荷原样 JSON 嵌入（坏载荷降级为空对象）。 */
    fun eventArgs(event: PluginEvent, depth: Int): String {
        val payload = runCatching { JSONObject(event.payloadJson) }
            .getOrElse { JSONObject() }
        return JSONObject().put("topic", event.topic).put("payload", payload)
            .put("from", event.fromPluginId).put("depth", depth).toString()
    }

    /** 货架/搜索条目（shelf()/search() 返回，宿主原生渲染）。 */
    data class ExtensionItem(
        val id: String,
        val title: String,
        val subtitle: String = "",
        val cover: String = "",
        val badge: String = "",
    )

    /**
     * 解析 shelf()/search() 返回：认 {items:[...]}、{list:[...]}、
     * {sections:[{list:[...]}]} 三形态；字段钳制、坏条目丢弃、
     * cover 只收 http/https（防本地路径/意图注入图片层）。
     */
    fun parseItems(json: String, max: Int): List<ExtensionItem> {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
        val arr = root.optJSONArray("items") ?: root.optJSONArray("list")
            ?: root.optJSONArray("sections")?.let { sections ->
                (0 until sections.length()).firstNotNullOfOrNull { i ->
                    sections.optJSONObject(i)?.optJSONArray("list")
                }
            } ?: return emptyList()
        return (0 until minOf(arr.length(), max)).mapNotNull { i ->
            val item = arr.optJSONObject(i) ?: return@mapNotNull null
            val title = PluginPageRules.clean(item.optString("title"), 60)
            if (title.isBlank()) null else ExtensionItem(
                id = PluginPageRules.clean(
                    item.optString("id").ifBlank { title }, 128),
                title = title,
                subtitle = PluginPageRules.clean(
                    item.optString("subtitle")
                        .ifBlank { item.optString("remark") }, 120),
                cover = item.optString("cover").trim().take(1024)
                    .takeIf { it.startsWith("https://") || it.startsWith("http://") }
                    .orEmpty(),
                badge = PluginPageRules.clean(item.optString("badge"), 12),
            )
        }
    }

    /** shelf() 入参。 */
    fun shelfArgs(): String = JSONObject().put("slot", "home_shelf").toString()

    /** search() 入参：关键词钳制，防超长词拖垮插件。 */
    fun searchArgs(keyword: String): String = JSONObject()
        .put("slot", "search_source").put("keyword", keyword.trim().take(64))
        .put("page", 1).toString()

    /** 扩展点上下文（详情/播放/条目）合并进 open()/action() 入参。 */
    fun contextArgs(slot: String, contextJson: String, actionId: String = ""): String {
        val args = JSONObject().put("slot", slot)
        if (actionId.isNotBlank()) args.put("action", actionId)
        if (contextJson.isNotBlank()) {
            runCatching { JSONObject(contextJson) }.getOrNull()
                ?.let { args.put("context", it) }
        }
        return args.toString()
    }
}

/**
 * 事件总线宿主：为一次插件调用生成互操作会话，调用结束后把收集到
 * 的事件推给订阅者（逐个隔离失败、深度钳制防事件环、自动停用同
 * 运行时口径）。共享数据读写直达 PluginStore 持久层。
 */
class PluginBusHost(private val store: PluginStore) {

    inner class Session(
        private val plugin: InstalledPlugin,
        val depth: Int = 0,
    ) : PluginInterop {
        val events = mutableListOf<PluginEvent>()

        override fun sharedGet(key: String): String? {
            require(PluginExtensionRules.canReadShared(plugin.manifest, key)) {
                "插件未声明共享键 $key（需 inter_plugin 权限 + sharedKeys）"
            }
            return store.sharedEntry(key)?.value
        }

        override fun sharedSet(key: String, value: String) {
            val existing = store.sharedEntry(key)
            require(PluginExtensionRules.canWriteShared(plugin.manifest, key, existing)) {
                if (existing != null && existing.ownerId != plugin.manifest.id)
                    "共享键 $key 属插件 ${existing.ownerId}，只能由属主写入"
                else "插件未声明共享键 $key（需 inter_plugin 权限 + sharedKeys）"
            }
            store.saveShared(key, PluginSharedEntry(
                plugin.manifest.id,
                value.take(PluginExtensionRules.MAX_SHARED_VALUE),
                System.currentTimeMillis()))
        }

        override fun sharedRemove(key: String) {
            val existing = store.sharedEntry(key) ?: return
            require(PluginExtensionRules.canWriteShared(plugin.manifest, key, existing)) {
                "共享键 $key 属插件 ${existing.ownerId}，只能由属主删除"
            }
            store.removeShared(key)
        }

        override fun sharedSnapshot(): Map<String, String> =
            if (!PluginExtensionRules.canUseInterop(plugin.manifest)) emptyMap()
            else plugin.manifest.sharedKeys.mapNotNull { key ->
                store.sharedEntry(key)?.let { key to it.value }
            }.toMap()

        override fun publish(topic: String, payloadJson: String) {
            require(PluginExtensionRules.canPublish(plugin.manifest, topic)) {
                "插件未声明发布主题 $topic（需 inter_plugin 权限 + publishes）"
            }
            require(events.size < PluginExtensionRules.MAX_EVENTS_PER_CALL) {
                "单次调用最多发布 ${PluginExtensionRules.MAX_EVENTS_PER_CALL} 个事件"
            }
            val payload = payloadJson.ifBlank { "{}" }
            require(payload.toByteArray(Charsets.UTF_8).size <=
                PluginExtensionRules.MAX_EVENT_PAYLOAD) { "事件载荷超过 4 KiB" }
            runCatching { JSONObject(payload) }.getOrElse {
                throw IllegalArgumentException("事件载荷须为 JSON 对象")
            }
            events += PluginEvent(topic, payload, plugin.manifest.id)
        }
    }

    fun session(plugin: InstalledPlugin, depth: Int = 0): Session =
        Session(plugin, depth)

    /**
     * 投递会话收集的事件：订阅者在本次调用结束后逐个收到 on_event。
     * 深度达上限不再投递（防 A→B→A 环）；单个订阅者失败不影响其它
     * 订阅者与发布者结果；连败自动停用走运行时同一回调口径。
     */
    suspend fun dispatch(session: Session) {
        if (session.events.isEmpty() ||
            session.depth >= PluginExtensionRules.MAX_EVENT_DEPTH) return
        val plugins = store.list()
        for (event in session.events) {
            for (target in PluginExtensionRules.subscribers(plugins, event)) {
                runCatching {
                    val kv = store.kv(target.manifest.id)
                    val child = session(target, session.depth + 1)
                    PluginRuntime.callAny(
                        target, store.scriptText(target.manifest.id),
                        "on_event",
                        PluginExtensionRules.eventArgs(event, session.depth + 1),
                        kv,
                        onKvChanged = { store.saveKv(target.manifest.id, it) },
                        onAutoDisable = { store.setEnabled(it, false) },
                        interop = child,
                    )
                    dispatch(child)
                }
            }
        }
    }
}

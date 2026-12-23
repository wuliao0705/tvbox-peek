package dev.yingzhou.app.plugin

import org.json.JSONArray
import org.json.JSONObject

// 作者：无聊
// 宿主能力 API（yz.* v2）：插件扩展 App 能力的唯一通道。玩功能靠插件
// 长出来、不内置堆——宿主只开放受控能力面：播放/搜索/详情跳转、收藏
// 历史推荐池、下载、通知、存储、网络、主题、阅读、页面描述组件。
// 每项能力有引入版本 + 所需权限；清单声明 hostApiMin/hostApiMax/
// hostCapabilities 做版本协商：
// - hostApiMin > 宿主版本：拒装并明示（硬下限，与 minAppVersion 同口径）；
// - hostApiMax < 宿主版本：按旧版协商，只暴露旧版能力（真降级，
//   新能力调用被拒并说明，插件用 yz.host.supports 先查再走降级路）；
// - 声明了宿主不认识的可选能力：不拒装，supports=false（向前兼容）；
// - 未声明对应权限：能力不授予，调用抛明示错误，绝不静默假成功。

object PluginHostApi {
    /** 当前宿主能力 API 版本。v1=httpGet/storage/log/settings，v2=本文件全表。 */
    const val VERSION = 2

    data class Capability(
        val name: String,
        val since: Int,
        /** 所需清单权限；null=无需权限（仍受版本协商约束）。 */
        val permission: String?,
        val label: String,
    )

    val CAPABILITIES: List<Capability> = listOf(
        Capability("host.info", 1, null, "查询宿主能力与协商结果"),
        Capability("host.supports", 1, null, "查询某项能力是否可用"),
        Capability("network.httpGet", 1, "network", "访问声明域名的公网接口"),
        Capability("storage.kv", 1, "storage", "插件私有存储"),
        Capability("settings.read", 1, null, "读取插件设置"),
        Capability("log.write", 1, null, "写调试日志"),
        Capability("playback.playUrl", 2, "playback", "用宿主播放器播放直链"),
        Capability("playback.openDetail", 2, "playback", "打开影片详情"),
        Capability("playback.openSearch", 2, "playback", "打开搜索并填关键词"),
        Capability("playback.continue", 2, "playback", "继续播放最近一条"),
        Capability("library.favorites", 2, "library", "读取收藏列表"),
        Capability("library.history", 2, "library", "读取观看历史"),
        Capability("library.pool", 2, "library", "读取收藏+历史推荐池"),
        Capability("library.write", 2, "library", "增删收藏/历史记录"),
        Capability("library.open", 2, "library", "打开收藏/历史页面"),
        Capability("download.enqueue", 2, "download", "下载文件到本机"),
        Capability("download.status", 2, "download", "查询本插件下载状态"),
        Capability("notify.send", 2, "notify", "发送系统通知"),
        Capability("theme.read", 2, "theme", "读取当前主题"),
        Capability("theme.write", 2, "theme", "切换日夜/强调色"),
        Capability("reading.open", 2, "reading", "打开阅读区块"),
        Capability("page.components", 2, null, "页面描述组件（hero/网格/统计等）"),
    )
    private val byName = CAPABILITIES.associateBy { it.name }
    fun capability(name: String): Capability? = byName[name]

    data class Negotiation(
        /** 协商后实际暴露的 API 版本（min(宿主, 插件声明上限)）。 */
        val effectiveVersion: Int,
        val granted: Set<String>,
        /** 能力名 -> 未授予原因（version/permission/unknown）。 */
        val denied: Map<String, String>,
    ) {
        fun supports(name: String): Boolean = name in granted
    }

    fun negotiate(manifest: YzPluginManifest): Negotiation {
        val declaredMax = manifest.hostApiMax.takeIf { it > 0 } ?: VERSION
        val effective = minOf(VERSION, declaredMax).coerceAtLeast(1)
        val permissions = YzPluginManifestRules.effectivePermissions(manifest)
        val granted = mutableSetOf<String>()
        val denied = linkedMapOf<String, String>()
        CAPABILITIES.forEach { cap ->
            when {
                cap.since > effective -> denied[cap.name] = "version"
                cap.permission != null && cap.permission !in permissions ->
                    denied[cap.name] = "permission"
                else -> granted += cap.name
            }
        }
        // 插件声明想用、宿主不认识的能力：记 unknown，不拒装（降级路）。
        manifest.hostCapabilities.forEach { name ->
            if (name !in byName && name !in denied) denied[name] = "unknown"
        }
        return Negotiation(effective, granted, denied)
    }

    /** 调用前门控：未授予抛明示错误并给出降级指引，不静默、不假成功。 */
    fun requireGranted(manifest: YzPluginManifest, name: String) {
        val negotiation = negotiate(manifest)
        if (negotiation.supports(name)) return
        val cap = byName[name]
        throw IllegalStateException(when (negotiation.denied[name]) {
            "permission" -> "插件未声明 ${cap?.permission} 权限，不能使用 $name" +
                "（在清单 permissions 里声明后重新安装确认）"
            "version" -> "宿主能力 $name 需要 API v${cap?.since}，" +
                "本次协商为 v${negotiation.effectiveVersion}；" +
                "请提高清单 hostApiMax 或用 yz.host.supports 走降级路"
            else -> "宿主不支持能力 $name（当前 API v$VERSION），" +
                "请用 yz.host.supports 先查再降级"
        })
    }

    /** yz.host.info() 返回：协商结果全表，插件据此决定走哪条路。 */
    fun infoJson(manifest: YzPluginManifest, appVersion: String): JSONObject {
        val negotiation = negotiate(manifest)
        val caps = JSONArray()
        CAPABILITIES.forEach { cap ->
            caps.put(JSONObject()
                .put("name", cap.name).put("since", cap.since)
                .put("permission", cap.permission ?: JSONObject.NULL)
                .put("granted", negotiation.supports(cap.name))
                .apply {
                    negotiation.denied[cap.name]?.let { put("deniedReason", it) }
                })
        }
        manifest.hostCapabilities.filter { it !in byName }.forEach { name ->
            caps.put(JSONObject().put("name", name)
                .put("granted", false).put("deniedReason", "unknown"))
        }
        return JSONObject()
            .put("apiVersion", VERSION)
            .put("negotiatedVersion", negotiation.effectiveVersion)
            .put("declaredMin", manifest.hostApiMin)
            .put("declaredMax", manifest.hostApiMax)
            .put("appVersion", appVersion)
            .put("permissions", JSONArray(
                YzPluginManifestRules.effectivePermissions(manifest).sorted()))
            .put("capabilities", caps)
    }

    // ---- 参数清洗（JS/Python 共用口径，纯逻辑可单测）----

    /** 列表 limit 钳制：缺省 50，1..100。 */
    fun clampLimit(raw: Int, default: Int = 50): Int =
        if (raw <= 0) default else raw.coerceIn(1, 100)

    fun cleanText(raw: String, max: Int): String =
        raw.filter { it == '\n' || it.code >= 32 && it.code != 127 }.trim().take(max)

    /**
     * 直链/下载地址形状校验（纯逻辑）：只 http/https、有主机、无内嵌凭据。
     * 公网/SSRF 与域名白名单由执行层再查（需 DNS，不进纯规则）。
     */
    fun urlShapeError(url: String): String? {
        val trimmed = url.trim()
        if (trimmed.isBlank() || trimmed.length > 2048) return "地址为空或太长"
        val uri = runCatching { java.net.URI(trimmed) }.getOrNull()
            ?: return "地址无法解析"
        if (uri.scheme?.lowercase() !in setOf("http", "https"))
            return "只支持 http/https 直链"
        if (uri.host.isNullOrBlank()) return "地址缺少主机名"
        if (!uri.userInfo.isNullOrBlank()) return "地址不能内嵌账号密码"
        return null
    }

    /** 下载文件名清洗：只留基名，剥路径与危险字符，封顶 80 字。 */
    fun safeFileName(raw: String, fallback: String = "yingzhou-download"): String {
        val base = raw.substringAfterLast('/').substringAfterLast('\\')
            .filter { it.code >= 32 && it !in "<>:\"|?*" }.trim().trim('.')
            .take(80)
        return base.ifBlank { fallback }
    }

    // ---- 推荐池（玩功能插件的候选来源：收藏+历史合并去重）----

    data class PoolEntry(
        val sourceId: String,
        val vodId: String,
        val title: String,
        val cover: String = "",
        val remarks: String = "",
        val typeName: String = "",
        val inFavorite: Boolean = false,
        val episodeName: String = "",
        val positionMs: Long = 0,
        val durationMs: Long = 0,
        val updatedAt: Long = 0,
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("sourceId", sourceId).put("vodId", vodId).put("title", title)
            .put("cover", cover).put("remarks", remarks).put("typeName", typeName)
            .put("inFavorite", inFavorite).put("episodeName", episodeName)
            .put("positionMs", positionMs).put("durationMs", durationMs)
            .put("updatedAt", updatedAt)
    }

    /**
     * 合并收藏与历史为推荐池：同 sourceId+vodId 去重（收藏标记与历史
     * 进度并到一条），收藏在前（按收藏时间倒序由调用方保证入参序），
     * 历史独有随后（入参序=最近观看倒序）。纯逻辑，宿主不替插件抽选。
     */
    fun mergePool(
        favorites: List<PoolEntry>,
        history: List<PoolEntry>,
        limit: Int,
    ): List<PoolEntry> {
        val historyByKey = history.associateBy { it.sourceId to it.vodId }
        val seen = mutableSetOf<Pair<String, String>>()
        val merged = mutableListOf<PoolEntry>()
        favorites.forEach { fav ->
            val key = fav.sourceId to fav.vodId
            if (!seen.add(key)) return@forEach
            val hist = historyByKey[key]
            merged += fav.copy(
                inFavorite = true,
                episodeName = hist?.episodeName ?: fav.episodeName,
                positionMs = hist?.positionMs ?: fav.positionMs,
                durationMs = hist?.durationMs ?: fav.durationMs,
                updatedAt = maxOf(fav.updatedAt, hist?.updatedAt ?: 0),
            )
        }
        history.forEach { hist ->
            if (seen.add(hist.sourceId to hist.vodId)) merged += hist
        }
        return merged.take(clampLimit(limit, 100))
    }
}

/**
 * 宿主服务执行层：运行时已做版本+权限门控后才调这里。
 * JS 同步直调并拿返回值；Python 经效果队列在调用后回放（桥无回调），
 * 只读数据走快照。实现见 ui/plugin/AndroidPluginHostServices。
 * 未注入实现（试运行/后台）时 v2 能力明示不可用，不摆假成功。
 */
interface PluginHostServices {
    /** 执行一项已授予能力，返回结果 JSON；失败抛 IllegalStateException 人话。 */
    fun execute(plugin: InstalledPlugin, capability: String, args: JSONObject): JSONObject

    /**
     * Python 只读快照（收藏/历史/池/主题）：仅含已授予能力的数据，
     * 插件脚本内读到的是调用时刻快照，写操作走效果队列回放。
     */
    fun snapshot(plugin: InstalledPlugin, negotiation: PluginHostApi.Negotiation): JSONObject =
        JSONObject()
}

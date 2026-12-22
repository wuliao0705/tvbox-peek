package dev.yingzhou.app.player

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import dev.yingzhou.app.data.getStringSafe

// 作者：无聊
// 弹幕 API 多配置：保存多条 danmu_api 服务地址，一条启用；启用项同步到
// DanmakuPrefsStore.serviceBase，播放链路不变。链接导入走
// DanmuApi.normalizeServiceInput（服务基址归一、直链弹幕原样保留）。

data class DanmakuConfig(val name: String, val base: String, val addedAt: Long = 0L)

object DanmakuConfigs {
    /** 历史链接上限：面板/设置共用同一份历史，超限丢最旧。 */
    const val MAX_HISTORY = 12

    /** 输入校验结果：ok 时 base 为归一化地址；失败 error 必须具体可操作，不静默。 */
    data class InputCheck(val ok: Boolean, val base: String = "", val error: String = "",
        val protocolLabel: String = "")

    fun protocolLabel(base: String): String = when (DanmuApi.detectProtocol(base)) {
        DanmuApi.Protocol.DANMU_API -> "弹幕服务 · 按片名集号自动匹配"
        DanmuApi.Protocol.DIRECT_XML -> "直链 XML · 单集文件，不按片名匹配"
        DanmuApi.Protocol.DIRECT_JSON -> "直链 JSON · 单集文件，不按片名匹配"
    }

    /** 历史/状态展示名：只露主机与有无路径段，不回显 TOKEN 全文。 */
    fun displayLabel(base: String): String {
        val host = hostOf(base)
        val path = base.substringAfter("://").substringAfter('/', "")
        return if (path.isBlank()) host else "$host/…"
    }

    /**
     * 面板/设置共用的输入校验：整段分享文本先抽链接；裸本机地址补
     * http、裸公网域名补 https（normalizeServiceInput 既有口径）；
     * 非 http(s) 协议、主机不合法都给具体原因。
     */
    fun validateInput(raw: String): InputCheck {
        val text = raw.trim()
        if (text.isBlank()) return InputCheck(false,
            error = "地址为空：粘贴弹幕服务链接，或点「一键连接本机」")
        val scheme = Regex("""^([a-zA-Z][a-zA-Z0-9+.-]*)://""").find(text)?.groupValues?.get(1)?.lowercase()
        if (scheme != null && scheme != "http" && scheme != "https")
            return InputCheck(false, error = "只支持 http/https 链接，当前是 $scheme://")
        val candidate = if (text.any { it.isWhitespace() }) {
            extractBases(text).firstOrNull()
                ?: return InputCheck(false, error = "没从这段文字里找到弹幕链接，检查是否复制完整")
        } else text
        val base = DanmuApi.normalizeServiceInput(candidate)
        if (base.isBlank()) return InputCheck(false,
            error = "地址不合法：需要完整域名或本机地址，如 https://example.com/TOKEN 或 127.0.0.1:9321")
        return InputCheck(true, base = base, protocolLabel = protocolLabel(base))
    }

    /** 归一化：地址合法、按 base 去重保序、名字为空用 host、历史封顶。 */
    fun normalize(items: List<DanmakuConfig>): List<DanmakuConfig> {
        val seen = HashSet<String>()
        return items.mapNotNull { item ->
            val base = DanmuApi.normalizeServiceInput(item.base)
            if (base.isBlank() || !seen.add(base)) null
            else item.copy(base = base, name = item.name.trim().ifBlank { hostOf(base) })
        }.take(MAX_HISTORY)
    }

    fun hostOf(base: String): String =
        base.substringAfter("://").substringBefore('/').ifBlank { base }

    /** 从整段文本（链接/JSON/分享口令）提取候选服务地址。 */
    fun extractBases(text: String): List<String> =
        Regex("""https?://[^\s"'<>，。；、）】]+""").findAll(text)
            .map { DanmuApi.normalizeServiceInput(it.value) }
            .filter { it.isNotBlank() }.distinct().toList()

    /** 探活 URL：服务基址走搜索接口（最轻）；直链弹幕探活即拉文件本身。 */
    fun probeUrl(base: String): String {
        val input = DanmuApi.normalizeServiceInput(base)
        return if (input.isNotBlank() &&
            DanmuApi.detectProtocol(input) != DanmuApi.Protocol.DANMU_API) input
        else DanmuApi.searchAnimeUrl(base, "test")
    }
}

class DanmakuConfigStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("yingzhou_danmaku_configs", Context.MODE_PRIVATE)
    private val legacy = DanmakuPrefsStore(appContext)

    fun list(): List<DanmakuConfig> {
        val arr = runCatching { JSONArray(prefs.getStringSafe(KEY, "[]")) }.getOrDefault(JSONArray())
        val items = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            DanmakuConfig(o.optString("name"), o.optString("base"), o.optLong("addedAt"))
        }
        val normalized = DanmakuConfigs.normalize(items)
        // 旧单地址迁移：列表为空但旧地址存在时收进来并设为启用。
        if (normalized.isEmpty() && legacy.serviceBase.isNotBlank()) {
            val migrated = DanmakuConfigs.normalize(
                listOf(DanmakuConfig("", legacy.serviceBase, System.currentTimeMillis())))
            save(migrated, migrated.firstOrNull()?.base.orEmpty())
            return migrated
        }
        return normalized
    }

    fun activeBase(): String {
        val saved = prefs.getStringSafe(ACTIVE, "").orEmpty()
        val items = list()
        return when {
            items.any { it.base == saved } -> saved
            legacy.serviceBase.isNotBlank() -> legacy.serviceBase
            else -> items.firstOrNull()?.base.orEmpty()
        }
    }

    /** 新增或更新（同 base 覆盖名字），可同时设为启用。返回归一化后的配置。 */
    fun upsert(name: String, base: String, activate: Boolean = true): DanmakuConfig? {
        val normalizedBase = DanmuApi.normalizeServiceInput(base)
        if (normalizedBase.isBlank()) return null
        val config = DanmakuConfig(name.trim().ifBlank { DanmakuConfigs.hostOf(normalizedBase) },
            normalizedBase, System.currentTimeMillis())
        val items = DanmakuConfigs.normalize(
            listOf(config) + list().filterNot { it.base == normalizedBase })
        save(items, if (activate) normalizedBase else activeBase())
        return config
    }

    fun activate(base: String) {
        val normalizedBase = DanmuApi.normalizeServiceInput(base)
        if (list().none { it.base == normalizedBase }) return
        save(list(), normalizedBase)
    }

    /** 清除全部历史与启用地址（面板/设置共用）；播放页未配置时仍兜底本机口。 */
    fun clearAll() = save(emptyList(), "")

    fun remove(base: String) {
        val items = list().filterNot { it.base == DanmuApi.normalizeServiceInput(base) }
        val active = activeBase()
        save(items, if (items.any { it.base == active }) active
            else items.firstOrNull()?.base.orEmpty())
    }

    private fun save(items: List<DanmakuConfig>, active: String) {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(JSONObject().put("name", item.name).put("base", item.base)
                .put("addedAt", item.addedAt))
        }
        prefs.edit().putString(KEY, arr.toString()).putString(ACTIVE, active).apply()
        legacy.serviceBase = active
    }

    private companion object {
        const val KEY = "configs"
        const val ACTIVE = "active_base"
    }
}

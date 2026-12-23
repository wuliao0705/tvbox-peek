package dev.yingzhou.app.plugin

import org.json.JSONObject

// 作者：无聊
// 路5 插件页面描述（yz-plugin page v1 最小版）：插件 open()/action() 只返回
// 结构化描述，宿主原生渲染，插件拿不到任意 UI。字段全部钳制长度/条数，
// 坏字段丢弃不崩宿主；未知字段忽略（向前兼容，旧宿主读新插件不炸）。
//
// {
//   "title": "示例阅读",            // ≤40 字，缺省用插槽标题
//   "body": "正文……",               // ≤4000 字
//   "items": [{"title":"书名","subtitle":"作者","badge":"在读"}],  // ≤50 条
//   "actions": [{"id":"shelf","label":"打开书架","primary":true}] // ≤6 个
// }
// 点 action：插件声明了 action 能力时宿主调 action({slot,action}) 并以
// 返回的新页面描述整页替换；未声明则宿主明示，不摆假按钮。

data class PluginPageItem(
    val title: String,
    val subtitle: String = "",
    val badge: String = "",
    /** 条目 id（点按回传 action 入参 item）；空=用标题。 */
    val id: String = "",
    /** 封面图 http/https 地址；坏地址在解析期丢弃不渲染。 */
    val image: String = "",
    /** 点按触发的 action id；空=不可点（宿主不摆假点按）。 */
    val actionId: String = "",
)

data class PluginPageAction(val id: String, val label: String, val primary: Boolean = false)

/**
 * 页面描述组件（宿主 API v2 page.components）：插件声明结构、宿主原生
 * 渲染，玩功能插件不用只挤 title/body/items。未知 type 丢弃不崩
 * （向前兼容）；旧插件不声明 components 时渲染口径不变。
 * type: hero(大图头)/section(标题+正文)/notice(提示条,tone)/
 * stats(数值格)/chips(标签流)/list(条目列表)/grid(封面网格)/divider。
 */
data class PluginPageComponent(
    val type: String,
    val title: String = "",
    val body: String = "",
    val image: String = "",
    val tone: String = "info",
    val items: List<PluginPageItem> = emptyList(),
    val actions: List<PluginPageAction> = emptyList(),
)

data class PluginPage(
    val title: String,
    val body: String = "",
    val items: List<PluginPageItem> = emptyList(),
    val actions: List<PluginPageAction> = emptyList(),
    val components: List<PluginPageComponent> = emptyList(),
) {
    val isEmpty: Boolean get() = body.isBlank() && items.isEmpty() &&
        actions.isEmpty() && components.isEmpty()
}

object PluginPageRules {
    const val MAX_TITLE = 40
    const val MAX_BODY = 4000
    const val MAX_ITEMS = 50
    const val MAX_ACTIONS = 6
    const val MAX_COMPONENTS = 20
    const val MAX_COMPONENT_ITEMS = 30
    val COMPONENT_TYPES = setOf(
        "hero", "section", "notice", "stats", "chips", "list", "grid", "divider")
    val COMPONENT_TONES = setOf("info", "success", "warn", "error")
    private val ACTION_ID_RE = Regex("[a-zA-Z][a-zA-Z0-9_-]{0,31}")

    /** 封面地址清洗：只 http/https、无空白、封顶 512；坏地址回空不渲染。 */
    fun cleanImage(raw: String): String {
        val url = raw.trim()
        if (url.length > 512 || url.any { it.isWhitespace() }) return ""
        return if (PluginHostApi.urlShapeError(url) == null) url else ""
    }

    private fun parseItem(item: JSONObject): PluginPageItem? {
        val itemTitle = clean(item.optString("title"), 60)
        if (itemTitle.isBlank()) return null
        val actionId = item.optString("action").trim()
            .ifBlank { item.optString("actionId").trim() }
        return PluginPageItem(
            itemTitle,
            clean(item.optString("subtitle"), 120),
            clean(item.optString("badge"), 12),
            id = clean(item.optString("id"), 128),
            image = cleanImage(item.optString("image")
                .ifBlank { item.optString("cover") }),
            actionId = actionId.takeIf { ACTION_ID_RE.matches(it) }.orEmpty(),
        )
    }

    private fun parseItems(obj: JSONObject, key: String, max: Int): List<PluginPageItem> =
        obj.optJSONArray(key)?.let { arr ->
            (0 until minOf(arr.length(), max)).mapNotNull { i ->
                arr.optJSONObject(i)?.let(::parseItem)
            }
        } ?: emptyList()

    private fun parseActions(obj: JSONObject): List<PluginPageAction> {
        val seen = mutableSetOf<String>()
        return obj.optJSONArray("actions")?.let { arr ->
            (0 until arr.length()).mapNotNull { i ->
                val action = arr.optJSONObject(i) ?: return@mapNotNull null
                val id = action.optString("id").trim()
                val label = clean(action.optString("label"), 16)
                if (!ACTION_ID_RE.matches(id) || label.isBlank() || !seen.add(id)) null
                else PluginPageAction(id, label, action.optBoolean("primary"))
            }.take(MAX_ACTIONS)
        } ?: emptyList()
    }

    private fun parseComponents(obj: JSONObject): List<PluginPageComponent> =
        obj.optJSONArray("components")?.let { arr ->
            (0 until minOf(arr.length(), MAX_COMPONENTS)).mapNotNull { i ->
                val comp = arr.optJSONObject(i) ?: return@mapNotNull null
                val type = comp.optString("type").trim().lowercase()
                if (type !in COMPONENT_TYPES) return@mapNotNull null
                val parsed = PluginPageComponent(
                    type = type,
                    title = clean(comp.optString("title"), 60),
                    body = clean(comp.optString("body"), 1000),
                    image = cleanImage(comp.optString("image")
                        .ifBlank { comp.optString("cover") }),
                    tone = comp.optString("tone").trim().lowercase()
                        .takeIf { it in COMPONENT_TONES } ?: "info",
                    items = parseItems(comp, "items", MAX_COMPONENT_ITEMS),
                    actions = parseActions(comp),
                )
                // 空组件（无标题/正文/条目/动作/图）丢弃，divider 除外。
                if (type != "divider" && parsed.title.isBlank() &&
                    parsed.body.isBlank() && parsed.items.isEmpty() &&
                    parsed.actions.isEmpty() && parsed.image.isBlank()) null
                else parsed
            }
        } ?: emptyList()

    /** 清洗插件文本：去控制字符（保留换行/制表），钳长度。 */
    fun clean(raw: String, max: Int): String =
        raw.filter { it == '\n' || it == '\t' || it.code >= 32 && it.code != 127 }
            .trim().take(max)

    /**
     * 解析页面描述。根对象或 {"page":{...}} 包裹都认；完全解析不出
     * 抛 IllegalArgumentException（宿主显示失败原因，不白屏）。
     */
    fun parse(json: String, fallbackTitle: String): PluginPage {
        val root = runCatching { JSONObject(json) }.getOrNull()
            ?: throw IllegalArgumentException("插件返回的不是页面描述 JSON")
        val obj = root.optJSONObject("page") ?: root
        val title = clean(obj.optString("title"), MAX_TITLE)
            .ifBlank { clean(fallbackTitle, MAX_TITLE).ifBlank { "插件" } }
        return PluginPage(
            title,
            clean(obj.optString("body"), MAX_BODY),
            parseItems(obj, "items", MAX_ITEMS),
            parseActions(obj),
            parseComponents(obj),
        )
    }

    /** open() 入参：插槽 + 宿主上下文（详情条目/播放状态/货架条目等）。 */
    fun openArgs(slot: String, contextJson: String = ""): String =
        PluginExtensionRules.contextArgs(slot, contextJson)

    /** action() 入参：插槽 + 动作 id + 同一份宿主上下文。 */
    fun actionArgs(slot: String, actionId: String, contextJson: String = ""): String =
        PluginExtensionRules.contextArgs(slot, contextJson, actionId)

    /** 条目点按入参：在 actionArgs 基础上带 item id（推荐池选片等）。 */
    fun itemActionArgs(slot: String, actionId: String, itemId: String,
                       contextJson: String = ""): String {
        val args = JSONObject(actionArgs(slot, actionId, contextJson))
        if (itemId.isNotBlank()) args.put("item", itemId.take(128))
        return args.toString()
    }
}

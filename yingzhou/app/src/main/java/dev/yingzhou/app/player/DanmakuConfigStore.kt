package dev.yingzhou.app.player

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

// 作者：无聊
// 弹幕 API 多配置：保存多条 danmu_api 服务地址，一条启用；启用项同步到
// DanmakuPrefsStore.serviceBase，播放链路不变。链接导入走 DanmuApi.normalizeBase。

data class DanmakuConfig(val name: String, val base: String, val addedAt: Long = 0L)

object DanmakuConfigs {
    /** 归一化：地址合法、按 base 去重保序、名字为空用 host。 */
    fun normalize(items: List<DanmakuConfig>): List<DanmakuConfig> {
        val seen = HashSet<String>()
        return items.mapNotNull { item ->
            val base = DanmuApi.normalizeBase(item.base)
            if (base.isBlank() || !seen.add(base)) null
            else item.copy(base = base, name = item.name.trim().ifBlank { hostOf(base) })
        }
    }

    fun hostOf(base: String): String =
        base.substringAfter("://").substringBefore('/').ifBlank { base }

    /** 从整段文本（链接/JSON/分享口令）提取候选服务地址。 */
    fun extractBases(text: String): List<String> =
        Regex("""https?://[^\s"'<>，。；、）】]+""").findAll(text)
            .map { DanmuApi.normalizeBase(it.value) }
            .filter { it.isNotBlank() }.distinct().toList()

    /** 探活 URL：搜索接口最轻，通了说明服务活着。 */
    fun probeUrl(base: String): String = DanmuApi.searchAnimeUrl(base, "test")
}

/**
 * 可选择预置（2026-12-16 GitHub 核查）：
 * - api.danmu.icu：上游 huangxd-/danmu_api 的 OTHER_SERVER 默认兜底第三方服务器。
 * - 其余公共实例来自 ForwardWidgets 公开弹幕服务器列表；公共实例随时可能失效，
 *   启用前先探活，探活不过就换一条或自部署。
 * - 本机自部署：Docker/Node 跑 danmu_api 后默认地址（token 默认 87654321）。
 * 其他方案（自部署，最稳）：GitHub huangxd-/danmu_api 支持 Vercel / Cloudflare /
 * Netlify / EdgeOne 一键部署与 Docker（logvar/danmu-api），部署后把地址粘贴导入即可。
 */
object DanmakuPresets {
    data class Preset(val name: String, val base: String, val note: String)

    const val GITHUB_REPO = "https://github.com/huangxd-/danmu_api"
    const val DOCKER_CMD =
        "docker run -d -p 9321:9321 --name danmu-api -e TOKEN=87654321 logvar/danmu-api:latest"

    val ALL: List<Preset> = listOf(
        Preset("公共实例 · danmu.icu", "https://api.danmu.icu", "上游默认兜底第三方"),
        Preset("公共实例 · lyz05", "https://fc.lyz05.cn", "公开列表，先探活"),
        Preset("公共实例 · 56uxi", "https://danmu.56uxi.com", "公开列表，先探活"),
        Preset("公共实例 · hls.one", "https://dmku.hls.one", "公开列表，先探活"),
        Preset("公共实例 · 678.ooo", "https://se.678.ooo", "公开列表，先探活"),
        Preset("公共实例 · lxlad", "https://dm.lxlad.com", "公开列表，先探活"),
        Preset("本机 danmu-api-android", "http://127.0.0.1:9321", "手机本机 App 服务，默认端口 9321；设了 TOKEN 在地址后加 /TOKEN"),
        Preset("本机自部署", "http://127.0.0.1:9321/87654321", "Docker/Node 本地跑 danmu_api"),
    )

    /** App 内教程：可选配置怎么选、自部署怎么配、填什么格式、探活不过怎么办。 */
    val TUTORIAL: List<Pair<String, String>> = listOf(
        "方案一 · 公共实例（最省事）" to
            "直接在上方预置里点「探活」，通过了再点「启用」。公共实例是别人部署的 danmu_api，" +
            "随时可能失效或限流；探活不过就换下一条，不要反复重试同一条。",
        "方案二 · 一键云部署（推荐，最稳）" to
            "点下方「打开 GitHub 一键部署」进 huangxd-/danmu_api 仓库，选 Vercel / Cloudflare / " +
            "Netlify / EdgeOne 任一按钮，用自己的账号一键部署；在平台的环境变量里加 TOKEN（自己定一串），" +
            "保存后重新部署。部署完拿到形如 https://你的域名 的地址，回到这里填 https://你的域名/你的TOKEN 保存。",
        "方案三 · Docker / 本地部署" to
            "有 NAS 或小鸡时点「复制 Docker 命令」到机器上执行（镜像 logvar/danmu-api，端口 9321，" +
            "TOKEN 环境变量自己改）；没 Docker 也可装 Node 18+ 后克隆仓库 npm install && npm start。" +
            "同一局域网填 http://机器IP:9321/你的TOKEN；只在本机跑才用 127.0.0.1 预置。",
        "地址格式" to
            "只填服务根地址，不要带 /api/v2/... 路径。自定义 TOKEN 时格式是 域名/TOKEN；" +
            "用默认 TOKEN 87654321 时可只填域名。填完点保存，再点对应预置或播放一集验证弹幕是否挂载。",
        "探活不过怎么办" to
            "先确认地址能在浏览器打开、TOKEN 没填错、云平台已重新部署生效；公共实例全挂时换自部署。" +
            "弹幕没挂载多半是片名/集号没匹配上，可在播放页手动搜索弹幕。",
    )

    /** 预置地址都须能被 normalizeBase 接受，否则点选了也存不进去。 */
    fun valid(): List<Preset> = ALL.filter { DanmuApi.normalizeBase(it.base).isNotBlank() }
}

class DanmakuConfigStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("yingzhou_danmaku_configs", Context.MODE_PRIVATE)
    private val legacy = DanmakuPrefsStore(appContext)

    fun list(): List<DanmakuConfig> {
        val arr = runCatching { JSONArray(prefs.getString(KEY, "[]")) }.getOrDefault(JSONArray())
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
        val saved = prefs.getString(ACTIVE, "").orEmpty()
        val items = list()
        return when {
            items.any { it.base == saved } -> saved
            legacy.serviceBase.isNotBlank() -> legacy.serviceBase
            else -> items.firstOrNull()?.base.orEmpty()
        }
    }

    /** 新增或更新（同 base 覆盖名字），可同时设为启用。返回归一化后的配置。 */
    fun upsert(name: String, base: String, activate: Boolean = true): DanmakuConfig? {
        val normalizedBase = DanmuApi.normalizeBase(base)
        if (normalizedBase.isBlank()) return null
        val config = DanmakuConfig(name.trim().ifBlank { DanmakuConfigs.hostOf(normalizedBase) },
            normalizedBase, System.currentTimeMillis())
        val items = DanmakuConfigs.normalize(
            listOf(config) + list().filterNot { it.base == normalizedBase })
        save(items, if (activate) normalizedBase else activeBase())
        return config
    }

    fun activate(base: String) {
        val normalizedBase = DanmuApi.normalizeBase(base)
        if (list().none { it.base == normalizedBase }) return
        save(list(), normalizedBase)
    }

    fun remove(base: String) {
        val items = list().filterNot { it.base == DanmuApi.normalizeBase(base) }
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

package dev.yingzhou.app.music

import org.json.JSONArray
import org.json.JSONObject

// 作者：无聊
// 洛雪 LX 音源协议层（纯逻辑可单测）：
// - 脚本 send('inited', {sources:{kw:{actions,qualitys},...}}) 的能力识别。
//   静态扫脚本只能认出一部分（2026-12-16 实测 17 条预置静态平台识别
//   仅 3 条全对，sources 多为动态拼装/混淆），运行时 inited 才是准的；
//   部分脚本异步 inited（先拉远程配置），能力为空时按未知处理、照样尝试。
// - musicUrl/lyric/pic 的 musicInfo 组装（各平台字段差异）。
// - 导入前的人话诊断（网页/JSON/压缩包/代码块围栏等常见误导入）。

/** 洛雪脚本在 inited 里声明的单个平台能力。 */
data class LxSourceCapability(
    val source: String,
    val actions: List<String> = emptyList(),
    /** 脚本声明的音质拼写原样保留（如 qdy 用 24bit 而非 flac24bit）。 */
    val qualitys: List<String> = emptyList(),
) {
    fun supports(action: String): Boolean =
        actions.isEmpty() || action in actions
}

object LxProtocol {

    /** 洛雪常见平台 id（含汽水 qs，静态/运行时都认）。 */
    val PLATFORMS = listOf("kw", "kg", "tx", "wy", "mg", "qs", "bd", "xm")

    /**
     * 解析 inited sources。入参可以是垫片 load 返回的 {"ok":true,"sources":{...}}，
     * 也可以是裸 sources 对象。解析失败返回空表（未知能力，不阻塞尝试）。
     */
    fun parseInitedSources(json: String): Map<String, LxSourceCapability> {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyMap()
        val sources = root.optJSONObject("sources") ?: root
        val out = LinkedHashMap<String, LxSourceCapability>()
        sources.keys().forEach { key ->
            val o = sources.optJSONObject(key) ?: return@forEach
            out[key.lowercase()] = LxSourceCapability(
                source = key.lowercase(),
                actions = o.opt("actions").toStrings(),
                qualitys = (o.opt("qualitys") ?: o.opt("qualities")).toStrings(),
            )
        }
        return out
    }

    /** actions/qualitys 数组形或对象形（{"128k":{},"320k":{}} 取键名）都认。 */
    private fun Any?.toStrings(): List<String> = when (this) {
        is JSONArray -> (0 until length()).mapNotNull {
            optString(it).takeIf { s -> s.isNotBlank() }
        }
        is JSONObject -> keys().asSequence().filter { it.isNotBlank() }.toList()
        is String -> listOf(this).filter { it.isNotBlank() }
        else -> emptyList()
    }

    /**
     * 按能力给洛雪插件排序：声明支持该平台+动作的在前，能力未知的其次，
     * 声明了 sources 却不含该平台/动作的最后（聚合源偶尔不声明也支持，
     * 不直接剔除，排最后兜底）。同档保持用户排序（优先序）。
     */
    fun orderPlugins(
        plugins: List<ImportedPlugin>,
        capsByPluginId: Map<String, Map<String, LxSourceCapability>>,
        source: String,
        action: String,
    ): List<ImportedPlugin> = plugins.sortedBy { plugin ->
        val caps = capsByPluginId[plugin.id]
        when {
            caps.isNullOrEmpty() -> 1
            caps[source]?.supports(action) == true -> 0
            else -> 2
        }
    }

    /**
     * 把要请求的音质映射成脚本声明的拼写：声明含等价拼写（如 24bit）
     * 用声明拼写；声明的最高档低于请求时降到声明最高档（只声明 128k
     * 的源请求 320k 必被拒，直接降档比失败重试省一轮）；
     * 声明为空（未知）原样请求。
     */
    fun qualityFor(cap: LxSourceCapability?, requested: String): String {
        val declared = cap?.qualitys.orEmpty()
        if (declared.isEmpty()) return requested
        val want = MusicQuality.normalize(requested)
        declared.firstOrNull { MusicQuality.normalize(it) == want }
            ?.let { return it }
        val lower = declared.filter { MusicQuality.rank(it) in 1..MusicQuality.rank(want) }
            .maxByOrNull { MusicQuality.rank(it) }
        if (lower != null) return lower
        // 声明的都比请求高：取声明最低档（最省流量且大概率可用）。
        return declared.minByOrNull {
            MusicQuality.rank(it).takeIf { r -> r > 0 } ?: Int.MAX_VALUE
        } ?: requested
    }

    /**
     * 组装洛雪 musicInfo：标准字段 + 从歌曲原始条目透传平台专有字段
     * （酷狗 hash、咪咕 copyrightId、QQ strMediaMid/albumMid 等，
     * 缺了这些字段对应平台取链必失败）。interval 用洛雪的 "mm:ss" 字符串。
     */
    fun musicInfo(song: MusicSong, lxSource: String): JSONObject {
        val info = JSONObject()
        val raw = runCatching { JSONObject(song.raw) }.getOrNull()
        // 先透传原始字段（平台专有 id 都在里面），再用标准字段覆盖保证一致。
        raw?.keys()?.forEach { key -> info.put(key, raw.opt(key)) }
        info.put("name", song.title)
            .put("singer", song.artist)
            .put("source", lxSource)
            .put("songmid", song.id)
            .put("albumName", song.album)
            .put("img", song.cover)
            .put("interval", formatInterval(song.durationSec))
        if (!info.has("albumId")) {
            raw?.optString("ALBUMID")?.takeIf { it.isNotBlank() }
                ?.let { info.put("albumId", it) }
        }
        if (song.qualities.isNotEmpty() && !info.has("types")) {
            val types = JSONArray()
            val typeMap = JSONObject()
            song.qualities.forEach { q ->
                types.put(JSONObject().put("type", q))
                typeMap.put(q, JSONObject().put("type", q))
            }
            info.put("types", types).put("_types", typeMap)
        }
        return info
    }

    fun formatInterval(durationSec: Int): String {
        if (durationSec <= 0) return ""
        return "%02d:%02d".format(durationSec / 60, durationSec % 60)
    }

    /** request 入参：{source, action, info}，musicUrl 的 info 带 type。 */
    fun requestArg(song: MusicSong, lxSource: String, action: String,
                   quality: String = ""): JSONObject {
        val info = JSONObject().put("musicInfo", musicInfo(song, lxSource))
        if (action == "musicUrl") info.put("type", quality)
        return JSONObject().put("source", lxSource).put("action", action)
            .put("info", info)
    }
}

/** 导入前处理与诊断：三路导入（文件/粘贴/链接）共用，失败给人话原因。 */
object MusicImportCheck {

    /** 去 BOM、去 Markdown 代码块围栏（粘贴分享帖里的脚本常见）。 */
    fun normalize(script: String): String {
        var text = script.removePrefix("\uFEFF").trim()
        for (fence in listOf("```", "~~~")) {
            if (text.startsWith(fence)) {
                text = text.removePrefix(fence)
                    .substringAfter('\n', "")
                    .trimEnd()
                    .removeSuffix(fence)
                    .trim()
                break
            }
        }
        return text
    }

    /**
     * 返回 null 表示可以继续走元信息解析；非 null 是给用户看的失败原因。
     * 只拦明显不是脚本的内容，识别不了的脚本仍交给 MusicPluginParser。
     */
    fun diagnose(script: String): String? {
        val text = script.trim()
        if (text.isBlank()) return "脚本内容为空，请重新选择文件或粘贴完整脚本"
        val head = text.take(512).lowercase()
        return when {
            head.startsWith("<!doctype") || head.startsWith("<html") ||
                ("<head" in head && "<body" in text.take(4096).lowercase()) ->
                "下载到的是网页不是音源脚本：链接多半是介绍页/分享页，" +
                    "请换脚本直链（.js 结尾），GitHub 请用 raw 链接"
            text.startsWith("PK\u0003\u0004") ->
                "这是压缩包（zip），请先解压出 .js 脚本再导入"
            text.startsWith("{") && "\"@name\"" !in text.take(4096) &&
                "module.exports" !in text ->
                "这是 JSON 配置不是音源脚本（可能是更新检查文件），请导入 .js 脚本本体"
            text.length < 100 ->
                "脚本太短（${text.length} 字符），不像完整的音源脚本，请检查是否复制完整"
            else -> null
        }
    }
}

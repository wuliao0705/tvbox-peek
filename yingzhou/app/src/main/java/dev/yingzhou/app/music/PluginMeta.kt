package dev.yingzhou.app.music

// 作者：无聊

/** 音源脚本类型。 */
enum class MusicPluginKind { MUSICFREE, LX_SCRIPT, UNKNOWN }

/**
 * 音源脚本元信息（导入时静态解析，不执行脚本）。
 * MusicFree：module.exports 里的 platform/author/version/supportedQualities/
 * supportedSearchType/userVariables。
 * 洛雪：文件头注释 @name/@author/@version/@description，lx.on('request')。
 */
data class MusicPluginMeta(
    val kind: MusicPluginKind,
    val name: String = "",
    val author: String = "",
    val version: String = "",
    val qualities: List<String> = emptyList(),
    val searchTypes: List<String> = emptyList(),
    /** 需要用户填写的变量 key（如 SESSDATA），值加密存储不回显。 */
    val userVariableKeys: List<String> = emptyList(),
    val capabilities: Set<String> = emptySet(),
) {
    val usable: Boolean
        get() = kind != MusicPluginKind.UNKNOWN && name.isNotBlank() &&
            ("search" in capabilities || "request" in capabilities)
}

object MusicPluginParser {

    private val CAPABILITIES = listOf(
        "search", "getMediaSource", "getLyric", "getAlbumInfo",
        "getMusicSheetInfo", "importMusicSheet", "getArtistWorks",
        "getTopLists", "getRecommendSheetsByTag",
    )

    /** 静态解析永不抛：正则在 Android ICU 下与 JVM 语义不同（如未转义 } 直接
     * PatternSyntaxException 崩导入），任何异常都降级为 UNKNOWN 由上层给原因。 */
    fun parse(script: String): MusicPluginMeta = runCatching {
        val head = script.removePrefix("\uFEFF").take(200_000)
        when {
            ("module.exports" in head || "exports.platform" in head) && "platform" in head ->
                parseMusicFree(head)
            // 洛雪：混淆源常把 on 解构改名（const{on:_ej}=globalThis.lx），
            // 不能只认 lx.on 字面量；@name 头 + 任一 lx 运行时标记即认。
            "@name" in head && ("globalThis.lx" in head || "lx.on" in head ||
                "EVENT_NAMES" in head || "@update_url" in head) -> parseLx(head)
            else -> MusicPluginMeta(MusicPluginKind.UNKNOWN)
        }
    }.getOrDefault(MusicPluginMeta(MusicPluginKind.UNKNOWN))

    private fun parseMusicFree(s: String): MusicPluginMeta {
        fun strField(key: String): String =
            Regex("""["']?${Regex.escape(key)}["']?\s*:\s*["']([^"']*)["']""")
                .find(s)?.groupValues?.get(1)?.trim().orEmpty()
        fun listField(key: String): List<String> {
            val body = Regex(
                """["']?${Regex.escape(key)}["']?\s*:\s*\[([^\]]*)\]""",
            ).find(s)?.groupValues?.get(1).orEmpty()
            return Regex("""["']([^"']+)["']""").findAll(body)
                .map { it.groupValues[1] }.toList()
        }
        val userVars = Regex("""key\s*:\s*["']([^"']+)["']""")
            .findAll(s.substringAfter("userVariables", ""))
            .map { it.groupValues[1] }.distinct().toList()
        return MusicPluginMeta(
            kind = MusicPluginKind.MUSICFREE,
            name = strField("platform"),
            author = strField("author"),
            version = strField("version"),
            qualities = listField("supportedQualities"),
            searchTypes = listField("supportedSearchType"),
            userVariableKeys = userVars,
            capabilities = CAPABILITIES.filter { it in s }.toSet(),
        )
    }

    private fun parseLx(s: String): MusicPluginMeta {
        fun tag(name: String): String =
            Regex("""@${Regex.escape(name)}\s+(.+)""").find(s)
                ?.groupValues?.get(1)?.trim()?.removeSuffix("*/")?.trim().orEmpty()
        // ICU 正则：字面 } 必须转义为 \}，未转义在 Android 直接崩（JVM 不崩，
        // 单测测不出来）。sources 是嵌套对象，[^}]* 只截到第一个内层 }，
        // 平台只剩一个；改在 sources 段内按已知平台键扫描。
        val sourcesAt = Regex("""sources\s*:\s*\{""").find(s)?.range?.last ?: -1
        val segment = if (sourcesAt >= 0) s.substring(sourcesAt, minOf(s.length, sourcesAt + 6000)) else ""
        val platforms = listOf("kg", "tx", "wy", "kw", "mg", "bd", "xm")
            .filter { Regex("""(?:^|[,{\s])$it\s*:\s*\{""").containsMatchIn(segment) }
        return MusicPluginMeta(
            kind = MusicPluginKind.LX_SCRIPT,
            name = tag("name"),
            author = tag("author"),
            version = tag("version"),
            searchTypes = platforms,
            capabilities = setOf("request"),
        )
    }

    /**
     * 洛雪 musicSdk 平台可用性标注（2026-12-16 本机实测搜索）：
     * kw/tx/mg 可用；kg 返回空（风控）；wy 搜索失败；bd 超时；xm 已停服为桩。
     * 标注只作导入提示，实际以用户网络为准。
     */
    fun lxSdkPlatformNote(platformId: String): String = when (platformId) {
        "kw" -> "酷我：实测搜索可用"
        "tx" -> "QQ音乐：实测搜索可用"
        "mg" -> "咪咕：实测搜索可用"
        "kg" -> "酷狗：实测返回空，可能被风控"
        "wy" -> "网易云：实测搜索失败"
        "bd" -> "百度：实测超时"
        "xm" -> "虾米：已停服，不可用"
        else -> "未知平台"
    }
}

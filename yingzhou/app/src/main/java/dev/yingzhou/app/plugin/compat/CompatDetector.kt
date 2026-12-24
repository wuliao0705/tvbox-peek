package dev.yingzhou.app.plugin.compat

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

// 作者：无聊
// 旧格式自动识别（F 包 3.2 规则表）：只看结构特征、不只凭扩展名、
// 识别阶段绝不执行任何代码；多重匹配返回多个候选，由转换器判歧义。

/** 安全读 zip：限条目数/单文件/总大小，路径穿越与重名直接报错说明。 */
internal object CompatZip {
    data class Entry(val name: String, val bytes: ByteArray) {
        val text: String get() = String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
        override fun equals(other: Any?): Boolean =
            other is Entry && name == other.name && bytes.contentEquals(other.bytes)
        override fun hashCode(): Int = 31 * name.hashCode() + bytes.contentHashCode()
    }

    sealed interface Read {
        data class Ok(val entries: List<Entry>) : Read
        data class Bad(val issue: CompatIssue) : Read
    }

    fun read(bytes: ByteArray, policy: CompatPolicy): Read {
        val entries = mutableListOf<Entry>()
        var total = 0L
        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { stream ->
                while (true) {
                    val e = stream.nextEntry ?: break
                    val name = e.name.replace('\\', '/')
                    if (name.isBlank() || name.startsWith("/") || ".." in name.split('/'))
                        return Read.Bad(CompatIssue(CompatIssue.UNSAFE,
                            "压缩包含不安全路径：${e.name}", "去掉路径穿越条目后重新打包"))
                    if (entries.size >= 128)
                        return Read.Bad(CompatIssue(CompatIssue.TOO_LARGE,
                            "压缩包文件过多（上限 128 个）", "精简包内文件"))
                    if (entries.any { it.name == name })
                        return Read.Bad(CompatIssue(CompatIssue.INVALID,
                            "压缩包内文件重名：$name", "去掉重复文件后重新打包"))
                    val out = ByteArrayOutputStream()
                    val block = ByteArray(16384)
                    while (true) {
                        val n = stream.read(block); if (n < 0) break
                        if (out.size() + n > policy.maxPackageBytes)
                            return Read.Bad(CompatIssue(CompatIssue.TOO_LARGE,
                                "包内文件过大：$name", "单文件不超过 ${policy.maxPackageBytes / 1024 / 1024} MiB"))
                        out.write(block, 0, n)
                    }
                    total += out.size()
                    if (total > policy.maxPackageBytes)
                        return Read.Bad(CompatIssue(CompatIssue.TOO_LARGE,
                            "压缩包解压后超过 ${policy.maxPackageBytes / 1024 / 1024} MiB",
                            "精简包体积后重试"))
                    if (!e.isDirectory) entries += Entry(name, out.toByteArray())
                    stream.closeEntry()
                }
            }
        } catch (ex: Exception) {
            return Read.Bad(CompatIssue(CompatIssue.INVALID,
                "压缩包损坏或不是 ZIP：${ex.message ?: "读取失败"}", "换一个完整的文件重试"))
        }
        if (entries.isEmpty())
            return Read.Bad(CompatIssue(CompatIssue.INVALID, "压缩包是空的", "包内至少要有清单文件"))
        return Read.Ok(entries)
    }
}

object CompatDetector {

    /** 返回按置信分降序的候选；空=未知格式。forcedFormat 不影响识别结果。 */
    fun detect(input: CompatInput, policy: CompatPolicy = CompatPolicy()): List<CompatCandidate> {
        if (input.bytes.isEmpty()) return emptyList()
        if (input.isZip) return detectZip(input, policy)
        val text = input.text.trim()
        if (text.isEmpty()) return emptyList()
        val out = mutableListOf<CompatCandidate>()
        detectPy(text, input.sourceName)?.let { out += it }
        // JSON 家族：对象或数组
        val obj = runCatching { JSONObject(text) }.getOrNull()
        val arr = if (obj == null) runCatching { JSONArray(text) }.getOrNull() else null
        if (obj != null) out += detectJsonObject(obj)
        if (arr != null) detectJsonArray(arr)?.let { out += it }
        if (obj == null && arr == null) detectHaikuoJs(text)?.let { out += it }
        return out.sortedByDescending { it.confidence }
    }

    /** 歧义判定：前两名都强且分差小 = 多重匹配，禁止静默选错。 */
    fun isAmbiguous(candidates: List<CompatCandidate>): Boolean {
        if (candidates.size < 2) return false
        val (a, b) = candidates[0] to candidates[1]
        return a.confidence >= 70 && b.confidence >= 70 && a.confidence - b.confidence <= 15
    }

    private fun detectZip(input: CompatInput, policy: CompatPolicy): List<CompatCandidate> {
        val read = CompatZip.read(input.bytes, policy)
        if (read !is CompatZip.Read.Ok) return emptyList()
        val names = read.entries.map { it.name }
        val out = mutableListOf<CompatCandidate>()
        val manifestEntry = read.entries.firstOrNull { it.name == "manifest.json" }
        if (manifestEntry != null) {
            val schema = runCatching { JSONObject(manifestEntry.text).optInt("schema", 1) }
                .getOrDefault(1)
            if (schema >= 2) out += CompatCandidate(CompatFormat.YZ_V2_MANIFEST, 95,
                listOf("ZIP 根目录 manifest.json 且 schema=$schema"))
            else out += CompatCandidate(CompatFormat.YZ_V1_YZP, 95,
                listOf("ZIP 根目录含 manifest.json（.yzp 结构）"))
        }
        val themeEntry = read.entries.firstOrNull {
            it.name == "theme.json" || it.name.endsWith("/theme.json")
        }
        if (themeEntry != null) {
            val fmt = runCatching { JSONObject(themeEntry.text).optString("format") }
                .getOrDefault("")
            if (fmt == "yingzhou.theme") out += CompatCandidate(
                CompatFormat.THEME_YZPACK, 95,
                listOf("包内 theme.json 的 format=yingzhou.theme"))
        }
        if (out.isEmpty() && names.any { it.endsWith(".py") })
            out += CompatCandidate(CompatFormat.PY_SOURCE, 40,
                listOf("压缩包内含 .py 文件，但无插件/主题清单"))
        return out.sortedByDescending { it.confidence }
    }

    private fun detectJsonObject(o: JSONObject): List<CompatCandidate> {
        val out = mutableListOf<CompatCandidate>()
        val manifest = o.optJSONObject("manifest")
        val schema = (manifest ?: o).optInt("schema", 0)
        val hasScript = o.optString("script").isNotBlank()
        // yz-plugin v2：schema=2（单 JSON 或裸清单），与 v1 隔离不混读
        if (schema == 2 && (manifest != null || o.has("id")))
            out += CompatCandidate(CompatFormat.YZ_V2_MANIFEST, 95,
                listOf("清单 schema=2"))
        else if (schema > 2 && (manifest != null || o.has("id")))
            out += CompatCandidate(CompatFormat.YZ_V2_MANIFEST, 90,
                listOf("清单 schema=$schema（高于当前支持）"))
        // yz-plugin v1 单 JSON：{manifest, script} 或裸清单+script
        if (manifest != null && manifest.optInt("schema", 1) == 1)
            out += CompatCandidate(CompatFormat.YZ_V1_SINGLE_JSON,
                if (hasScript) 95 else 80,
                listOf("顶层 manifest 且 schema=1" + if (hasScript) "、含 script" else "、缺 script"))
        else if (manifest == null && schema == 1 && o.has("id") && o.has("type"))
            out += CompatCandidate(CompatFormat.YZ_V1_SINGLE_JSON,
                if (hasScript) 90 else 70,
                listOf("裸清单 schema=1" + if (hasScript) "、含 script" else "、缺 script"))
        // 主题 JSON
        if (o.optString("format") == "yingzhou.theme")
            out += CompatCandidate(CompatFormat.THEME_JSON, 95,
                listOf("format=yingzhou.theme"))
        // 书源：bookSourceName 是 Legado 书源的硬标志
        if (o.has("bookSourceName") || (o.has("ruleSearch") && o.has("bookSourceUrl")))
            out += CompatCandidate(CompatFormat.BOOK_SOURCE, 92,
                listOf("含 bookSourceName/ruleSearch 书源字段"))
        // 海阔规则：中文键 一级/二级/搜索 或 find_rule/search_url 组合
        val haikuoKeys = listOf("一级", "二级", "搜索", "预处理", "find_rule")
            .filter { o.has(it) }
        if (haikuoKeys.isNotEmpty() && (o.has("title") || o.has("url") || o.has("host")))
            out += CompatCandidate(CompatFormat.HAIKUO_RULE, 90,
                listOf("含海阔规则字段：${haikuoKeys.joinToString()}"))
        // TVBox 整接口：sites 数组 + 站点结构
        val sites = o.optJSONArray("sites")
        if (sites != null && sites.length() > 0 &&
            (0 until sites.length()).any { sites.optJSONObject(it)?.has("api") == true })
            out += CompatCandidate(CompatFormat.TVBOX_INTERFACE, 92,
                listOf("含 sites 站点数组（${sites.length()} 个）"))
        else if (sites != null)
            out += CompatCandidate(CompatFormat.TVBOX_INTERFACE, 60,
                listOf("含 sites 字段但站点为空或无 api"))
        // TVBox 单站点：key+name+api 且无 sites
        if (sites == null && o.has("key") && o.has("api") &&
            (o.has("name") || o.has("type")))
            out += CompatCandidate(CompatFormat.TVBOX_SINGLE_SITE, 85,
                listOf("单站点结构 key/name/api"))
        return out
    }

    private fun detectJsonArray(arr: JSONArray): CompatCandidate? {
        if (arr.length() == 0) return null
        val first = arr.optJSONObject(0) ?: return null
        if (first.has("bookSourceName"))
            return CompatCandidate(CompatFormat.BOOK_SOURCE, 92,
                listOf("书源数组（${arr.length()} 条，含 bookSourceName）"))
        if (first.has("key") && first.has("api"))
            return CompatCandidate(CompatFormat.TVBOX_INTERFACE, 70,
                listOf("站点数组（${arr.length()} 个 key/api 条目）"))
        return null
    }

    private val pyMethodRe = Regex(
        """(?m)^\s*def\s+(homeContent|homeVideoContent|categoryContent|detailContent|searchContent|playerContent|init)\s*\(""")

    private fun detectPy(text: String, sourceName: String): CompatCandidate? {
        val methods = pyMethodRe.findAll(text).map { it.groupValues[1] }.toSet()
        val spiderClass = Regex("""(?m)^\s*class\s+Spider\s*\(""").containsMatchIn(text)
        val baseImport = "base.spider" in text || "from spider import" in text
        if (methods.isEmpty() && !spiderClass) return null
        val score = when {
            spiderClass && methods.size >= 3 -> 95
            methods.size >= 2 -> 88
            spiderClass || baseImport -> 75
            else -> 65
        }
        val reasons = mutableListOf<String>()
        if (spiderClass) reasons += "含 class Spider"
        if (methods.isNotEmpty()) reasons += "含源方法：${methods.sorted().joinToString()}"
        if (sourceName.endsWith(".py", true)) reasons += "文件名 .py"
        return CompatCandidate(CompatFormat.PY_SOURCE, score, reasons)
    }

    /** 海阔 JS 规则（var rule = {...}）：只识别不执行，转换时明示需引擎。 */
    private fun detectHaikuoJs(text: String): CompatCandidate? {
        if (!Regex("""(?m)(var|let|const)\s+rule\s*=""").containsMatchIn(text)) return null
        if ("一级" !in text && "find_rule" !in text) return null
        return CompatCandidate(CompatFormat.HAIKUO_RULE, 80,
            listOf("JS 规则对象 var rule，含海阔一级/find_rule 字段"))
    }
}

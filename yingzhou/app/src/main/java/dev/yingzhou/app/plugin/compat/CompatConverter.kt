package dev.yingzhou.app.plugin.compat

import dev.yingzhou.app.plugin.PluginPackage
import dev.yingzhou.app.plugin.YzPluginManifestRules
import org.json.JSONArray
import org.json.JSONObject

// 作者：无聊
// 旧格式转换器（总案第 7 节 / F 包方案三）：识别 → 静态检查 → 转标准清单
// → 三档结果。转换全程不执行输入代码；差异逐条明示，缺关键件明确报错。

object CompatConverter {

    fun convert(
        input: CompatInput,
        policy: CompatPolicy = CompatPolicy(),
    ): CompatResult {
        if (input.bytes.isEmpty())
            return CompatResult.rejected(CompatFormat.UNKNOWN,
                CompatIssue(CompatIssue.INVALID, "导入内容为空", "选择文件或粘贴完整内容后重试"))
        if (input.bytes.size > policy.maxPackageBytes)
            return CompatResult.rejected(CompatFormat.UNKNOWN,
                CompatIssue(CompatIssue.TOO_LARGE,
                    "文件超过 ${policy.maxPackageBytes / 1024 / 1024} MiB 上限",
                    "精简到上限内；大媒体不要塞进插件包"))
        // 原生代码一律拒：不裸跑 dex/.so（总案第 3 节）
        if (isNativeBinary(input.bytes))
            return CompatResult.rejected(CompatFormat.UNKNOWN,
                CompatIssue(CompatIssue.UNSAFE,
                    "这是原生二进制（dex/.so），插件不允许裸跑原生代码",
                    "改用 JS/Python 脚本插件或数据型接口包"))
        val candidates = CompatDetector.detect(input, policy)
        val forced = input.forcedFormat
        if (forced == null && candidates.isEmpty())
            return CompatResult.rejected(CompatFormat.UNKNOWN,
                CompatIssue(CompatIssue.UNKNOWN,
                    "无法识别这个文件。当前可识别插件（单 JSON/.yzp/v2 清单）、" +
                        "主题、TVBox 接口、py 源、书源、海阔规则；文件未被执行。",
                    "确认文件完整，或换成上面任一格式"))
        if (forced == null && CompatDetector.isAmbiguous(candidates)) {
            val names = candidates.take(3).joinToString("、") { it.format.label }
            return CompatResult.rejected(candidates[0].format,
                CompatIssue(CompatIssue.AMBIGUOUS,
                    "这个文件可能属于多种格式（$names），请选择后查看转换预览",
                    "在导入页选定一种格式再继续"))
        }
        val format = forced ?: candidates[0].format
        val result = runCatching {
            when (format) {
                CompatFormat.YZ_V1_SINGLE_JSON -> convertV1Json(input, policy)
                CompatFormat.YZ_V1_YZP -> convertV1Zip(input, policy)
                CompatFormat.YZ_V2_MANIFEST -> convertV2(input, policy)
                CompatFormat.PY_SOURCE -> convertPy(input, policy)
                CompatFormat.BOOK_SOURCE -> convertBookSource(input, policy)
                CompatFormat.HAIKUO_RULE -> convertHaikuo(input, policy)
                CompatFormat.THEME_JSON -> convertTheme(input, policy, null)
                CompatFormat.THEME_YZPACK -> convertThemePack(input, policy)
                CompatFormat.TVBOX_INTERFACE -> convertTvbox(input, policy)
                CompatFormat.TVBOX_SINGLE_SITE -> convertTvboxSite(input, policy)
                CompatFormat.UNKNOWN -> CompatResult.rejected(format,
                    CompatIssue(CompatIssue.UNKNOWN, "无法识别这个文件", "换成可识别的格式"))
            }
        }.getOrElse { ex ->
            CompatResult.rejected(format,
                CompatIssue(CompatIssue.INVALID,
                    "已识别为${format.label}，但解析失败：${ex.message ?: "内容损坏"}",
                    "检查文件是否完整、JSON 是否有语法错误"))
        }
        return if (result.usable) result.copy(
            confirmInfo = buildConfirmInfo(result, input)) else result
    }

    // ---------- yz-plugin v1 ----------

    private fun convertV1Json(input: CompatInput, policy: CompatPolicy): CompatResult {
        val root = JSONObject(input.text)
        val manifestJson = root.optJSONObject("manifest") ?: root
        val script = root.optString("script")
        if (script.isBlank())
            return CompatResult.rejected(CompatFormat.YZ_V1_SINGLE_JSON,
                CompatIssue(CompatIssue.INVALID, "单 JSON 插件缺少 script 字段",
                    "补上 script（入口脚本原文）或改用 .yzp 包"))
        return finishV1(PluginPackage.parseManifest(manifestJson), script,
            CompatFormat.YZ_V1_SINGLE_JSON, policy)
    }

    private fun convertV1Zip(input: CompatInput, policy: CompatPolicy): CompatResult {
        val read = CompatZip.read(input.bytes, policy)
        if (read is CompatZip.Read.Bad)
            return CompatResult.rejected(CompatFormat.YZ_V1_YZP, read.issue)
        val entries = (read as CompatZip.Read.Ok).entries
        val nested = entries.firstOrNull { '/' in it.name }
        if (nested != null)
            return CompatResult.rejected(CompatFormat.YZ_V1_YZP,
                CompatIssue(CompatIssue.INVALID,
                    "v1 .yzp 只允许根目录文件，发现子目录文件：${nested.name}",
                    "把 manifest.json 与入口脚本放到包根目录"))
        val manifestEntry = entries.firstOrNull { it.name == "manifest.json" }
            ?: return CompatResult.rejected(CompatFormat.YZ_V1_YZP,
                CompatIssue(CompatIssue.RESOURCE_MISSING, "插件包缺少 manifest.json",
                    "包根目录放 manifest.json"))
        val manifest = PluginPackage.parseManifest(JSONObject(manifestEntry.text))
        val scriptEntry = entries.firstOrNull { it.name == manifest.entry }
            ?: return CompatResult.rejected(CompatFormat.YZ_V1_YZP,
                CompatIssue(CompatIssue.RESOURCE_MISSING,
                    "插件包缺少入口脚本 ${manifest.entry}",
                    "把入口脚本 ${manifest.entry} 放进包根目录"))
        return finishV1(manifest, scriptEntry.text, CompatFormat.YZ_V1_YZP, policy)
    }

    private fun finishV1(
        manifest: M, script: String, format: CompatFormat, policy: CompatPolicy,
    ): CompatResult {
        if (script.toByteArray(Charsets.UTF_8).size > policy.maxScriptBytes)
            return CompatResult.rejected(format,
                CompatIssue(CompatIssue.TOO_LARGE, "插件脚本超过 2 MiB", "精简脚本体积"))
        val errors = YzPluginManifestRules.validate(manifest, policy.appVersion)
        if (errors.isNotEmpty())
            return CompatResult.rejected(format,
                CompatIssue(CompatIssue.INVALID,
                    "插件清单无效：${errors.joinToString("；")}",
                    "按上面逐条修正清单后重新导入"))
        manifest.integrity[manifest.entry]?.let { expected ->
            val actual = PluginPackage.sha256(script.toByteArray(Charsets.UTF_8))
            if (!expected.equals(actual, ignoreCase = true))
                return CompatResult.rejected(format,
                    CompatIssue(CompatIssue.INVALID,
                        "插件脚本完整性校验失败（integrity 与脚本对不上）",
                        "重新获取完整插件包，不要用被改过的包"))
        }
        val diffs = mutableListOf<String>()
        if (manifest.permissions.isEmpty())
            diffs += "旧包未声明权限，按遗留兼容授予 network+storage（确认页明示）"
        val tier = if (diffs.isEmpty()) CompatTier.DIRECT else CompatTier.CONVERTED
        return CompatResult(tier, format,
            standard = StdManifest(manifest, schemaVersion = 1, payload = script),
            differences = diffs,
            mappedFeatures = manifest.capabilities.sorted())
    }

    // ---------- yz-plugin v2 完整业务清单 ----------

    private fun convertV2(input: CompatInput, policy: CompatPolicy): CompatResult {
        var payload = ""
        var assets = emptyList<String>()
        val root: JSONObject
        if (input.isZip) {
            val read = CompatZip.read(input.bytes, policy)
            if (read is CompatZip.Read.Bad)
                return CompatResult.rejected(CompatFormat.YZ_V2_MANIFEST, read.issue)
            val entries = (read as CompatZip.Read.Ok).entries
            val me = entries.firstOrNull { it.name == "manifest.json" }
                ?: return CompatResult.rejected(CompatFormat.YZ_V2_MANIFEST,
                    CompatIssue(CompatIssue.RESOURCE_MISSING, "v2 包缺少根目录 manifest.json",
                        "包根目录放 manifest.json"))
            root = JSONObject(me.text)
            val entryName = root.optString("entry")
                .ifBlank { root.optJSONObject("runtime")?.optString("entry").orEmpty() }
            payload = entries.firstOrNull { it.name == entryName }?.text.orEmpty()
            assets = entries.map { it.name }.filter { it != "manifest.json" && it != entryName }
            if (entryName.isNotBlank() && payload.isBlank() &&
                root.optString("type") !in setOf("theme", "interface"))
                return CompatResult.rejected(CompatFormat.YZ_V2_MANIFEST,
                    CompatIssue(CompatIssue.RESOURCE_MISSING,
                        "v2 包缺少入口文件 $entryName", "把入口文件放进包内声明路径"))
        } else {
            val parsed = JSONObject(input.text)
            root = parsed.optJSONObject("manifest") ?: parsed
            payload = parsed.optString("script")
        }
        val schema = root.optInt("schema", 0)
        if (schema > policy.maxSchema)
            return CompatResult.rejected(CompatFormat.YZ_V2_MANIFEST,
                CompatIssue(CompatIssue.CAPABILITY_MISSING,
                    "该插件是 schema=$schema 清单，当前映舟只支持到 schema=${policy.maxSchema}，不能半安装",
                    "升级映舟，或安装该插件的 v1/降级版"))
        val diffs = mutableListOf<String>()
        val kind = root.optString("type").trim().lowercase()
        val mediaKinds = strings(root, "mediaKinds") + strings(root, "contentKinds")
        val type = when (kind) {
            "feature" -> T.FEATURE
            "tool" -> T.TOOL
            "interface" -> T.INTERFACE
            "theme" -> T.TOOL
            "source" -> when {
                "novel" in mediaKinds -> T.NOVEL
                "comic" in mediaKinds -> T.COMIC
                "music" in mediaKinds -> T.MUSIC
                "live" in mediaKinds -> T.LIVE
                "audiobook" in mediaKinds || "podcast" in mediaKinds -> T.AUDIOBOOK
                else -> T.VIDEO
            }
            else -> runCatching { T.valueOf(kind.uppercase()) }.getOrNull()
        } ?: return CompatResult.rejected(CompatFormat.YZ_V2_MANIFEST,
            CompatIssue(CompatIssue.INVALID,
                "v2 清单 type 未知：${kind.ifBlank { "（空）" }}",
                "type 须为 feature/tool/source/interface/theme"))
        if (kind == "theme") diffs += "主题插件以 type=tool+theme 权限挂载，应用/回滚走主题链路"
        // capabilities：字符串数组或 {id,required} 对象数组
        val caps = mutableSetOf<String>()
        val missingRequired = mutableListOf<String>()
        val missingOptional = mutableListOf<String>()
        val capArr = root.optJSONArray("capabilities")
        if (capArr != null) for (i in 0 until capArr.length()) {
            val obj = capArr.optJSONObject(i)
            if (obj != null) {
                val id = obj.optString("id").trim()
                if (id.isBlank()) continue
                caps += id.substringAfterLast('.').lowercase()
                if (id !in policy.hostCapabilities &&
                    id.substringAfterLast('.') !in policy.hostCapabilities) {
                    if (obj.optBoolean("required", true)) missingRequired += id
                    else missingOptional += id
                }
            } else capArr.optString(i).trim().takeIf { it.isNotBlank() }
                ?.let { caps += it.lowercase() }
        }
        if (missingRequired.isNotEmpty())
            return CompatResult.rejected(CompatFormat.YZ_V2_MANIFEST,
                CompatIssue(CompatIssue.CAPABILITY_MISSING,
                    "该插件需要宿主能力 ${missingRequired.joinToString()}，当前映舟未提供，暂不能安装",
                    "升级映舟，或等插件出降级版"))
        if (missingOptional.isNotEmpty())
            diffs += "可选能力当前宿主未提供，相关功能不出现：${missingOptional.joinToString()}"
        // permissions：字符串或 {name} 对象；未知权限拒绝（F 包 2.4）
        val perms = mutableSetOf<String>()
        val permArr = root.optJSONArray("permissions")
        if (permArr != null) for (i in 0 until permArr.length()) {
            val name = permArr.optJSONObject(i)?.optString("name")
                ?: permArr.optString(i)
            name.trim().lowercase().takeIf { it.isNotBlank() }?.let { perms += it }
        }
        val unknownPerms = perms - YzPluginManifestRules.KNOWN_PERMISSIONS
        if (unknownPerms.isNotEmpty())
            return CompatResult.rejected(CompatFormat.YZ_V2_MANIFEST,
                CompatIssue(CompatIssue.PERMISSION,
                    "清单声明了未知权限：${unknownPerms.sorted().joinToString()}，已拒绝",
                    "去掉未知权限，或升级映舟"))
        // entry 可带目录（code/main.js）：标准模型归一为单文件名并明示
        var entry = root.optString("entry").trim()
            .ifBlank { root.optJSONObject("runtime")?.optString("entry")?.trim().orEmpty() }
            .ifBlank { "main.js" }
        if ('/' in entry) {
            diffs += "入口路径 $entry 归一为 ${entry.substringAfterLast('/')}"
            entry = entry.substringAfterLast('/')
        }
        // zone：v2 可在 contributions.zones[0]，与 v1 zone 对齐
        val zoneObj = root.optJSONObject("zone")
            ?: root.optJSONObject("contributions")?.optJSONArray("zones")
                ?.optJSONObject(0)
        val zone = zoneObj?.let {
            Zone(it.optString("id").trim().lowercase(),
                it.optString("title").trim().ifBlank { root.optString("name").trim() },
                it.optString("icon", "plug").trim().ifBlank { "plug" },
                it.optInt("order", 100))
        }
        if (zone != null && zone.id in YzPluginManifestRules.RESERVED_ZONE_IDS)
            return CompatResult.rejected(CompatFormat.YZ_V2_MANIFEST,
                CompatIssue(CompatIssue.INVALID,
                    "区块 id 与内置区块冲突：${zone.id}", "换一个区块 id"))
        val (id, idFixed) = CompatIds.normalize(root.optString("id"), "v2", input.text)
        if (idFixed) diffs += "清单 id 不是反向域名，已生成标准 id：$id"
        val manifest = M(
            schema = 2, id = id,
            name = root.optString("name").trim().take(40),
            version = root.optString("version").trim().ifBlank { "1.0.0" },
            versionCode = root.optInt("versionCode", 0),
            author = root.optString("author").trim().ifBlank { "未知作者" },
            type = type,
            minAppVersion = root.optString("minAppVersion").trim(),
            entry = entry, capabilities = caps,
            description = root.optString("description").trim().take(200),
            permissions = perms,
            networkDomains = strings(root, "networkDomains").map { it.lowercase() },
            zone = zone,
            updateUrl = root.optJSONObject("update")?.optString("url")?.trim().orEmpty(),
            signature = root.optString("signature").trim(),
            content = if (type == T.INTERFACE) Content(
                kind = "interface",
                configUrl = root.optJSONObject("content")?.optString("configUrl")?.trim().orEmpty(),
            ) else null,
            hostCapabilities = strings(root, "hostCapabilities"),
        )
        if (manifest.name.isBlank())
            return CompatResult.rejected(CompatFormat.YZ_V2_MANIFEST,
                CompatIssue(CompatIssue.INVALID, "v2 清单缺少 name", "补上插件名称"))
        if (manifest.minAppVersion.isNotBlank() &&
            YzPluginManifestRules.compareVersion(policy.appVersion, manifest.minAppVersion) < 0)
            return CompatResult.rejected(CompatFormat.YZ_V2_MANIFEST,
                CompatIssue(CompatIssue.CAPABILITY_MISSING,
                    "需要映舟 ${manifest.minAppVersion} 以上（当前 ${policy.appVersion}）",
                    "升级映舟后重试"))
        if (payload.isBlank() && kind !in setOf("theme", "interface"))
            diffs += "未附带入口脚本原文，安装时须从包内 $entry 读取"
        val tier = if (diffs.isEmpty()) CompatTier.DIRECT else CompatTier.CONVERTED
        return CompatResult(tier, CompatFormat.YZ_V2_MANIFEST,
            standard = StdManifest(manifest, schemaVersion = 2, kind = kind,
                mediaKinds = mediaKinds.distinct(), payload = payload, assets = assets),
            differences = diffs, mappedFeatures = caps.sorted(),
            unsupportedFeatures = missingOptional)
    }

    // ---------- py 源 ----------

    private val pyDanger = listOf(
        "subprocess" to "调用系统命令（subprocess）",
        "os.system" to "调用系统命令（os.system）",
        "os.popen" to "调用系统命令（os.popen）",
        "eval(" to "动态执行代码（eval）",
        "exec(" to "动态执行代码（exec）",
        "__import__" to "动态导入（__import__）",
        "socket" to "裸 socket 网络",
    )

    private fun convertPy(input: CompatInput, policy: CompatPolicy): CompatResult {
        val text = input.text
        if (text.toByteArray(Charsets.UTF_8).size > policy.maxScriptBytes)
            return CompatResult.rejected(CompatFormat.PY_SOURCE,
                CompatIssue(CompatIssue.TOO_LARGE, "py 源超过 2 MiB", "精简脚本体积"))
        val danger = pyDanger.filter { it.first in text }.map { it.second }
        if (danger.isNotEmpty())
            return CompatResult.rejected(CompatFormat.PY_SOURCE,
                CompatIssue(CompatIssue.LEGACY_API,
                    "已识别为 py 源，但使用了沙箱不支持的危险调用：${danger.joinToString()}，未生成可用插件",
                    "去掉危险调用，网络请求改走源的 fetch/request"))
        val methodCaps = mapOf(
            "homeContent" to "home", "homeVideoContent" to "home",
            "categoryContent" to "category", "detailContent" to "detail",
            "searchContent" to "search", "playerContent" to "play",
        )
        val caps = methodCaps.filterKeys {
            Regex("""(?m)^\s*def\s+$it\s*\(""").containsMatchIn(text)
        }.values.toSet()
        val missing = setOf("detail", "play") - caps
        if (missing.isNotEmpty())
            return CompatResult.rejected(CompatFormat.PY_SOURCE,
                CompatIssue(CompatIssue.INVALID,
                    "py 源缺少最低能力方法：${missing.joinToString()}（视频源须有 detailContent+playerContent），装了也播不了",
                    "补齐 ${missing.joinToString()} 对应方法"))
        val fileBase = input.sourceName.substringAfterLast('/')
            .removeSuffix(".py").trim()
        val name = Regex("""(?m)^\s*#\s*(?:name|名称)\s*[:：]\s*(.+)$""")
            .find(text)?.groupValues?.get(1)?.trim()?.take(40)
            ?: fileBase.ifBlank { "Python 源" }.take(40)
        val domains = Regex("""https?://([a-z0-9.-]+\.[a-z]{2,})""")
            .findAll(text).map { it.groupValues[1].lowercase() }.distinct()
            .take(16).toList()
        val diffs = mutableListOf(
            "py 源无插件清单，已生成标准清单（id/版本/权限为转换生成）",
            "入口固定为 main.py，脚本原文保留、由 Python 沙箱运行",
        )
        if ("localProxy" in text) diffs += "含 localProxy 本地代理，转换后按受限代理运行，个别线路可能不可用"
        if (domains.isEmpty()) diffs += "脚本内未发现固定域名，网络权限按运行时请求域名校验"
        val manifest = M(
            id = CompatIds.generated("py", name, text), name = name,
            version = "1.0.0", author = "旧格式转换", type = T.VIDEO,
            entry = "main.py", capabilities = caps,
            description = "由 TVBox Python 源转换",
            permissions = setOf("network", "storage", "playback"),
            networkDomains = domains,
            slots = listOf(Slot("search_source", name.take(12), "search", 100))
                .filter { "search" in caps },
        )
        return CompatResult(CompatTier.CONVERTED, CompatFormat.PY_SOURCE,
            standard = StdManifest(manifest, payload = text),
            differences = diffs, mappedFeatures = caps.sorted())
    }

    // ---------- 书源 JSON ----------

    private fun convertBookSource(input: CompatInput, policy: CompatPolicy): CompatResult {
        val items: List<JSONObject> = if (input.text.trim().startsWith("[")) {
            val arr = JSONArray(input.text)
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
        } else listOf(JSONObject(input.text))
        if (items.isEmpty())
            return CompatResult.rejected(CompatFormat.BOOK_SOURCE,
                CompatIssue(CompatIssue.INVALID, "书源数组为空", "至少包含一条书源"))
        val built = items.map { bookSourceManifest(it) }
        val usable = built.filter { it.second.isEmpty() }
        if (usable.isEmpty())
            return CompatResult.rejected(CompatFormat.BOOK_SOURCE,
                CompatIssue(CompatIssue.INVALID,
                    "书源缺少可用规则：${built.first().second.joinToString("；")}",
                    "至少要有搜索/发现其一与正文规则（ruleContent）"))
        val diffs = mutableListOf("书源无插件清单，已生成标准清单，规则原文保留由阅读引擎解释")
        if (items.size > 1)
            diffs += "共 ${items.size} 条书源，生成 ${usable.size} 个标准清单一并安装"
        if (usable.size < items.size)
            diffs += "${items.size - usable.size} 条书源规则不全已跳过（未静默：见转换报告）"
        val allText = input.text
        if ("<js>" in allText || "@js:" in allText)
            diffs += "规则含 JS 片段（<js>/@js:），由受限 JS 规则引擎执行，个别书源可能不兼容"
        if (items.any { it.optString("loginUrl").isNotBlank() })
            diffs += "含登录地址（loginUrl），登录态需在阅读里单独完成，转换不带账号"
        return CompatResult(CompatTier.CONVERTED, CompatFormat.BOOK_SOURCE,
            standard = StdManifest(usable[0].first, kind = "source",
                mediaKinds = listOf("novel"), payload = input.text,
                additionalManifests = usable.drop(1).map { it.first }),
            differences = diffs,
            mappedFeatures = usable[0].first.capabilities.sorted())
    }

    /** 单条书源 → 清单 + 缺失说明（空=可用）。 */
    private fun bookSourceManifest(o: JSONObject): Pair<M, List<String>> {
        val name = o.optString("bookSourceName").trim().take(40)
        val url = o.optString("bookSourceUrl").trim()
        val problems = mutableListOf<String>()
        if (name.isBlank()) problems += "缺 bookSourceName（书源名称）"
        val hasSearch = o.has("ruleSearch") || o.optString("searchUrl").isNotBlank()
        val hasExplore = o.has("ruleExplore") || o.optString("exploreUrl").isNotBlank()
        if (!hasSearch && !hasExplore) problems += "缺搜索/发现规则（ruleSearch/searchUrl 或 ruleExplore/exploreUrl）"
        if (!o.has("ruleContent")) problems += "缺正文规则（ruleContent）"
        val caps = mutableSetOf("detail", "chapters", "content")
        if (hasSearch) caps += "search"
        if (hasExplore) caps += "home"
        val type = when (o.optInt("bookSourceType", 0)) {
            1 -> T.AUDIOBOOK; 2 -> T.COMIC; else -> T.NOVEL
        }
        val host = CompatIds.hostOf(url)
        val manifest = M(
            id = CompatIds.generated("book", name.ifBlank { host }, o.toString()),
            name = name.ifBlank { "未命名书源" }, version = "1.0.0",
            author = o.optString("bookSourceGroup").trim().ifBlank { "旧格式转换" },
            type = type, entry = "booksource.json", capabilities = caps,
            description = o.optString("bookSourceComment").trim().take(200),
            permissions = setOf("network", "storage", "reading"),
            networkDomains = listOf(host).filter { it.isNotBlank() },
            slots = listOf(Slot("search_source", name.take(12).ifBlank { "书源" }, "book", 100))
                .filter { "search" in caps },
        )
        return manifest to problems
    }

    // ---------- 海阔规则 ----------

    private fun convertHaikuo(input: CompatInput, policy: CompatPolicy): CompatResult {
        val text = input.text.trim()
        val isJs = !text.startsWith("{")
        val o = if (isJs) null else runCatching { JSONObject(text) }.getOrNull()
        if (!isJs && o == null)
            return CompatResult.rejected(CompatFormat.HAIKUO_RULE,
                CompatIssue(CompatIssue.INVALID, "海阔规则 JSON 解析失败", "检查 JSON 语法"))
        val name = (o?.optString("title")?.trim()
            ?: Regex("""title\s*:\s*['"]([^'"]+)['"]""").find(text)?.groupValues?.get(1))
            ?.take(40)?.takeIf { it.isNotBlank() } ?: "海阔小程序"
        val hasFirst = o?.has("一级") == true || "一级" in text || o?.has("find_rule") == true
        if (!hasFirst)
            return CompatResult.rejected(CompatFormat.HAIKUO_RULE,
                CompatIssue(CompatIssue.INVALID,
                    "海阔规则缺一级列表规则（一级/find_rule），装了打开是空的",
                    "补上一级列表规则"))
        val unsupported = mutableListOf<String>()
        if ("java:" in text || "Packages." in text) unsupported += "Java 桥调用（java:/Packages）"
        if ("getVar(" in text || "putVar(" in text) unsupported += "海阔全局变量（getVar/putVar）"
        if (unsupported.any { it.startsWith("Java") })
            return CompatResult.rejected(CompatFormat.HAIKUO_RULE,
                CompatIssue(CompatIssue.LEGACY_API,
                    "已识别为海阔规则，但使用了当前不支持的专用接口：${unsupported.joinToString()}，未生成可用插件",
                    "去掉 Java 桥调用，或等海阔引擎插件支持后再导入"))
        val caps = mutableSetOf("open", "detail")
        if (o?.has("搜索") == true || o?.optString("search_url")?.isNotBlank() == true ||
            "search_url" in text) caps += "search"
        if ("lazyRule" in text || "video" in text.lowercase()) caps += "play"
        val host = CompatIds.hostOf(o?.optString("url").orEmpty()
            .ifBlank { o?.optString("host").orEmpty() })
        val diffs = mutableListOf(
            "海阔规则由海阔引擎插件承载运行，规则原文保留；未装引擎时安装页会引导先装引擎",
            "海阔专用 UI 映射为宿主原生列表/详情，版式与海阔原样有差异",
        )
        if (isJs) diffs += "JS 规则对象（var rule）原样保留，由引擎解析，不在导入时执行"
        if (unsupported.isNotEmpty())
            diffs += "以下特性受限：${unsupported.joinToString()}"
        val manifest = M(
            id = CompatIds.generated("haikuo", name, text), name = name,
            version = o?.optString("version")?.trim()
                ?.takeIf { Regex("""\d+\.\d+\.\d+""").matches(it) } ?: "1.0.0",
            author = o?.optString("author")?.trim()?.takeIf { it.isNotBlank() } ?: "旧格式转换",
            type = T.FEATURE, entry = "rule.json", capabilities = caps,
            description = "由海阔规则转换（引擎承载）",
            permissions = setOf("network", "storage", "playback"),
            networkDomains = listOf(host).filter { it.isNotBlank() },
            zone = Zone("hk-" + CompatIds.slug(name).take(20), name.take(12), "grid", 60),
        )
        return CompatResult(CompatTier.CONVERTED, CompatFormat.HAIKUO_RULE,
            standard = StdManifest(manifest, kind = "feature",
                payload = text), differences = diffs,
            mappedFeatures = caps.sorted(), unsupportedFeatures = unsupported)
    }

    // ---------- 主题 ----------

    private fun convertThemePack(input: CompatInput, policy: CompatPolicy): CompatResult {
        val read = CompatZip.read(input.bytes, policy)
        if (read is CompatZip.Read.Bad)
            return CompatResult.rejected(CompatFormat.THEME_YZPACK, read.issue)
        val entries = (read as CompatZip.Read.Ok).entries
        val themeEntry = entries.firstOrNull {
            it.name == "theme.json" || it.name.endsWith("/theme.json")
        } ?: return CompatResult.rejected(CompatFormat.THEME_YZPACK,
            CompatIssue(CompatIssue.RESOURCE_MISSING, "主题包缺少 theme.json",
                "包内放 theme.json（format=yingzhou.theme）"))
        val assets = entries.map { it.name }.filter { it != themeEntry.name }
        val fake = CompatInput(themeEntry.bytes, input.sourceName)
        val result = convertTheme(fake, policy, assets)
        return result.copy(format = CompatFormat.THEME_YZPACK,
            confirmInfo = null).let {
            if (it.usable) it.copy(confirmInfo = buildConfirmInfo(it, input)) else it
        }
    }

    private fun convertTheme(
        input: CompatInput, policy: CompatPolicy, assets: List<String>?,
    ): CompatResult {
        val o = JSONObject(input.text)
        if (o.optString("format") != "yingzhou.theme")
            return CompatResult.rejected(CompatFormat.THEME_JSON,
                CompatIssue(CompatIssue.INVALID,
                    "不是映舟主题文件（format 需为 yingzhou.theme）",
                    "用主题制作技能导出标准主题后再导入"))
        val schemaVersion = o.optInt("schemaVersion", 0)
        if (schemaVersion != 1)
            return CompatResult.rejected(CompatFormat.THEME_JSON,
                CompatIssue(CompatIssue.CAPABILITY_MISSING,
                    "只支持映舟 v1 主题文件（当前 schemaVersion=$schemaVersion）",
                    "升级映舟或重新导出 v1 主题"))
        val name = o.optString("name").trim().take(40)
        if (name.isBlank())
            return CompatResult.rejected(CompatFormat.THEME_JSON,
                CompatIssue(CompatIssue.INVALID, "主题名称为空", "补上主题 name"))
        val diffs = mutableListOf("主题以插件模式安装（同一安装/停用链路），原主题语义不改写")
        val (id, idFixed) = CompatIds.normalize(o.optString("id"), "theme", input.text)
        if (idFixed) diffs += "主题 id 已生成标准插件 id：$id（原 id 保留在主题原文）"
        val wallpaper = o.optJSONObject("wallpaper")?.optString("asset")?.trim().orEmpty()
        if (wallpaper.isNotBlank()) {
            if (assets == null) diffs += "主题引用壁纸 $wallpaper，单 JSON 不带资源，应用后壁纸不显示（纯色）"
            else if (assets.none { it == wallpaper || it.endsWith("/$wallpaper") })
                diffs += "主题包缺少壁纸资源 $wallpaper，应用后壁纸不显示（纯色）"
            else diffs += "主题包带壁纸资源，但插件中心同步暂只落 theme.json，壁纸不随同步生效（纯色）"
        }
        val known = setOf("format", "schemaVersion", "id", "name", "version",
            "author", "description", "minAppVersion", "home", "appearance",
            "colors", "wallpaper")
        val unknown = o.keys().asSequence().filter { it !in known }.toList()
        if (unknown.isNotEmpty())
            diffs += "含当前版本未支持的字段（保留原文、暂不生效）：${unknown.joinToString()}"
        val manifest = M(
            id = id, name = name,
            version = o.optString("version").trim()
                .takeIf { Regex("""\d+\.\d+\.\d+""").matches(it) } ?: "1.0.0",
            author = o.optString("author").trim().ifBlank { "未知作者" },
            type = T.TOOL, entry = "theme.json", capabilities = setOf("open"),
            description = o.optString("description").trim().take(200),
            permissions = setOf("theme", "storage"),
            slots = listOf(Slot("settings", name.take(12), "palette", 100)),
        )
        return CompatResult(CompatTier.CONVERTED,
            if (assets == null) CompatFormat.THEME_JSON else CompatFormat.THEME_YZPACK,
            standard = StdManifest(manifest, kind = "theme", payload = input.text,
                assets = assets ?: emptyList()),
            differences = diffs, mappedFeatures = listOf("theme"),
            unsupportedFeatures = unknown)
    }

    // ---------- TVBox 接口 / 单站点 ----------

    private fun convertTvbox(input: CompatInput, policy: CompatPolicy): CompatResult {
        val text = input.text.trim()
        val root: JSONObject
        val diffs = mutableListOf<String>()
        if (text.startsWith("[")) {
            root = JSONObject().put("sites", JSONArray(text))
            diffs += "站点数组已包装为整接口配置"
        } else root = JSONObject(text)
        val sites = root.optJSONArray("sites")
        if (sites == null || sites.length() == 0)
            return CompatResult.rejected(CompatFormat.TVBOX_INTERFACE,
                CompatIssue(CompatIssue.INVALID,
                    "TVBox 接口缺少 sites 站点（为空），装了没有任何站点",
                    "接口配置须含 sites 数组且至少一个站点"))
        val valid = (0 until sites.length()).mapNotNull { sites.optJSONObject(it) }
            .filter { it.optString("key").isNotBlank() && it.optString("api").isNotBlank() }
        if (valid.isEmpty())
            return CompatResult.rejected(CompatFormat.TVBOX_INTERFACE,
                CompatIssue(CompatIssue.INVALID,
                    "sites 里没有带 key+api 的有效站点", "每个站点至少要有 key 与 api"))
        if (valid.size < sites.length())
            diffs += "${sites.length() - valid.size} 个站点缺 key/api 已跳过（未静默）"
        val jarSites = valid.count { it.optString("api").startsWith("csp_") }
        if (root.optString("spider").isNotBlank() || jarSites > 0)
            diffs += "含 JAR 爬虫站点（$jarSites 个 csp_），由宿主 JAR 引擎运行，插件包本身不执行原生代码"
        val pySites = valid.count { it.optString("api").endsWith(".py") }
        if (pySites > 0) diffs += "含 $pySites 个 py 站点，由 Python 沙箱运行"
        if (root.has("lives")) diffs += "含直播源（lives），随接口一并同步到直播"
        if (root.has("parses")) diffs += "含解析线路（parses），随接口保留"
        diffs += "接口以数据型插件安装：启用同步站点、停用即摘除，不跑脚本"
        val name = input.sourceName.substringAfterLast('/')
            .removeSuffix(".json").trim().ifBlank { "TVBox 接口" }.take(40)
        val manifest = M(
            id = CompatIds.generated("interface", name, text), name = name,
            version = "1.0.0", author = "旧格式转换", type = T.INTERFACE,
            entry = "config.json", capabilities = emptySet(),
            description = "由 TVBox 接口配置转换（${valid.size} 个站点）",
            permissions = setOf("network", "storage"),
            content = Content(kind = "interface"),
        )
        return CompatResult(CompatTier.CONVERTED, CompatFormat.TVBOX_INTERFACE,
            standard = StdManifest(manifest, kind = "interface", payload = root.toString()),
            differences = diffs,
            mappedFeatures = valid.map { it.optString("key") })
    }

    private fun convertTvboxSite(input: CompatInput, policy: CompatPolicy): CompatResult {
        val site = JSONObject(input.text)
        val key = site.optString("key").trim()
        val api = site.optString("api").trim()
        if (key.isBlank() || api.isBlank())
            return CompatResult.rejected(CompatFormat.TVBOX_SINGLE_SITE,
                CompatIssue(CompatIssue.INVALID, "单站点缺少 key 或 api",
                    "站点至少要有 key 与 api"))
        val name = site.optString("name").trim().ifBlank { key }.take(40)
        val wrapped = JSONObject().put("sites", JSONArray().put(site)).toString()
        val diffs = mutableListOf("单站点已包装为站点包（kind=site），只同步该站点")
        if (api.startsWith("csp_")) diffs += "JAR 爬虫站点，由宿主 JAR 引擎运行"
        if (api.endsWith(".py")) diffs += "py 站点，由 Python 沙箱运行"
        val manifest = M(
            id = CompatIds.generated("site", name, input.text), name = name,
            version = "1.0.0", author = "旧格式转换", type = T.INTERFACE,
            entry = "config.json", capabilities = emptySet(),
            description = "由 TVBox 单站点转换",
            permissions = setOf("network", "storage"),
            content = Content(kind = "site", siteKeys = listOf(key)),
        )
        return CompatResult(CompatTier.CONVERTED, CompatFormat.TVBOX_SINGLE_SITE,
            standard = StdManifest(manifest, kind = "interface", payload = wrapped),
            differences = diffs, mappedFeatures = listOf(key))
    }

    // ---------- 确认信息 ----------

    internal fun buildConfirmInfo(result: CompatResult, input: CompatInput): InstallConfirmInfo {
        val std = result.standard!!
        val m = std.manifest
        val perms = std.effectivePermissions
        val entries = mutableListOf<String>()
        m.zone?.let { entries += "底栏新区块「${it.title}」" }
        m.slots.forEach {
            entries += "${YzPluginManifestRules.slotLabel(it.slot)}「${it.title}」"
        }
        m.content?.let {
            entries += if (it.kind == "site") "站点包（${it.siteKeys.size} 个站点）"
            else "接口站点（启用后同步进站点列表）"
        }
        if (std.kind == "theme") entries += "主题「${m.name}」（设置里应用/回滚）"
        if (entries.isEmpty()) entries += "插件中心条目「${m.name}」"
        if (std.additionalManifests.isNotEmpty())
            entries += "另含 ${std.additionalManifests.size} 个同批清单"
        val dangerous = perms.intersect(YzPluginManifestRules.DANGEROUS_PERMISSIONS)
        return InstallConfirmInfo(
            pluginName = m.name, pluginId = m.id,
            sourceFormat = result.format,
            sourceLabel = input.sourceName.ifBlank { result.format.label },
            tier = result.tier,
            permissionLabels = perms.sorted()
                .map { YzPluginManifestRules.permissionLabel(it) },
            dangerousPermissionLabels = dangerous.sorted()
                .map { YzPluginManifestRules.permissionLabel(it) },
            newEntries = entries,
            differences = result.differences,
            requiresConfirmation = result.tier == CompatTier.CONVERTED ||
                dangerous.isNotEmpty(),
            trustNote = when (result.tier) {
                CompatTier.DIRECT -> "原生格式，校验通过"
                CompatTier.CONVERTED -> "旧格式转换，差异见下，确认后安装"
                CompatTier.REJECTED -> "不可安装"
            },
        )
    }

    private fun strings(o: JSONObject, key: String): List<String> {
        val arr = o.optJSONArray(key) ?: return emptyList()
        return (0 until arr.length()).mapNotNull {
            arr.optString(it).trim().takeIf { s -> s.isNotBlank() }
        }
    }

    private fun isNativeBinary(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        val dex = bytes[0] == 'd'.code.toByte() && bytes[1] == 'e'.code.toByte() &&
            bytes[2] == 'x'.code.toByte()
        val elf = bytes[0] == 0x7F.toByte() && bytes[1] == 'E'.code.toByte() &&
            bytes[2] == 'L'.code.toByte() && bytes[3] == 'F'.code.toByte()
        return dex || elf
    }
}

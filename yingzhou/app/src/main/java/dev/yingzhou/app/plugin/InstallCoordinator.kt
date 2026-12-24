package dev.yingzhou.app.plugin

import dev.yingzhou.app.plugin.compat.CompatCandidate
import dev.yingzhou.app.plugin.compat.CompatConverter
import dev.yingzhou.app.plugin.compat.CompatDetector
import dev.yingzhou.app.plugin.compat.CompatFormat
import dev.yingzhou.app.plugin.compat.CompatInput
import dev.yingzhou.app.plugin.compat.CompatIssue
import dev.yingzhou.app.plugin.compat.CompatPolicy
import dev.yingzhou.app.plugin.compat.CompatResult
import dev.yingzhou.app.plugin.compat.CompatTier
import org.json.JSONArray
import org.json.JSONObject

// 作者：无聊
// 接线施工（2026-12-24 路A）：把第一批的 InstallPipeline 状态机与
// CompatConverter 转换器接成插件中心唯一安装入口。四来源（文件/粘贴/
// 链接/示例）与更新都先过 prepare()：格式识别 → 包哈希 → 转换 →
// 清单适配校验 → 签名信任档（无效拒装，不进确认页）→ 确认页模型 →
// 落盘/注册计划。UI 只渲染 Outcome 并在用户确认后调 installPrepared
// 的落盘清单；真正的写盘仍归 PluginStore（其 install 亦硬拒签名无效），
// 启用同步归 CompatPayloadSync / InterfacePluginBridge。
//
// 转换清单适配（不静默改语义，逐条进 differences）：
// - v2 清单 schema=2 落盘归一为 1（宿主存储口径，v2 扩展位已由转换器
//   校验能力/权限，归一不丢已校验信息）；
// - 书源/海阔/主题标 dataKind，entry 数据原文原样落盘；
// - search_source 插槽要求 open 能力，py 源/书源未声明 open 时摘掉该
//   插槽（搜索分别走源能力/阅读书源库），不伪造 open 能力；
// - 书源数组逐条拆 payload，每条清单只带自己那条规则原文，启停/卸载
//   同步才能逐条对账。

object InstallCoordinator {

    /** 载荷落点：决定确认后启用同步走哪条桥。 */
    enum class PayloadKind { SCRIPT, INTERFACE, BOOK_SOURCE, HAIKUO_RULE, THEME }

    /**
     * 已过全链路校验、停在 AWAITING_CONFIRM 的待装包。
     * [packages] 主清单在首位，书源多条时其余依次跟随，确认后逐个落盘。
     */
    data class PreparedInstall(
        val packages: List<PluginPackage>,
        val payloadKind: PayloadKind,
        val format: CompatFormat,
        val tier: CompatTier,
        /** 转换差异 + 适配差异，确认页逐条展示（CONVERTED 必非空）。 */
        val differences: List<String>,
        val confirmSheet: InstallPipeline.ConfirmSheet,
        val trust: InstallPipeline.TrustVerdict,
        val hash: InstallPipeline.HashVerdict,
        /** 与 packages 同序的落盘计划；含 REJECT_DOWNGRADE 时须 force。 */
        val persistPlans: List<InstallPipeline.PersistPlan>,
        val registrationPlans: List<InstallPipeline.RegistrationPlan>,
        val session: InstallPipeline.Session,
        val source: InstallSource,
        val sourceDetail: String,
    ) {
        val main: PluginPackage get() = packages.first()
        val needsForce: Boolean
            get() = persistPlans.any { !it.canProceed }
    }

    sealed interface Outcome {
        data class Ready(val prepared: PreparedInstall) : Outcome
        /** 明确报错（缺什么/为什么拒），不生成确认页、不落盘。 */
        data class Rejected(
            val message: String,
            val session: InstallPipeline.Session,
        ) : Outcome
        /** 多重格式匹配：UI 列候选让用户选，选后带 forcedFormat 重跑。 */
        data class Ambiguous(
            val candidates: List<CompatCandidate>,
            val message: String,
            val session: InstallPipeline.Session,
        ) : Outcome
    }

    fun payloadKindOf(format: CompatFormat, manifest: YzPluginManifest): PayloadKind =
        when (format) {
            CompatFormat.BOOK_SOURCE -> PayloadKind.BOOK_SOURCE
            CompatFormat.HAIKUO_RULE -> PayloadKind.HAIKUO_RULE
            CompatFormat.THEME_JSON, CompatFormat.THEME_YZPACK -> PayloadKind.THEME
            CompatFormat.TVBOX_INTERFACE, CompatFormat.TVBOX_SINGLE_SITE ->
                PayloadKind.INTERFACE
            else -> when {
                manifest.type == YzPluginType.INTERFACE -> PayloadKind.INTERFACE
                manifest.dataKind == "book_source" -> PayloadKind.BOOK_SOURCE
                manifest.dataKind == "haikuo_rule" -> PayloadKind.HAIKUO_RULE
                manifest.dataKind == "theme" -> PayloadKind.THEME
                else -> PayloadKind.SCRIPT
            }
        }

    private fun dataKindOf(kind: PayloadKind): String = when (kind) {
        PayloadKind.BOOK_SOURCE -> "book_source"
        PayloadKind.HAIKUO_RULE -> "haikuo_rule"
        PayloadKind.THEME -> "theme"
        else -> ""
    }

    /**
     * 全链路准备。任何一步失败都返回 Rejected（带状态机历史），
     * 签名无效/哈希对不上/清单无效一律不进确认页。
     */
    fun prepare(
        bytes: ByteArray,
        source: InstallSource,
        sourceDetail: String,
        expectedSha256: String? = null,
        existing: List<InstalledPlugin> = emptyList(),
        appVersion: String,
        forcedFormat: CompatFormat? = null,
        force: Boolean = false,
    ): Outcome {
        var session = InstallPipeline.Session(source)
        fun reject(message: String): Outcome.Rejected {
            val s = if (InstallPipeline.canAdvance(session, InstallStage.REJECTED))
                InstallPipeline.advance(session, InstallStage.REJECTED, message)
            else session
            return Outcome.Rejected(message, s)
        }
        if (bytes.isEmpty()) return reject("导入内容为空")
        if (bytes.size > PluginPackage.MAX_PACKAGE) return reject("插件包超过 4 MiB")

        // 1-2. 格式识别 + 包哈希（链接 #sha256= 对不上拒装）
        session = InstallPipeline.advance(session, InstallStage.FORMAT_IDENTIFIED)
        val hash = InstallPipeline.verifyPackageHash(bytes, expectedSha256)
        if (!hash.ok) return reject(hash.message)
        session = InstallPipeline.advance(session, InstallStage.HASH_VERIFIED)

        // 3. 通用兼容转换（原生 v1/v2 与旧格式同一入口）
        val input = CompatInput(bytes, sourceName = sourceDetail,
            forcedFormat = forcedFormat)
        val policy = CompatPolicy(appVersion = appVersion)
        val result = CompatConverter.convert(input, policy)
        if (!result.usable) {
            val ambiguous = result.errors.any { it.code == CompatIssue.AMBIGUOUS }
            val message = result.errors.joinToString("；") { issue ->
                issue.message + if (issue.missing.isNotBlank())
                    "（${issue.missing}）" else ""
            }.ifBlank { "无法识别这个文件" }
            if (ambiguous) {
                val candidates = CompatDetector.detect(input, policy).take(4)
                if (candidates.size >= 2) return Outcome.Ambiguous(
                    candidates, message, session)
            }
            return reject(message)
        }
        val standard = result.standard!!
        val kind = payloadKindOf(result.format, standard.manifest)
        val differences = result.differences.toMutableList()

        // 4. 清单适配 + 逐包校验（适配差异明示，不伪造能力）
        val manifests = listOf(standard.manifest) + standard.additionalManifests
        val payloads = splitPayloads(result, standard.payload, manifests.size)
        val packages = mutableListOf<PluginPackage>()
        for ((index, raw) in manifests.withIndex()) {
            var adapted = adaptManifest(raw, kind, differences)
            // 适配动了签名覆盖面（dataKind/插槽）时：先按原清单验签，
            // 有效才允许降为未签名档落盘并明示；无效照样拒装。
            if (raw.signature.isNotBlank() &&
                (adapted.dataKind != raw.dataKind || adapted.slots != raw.slots ||
                    adapted.networkDomains != raw.networkDomains)) {
                val payloadSha = PluginPackage.sha256(
                    payloads.getOrElse(index) { standard.payload }
                        .toByteArray(Charsets.UTF_8))
                val originalTrust = InstallPipeline.evaluateTrust(
                    PluginPackage(raw, payloads.getOrElse(index) { standard.payload }))
                if (!originalTrust.canProceed)
                    return reject("「${raw.name}」${originalTrust.message}")
                differences += "清单经适配（dataKind/插槽），原签名不再覆盖落盘清单，" +
                    "按未签名档安装、禁止自动更新（脚本哈希 $payloadSha 已核对）"
                adapted = adapted.copy(signature = "")
            }
            val payload = payloads.getOrElse(index) { standard.payload }
            if (payload.isBlank() &&
                !(kind == PayloadKind.INTERFACE &&
                    adapted.content?.configUrl?.isNotBlank() == true))
                return reject("「${adapted.name}」缺少入口内容（脚本/数据原文为空），已拒绝")
            if (payload.toByteArray(Charsets.UTF_8).size > PluginPackage.MAX_SCRIPT &&
                kind == PayloadKind.SCRIPT)
                return reject("「${adapted.name}」脚本超过 2 MiB，已拒绝")
            val errors = YzPluginManifestRules.validate(adapted, appVersion)
            if (errors.isNotEmpty())
                return reject("插件清单无效：${errors.joinToString("；")}")
            if (kind == PayloadKind.INTERFACE &&
                adapted.content?.configUrl.isNullOrBlank()) {
                runCatching {
                    InterfacePluginRules.validateEmbedded(adapted, payload)
                }.onFailure { return reject(it.message ?: "接口包内嵌配置无效") }
            }
            packages += PluginPackage(adapted, payload)
        }

        // 5. 脚本完整性 + 签名信任档（无效拒装，不进确认页）
        for (pkg in packages) {
            val integrity = InstallPipeline.verifyScriptIntegrity(pkg)
            if (!integrity.ok) return reject(integrity.message)
        }
        val trust = InstallPipeline.evaluateTrust(packages.first())
        session = InstallPipeline.advance(session, InstallStage.TRUST_EVALUATED)
        if (!trust.canProceed) return reject(trust.message)
        // 同批其余清单（书源多条）无签名声明时与主清单同档；
        // 任一带无效签名同样整批拒装，不拆批放行。
        for (pkg in packages.drop(1)) {
            val t = InstallPipeline.evaluateTrust(pkg)
            if (!t.canProceed) return reject("「${pkg.manifest.name}」${t.message}")
        }

        // 6. 确认页 + 落盘/注册计划（顺序与口径归 InstallPipeline）
        val existingById = existing.associateBy { it.manifest.id }
        val sheet = InstallPipeline.confirmSheet(
            packages.first(), source, sourceDetail, hash, trust,
            existingById[packages.first().manifest.id])
        session = InstallPipeline.advance(session, InstallStage.AWAITING_CONFIRM)
        return Outcome.Ready(PreparedInstall(
            packages = packages,
            payloadKind = kind,
            format = result.format,
            tier = result.tier,
            differences = differences.distinct(),
            confirmSheet = sheet,
            trust = trust,
            hash = hash,
            persistPlans = packages.map {
                InstallPipeline.persistPlan(it, existingById[it.manifest.id], force)
            },
            registrationPlans = packages.map { InstallPipeline.registrationPlan(it) },
            session = session,
            source = source,
            sourceDetail = sourceDetail,
        ))
    }

    /** 清单适配：只做落盘必需的归一，每处改动记一条差异。 */
    internal fun adaptManifest(
        raw: YzPluginManifest,
        kind: PayloadKind,
        differences: MutableList<String>,
    ): YzPluginManifest {
        var m = raw
        if (m.schema != 1) {
            differences += "清单 schema=${m.schema} 已归一为宿主存储 schema=1（能力/权限已按 v2 校验）"
            m = m.copy(schema = 1)
        }
        val dataKind = dataKindOf(kind)
        if (dataKind.isNotBlank() && m.dataKind != dataKind)
            m = m.copy(dataKind = dataKind)
        // 通配域名 *.example.com：宿主运行时按声明域名+子域放行，
        // 剥掉 *. 前缀语义等价且过清单域名校验。
        if (m.networkDomains.any { it.startsWith("*.") }) {
            differences += "通配域名已归一为声明域名（宿主按域名+子域放行）"
            m = m.copy(networkDomains = m.networkDomains
                .map { it.removePrefix("*.") }.distinct())
        }
        // search_source 插槽点按调 open()；未声明 open 的转换包摘槽，
        // 不伪造能力（py 源搜索走源 search 能力，书源走阅读书源库）。
        if ("open" !in m.capabilities &&
            m.slots.any { it.slot == "search_source" }) {
            differences += "未声明 open 能力，搜索来源插槽不挂载（搜索走源本身能力/对应书源库）"
            m = m.copy(slots = m.slots.filterNot { it.slot == "search_source" })
        }
        return m
    }

    /**
     * 书源数组逐条拆 payload：按 bookSourceName 顺序匹配清单，
     * 匹配不上回落整份原文（同步桥 parseReadingJson 仍能整批导入，
     * 只是逐条启停对账退化为整批）。其余格式整份 payload 共用。
     */
    internal fun splitPayloads(
        result: CompatResult,
        payload: String,
        count: Int,
    ): List<String> {
        if (count <= 1 || result.format != CompatFormat.BOOK_SOURCE)
            return List(count) { payload }
        val items = runCatching {
            val text = payload.trim()
            if (text.startsWith("[")) {
                val arr = JSONArray(text)
                (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            } else listOf(JSONObject(text))
        }.getOrNull() ?: return List(count) { payload }
        val manifests = listOf(result.standard!!.manifest) +
            result.standard.additionalManifests
        val used = BooleanArray(items.size)
        return manifests.map { manifest ->
            val index = items.indices.firstOrNull { i ->
                !used[i] && items[i].optString("bookSourceName").trim()
                    .take(40) == manifest.name
            }
            if (index == null) payload else {
                used[index] = true
                items[index].toString()
            }
        }
    }

    /** 确认页正文：分区顺序固定（来源→权限→信任档→新区块）+ 转换差异。 */
    fun confirmBody(prepared: PreparedInstall, extraReason: String = ""): String =
        buildString {
            val sheet = prepared.confirmSheet
            append("格式：${prepared.format.label} · ${prepared.tier.label}")
            if (prepared.packages.size > 1)
                append(" · 共 ${prepared.packages.size} 个清单一并安装")
            append("\n作者 ${sheet.author} · 版本 ${sheet.version}\n")
            sheet.sections.forEach { (section, rows) ->
                append("\n【${section.title}】\n")
                rows.forEach { row ->
                    append(if (row.dangerous) "⚠ " else "· ")
                    append(row.label)
                    if (row.detail.isNotBlank() && row.detail != row.label)
                        append("：${row.detail}")
                    append("\n")
                }
            }
            if (prepared.differences.isNotEmpty()) {
                append("\n【转换差异】\n")
                prepared.differences.forEach { append("· $it\n") }
            }
            prepared.persistPlans.forEach { plan ->
                append("\n落盘：${plan.message}")
            }
            if (extraReason.isNotBlank()) append("\n\n$extraReason")
            append("\n\n插件在沙箱运行，拿不到系统权限与其它插件数据；" +
                "数据型载荷（书源/主题/接口）启用后同步到对应位置，停用即摘除。")
        }
}

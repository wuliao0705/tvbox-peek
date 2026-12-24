package dev.yingzhou.app.plugin.compat

import dev.yingzhou.app.plugin.YzPluginManifestRules
import dev.yingzhou.app.plugin.YzPluginType

// 作者：无聊
// 兼容矩阵验收纯逻辑（总案第 7 节）：每种模式导入后必验——确认信息正确、
// 入口出现、核心闭环、停用消失、卸载干净、更新不丢数据、权限越界被拒、
// 崩溃不拖死宿主。这里只做判定，观察值由宿主/真机验收填入。

enum class MatrixVerdict { PASS, FAIL, NOT_APPLICABLE }

data class MatrixCheck(
    val id: String,
    val title: String,
    val verdict: MatrixVerdict,
    val reason: String,
)

/** 一次真机/宿主观察快照：null=尚未观察（判 FAIL 并说明缺观察，不假装通过）。 */
data class CompatObservation(
    /** 启用后实际出现的入口标识（zone id / slot / site key / theme id）。 */
    val entriesWhenEnabled: Set<String>? = null,
    /** 停用后仍残留的入口标识（应为空）。 */
    val entriesWhenDisabled: Set<String>? = null,
    /** 停用后搜索里是否还能搜到该插件内容。 */
    val searchableWhenDisabled: Boolean? = null,
    /** 卸载后残留入口/通知/任务标识（应为空）。 */
    val residueAfterUninstall: Set<String>? = null,
    /** 更新后用户数据（进度/收藏/设置）是否保留。 */
    val dataKeptAfterUpdate: Boolean? = null,
    /** 插件崩溃后宿主是否仍可操作（插件中心可达）。 */
    val hostAliveAfterCrash: Boolean? = null,
    /** 核心闭环实测：搜索→详情→播放/阅读是否走通。 */
    val coreLoopOk: Boolean? = null,
)

object CompatMatrix {

    /** 该结果装上后应出现的入口标识集合（判定基准）。 */
    fun expectedEntries(result: CompatResult): Set<String> {
        val std = result.standard ?: return emptySet()
        val m = std.manifest
        val out = mutableSetOf<String>()
        m.zone?.let { out += "zone:${it.id}" }
        m.slots.forEach { out += "slot:${it.slot}" }
        m.content?.let { c ->
            if (c.kind == "site") c.siteKeys.forEach { out += "site:$it" }
            else out += "interface:${m.id}"
        }
        if (std.kind == "theme") out += "theme:${m.id}"
        if (out.isEmpty()) out += "plugin:${m.id}"
        return out
    }

    /** 全矩阵判定：逐项 PASS/FAIL/NOT_APPLICABLE + 理由，不静默跳过。 */
    fun evaluate(
        result: CompatResult,
        observation: CompatObservation = CompatObservation(),
    ): List<MatrixCheck> {
        val checks = mutableListOf<MatrixCheck>()
        checks += confirmInfoCheck(result)
        checks += tierHonestyCheck(result)
        if (!result.usable) {
            // 被拒结果：只验"不生成入口"，其余不适用并明说
            checks += MatrixCheck("no_entry_on_reject", "报错不生成入口",
                if (result.standard == null && result.errors.isNotEmpty())
                    MatrixVerdict.PASS else MatrixVerdict.FAIL,
                if (result.errors.isNotEmpty())
                    "已明确报错：${result.errors.joinToString { it.message }}"
                else "被拒却无错误说明，属静默失败")
            listOf("entry_appears" to "入口出现", "entry_disappears" to "停用消失",
                "core_loop" to "核心闭环", "uninstall_clean" to "卸载干净",
                "update_keeps_data" to "更新不丢数据",
                "crash_isolated" to "崩溃不拖死宿主").forEach { (id, title) ->
                checks += MatrixCheck(id, title, MatrixVerdict.NOT_APPLICABLE,
                    "结果为明确报错，未安装，无此项")
            }
            return checks
        }
        val expected = expectedEntries(result)
        checks += observed("entry_appears", "入口出现",
            observation.entriesWhenEnabled?.let { seen ->
                val missing = expected - seen
                (missing.isEmpty()) to
                    if (missing.isEmpty()) "启用后入口齐全：${expected.sorted().joinToString()}"
                    else "启用后缺入口：${missing.sorted().joinToString()}"
            })
        checks += observed("entry_disappears", "停用消失",
            observation.entriesWhenDisabled?.let { left ->
                val leaked = left.intersect(expected)
                (leaked.isEmpty()) to
                    if (leaked.isEmpty()) "停用后入口全部消失"
                    else "停用后仍残留入口：${leaked.sorted().joinToString()}"
            })
        checks += observed("search_disappears", "停用后搜索消失",
            observation.searchableWhenDisabled?.let {
                (!it) to if (!it) "停用后搜索不到该插件内容"
                else "停用后搜索仍能搜到，属残留"
            })
        checks += coreLoopCheck(result, observation)
        checks += observed("uninstall_clean", "卸载干净",
            observation.residueAfterUninstall?.let { left ->
                left.isEmpty() to
                    if (left.isEmpty()) "卸载后无入口/通知/任务残留"
                    else "卸载后残留：${left.sorted().joinToString()}"
            })
        checks += observed("update_keeps_data", "更新不丢数据",
            observation.dataKeptAfterUpdate?.let {
                it to if (it) "更新后进度/收藏/设置保留" else "更新后用户数据丢失"
            })
        checks += observed("crash_isolated", "崩溃不拖死宿主",
            observation.hostAliveAfterCrash?.let {
                it to if (it) "插件崩溃后宿主与插件中心仍可操作"
                else "插件崩溃拖死宿主"
            })
        checks += permissionBoundaryCheck(result)
        return checks
    }

    fun allPassed(checks: List<MatrixCheck>): Boolean =
        checks.none { it.verdict == MatrixVerdict.FAIL }

    private fun observed(
        id: String, title: String, outcome: Pair<Boolean, String>?,
    ): MatrixCheck = when {
        outcome == null -> MatrixCheck(id, title, MatrixVerdict.FAIL,
            "尚无真机/宿主观察值，不能判通过（缺观察）")
        outcome.first -> MatrixCheck(id, title, MatrixVerdict.PASS, outcome.second)
        else -> MatrixCheck(id, title, MatrixVerdict.FAIL, outcome.second)
    }

    /** 安装确认信息正确：名称/来源/权限/新入口齐全，转换差异必展示。 */
    fun confirmInfoCheck(result: CompatResult): MatrixCheck {
        val info = result.confirmInfo
            ?: return MatrixCheck("confirm_info", "安装确认信息正确",
                if (result.usable) MatrixVerdict.FAIL else MatrixVerdict.NOT_APPLICABLE,
                if (result.usable) "可用结果却没有确认信息" else "被拒结果无确认页")
        val problems = mutableListOf<String>()
        if (info.pluginName.isBlank()) problems += "缺插件名"
        if (info.sourceLabel.isBlank()) problems += "缺来源"
        if (info.newEntries.isEmpty()) problems += "未说明带来的新入口"
        if (result.tier == CompatTier.CONVERTED && info.differences.isEmpty())
            problems += "转换后可用却未明示差异"
        val std = result.standard
        if (std != null) {
            val expectLabels = std.effectivePermissions
                .map { YzPluginManifestRules.permissionLabel(it) }.toSet()
            if (info.permissionLabels.toSet() != expectLabels)
                problems += "确认页权限与清单不一致"
            val dangerous = std.effectivePermissions
                .intersect(YzPluginManifestRules.DANGEROUS_PERMISSIONS)
            if (dangerous.isNotEmpty() && !info.requiresConfirmation)
                problems += "含危险权限却未要求确认"
        }
        return MatrixCheck("confirm_info", "安装确认信息正确",
            if (problems.isEmpty()) MatrixVerdict.PASS else MatrixVerdict.FAIL,
            if (problems.isEmpty())
                "来源/权限/新入口/差异齐全（${info.newEntries.joinToString()}）"
            else problems.joinToString("；"))
    }

    /** 三档诚实性：DIRECT 无差异、CONVERTED 必有差异、REJECTED 必有错误。 */
    fun tierHonestyCheck(result: CompatResult): MatrixCheck {
        val problem = when (result.tier) {
            CompatTier.DIRECT ->
                if (result.differences.isNotEmpty()) "标直接可用却带差异，应为转换后可用"
                else null
            CompatTier.CONVERTED ->
                if (result.differences.isEmpty()) "标转换后可用却无差异说明，属静默转换"
                else null
            CompatTier.REJECTED ->
                if (result.errors.isEmpty()) "标明确报错却无错误说明，属静默失败"
                else if (result.standard != null) "被拒却仍生成标准清单，可能误装"
                else null
        }
        return MatrixCheck("tier_honesty", "三档结果诚实",
            if (problem == null) MatrixVerdict.PASS else MatrixVerdict.FAIL,
            problem ?: "档位与差异/错误说明一致（${result.tier.label}）")
    }

    /** 核心闭环静态预检 + 实测：能力声明够不够走完搜索→详情→播放/阅读。 */
    fun coreLoopCheck(
        result: CompatResult, observation: CompatObservation,
    ): MatrixCheck {
        val std = result.standard
            ?: return MatrixCheck("core_loop", "核心闭环可用",
                MatrixVerdict.NOT_APPLICABLE, "未安装")
        val m = std.manifest
        val need: Set<String> = when {
            std.kind == "theme" -> setOf("open")
            m.type == YzPluginType.INTERFACE -> emptySet()
            m.type == YzPluginType.NOVEL || m.type == YzPluginType.COMIC ->
                setOf("detail", "chapters", "content")
            m.type == YzPluginType.FEATURE || m.type == YzPluginType.TOOL ->
                setOf("open")
            else -> setOf("detail", "play")
        }
        val missing = need - m.capabilities
        if (missing.isNotEmpty())
            return MatrixCheck("core_loop", "核心闭环可用", MatrixVerdict.FAIL,
                "能力声明缺 ${missing.sorted().joinToString()}，闭环走不通")
        return observed("core_loop", "核心闭环可用",
            observation.coreLoopOk?.let {
                it to if (it) "搜索→详情→播放/阅读实测走通"
                else "核心闭环实测未走通"
            })
    }

    /** 权限边界静态判定：声明外权限/域名一律拒绝，理由可读。 */
    fun permissionBoundaryCheck(result: CompatResult): MatrixCheck {
        val std = result.standard
            ?: return MatrixCheck("permission_boundary", "权限越界被拒",
                MatrixVerdict.NOT_APPLICABLE, "未安装")
        val unknown = std.manifest.permissions -
            YzPluginManifestRules.KNOWN_PERMISSIONS
        if (unknown.isNotEmpty())
            return MatrixCheck("permission_boundary", "权限越界被拒",
                MatrixVerdict.FAIL, "清单含未知权限：${unknown.sorted().joinToString()}")
        // 自检：任一未声明权限都应被门控拒绝
        val undeclared = YzPluginManifestRules.KNOWN_PERMISSIONS -
            std.effectivePermissions
        val leaked = undeclared.filter { checkPermissionUse(std, it).allowed }
        return MatrixCheck("permission_boundary", "权限越界被拒",
            if (leaked.isEmpty()) MatrixVerdict.PASS else MatrixVerdict.FAIL,
            if (leaked.isEmpty())
                "未声明权限全部被拒（${undeclared.sorted().joinToString()}）"
            else "未声明权限被放行：${leaked.joinToString()}")
    }

    data class PermissionDecision(val allowed: Boolean, val reason: String)

    /**
     * 运行时权限门控纯逻辑：权限须已声明（或遗留兼容），
     * network 还须域名命中声明（声明了域名时）；越界拒绝并说明。
     */
    fun checkPermissionUse(
        std: CompatStandardManifest,
        permission: String,
        host: String? = null,
    ): PermissionDecision {
        val p = permission.trim().lowercase()
        if (p !in YzPluginManifestRules.KNOWN_PERMISSIONS)
            return PermissionDecision(false, "未知权限 $p，宿主不开放")
        if (p !in std.effectivePermissions)
            return PermissionDecision(false,
                "插件未声明「${YzPluginManifestRules.permissionLabel(p)}」权限，已拒绝")
        if (p == "network" && host != null &&
            std.manifest.networkDomains.isNotEmpty() &&
            !CompatIds.domainAllowed(host, std.manifest.networkDomains))
            return PermissionDecision(false,
                "域名 $host 不在声明范围（${std.manifest.networkDomains.joinToString()}），已拒绝")
        return PermissionDecision(true, "已声明权限内")
    }

    /** 更新判定：同 id 且版本更高才算更新，数据保留以观察为准。 */
    fun isUpdateOf(old: CompatResult, new: CompatResult): Boolean {
        val o = old.standard?.manifest ?: return false
        val n = new.standard?.manifest ?: return false
        return YzPluginManifestRules.isUpgrade(o, n)
    }
}

package dev.yingzhou.app.plugin

// 作者：无聊
// 优化55 吸收 Koreplay 机制（只学机制，不并 AGPL 代码、不抄 UI）：
// 对方 universal host + per-arch 插件、运行时与播放插件独立更新的做法，
// 落到映舟就是「插件与宿主之间的每条边界都显式声明、逐条检查、
// 失败只隔离出事的那一格且原因可解释」，而不是装上才在运行时炸。
//
// 本文件是纯逻辑地基（不改现有文件、不接线）：调用方把清单声明、
// 宿主环境、已装插件状态喂成下面的快照数据类，拿回逐条 Finding。
// 与现有规则的分工：清单字段合法性归 YzPluginManifestRules，宿主能力
// 授予归 PluginHostApi.negotiate，资源上限/自动停用阈值归
// PluginGuardRules；本文件只管跨边界兼容判定与汇总口径。
//
// 判定三档：PASS 通过；WARN 可继续但降级（旧 API 协商、optional
// 依赖缺失等，必须明示不许静默）；BLOCK 不可继续（装了也用不了
// 或会拖坏别的插件）。依赖检查的口径是「能否启用运行」，不是
// 「能否落盘」——required 依赖缺失/停用/版本太低一律 BLOCK。

object PluginBoundaryRules {

    enum class Severity(val label: String) {
        PASS("通过"), WARN("警告"), BLOCK("阻断")
    }

    enum class Boundary(val label: String) {
        IDENTITY("身份"),
        HOST_API("宿主API"),
        PLUGIN_API("插件API"),
        ABI("ABI"),
        DEPENDENCY("依赖"),
        DEPENDENT("被依赖"),
        ISOLATION("失败隔离"),
        ENVIRONMENT("环境"),
    }

    /**
     * 一条边界判定。[code] 是稳定机器码（日志/单测/后续 UI 分组用，
     * 改文案不改码）；[message] 说清事实与数值；[remedy] 说清下一步
     * 谁该做什么（升级映舟 / 更新插件 / 启用依赖……），可为空。
     */
    data class Finding(
        val boundary: Boundary,
        val severity: Severity,
        val code: String,
        val message: String,
        val remedy: String = "",
    ) {
        fun explain(): String = buildString {
            append('[').append(severity.label).append('·')
                .append(boundary.label).append("] ").append(message)
            if (remedy.isNotBlank()) append("（处理：").append(remedy).append('）')
        }
    }

    /** 一组边界判定的汇总。[subject] 说明这组判定在回答什么问题。 */
    data class Report(val subject: String, val findings: List<Finding>) {
        val verdict: Severity
            get() = findings.maxByOrNull { it.severity.ordinal }?.severity
                ?: Severity.WARN
        /** 查过且无 BLOCK 才可继续；空报告不冒充通过（verdict=WARN）。 */
        val canProceed: Boolean
            get() = findings.isNotEmpty() &&
                findings.none { it.severity == Severity.BLOCK }
        /** 可继续但有降级项，UI 必须把 warnings 明示给用户。 */
        val degraded: Boolean
            get() = canProceed && findings.any { it.severity == Severity.WARN }
        val blocking: List<Finding>
            get() = findings.filter { it.severity == Severity.BLOCK }
        val warnings: List<Finding>
            get() = findings.filter { it.severity == Severity.WARN }

        fun summary(): String = when {
            findings.isEmpty() -> "$subject：尚未检查，不能当作通过"
            verdict == Severity.BLOCK -> "$subject：不可继续——" +
                blocking.joinToString("；") { it.message }
            verdict == Severity.WARN -> "$subject：可继续，但有降级——" +
                warnings.joinToString("；") { it.message }
            else -> "$subject：全部边界通过"
        }

        fun explainAll(): String = findings.joinToString("\n") { it.explain() }
    }

    /** 宿主环境快照：宿主 API 版本、宿主认的插件 API 区间、本机 ABI 优先序。 */
    data class HostEnv(
        val hostApiVersion: Int,
        /** 宿主仍支持的插件 API 下限；低于此的插件契约已被宿主移除。 */
        val supportedPluginApiMin: Int = 1,
        /** 宿主能理解的插件 API 上限；高于此的插件比宿主还新。 */
        val supportedPluginApiMax: Int,
        /** 设备 ABI 优先序（如 Build.SUPPORTED_ABIS）；空=未探到。 */
        val deviceAbis: List<String> = emptyList(),
    )

    /** 插件对其它插件的一条依赖声明。 */
    data class Dependency(
        val id: String,
        /** 依赖插件的最低 versionCode；0=不查版本。 */
        val minVersionCode: Int = 0,
        /** true=缺失只降级本插件对应功能；false=缺失本插件不可启用。 */
        val optional: Boolean = false,
    )

    /**
     * 插件边界声明快照（由清单字段映射进来；清单暂无的字段用缺省值：
     * pluginApiVersion=1、abis 空=架构无关脚本插件、dependencies 空）。
     */
    data class PluginDecl(
        val id: String,
        /** 插件要求的宿主 API 硬下限（同清单 hostApiMin）。 */
        val hostApiMin: Int = 1,
        /** 插件认的宿主 API 上限；0=不限（同清单 hostApiMax）。 */
        val hostApiMax: Int = 0,
        /** 插件自己实现的插件契约版本（与宿主 API 是两条独立边界）。 */
        val pluginApiVersion: Int = 1,
        /** 插件提供的 ABI 变体；空或含 universal=架构无关。 */
        val abis: Set<String> = emptySet(),
        val dependencies: List<Dependency> = emptyList(),
    )

    /** 已装插件状态快照（正向查依赖、反向查被依赖共用）。 */
    data class InstalledState(
        val id: String,
        /** 0=未声明 versionCode（旧包），版本要求无法核实。 */
        val versionCode: Int = 0,
        val enabled: Boolean = true,
        val dependencies: List<Dependency> = emptyList(),
    )

    const val UNIVERSAL_ABI = "universal"
    private val ABI_RE = Regex("""^[a-z0-9][a-z0-9_-]*$""")

    // ---- 宿主 API 区间 ----

    /**
     * 宿主 API 区间判定：min 高于宿主是硬下限 BLOCK（新能力宿主没有，
     * 降级无从谈起）；max 低于宿主是 WARN 真降级（按 max 协商暴露，
     * 与 PluginHostApi.negotiate 同口径）；声明本身写错（min<1、
     * max 落在 1 until min）BLOCK 并指出是清单问题不是宿主问题。
     */
    fun checkHostApi(decl: PluginDecl, host: HostEnv): Finding {
        fun finding(severity: Severity, code: String, message: String, remedy: String = "") =
            Finding(Boundary.HOST_API, severity, code, message, remedy)
        if (host.hostApiVersion < 1) return finding(
            Severity.BLOCK, "HOST_API_ENV_INVALID",
            "宿主 API 版本无效（${host.hostApiVersion}），环境快照不可信",
            "重新采集宿主环境后再检查")
        if (decl.hostApiMin < 1) return finding(
            Severity.BLOCK, "HOST_API_DECL_INVALID",
            "插件声明的 hostApiMin 须为正整数（实际 ${decl.hostApiMin}）",
            "插件作者修正清单后重新打包")
        if (decl.hostApiMax < 0 || decl.hostApiMax in 1 until decl.hostApiMin)
            return finding(
                Severity.BLOCK, "HOST_API_DECL_INVALID",
                "插件声明的 hostApiMax（${decl.hostApiMax}）须为 0（不限）" +
                    "或不小于 hostApiMin（${decl.hostApiMin}）",
                "插件作者修正清单后重新打包")
        if (decl.hostApiMin > host.hostApiVersion) return finding(
            Severity.BLOCK, "HOST_API_TOO_NEW",
            "插件需要宿主 API v${decl.hostApiMin}，当前映舟为 v${host.hostApiVersion}",
            "升级映舟，或安装把 hostApiMin 放低的降级版插件")
        if (decl.hostApiMax in 1 until host.hostApiVersion) return finding(
            Severity.WARN, "HOST_API_DEGRADED",
            "插件只认宿主 API 到 v${decl.hostApiMax}，当前映舟为 " +
                "v${host.hostApiVersion}，将按 v${decl.hostApiMax} 协商降级运行",
            "更新插件以用上新宿主能力；不更新也能用旧能力")
        return finding(
            Severity.PASS, "HOST_API_OK",
            "宿主 API v${host.hostApiVersion} 在插件声明区间内" +
                "（min v${decl.hostApiMin}，" +
                if (decl.hostApiMax == 0) "max 不限）" else "max v${decl.hostApiMax}）")
    }

    /** 协商后实际暴露的宿主 API 版本；宿主 API 边界 BLOCK 时为 null。 */
    fun effectiveHostApiVersion(decl: PluginDecl, host: HostEnv): Int? {
        if (checkHostApi(decl, host).severity == Severity.BLOCK) return null
        val declaredMax = decl.hostApiMax.takeIf { it > 0 } ?: host.hostApiVersion
        return minOf(host.hostApiVersion, declaredMax)
    }

    // ---- 插件 API（插件自身契约版本）----

    /**
     * 插件 API 判定：与宿主 API 分开查——插件契约太旧（宿主已移除）
     * 和太新（宿主看不懂）都是 BLOCK，但处理方向相反，必须分开说；
     * 恰在宿主支持下限且区间更宽时 WARN 提前预警下一代可能移除。
     */
    fun checkPluginApi(decl: PluginDecl, host: HostEnv): Finding {
        fun finding(severity: Severity, code: String, message: String, remedy: String = "") =
            Finding(Boundary.PLUGIN_API, severity, code, message, remedy)
        if (host.supportedPluginApiMin < 1 ||
            host.supportedPluginApiMax < host.supportedPluginApiMin) return finding(
            Severity.BLOCK, "PLUGIN_API_ENV_INVALID",
            "宿主声明的插件 API 支持区间无效（" +
                "${host.supportedPluginApiMin}..${host.supportedPluginApiMax}）",
            "重新采集宿主环境后再检查")
        if (decl.pluginApiVersion < 1) return finding(
            Severity.BLOCK, "PLUGIN_API_DECL_INVALID",
            "插件声明的插件 API 版本须为正整数（实际 ${decl.pluginApiVersion}）",
            "插件作者修正清单后重新打包")
        if (decl.pluginApiVersion < host.supportedPluginApiMin) return finding(
            Severity.BLOCK, "PLUGIN_API_TOO_OLD",
            "插件实现的是插件 API v${decl.pluginApiVersion}，映舟已移除该契约" +
                "（最低支持 v${host.supportedPluginApiMin}）",
            "更新插件到新契约版本；升级映舟解决不了")
        if (decl.pluginApiVersion > host.supportedPluginApiMax) return finding(
            Severity.BLOCK, "PLUGIN_API_TOO_NEW",
            "插件实现的是插件 API v${decl.pluginApiVersion}，当前映舟最高理解 " +
                "v${host.supportedPluginApiMax}",
            "升级映舟，或安装旧契约版本的插件")
        if (decl.pluginApiVersion == host.supportedPluginApiMin &&
            host.supportedPluginApiMax > host.supportedPluginApiMin) return finding(
            Severity.WARN, "PLUGIN_API_NEAR_EOL",
            "插件 API v${decl.pluginApiVersion} 已在映舟支持下限" +
                "（支持 ${host.supportedPluginApiMin}.." +
                "${host.supportedPluginApiMax}），后续版本可能移除",
            "插件作者尽早迁移到新契约；当前仍可正常运行")
        return finding(
            Severity.PASS, "PLUGIN_API_OK",
            "插件 API v${decl.pluginApiVersion} 在映舟支持区间 " +
                "${host.supportedPluginApiMin}..${host.supportedPluginApiMax} 内")
    }

    // ---- ABI ----

    /**
     * ABI 判定：空/universal 是架构无关（脚本插件）直接 PASS；
     * 带原生变体的插件必须与本机 ABI 有交集，命中按设备优先序取
     * 第一个；本机 ABI 未探到时原生插件 BLOCK（不能拿错架构的包
     * 硬装），但 universal 插件不受影响。
     */
    fun checkAbi(decl: PluginDecl, host: HostEnv): Finding {
        fun finding(severity: Severity, code: String, message: String, remedy: String = "") =
            Finding(Boundary.ABI, severity, code, message, remedy)
        val declared = decl.abis.map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }.toSet()
        val invalid = declared.filter { !ABI_RE.matches(it) }.sorted()
        if (invalid.isNotEmpty()) return finding(
            Severity.BLOCK, "ABI_DECL_INVALID",
            "插件声明了不合法的 ABI：${invalid.joinToString()}",
            "插件作者修正清单后重新打包")
        if (declared.isEmpty()) return finding(
            Severity.PASS, "ABI_UNIVERSAL",
            "插件未声明 ABI，按架构无关（脚本插件）处理")
        if (UNIVERSAL_ABI in declared) return finding(
            Severity.PASS, "ABI_UNIVERSAL",
            "插件提供 universal 变体，与本机架构无关")
        val device = host.deviceAbis.map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
        if (device.isEmpty()) return finding(
            Severity.BLOCK, "ABI_DEVICE_UNKNOWN",
            "插件需要原生 ABI（${declared.sorted().joinToString()}），" +
                "但本机 ABI 未探到，无法确认能运行",
            "重新采集设备 ABI 后再检查；不要强行安装")
        val matched = device.firstOrNull { it in declared }
        if (matched == null) return finding(
            Severity.BLOCK, "ABI_MISMATCH",
            "插件只提供 ${declared.sorted().joinToString()} 变体，" +
                "本机架构为 ${device.joinToString()}，没有可用变体",
            "安装适用于本机架构的插件包，或换 universal 版")
        return finding(
            Severity.PASS, "ABI_MATCHED",
            "本机架构 $matched 有对应插件变体")
    }

    // ---- 依赖（正向）----

    /** 同一依赖重复声明时合并成最严一条（required 优先、版本取高）。 */
    private fun mergeDependencies(deps: List<Dependency>): List<Dependency> =
        deps.groupBy { it.id }.map { (id, group) ->
            Dependency(
                id = id,
                minVersionCode = group.maxOf { it.minVersionCode },
                optional = group.all { it.optional },
            )
        }.sortedBy { it.id }

    /**
     * 正向依赖判定：逐条查缺失/停用/版本。required 出问题 BLOCK，
     * optional 出问题 WARN（对应功能降级、插件其余部分可用）；
     * 依赖已装但 versionCode 未声明（0）而插件要求了最低版本时
     * 无法核实，WARN 明示而不是假装满足。全部满足给一条 PASS 汇总。
     */
    fun checkDependencies(
        decl: PluginDecl,
        installed: List<InstalledState>,
    ): List<Finding> {
        fun finding(severity: Severity, code: String, message: String, remedy: String = "") =
            Finding(Boundary.DEPENDENCY, severity, code, message, remedy)
        if (decl.dependencies.isEmpty()) return listOf(finding(
            Severity.PASS, "DEPENDENCY_NONE", "插件未声明对其它插件的依赖"))
        val findings = mutableListOf<Finding>()
        val duplicateIds = decl.dependencies.groupBy { it.id }
            .filterValues { it.size > 1 }.keys.sorted()
        if (duplicateIds.isNotEmpty()) findings += finding(
            Severity.BLOCK, "DEPENDENCY_DUPLICATE",
            "依赖被重复声明：${duplicateIds.joinToString()}",
            "插件作者合并清单里的重复依赖后重新打包")
        val byId = installed.associateBy { it.id }
        mergeDependencies(decl.dependencies).forEach { dep ->
            val hard = if (dep.optional) Severity.WARN else Severity.BLOCK
            val degradeNote = if (dep.optional) "，本插件对应功能将降级" else ""
            when {
                dep.id.isBlank() -> findings += finding(
                    Severity.BLOCK, "DEPENDENCY_DECL_INVALID",
                    "依赖声明缺少插件 id",
                    "插件作者修正清单后重新打包")
                dep.id == decl.id -> findings += finding(
                    Severity.BLOCK, "DEPENDENCY_SELF",
                    "插件不能依赖自己",
                    "插件作者修正清单后重新打包")
                dep.id !in byId -> findings += finding(
                    hard, "DEPENDENCY_MISSING",
                    "依赖插件 ${dep.id} 未安装$degradeNote",
                    "先安装 ${dep.id}" +
                        if (dep.optional) "，或接受对应功能降级" else "")
                !byId.getValue(dep.id).enabled -> findings += finding(
                    hard, "DEPENDENCY_DISABLED",
                    "依赖插件 ${dep.id} 已安装但处于停用状态$degradeNote",
                    "启用 ${dep.id}" +
                        if (dep.optional) "，或接受对应功能降级" else "")
                dep.minVersionCode > 0 &&
                    byId.getValue(dep.id).versionCode == 0 -> findings += finding(
                    Severity.WARN, "DEPENDENCY_VERSION_UNKNOWN",
                    "依赖插件 ${dep.id} 未声明 versionCode，无法核实是否达到" +
                        "要求的 ${dep.minVersionCode}，按可用处理但不保证兼容",
                    "更新 ${dep.id} 到声明 versionCode 的版本以便核实")
                dep.minVersionCode > 0 &&
                    byId.getValue(dep.id).versionCode < dep.minVersionCode ->
                    findings += finding(
                        hard, "DEPENDENCY_TOO_OLD",
                        "依赖插件 ${dep.id} 版本太低（versionCode " +
                            "${byId.getValue(dep.id).versionCode}，" +
                            "需要 ${dep.minVersionCode} 以上）$degradeNote",
                        "更新 ${dep.id}" +
                            if (dep.optional) "，或接受对应功能降级" else "")
            }
        }
        if (findings.isEmpty()) findings += finding(
            Severity.PASS, "DEPENDENCY_OK",
            "声明的 ${mergeDependencies(decl.dependencies).size} 个依赖全部满足")
        return findings
    }

    /**
     * 依赖环判定：required 边成环 BLOCK（启用顺序无解）；只有
     * optional 边参与的环 WARN（降级即可打破）。无环返回空表。
     * 图中本插件以 [decl] 的声明为准（覆盖已装旧版的依赖声明）。
     */
    fun checkDependencyCycle(
        decl: PluginDecl,
        installed: List<InstalledState>,
    ): List<Finding> {
        val graph = installed.associate { it.id to it.dependencies } +
            (decl.id to decl.dependencies)
        fun findCycle(requiredOnly: Boolean): List<String>? {
            val state = mutableMapOf<String, Int>() // 1=在路径上 2=已查完
            val path = mutableListOf<String>()
            fun dfs(id: String): List<String>? {
                state[id] = 1
                path += id
                for (dep in graph[id].orEmpty()) {
                    if (requiredOnly && dep.optional) continue
                    if (dep.id !in graph) continue
                    when (state[dep.id]) {
                        1 -> return path.drop(path.indexOf(dep.id)) + dep.id
                        null -> dfs(dep.id)?.let { return it }
                    }
                }
                path.removeAt(path.lastIndex)
                state[id] = 2
                return null
            }
            return dfs(decl.id)
        }
        findCycle(requiredOnly = true)?.let { cycle ->
            return listOf(Finding(
                Boundary.DEPENDENCY, Severity.BLOCK, "DEPENDENCY_CYCLE",
                "必需依赖成环：${cycle.joinToString(" → ")}，启用顺序无解",
                "把环中至少一条依赖改成 optional，或解除其中一条依赖"))
        }
        findCycle(requiredOnly = false)?.let { cycle ->
            return listOf(Finding(
                Boundary.DEPENDENCY, Severity.WARN, "DEPENDENCY_CYCLE_OPTIONAL",
                "可选依赖成环：${cycle.joinToString(" → ")}，相关功能将降级",
                "解除环中一条可选依赖可恢复完整功能"))
        }
        return emptyList()
    }

    // ---- 被依赖（反向）----

    /**
     * 反向依赖判定，回答「停用/卸载这个插件会拖坏谁」：已启用的
     * required 依赖者 BLOCK（先停它们或保留本插件），已启用的
     * optional 依赖者 WARN（它们降级），已停用的依赖者只作 PASS
     * 备注（当前不拖坏，但它们重新启用前要先恢复本插件）。
     * 注意方向：被依赖只拦停用/卸载，不拦本插件自己的启用。
     */
    fun checkRemoval(pluginId: String, installed: List<InstalledState>): Report {
        fun finding(severity: Severity, code: String, message: String, remedy: String = "") =
            Finding(Boundary.DEPENDENT, severity, code, message, remedy)
        val dependents = installed.associateBy { it.id }.values
            .filter { it.id != pluginId }
            .mapNotNull { state ->
                val dep = mergeDependencies(state.dependencies)
                    .firstOrNull { it.id == pluginId } ?: return@mapNotNull null
                state to dep
            }
        val findings = mutableListOf<Finding>()
        val requiredEnabled = dependents
            .filter { it.first.enabled && !it.second.optional }
            .map { it.first.id }.sorted()
        val optionalEnabled = dependents
            .filter { it.first.enabled && it.second.optional }
            .map { it.first.id }.sorted()
        val disabled = dependents.filter { !it.first.enabled }
            .map { it.first.id }.sorted()
        if (requiredEnabled.isNotEmpty()) findings += finding(
            Severity.BLOCK, "DEPENDENT_REQUIRED",
            "已启用插件 ${requiredEnabled.joinToString()} 必需依赖 $pluginId，" +
                "停用/卸载会使它们不可用",
            "先停用 ${requiredEnabled.joinToString()}，或保留 $pluginId")
        if (optionalEnabled.isNotEmpty()) findings += finding(
            Severity.WARN, "DEPENDENT_OPTIONAL",
            "已启用插件 ${optionalEnabled.joinToString()} 可选依赖 $pluginId，" +
                "停用/卸载后它们对应功能降级",
            "可继续，但应先告知用户降级范围")
        if (disabled.isNotEmpty()) findings += finding(
            Severity.PASS, "DEPENDENT_DISABLED",
            "另有已停用插件 ${disabled.joinToString()} 依赖 $pluginId，" +
                "当前停用/卸载不影响运行；它们重新启用前需先恢复 $pluginId")
        if (findings.isEmpty()) findings += finding(
            Severity.PASS, "DEPENDENT_NONE", "没有其它插件依赖 $pluginId")
        return Report("停用/卸载 $pluginId", findings)
    }

    /**
     * 安装/启用前的多边界兼容检查：身份 + 宿主 API 区间 + 插件 API
     * + ABI + 正向依赖 + 依赖环，一次查全、逐条给因，不做「查到
     * 第一个问题就停」（用户一次看全所有要处理的事）。
     */
    fun checkCompatibility(
        decl: PluginDecl,
        host: HostEnv,
        installed: List<InstalledState> = emptyList(),
    ): Report {
        val findings = mutableListOf<Finding>()
        if (decl.id.isBlank()) findings += Finding(
            Boundary.IDENTITY, Severity.BLOCK, "IDENTITY_BLANK",
            "插件 id 为空，无法建立依赖与隔离边界",
            "插件作者在清单里声明 id 后重新打包")
        findings += checkHostApi(decl, host)
        findings += checkPluginApi(decl, host)
        findings += checkAbi(decl, host)
        findings += checkDependencies(decl, installed)
        findings += checkDependencyCycle(decl, installed)
        return Report("插件 ${decl.id.ifBlank { "(无 id)" }} 兼容检查", findings)
    }

    // ---- 失败隔离（原因可解释）----

    enum class FailureKind(val label: String) {
        TIMEOUT("调用超时"),
        CRASH("脚本崩溃"),
        INVALID_OUTPUT("返回结果不合法"),
        PERMISSION_DENIED("权限被拒"),
        NETWORK("网络失败"),
        DEPENDENCY_UNAVAILABLE("依赖不可用"),
        UNKNOWN("未知失败"),
    }

    enum class IsolationAction(val label: String) {
        RETRY("可重试"),
        DEGRADE_FEATURE("降级相关功能"),
        DISABLE_PLUGIN("自动停用插件"),
    }

    enum class IsolationScope(val label: String) {
        PLUGIN_ONLY("仅影响本插件"),
        DEPENDENTS_DEGRADED("本插件与依赖它的插件一同降级"),
    }

    /**
     * 一次失败的隔离处置：影响面、动作、是否计入自动停用计数、
     * 人话解释与处理办法一次说清。核心原则：失败只隔离出事的
     * 插件（及真依赖它的插件），宿主与无关插件永远不受牵连；
     * 不是插件自身过错的失败（网络/权限/依赖）不计入停用计数，
     * 避免弱网或配置问题把好插件误停。
     */
    data class IsolationDecision(
        val pluginId: String,
        val kind: FailureKind,
        val scope: IsolationScope,
        val action: IsolationAction,
        val countsTowardAutoDisable: Boolean,
        /** 受影响插件 id（本插件在首位，其余为被降级的依赖者）。 */
        val affectedPluginIds: List<String>,
        val explanation: String,
        val remedy: String,
    ) {
        fun explain(): String =
            "$explanation（处理：$remedy）"
    }

    /** 只有插件自身过错的失败才计入连续失败自动停用计数。 */
    fun countsTowardAutoDisable(kind: FailureKind): Boolean = when (kind) {
        FailureKind.TIMEOUT, FailureKind.CRASH,
        FailureKind.INVALID_OUTPUT, FailureKind.UNKNOWN -> true
        FailureKind.PERMISSION_DENIED, FailureKind.NETWORK,
        FailureKind.DEPENDENCY_UNAVAILABLE -> false
    }

    /**
     * 给一次失败定隔离处置。[consecutiveFailures] 是含本次在内的
     * 连续失败数；计入计数的失败达到 [failureLimit]（缺省同
     * PluginGuardRules 的自动停用阈值）即自动停用；权限/依赖问题
     * 重试无用，直接降级功能并指明根因不在本插件代码。
     */
    fun isolationFor(
        pluginId: String,
        kind: FailureKind,
        consecutiveFailures: Int,
        installed: List<InstalledState> = emptyList(),
        failureLimit: Int = PluginGuardRules.CONSECUTIVE_FAILURE_LIMIT,
    ): IsolationDecision {
        require(pluginId.isNotBlank()) { "pluginId 不能为空" }
        val failures = consecutiveFailures.coerceAtLeast(0)
        val limit = failureLimit.coerceAtLeast(1)
        val counts = countsTowardAutoDisable(kind)
        val (action, cause, remedy) = when (kind) {
            FailureKind.PERMISSION_DENIED -> Triple(
                IsolationAction.DEGRADE_FEATURE,
                "插件试图使用未声明的权限，重试结果相同",
                "在清单 permissions 里声明所需权限后重新安装确认，或停用该功能")
            FailureKind.DEPENDENCY_UNAVAILABLE -> Triple(
                IsolationAction.DEGRADE_FEATURE,
                "根因在它依赖的插件不可用，停用本插件解决不了",
                "先恢复被依赖的插件，本插件功能随之恢复")
            FailureKind.NETWORK ->
                if (failures >= limit) Triple(
                    IsolationAction.DEGRADE_FEATURE,
                    "网络连续失败 $failures 次，先停止重试避免拖住界面",
                    "检查网络后手动重试；网络恢复后功能自动可用")
                else Triple(
                    IsolationAction.RETRY,
                    "网络失败多为暂时问题，不计入自动停用计数",
                    "稍后重试；持续失败再检查网络与目标站点")
            else ->
                if (failures >= limit) Triple(
                    IsolationAction.DISABLE_PLUGIN,
                    "连续失败 $failures 次已达上限 $limit 次，继续启用只会反复出错",
                    "更新或重新安装插件后，在管理页手动重新启用")
                else Triple(
                    IsolationAction.RETRY,
                    "连续失败 $failures/$limit 次，未达自动停用上限",
                    "可重试；再失败 ${limit - failures} 次将自动停用")
        }
        val degradedDependents =
            if (action == IsolationAction.RETRY) emptyList()
            else installed.associateBy { it.id }.values
                .filter { it.enabled && it.id != pluginId }
                .filter { state ->
                    state.dependencies.any { it.id == pluginId }
                }
                .map { it.id }.sorted()
        val scope = if (degradedDependents.isEmpty()) IsolationScope.PLUGIN_ONLY
            else IsolationScope.DEPENDENTS_DEGRADED
        val explanation = "插件 $pluginId 发生${kind.label}：$cause；" +
            "隔离范围：${scope.label}" +
            (if (degradedDependents.isNotEmpty())
                "（${degradedDependents.joinToString()}）" else "") +
            "，宿主与无关插件不受影响；处置：${action.label}"
        return IsolationDecision(
            pluginId = pluginId,
            kind = kind,
            scope = scope,
            action = action,
            countsTowardAutoDisable = counts,
            affectedPluginIds = listOf(pluginId) + degradedDependents,
            explanation = explanation,
            remedy = remedy,
        )
    }

    // ---- 环境自检汇总 ----

    enum class ProbeState { OK, FAILED, UNKNOWN }

    /**
     * 一项环境探针结果（JS/Python 运行时、存储可写、网络、剩余
     * 空间等由调用方真探后喂入）。[required]=true 的探针失败即
     * 阻断；UNKNOWN 表示没探到——不冒充通过，也不冒充失败。
     */
    data class EnvCheck(
        val name: String,
        val state: ProbeState,
        val required: Boolean = true,
        val detail: String = "",
    )

    data class EnvSummary(
        /** 去重后的探针（同名取最差结果，位置按首次出现）。 */
        val checks: List<EnvCheck>,
        val okCount: Int,
        val failedCount: Int,
        val unknownCount: Int,
        /** 必需探针失败项：环境不可用，必须先修。 */
        val blocking: List<EnvCheck>,
        /** 可选探针失败 + 全部未知项：可用但有降级/盲区。 */
        val warnings: List<EnvCheck>,
        val verdict: Severity,
        val headline: String,
    ) {
        val total: Int get() = checks.size

        /** 多行人话自检报告：标题行 + 逐项 [通过]/[阻断]/[警告]/[未知]。 */
        fun render(): String = buildString {
            append(headline)
            checks.forEach { check ->
                append('\n')
                append(when {
                    check.state == ProbeState.OK -> "[通过] "
                    check.state == ProbeState.UNKNOWN -> "[未知] "
                    check.required -> "[阻断] "
                    else -> "[警告] "
                })
                append(check.name)
                if (check.detail.isNotBlank()) append("：").append(check.detail)
            }
        }
    }

    /**
     * 汇总环境自检：同名探针重复上报取最差结果（好消息不能盖掉
     * 坏消息）；必需失败=BLOCK，可选失败或未知=WARN，全部通过
     * 才 PASS；一项都没探（空表）是 WARN「未运行」，绝不报通过。
     */
    fun summarizeEnvironment(checks: List<EnvCheck>): EnvSummary {
        fun rank(state: ProbeState): Int = when (state) {
            ProbeState.OK -> 0
            ProbeState.UNKNOWN -> 1
            ProbeState.FAILED -> 2
        }
        val deduped = LinkedHashMap<String, EnvCheck>()
        checks.forEach { raw ->
            val check = raw.copy(name = raw.name.trim().ifBlank { "未命名检查" })
            val existing = deduped[check.name]
            if (existing == null || rank(check.state) > rank(existing.state)) {
                deduped[check.name] = check
            }
        }
        val list = deduped.values.toList()
        val ok = list.count { it.state == ProbeState.OK }
        val failed = list.count { it.state == ProbeState.FAILED }
        val unknown = list.count { it.state == ProbeState.UNKNOWN }
        val blocking = list.filter { it.required && it.state == ProbeState.FAILED }
        val warnings = list.filter {
            it.state == ProbeState.UNKNOWN ||
                (!it.required && it.state == ProbeState.FAILED)
        }
        val verdict = when {
            list.isEmpty() -> Severity.WARN
            blocking.isNotEmpty() -> Severity.BLOCK
            warnings.isNotEmpty() -> Severity.WARN
            else -> Severity.PASS
        }
        val counts = "共 ${list.size} 项：$ok 通过、$failed 失败、$unknown 未知"
        val headline = when {
            list.isEmpty() -> "环境自检未运行（无探针结果），不能当作环境正常"
            verdict == Severity.BLOCK -> "环境自检未通过：" +
                blocking.joinToString("、") { it.name } + " 不可用（$counts）"
            verdict == Severity.WARN -> "环境自检有警告，环境可用但有降级或盲区（$counts）"
            else -> "环境自检通过（$counts）"
        }
        return EnvSummary(list, ok, failed, unknown, blocking, warnings, verdict, headline)
    }

    /**
     * 由宿主环境快照生成基础探针，可与运行时/存储/网络等真探针
     * 拼在一起喂 [summarizeEnvironment]。设备 ABI 未探到记 UNKNOWN
     * 且非必需：架构无关插件仍可运行，原生插件由 ABI 边界单独拦。
     */
    fun hostEnvironmentChecks(host: HostEnv): List<EnvCheck> = listOf(
        EnvCheck(
            name = "宿主 API",
            state = if (host.hostApiVersion >= 1) ProbeState.OK else ProbeState.FAILED,
            required = true,
            detail = "当前 v${host.hostApiVersion}",
        ),
        EnvCheck(
            name = "插件 API 支持区间",
            state = if (host.supportedPluginApiMin >= 1 &&
                host.supportedPluginApiMax >= host.supportedPluginApiMin)
                ProbeState.OK else ProbeState.FAILED,
            required = true,
            detail = "支持 ${host.supportedPluginApiMin}..${host.supportedPluginApiMax}",
        ),
        EnvCheck(
            name = "设备 ABI",
            state = if (host.deviceAbis.any { it.isNotBlank() })
                ProbeState.OK else ProbeState.UNKNOWN,
            required = false,
            detail = if (host.deviceAbis.any { it.isNotBlank() })
                host.deviceAbis.joinToString()
            else "未探到，架构无关插件仍可运行，原生插件会被 ABI 边界拦截",
        ),
    )
}

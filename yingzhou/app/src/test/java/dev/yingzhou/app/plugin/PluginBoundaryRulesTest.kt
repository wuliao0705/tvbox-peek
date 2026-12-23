package dev.yingzhou.app.plugin

import org.junit.Assert.*
import org.junit.Test

// 优化55：插件多边界兼容检查 + 失败隔离 + 环境自检汇总单测
// （只写不运行，随打包跑全量；本机无 JDK）。
// 覆盖：宿主 API 区间（太新/降级/声明写错）、插件 API（太旧/太新/
// 临近下限）、ABI（universal/命中/不匹配/设备未知）、依赖双向
// （正向缺失停用版本、反向被依赖拦停用、依赖环）、失败隔离原因
// 可解释、环境自检汇总（去重取最差/未知不冒充通过/空表不报通过）。
class PluginBoundaryRulesTest {

    private val host = PluginBoundaryRules.HostEnv(
        hostApiVersion = 2,
        supportedPluginApiMin = 1,
        supportedPluginApiMax = 2,
        deviceAbis = listOf("arm64-v8a", "armeabi-v7a"),
    )

    private fun decl(
        id: String = "com.demo.x",
        hostApiMin: Int = 1,
        hostApiMax: Int = 0,
        pluginApiVersion: Int = 2,
        abis: Set<String> = emptySet(),
        dependencies: List<PluginBoundaryRules.Dependency> = emptyList(),
    ) = PluginBoundaryRules.PluginDecl(
        id, hostApiMin, hostApiMax, pluginApiVersion, abis, dependencies)

    private fun installed(
        id: String,
        versionCode: Int = 10,
        enabled: Boolean = true,
        dependencies: List<PluginBoundaryRules.Dependency> = emptyList(),
    ) = PluginBoundaryRules.InstalledState(id, versionCode, enabled, dependencies)

    private fun dep(id: String, min: Int = 0, optional: Boolean = false) =
        PluginBoundaryRules.Dependency(id, min, optional)

    // ---- 宿主 API 区间 ----

    @Test fun hostApiWithinRangePassesAndEffectiveIsHost() {
        val f = PluginBoundaryRules.checkHostApi(decl(hostApiMin = 2), host)
        assertEquals(PluginBoundaryRules.Severity.PASS, f.severity)
        assertEquals("HOST_API_OK", f.code)
        assertEquals(2, PluginBoundaryRules.effectiveHostApiVersion(decl(), host))
        // max 高于宿主同样通过，协商版本取宿主。
        assertEquals(2, PluginBoundaryRules.effectiveHostApiVersion(
            decl(hostApiMax = 5), host))
    }

    @Test fun hostApiMinAboveHostBlocksWithUpgradeRemedy() {
        val f = PluginBoundaryRules.checkHostApi(decl(hostApiMin = 3), host)
        assertEquals(PluginBoundaryRules.Severity.BLOCK, f.severity)
        assertEquals("HOST_API_TOO_NEW", f.code)
        assertTrue(f.message.contains("v3"))
        assertTrue(f.remedy.contains("升级映舟"))
        assertNull(PluginBoundaryRules.effectiveHostApiVersion(
            decl(hostApiMin = 3), host))
    }

    @Test fun hostApiMaxBelowHostWarnsDegradedNotBlocked() {
        val d = decl(hostApiMin = 1, hostApiMax = 1)
        val f = PluginBoundaryRules.checkHostApi(d, host)
        assertEquals(PluginBoundaryRules.Severity.WARN, f.severity)
        assertEquals("HOST_API_DEGRADED", f.code)
        assertEquals(1, PluginBoundaryRules.effectiveHostApiVersion(d, host))
    }

    @Test fun hostApiInvalidDeclarationBlocksAsManifestProblem() {
        assertEquals("HOST_API_DECL_INVALID",
            PluginBoundaryRules.checkHostApi(decl(hostApiMin = 0), host).code)
        assertEquals("HOST_API_DECL_INVALID",
            PluginBoundaryRules.checkHostApi(
                decl(hostApiMin = 2, hostApiMax = 1), host).code)
        assertEquals("HOST_API_DECL_INVALID",
            PluginBoundaryRules.checkHostApi(decl(hostApiMax = -1), host).code)
        // 宿主快照本身无效与插件声明写错分开报。
        assertEquals("HOST_API_ENV_INVALID",
            PluginBoundaryRules.checkHostApi(
                decl(), host.copy(hostApiVersion = 0)).code)
    }

    // ---- 插件 API ----

    @Test fun pluginApiTooOldAndTooNewBlockWithOppositeRemedies() {
        val strictHost = host.copy(supportedPluginApiMin = 2)
        val old = PluginBoundaryRules.checkPluginApi(
            decl(pluginApiVersion = 1), strictHost)
        assertEquals(PluginBoundaryRules.Severity.BLOCK, old.severity)
        assertEquals("PLUGIN_API_TOO_OLD", old.code)
        assertTrue(old.remedy.contains("更新插件"))

        val new = PluginBoundaryRules.checkPluginApi(
            decl(pluginApiVersion = 3), host)
        assertEquals(PluginBoundaryRules.Severity.BLOCK, new.severity)
        assertEquals("PLUGIN_API_TOO_NEW", new.code)
        assertTrue(new.remedy.contains("升级映舟"))
    }

    @Test fun pluginApiAtLowerBoundWarnsNearEolOnlyWhenRangeWider() {
        val f = PluginBoundaryRules.checkPluginApi(
            decl(pluginApiVersion = 1), host)
        assertEquals(PluginBoundaryRules.Severity.WARN, f.severity)
        assertEquals("PLUGIN_API_NEAR_EOL", f.code)
        // 区间只有一档时在下限即最新，不预警。
        val single = PluginBoundaryRules.checkPluginApi(
            decl(pluginApiVersion = 1),
            host.copy(supportedPluginApiMin = 1, supportedPluginApiMax = 1))
        assertEquals(PluginBoundaryRules.Severity.PASS, single.severity)
        assertEquals("PLUGIN_API_DECL_INVALID",
            PluginBoundaryRules.checkPluginApi(
                decl(pluginApiVersion = 0), host).code)
        assertEquals("PLUGIN_API_ENV_INVALID",
            PluginBoundaryRules.checkPluginApi(
                decl(), host.copy(supportedPluginApiMin = 3)).code)
    }

    // ---- ABI ----

    @Test fun abiUniversalAndEmptyPassEvenWhenDeviceUnknown() {
        val unknownDevice = host.copy(deviceAbis = emptyList())
        assertEquals("ABI_UNIVERSAL", PluginBoundaryRules.checkAbi(
            decl(abis = emptySet()), unknownDevice).code)
        assertEquals(PluginBoundaryRules.Severity.PASS,
            PluginBoundaryRules.checkAbi(
                decl(abis = setOf("universal", "x86_64")), unknownDevice).severity)
    }

    @Test fun abiMatchesByDevicePriorityAndMismatchBlocks() {
        val matched = PluginBoundaryRules.checkAbi(
            decl(abis = setOf("armeabi-v7a", "arm64-v8a")), host)
        assertEquals("ABI_MATCHED", matched.code)
        // 按设备优先序命中 arm64-v8a，不是声明序。
        assertTrue(matched.message.contains("arm64-v8a"))

        val mismatch = PluginBoundaryRules.checkAbi(
            decl(abis = setOf("x86_64")), host)
        assertEquals(PluginBoundaryRules.Severity.BLOCK, mismatch.severity)
        assertEquals("ABI_MISMATCH", mismatch.code)
        assertTrue(mismatch.message.contains("x86_64"))
        assertTrue(mismatch.message.contains("arm64-v8a"))
    }

    @Test fun abiNativePluginBlocksWhenDeviceUnknownOrDeclInvalid() {
        assertEquals("ABI_DEVICE_UNKNOWN", PluginBoundaryRules.checkAbi(
            decl(abis = setOf("arm64-v8a")),
            host.copy(deviceAbis = emptyList())).code)
        // 大小写与空白归一化后仍能命中。
        assertEquals("ABI_MATCHED", PluginBoundaryRules.checkAbi(
            decl(abis = setOf(" ARM64-V8A ")), host).code)
        assertEquals("ABI_DECL_INVALID", PluginBoundaryRules.checkAbi(
            decl(abis = setOf("arm64/v8a")), host).code)
    }

    // ---- 依赖正向 ----

    @Test fun dependencyNoneAndAllSatisfiedPass() {
        assertEquals("DEPENDENCY_NONE",
            PluginBoundaryRules.checkDependencies(decl(), emptyList())
                .single().code)
        val ok = PluginBoundaryRules.checkDependencies(
            decl(dependencies = listOf(dep("com.demo.lib", min = 5))),
            listOf(installed("com.demo.lib", versionCode = 5)))
        assertEquals(PluginBoundaryRules.Severity.PASS, ok.single().severity)
        assertEquals("DEPENDENCY_OK", ok.single().code)
    }

    @Test fun requiredDependencyProblemsBlockOptionalOnlyWarn() {
        val missing = PluginBoundaryRules.checkDependencies(
            decl(dependencies = listOf(
                dep("com.demo.must"), dep("com.demo.maybe", optional = true))),
            emptyList())
        assertEquals(2, missing.size)
        // 按 id 排序输出，顺序稳定。
        assertEquals("DEPENDENCY_MISSING", missing[0].code)
        assertEquals(PluginBoundaryRules.Severity.WARN, missing[0].severity)
        assertTrue(missing[0].message.contains("com.demo.maybe"))
        assertEquals(PluginBoundaryRules.Severity.BLOCK, missing[1].severity)
        assertTrue(missing[1].message.contains("com.demo.must"))

        val disabled = PluginBoundaryRules.checkDependencies(
            decl(dependencies = listOf(dep("com.demo.lib"))),
            listOf(installed("com.demo.lib", enabled = false)))
        assertEquals("DEPENDENCY_DISABLED", disabled.single().code)
        assertEquals(PluginBoundaryRules.Severity.BLOCK,
            disabled.single().severity)
        assertTrue(disabled.single().remedy.contains("启用"))
    }

    @Test fun dependencyVersionTooOldBlocksUnknownVersionWarns() {
        val tooOld = PluginBoundaryRules.checkDependencies(
            decl(dependencies = listOf(dep("com.demo.lib", min = 20))),
            listOf(installed("com.demo.lib", versionCode = 10)))
        assertEquals("DEPENDENCY_TOO_OLD", tooOld.single().code)
        assertEquals(PluginBoundaryRules.Severity.BLOCK,
            tooOld.single().severity)
        assertTrue(tooOld.single().message.contains("20"))

        // 旧包未声明 versionCode：无法核实就明示警告，不假装满足也不硬拦。
        val unknown = PluginBoundaryRules.checkDependencies(
            decl(dependencies = listOf(dep("com.demo.lib", min = 20))),
            listOf(installed("com.demo.lib", versionCode = 0)))
        assertEquals("DEPENDENCY_VERSION_UNKNOWN", unknown.single().code)
        assertEquals(PluginBoundaryRules.Severity.WARN,
            unknown.single().severity)
    }

    @Test fun dependencySelfDuplicateAndBlankBlock() {
        val self = PluginBoundaryRules.checkDependencies(
            decl(dependencies = listOf(dep("com.demo.x"))),
            listOf(installed("com.demo.x")))
        assertEquals("DEPENDENCY_SELF", self.single().code)

        val dup = PluginBoundaryRules.checkDependencies(
            decl(dependencies = listOf(
                dep("com.demo.lib", min = 5),
                dep("com.demo.lib", min = 9, optional = true))),
            listOf(installed("com.demo.lib", versionCode = 7)))
        // 重复声明 BLOCK；合并取最严（required + min 9）后版本也不够。
        assertTrue(dup.any { it.code == "DEPENDENCY_DUPLICATE" })
        assertTrue(dup.any {
            it.code == "DEPENDENCY_TOO_OLD" &&
                it.severity == PluginBoundaryRules.Severity.BLOCK
        })

        val blank = PluginBoundaryRules.checkDependencies(
            decl(dependencies = listOf(dep(""))), emptyList())
        assertEquals("DEPENDENCY_DECL_INVALID", blank.single().code)
    }

    @Test fun dependencyCycleRequiredBlocksOptionalWarns() {
        val cycle = PluginBoundaryRules.checkDependencyCycle(
            decl(dependencies = listOf(dep("com.demo.b"))),
            listOf(
                installed("com.demo.b",
                    dependencies = listOf(dep("com.demo.x"))),
            ))
        assertEquals("DEPENDENCY_CYCLE", cycle.single().code)
        assertEquals(PluginBoundaryRules.Severity.BLOCK,
            cycle.single().severity)
        assertTrue(cycle.single().message.contains("com.demo.b"))

        val optionalCycle = PluginBoundaryRules.checkDependencyCycle(
            decl(dependencies = listOf(dep("com.demo.b", optional = true))),
            listOf(
                installed("com.demo.b",
                    dependencies = listOf(dep("com.demo.x"))),
            ))
        assertEquals("DEPENDENCY_CYCLE_OPTIONAL",
            optionalCycle.single().code)
        assertEquals(PluginBoundaryRules.Severity.WARN,
            optionalCycle.single().severity)

        // 无环（菱形依赖）不报。
        val diamond = PluginBoundaryRules.checkDependencyCycle(
            decl(dependencies = listOf(dep("com.demo.b"), dep("com.demo.c"))),
            listOf(
                installed("com.demo.b",
                    dependencies = listOf(dep("com.demo.d"))),
                installed("com.demo.c",
                    dependencies = listOf(dep("com.demo.d"))),
                installed("com.demo.d"),
            ))
        assertTrue(diamond.isEmpty())
    }

    // ---- 依赖反向（被依赖拦停用/卸载，不拦启用）----

    @Test fun removalBlockedByEnabledRequiredDependents() {
        val report = PluginBoundaryRules.checkRemoval(
            "com.demo.lib",
            listOf(
                installed("com.demo.lib"),
                installed("com.demo.user",
                    dependencies = listOf(dep("com.demo.lib"))),
                installed("com.demo.maybe",
                    dependencies = listOf(dep("com.demo.lib", optional = true))),
                installed("com.demo.off", enabled = false,
                    dependencies = listOf(dep("com.demo.lib"))),
            ))
        assertEquals(PluginBoundaryRules.Severity.BLOCK, report.verdict)
        assertFalse(report.canProceed)
        assertEquals("DEPENDENT_REQUIRED", report.blocking.single().code)
        assertTrue(report.blocking.single().message.contains("com.demo.user"))
        assertTrue(report.warnings.single().message.contains("com.demo.maybe"))
        // 已停用依赖者只备注、不拦。
        assertTrue(report.findings.any {
            it.code == "DEPENDENT_DISABLED" &&
                it.severity == PluginBoundaryRules.Severity.PASS
        })
        assertTrue(report.summary().contains("不可继续"))
    }

    @Test fun removalPassesWhenNoDependentsAndDependentsDoNotBlockEnable() {
        val free = PluginBoundaryRules.checkRemoval(
            "com.demo.lib", listOf(installed("com.demo.lib")))
        assertEquals(PluginBoundaryRules.Severity.PASS, free.verdict)
        assertTrue(free.canProceed)

        // 方向性：别人依赖我，只拦我的停用/卸载，不拦我自己的启用检查。
        val enable = PluginBoundaryRules.checkCompatibility(
            decl(id = "com.demo.lib"), host,
            listOf(installed("com.demo.user",
                dependencies = listOf(dep("com.demo.lib")))))
        assertTrue(enable.canProceed)
        assertEquals(PluginBoundaryRules.Severity.PASS, enable.verdict)
    }

    // ---- 多边界汇总 ----

    @Test fun compatibilityChecksAllBoundariesAtOnce() {
        val report = PluginBoundaryRules.checkCompatibility(
            decl(
                hostApiMin = 3,
                pluginApiVersion = 9,
                abis = setOf("x86_64"),
                dependencies = listOf(dep("com.demo.missing")),
            ),
            host, emptyList())
        // 不查到第一个问题就停：四条边界的 BLOCK 一次全报。
        assertEquals(
            setOf("HOST_API_TOO_NEW", "PLUGIN_API_TOO_NEW",
                "ABI_MISMATCH", "DEPENDENCY_MISSING"),
            report.blocking.map { it.code }.toSet())
        assertFalse(report.canProceed)
        assertFalse(report.degraded)
        assertTrue(report.summary().contains("不可继续"))
        assertTrue(report.explainAll().contains("[阻断·宿主API]"))
    }

    @Test fun compatibilityDegradedWhenOnlyWarnings() {
        val report = PluginBoundaryRules.checkCompatibility(
            decl(
                hostApiMax = 1,
                dependencies = listOf(dep("com.demo.maybe", optional = true)),
            ),
            host, emptyList())
        assertTrue(report.canProceed)
        assertTrue(report.degraded)
        assertEquals(PluginBoundaryRules.Severity.WARN, report.verdict)
        assertTrue(report.summary().contains("可继续，但有降级"))
    }

    @Test fun compatibilityBlankIdBlocksAndEmptyReportNeverPasses() {
        val report = PluginBoundaryRules.checkCompatibility(
            decl(id = ""), host)
        assertTrue(report.blocking.any { it.code == "IDENTITY_BLANK" })
        assertFalse(report.canProceed)

        val empty = PluginBoundaryRules.Report("空检查", emptyList())
        assertEquals(PluginBoundaryRules.Severity.WARN, empty.verdict)
        assertFalse(empty.canProceed)
        assertTrue(empty.summary().contains("尚未检查"))
    }

    // ---- 失败隔离 ----

    @Test fun isolationCountingFailuresDisableAtLimit() {
        val below = PluginBoundaryRules.isolationFor(
            "com.demo.x", PluginBoundaryRules.FailureKind.CRASH, 2)
        assertEquals(PluginBoundaryRules.IsolationAction.RETRY, below.action)
        assertTrue(below.countsTowardAutoDisable)
        assertEquals(listOf("com.demo.x"), below.affectedPluginIds)
        assertTrue(below.explanation.contains("2/3"))

        val atLimit = PluginBoundaryRules.isolationFor(
            "com.demo.x", PluginBoundaryRules.FailureKind.TIMEOUT, 3)
        assertEquals(PluginBoundaryRules.IsolationAction.DISABLE_PLUGIN,
            atLimit.action)
        assertTrue(atLimit.explanation.contains("宿主与无关插件不受影响"))
        assertTrue(atLimit.remedy.contains("手动重新启用"))
    }

    @Test fun isolationNonPluginFaultsNeverCountTowardDisable() {
        assertFalse(PluginBoundaryRules.countsTowardAutoDisable(
            PluginBoundaryRules.FailureKind.NETWORK))
        assertFalse(PluginBoundaryRules.countsTowardAutoDisable(
            PluginBoundaryRules.FailureKind.PERMISSION_DENIED))
        assertFalse(PluginBoundaryRules.countsTowardAutoDisable(
            PluginBoundaryRules.FailureKind.DEPENDENCY_UNAVAILABLE))
        assertTrue(PluginBoundaryRules.countsTowardAutoDisable(
            PluginBoundaryRules.FailureKind.INVALID_OUTPUT))
        assertTrue(PluginBoundaryRules.countsTowardAutoDisable(
            PluginBoundaryRules.FailureKind.UNKNOWN))

        // 网络失败再多次也不停用插件，最多降级停止重试。
        val network = PluginBoundaryRules.isolationFor(
            "com.demo.x", PluginBoundaryRules.FailureKind.NETWORK, 99)
        assertEquals(PluginBoundaryRules.IsolationAction.DEGRADE_FEATURE,
            network.action)
        assertFalse(network.countsTowardAutoDisable)

        val permission = PluginBoundaryRules.isolationFor(
            "com.demo.x", PluginBoundaryRules.FailureKind.PERMISSION_DENIED, 1)
        assertEquals(PluginBoundaryRules.IsolationAction.DEGRADE_FEATURE,
            permission.action)
        assertTrue(permission.explanation.contains("重试结果相同"))
        assertTrue(permission.remedy.contains("permissions"))
    }

    @Test fun isolationScopeCoversEnabledDependentsOnlyWhenDegrading() {
        val installed = listOf(
            installed("com.demo.user",
                dependencies = listOf(dep("com.demo.x"))),
            installed("com.demo.off", enabled = false,
                dependencies = listOf(dep("com.demo.x"))),
            installed("com.demo.other"),
        )
        val disabled = PluginBoundaryRules.isolationFor(
            "com.demo.x", PluginBoundaryRules.FailureKind.CRASH, 3, installed)
        assertEquals(PluginBoundaryRules.IsolationScope.DEPENDENTS_DEGRADED,
            disabled.scope)
        // 受影响=本插件+已启用依赖者；已停用与无关插件不在内。
        assertEquals(listOf("com.demo.x", "com.demo.user"),
            disabled.affectedPluginIds)

        // 可重试的失败不预先把依赖者标降级。
        val retry = PluginBoundaryRules.isolationFor(
            "com.demo.x", PluginBoundaryRules.FailureKind.CRASH, 1, installed)
        assertEquals(PluginBoundaryRules.IsolationScope.PLUGIN_ONLY,
            retry.scope)
        assertEquals(listOf("com.demo.x"), retry.affectedPluginIds)
    }

    // ---- 环境自检汇总 ----

    private fun env(
        name: String,
        state: PluginBoundaryRules.ProbeState,
        required: Boolean = true,
        detail: String = "",
    ) = PluginBoundaryRules.EnvCheck(name, state, required, detail)

    @Test fun environmentAllOkPassesWithCounts() {
        val summary = PluginBoundaryRules.summarizeEnvironment(listOf(
            env("JS 运行时", PluginBoundaryRules.ProbeState.OK),
            env("存储可写", PluginBoundaryRules.ProbeState.OK),
        ))
        assertEquals(PluginBoundaryRules.Severity.PASS, summary.verdict)
        assertEquals(2, summary.total)
        assertEquals(2, summary.okCount)
        assertTrue(summary.headline.contains("环境自检通过"))
        assertTrue(summary.render().contains("[通过] JS 运行时"))
    }

    @Test fun environmentRequiredFailureBlocksOptionalAndUnknownWarn() {
        val blocked = PluginBoundaryRules.summarizeEnvironment(listOf(
            env("JS 运行时", PluginBoundaryRules.ProbeState.FAILED,
                detail = "引擎初始化失败"),
            env("网络", PluginBoundaryRules.ProbeState.FAILED, required = false),
            env("剩余空间", PluginBoundaryRules.ProbeState.UNKNOWN),
        ))
        assertEquals(PluginBoundaryRules.Severity.BLOCK, blocked.verdict)
        assertEquals(listOf("JS 运行时"), blocked.blocking.map { it.name })
        assertEquals(setOf("网络", "剩余空间"),
            blocked.warnings.map { it.name }.toSet())
        assertTrue(blocked.headline.contains("JS 运行时"))
        assertTrue(blocked.render().contains("[阻断] JS 运行时：引擎初始化失败"))
        assertTrue(blocked.render().contains("[未知] 剩余空间"))

        val warned = PluginBoundaryRules.summarizeEnvironment(listOf(
            env("JS 运行时", PluginBoundaryRules.ProbeState.OK),
            env("网络", PluginBoundaryRules.ProbeState.UNKNOWN),
        ))
        assertEquals(PluginBoundaryRules.Severity.WARN, warned.verdict)
        assertTrue(warned.blocking.isEmpty())
    }

    @Test fun environmentEmptyAndDuplicateProbesNeverFakePass() {
        // 一项都没探：WARN 未运行，绝不报通过。
        val empty = PluginBoundaryRules.summarizeEnvironment(emptyList())
        assertEquals(PluginBoundaryRules.Severity.WARN, empty.verdict)
        assertEquals(0, empty.total)
        assertTrue(empty.headline.contains("未运行"))

        // 同名探针重复上报取最差：后报的 OK 不能盖掉先报的 FAILED，
        // 反之 FAILED 也能盖掉先报的 OK。
        val dup = PluginBoundaryRules.summarizeEnvironment(listOf(
            env("存储可写", PluginBoundaryRules.ProbeState.FAILED),
            env("存储可写", PluginBoundaryRules.ProbeState.OK),
            env("网络", PluginBoundaryRules.ProbeState.OK, required = false),
            env("网络", PluginBoundaryRules.ProbeState.UNKNOWN, required = false),
        ))
        assertEquals(2, dup.total)
        assertEquals(PluginBoundaryRules.Severity.BLOCK, dup.verdict)
        assertEquals(PluginBoundaryRules.ProbeState.FAILED,
            dup.checks.first { it.name == "存储可写" }.state)
        assertEquals(PluginBoundaryRules.ProbeState.UNKNOWN,
            dup.checks.first { it.name == "网络" }.state)
    }

    @Test fun hostEnvironmentChecksFeedSummary() {
        val ok = PluginBoundaryRules.summarizeEnvironment(
            PluginBoundaryRules.hostEnvironmentChecks(host))
        assertEquals(PluginBoundaryRules.Severity.PASS, ok.verdict)
        assertEquals(3, ok.total)

        // ABI 未探到只是警告（架构无关插件仍可运行），不阻断环境。
        val noAbi = PluginBoundaryRules.summarizeEnvironment(
            PluginBoundaryRules.hostEnvironmentChecks(
                host.copy(deviceAbis = emptyList())))
        assertEquals(PluginBoundaryRules.Severity.WARN, noAbi.verdict)
        assertTrue(noAbi.blocking.isEmpty())
        assertTrue(noAbi.render().contains("架构无关插件仍可运行"))

        val broken = PluginBoundaryRules.summarizeEnvironment(
            PluginBoundaryRules.hostEnvironmentChecks(
                host.copy(hostApiVersion = 0)))
        assertEquals(PluginBoundaryRules.Severity.BLOCK, broken.verdict)
        assertEquals(listOf("宿主 API"), broken.blocking.map { it.name })
    }
}

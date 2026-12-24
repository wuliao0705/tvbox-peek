package dev.yingzhou.app.plugin.haikuo

import dev.yingzhou.app.plugin.modules.HaikuoEngineDescriptor
import dev.yingzhou.app.plugin.modules.HaikuoHybridRules
import dev.yingzhou.app.plugin.modules.HaikuoInstallDecision
import dev.yingzhou.app.plugin.modules.HaikuoMiniProgramDescriptor

// 作者：无聊
// 接线线路E：海阔引擎运行时接线（混合形态，纯 Kotlin 自研，不并入任何 GPL 代码）。
// 路D 已定规则（HaikuoHybridRules）；本层把规则变成运行时状态机：
// 引擎只装一次且不可见为业务区块（无入口、无会话），每个小程序独立
// 注册/独立入口/独立启停/独立会话，停用与卸载只影响自己；停用引擎
// 级联失效全部小程序会话但保留数据，再启用后入口恢复、旧会话不复活。
// 真实规则执行器与 UI 导航经 HaikuoHostBridge / HaikuoRuleExecutor 注入，
// 本层不直接碰 Android，便于单测全覆盖。

/** 宿主侧副作用桥：运行时只发指令，落盘/导航/提示由宿主实现。 */
interface HaikuoHostBridge {
    fun cancelRequests(miniPluginId: String)
    fun saveAllowedState(miniPluginId: String)
    fun revokeRoutes(miniPluginId: String)
    fun returnHome()
    fun showNotice(message: String)
    /** 卸载小程序时清其独立存储命名空间（只许传该小程序自己的）。 */
    fun purgeStorage(namespace: String)
}

/** 一次打开小程序的会话凭证；代次不符即已失效（停用/更新/卸载后）。 */
data class HaikuoSession(
    val sessionId: Long,
    val miniPluginId: String,
    val engineVersionCode: Int,
    val generation: Long,
    val openedAtMs: Long,
)

/** 首页/底栏可见入口：只有小程序，引擎恒不在此列。 */
data class HaikuoVisibleEntry(
    val miniPluginId: String,
    val zoneId: String,
    val zoneTitle: String,
    val zoneIcon: String,
    val zoneOrder: Int,
    val bottomTabs: List<String>,
)

/** 插件中心管理行：引擎只出现在这里（可启停/更新，不可打开为区块）。 */
data class HaikuoManagementEntry(
    val pluginId: String,
    val title: String,
    val isEngine: Boolean,
    val enabled: Boolean,
    val decision: HaikuoInstallDecision?,
)

sealed interface HaikuoOpenResult {
    data class Opened(val session: HaikuoSession) : HaikuoOpenResult
    /** 引擎未装：引导装引擎，原小程序记为待续开，装完不丢失。 */
    data class GuideInstallEngine(val pendingMiniPluginId: String) : HaikuoOpenResult
    data class Blocked(val decision: HaikuoInstallDecision, val message: String) :
        HaikuoOpenResult
    data class NotFound(val miniPluginId: String) : HaikuoOpenResult
    data class MiniDisabled(val miniPluginId: String, val message: String) :
        HaikuoOpenResult
}

sealed interface HaikuoEngineUninstallResult {
    data object Removed : HaikuoEngineUninstallResult
    /** 还有小程序依赖：明示名单，不静默连带删小程序。 */
    data class BlockedByMinis(val miniPluginIds: List<String>) :
        HaikuoEngineUninstallResult
    data object NotInstalled : HaikuoEngineUninstallResult
}

class HaikuoRuntime(
    private val bridge: HaikuoHostBridge,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private data class MiniState(
        var descriptor: HaikuoMiniProgramDescriptor,
        var enabled: Boolean,
        var generation: Long = 0L,
    )

    private var engineVersionCode: Int? = null
    private var engineEnabled: Boolean = false
    private var engineGeneration: Long = 0L
    private val minis = linkedMapOf<String, MiniState>()
    private val liveSessions = linkedMapOf<Long, HaikuoSession>()
    private var nextSessionId: Long = 1L
    private var pendingOpenMiniId: String? = null

    val isEngineInstalled: Boolean get() = engineVersionCode != null
    val installedMiniIds: List<String> get() = minis.keys.toList()
    val pendingOpen: String? get() = pendingOpenMiniId

    // ---------- 注册（安装链路落盘后调用） ----------

    /** 注册/更新引擎。引擎描述符自检不过（声明 zone 等）直接拒绝。 */
    fun registerEngine(
        versionCode: Int,
        enabled: Boolean,
        descriptor: HaikuoEngineDescriptor = HaikuoHybridRules.engine,
    ): List<String> {
        val errors = HaikuoHybridRules.validateEngine(descriptor).toMutableList()
        if (versionCode < 1) errors += "引擎 versionCode 须为正整数"
        if (errors.isNotEmpty()) return errors
        val isUpdate = engineVersionCode != null && engineVersionCode != versionCode
        engineVersionCode = versionCode
        engineEnabled = enabled
        if (isUpdate) {
            // 运行时已换版：旧会话全部失效，入口按新版本重新协商。
            engineGeneration++
            invalidateAllSessions()
        }
        return emptyList()
    }

    /** 注册一个小程序：独立清单校验 + id/zone 不得与已有小程序或引擎冲突。 */
    fun registerMini(
        descriptor: HaikuoMiniProgramDescriptor,
        enabled: Boolean = true,
    ): List<String> {
        val errors = HaikuoHybridRules.validateMini(descriptor).toMutableList()
        if (descriptor.pluginId in minis)
            errors += "小程序 ${descriptor.pluginId} 已注册，更新走 updateMini"
        if (minis.values.any { it.descriptor.zoneId == descriptor.zoneId })
            errors += "zone ${descriptor.zoneId} 已被其它小程序占用"
        if (errors.isNotEmpty()) return errors
        minis[descriptor.pluginId] = MiniState(descriptor, enabled)
        return emptyList()
    }

    /** 小程序独立更新：只失效自己的会话，其它小程序与引擎不受影响。 */
    fun updateMini(descriptor: HaikuoMiniProgramDescriptor): List<String> {
        val state = minis[descriptor.pluginId]
            ?: return listOf("小程序 ${descriptor.pluginId} 未注册，不能更新")
        val errors = HaikuoHybridRules.validateMini(descriptor).toMutableList()
        if (minis.values.any {
                it.descriptor.pluginId != descriptor.pluginId &&
                    it.descriptor.zoneId == descriptor.zoneId
            }) errors += "zone ${descriptor.zoneId} 已被其它小程序占用"
        if (errors.isNotEmpty()) return errors
        state.descriptor = descriptor
        state.generation++
        invalidateSessionsOf(descriptor.pluginId)
        return emptyList()
    }

    fun descriptorOf(miniPluginId: String): HaikuoMiniProgramDescriptor? =
        minis[miniPluginId]?.descriptor

    fun decisionOf(miniPluginId: String): HaikuoInstallDecision? =
        minis[miniPluginId]?.let {
            HaikuoHybridRules.negotiate(it.descriptor, engineVersionCode, engineEnabled)
        }

    // ---------- 入口可见性：引擎不可见，小程序独立 ----------

    /** 业务入口（底栏/首页）：仅协商 READY 且启用的小程序，按 order→标题稳定排序。 */
    fun visibleEntries(): List<HaikuoVisibleEntry> = minis.values
        .filter {
            HaikuoHybridRules.miniEntryVisible(
                it.descriptor, miniInstalled = true, miniEnabled = it.enabled,
                engineVersionCode = engineVersionCode, engineEnabled = engineEnabled)
        }
        .map {
            HaikuoVisibleEntry(
                miniPluginId = it.descriptor.pluginId,
                zoneId = it.descriptor.zoneId,
                zoneTitle = it.descriptor.zoneTitle,
                zoneIcon = it.descriptor.zoneIcon,
                zoneOrder = it.descriptor.zoneOrder,
                bottomTabs = it.descriptor.fullBottomTabs)
        }
        .sortedWith(compareBy({ it.zoneOrder }, { it.zoneTitle }, { it.miniPluginId }))

    /** 插件中心管理列表：引擎在此可见（仅管理），小程序各一行带协商结果。 */
    fun managementEntries(): List<HaikuoManagementEntry> {
        val rows = mutableListOf<HaikuoManagementEntry>()
        if (isEngineInstalled) rows += HaikuoManagementEntry(
            pluginId = HaikuoEngineDescriptor.ENGINE_PLUGIN_ID,
            title = "海阔引擎", isEngine = true, enabled = engineEnabled,
            decision = null)
        rows += minis.values.map {
            HaikuoManagementEntry(
                pluginId = it.descriptor.pluginId, title = it.descriptor.title,
                isEngine = false, enabled = it.enabled,
                decision = decisionOf(it.descriptor.pluginId))
        }
        return rows
    }

    // ---------- 打开 / 会话 ----------

    fun openMini(miniPluginId: String): HaikuoOpenResult {
        // 引擎没有业务入口，任何路径都不许把引擎当小程序打开。
        if (miniPluginId == HaikuoEngineDescriptor.ENGINE_PLUGIN_ID)
            return HaikuoOpenResult.Blocked(
                HaikuoInstallDecision.ENGINE_DISABLED,
                "海阔引擎只承载运行时，不可见为业务区块，不能打开")
        val state = minis[miniPluginId] ?: return HaikuoOpenResult.NotFound(miniPluginId)
        if (!state.enabled) return HaikuoOpenResult.MiniDisabled(
            miniPluginId, HaikuoHybridRules.disableNotice(state.descriptor.title))
        return when (val decision = decisionOf(miniPluginId)!!) {
            HaikuoInstallDecision.READY -> {
                pendingOpenMiniId = null
                val session = HaikuoSession(
                    sessionId = nextSessionId++,
                    miniPluginId = miniPluginId,
                    engineVersionCode = engineVersionCode!!,
                    generation = state.generation * GEN_STRIDE + engineGeneration,
                    openedAtMs = clockMs())
                liveSessions[session.sessionId] = session
                HaikuoOpenResult.Opened(session)
            }
            HaikuoInstallDecision.GUIDE_INSTALL_ENGINE_FIRST -> {
                pendingOpenMiniId = miniPluginId
                HaikuoOpenResult.GuideInstallEngine(miniPluginId)
            }
            HaikuoInstallDecision.UPGRADE_ENGINE_FIRST -> HaikuoOpenResult.Blocked(
                decision, "海阔引擎版本太旧，先升级引擎再打开「${state.descriptor.title}」")
            HaikuoInstallDecision.MINI_NEEDS_UPDATE_FOR_ENGINE ->
                HaikuoOpenResult.Blocked(
                    decision,
                    "「${state.descriptor.title}」尚未适配当前引擎版本，先更新小程序")
            HaikuoInstallDecision.ENGINE_DISABLED -> HaikuoOpenResult.Blocked(
                decision, "海阔引擎已停用，启用引擎后「${state.descriptor.title}」入口恢复")
        }
    }

    /** 引擎装好后续开待续小程序；无待续或仍不可开时返回原裁决，不假装成功。 */
    fun resumePendingOpen(): HaikuoOpenResult? {
        val pending = pendingOpenMiniId ?: return null
        val result = openMini(pending)
        if (result !is HaikuoOpenResult.GuideInstallEngine) pendingOpenMiniId = null
        return result
    }

    fun isSessionLive(session: HaikuoSession): Boolean {
        val live = liveSessions[session.sessionId] ?: return false
        if (live != session) return false
        val state = minis[session.miniPluginId] ?: return false
        return state.enabled && engineEnabled &&
            session.generation == state.generation * GEN_STRIDE + engineGeneration &&
            decisionOf(session.miniPluginId) == HaikuoInstallDecision.READY
    }

    fun closeSession(session: HaikuoSession) {
        liveSessions.remove(session.sessionId)
    }

    fun liveSessionCount(miniPluginId: String? = null): Int =
        liveSessions.values.count { miniPluginId == null || it.miniPluginId == miniPluginId }

    // ---------- 启停 / 卸载：双隔离的生命周期面 ----------

    /** 停用单个小程序：按路D 六步顺序执行，只失效它自己。 */
    fun disableMini(miniPluginId: String): Boolean {
        val state = minis[miniPluginId] ?: return false
        if (!state.enabled && liveSessionCount(miniPluginId) == 0) return true
        runDisableSteps(state)
        state.enabled = false
        return true
    }

    fun enableMini(miniPluginId: String): Boolean {
        val state = minis[miniPluginId] ?: return false
        state.enabled = true
        return true
    }

    /**
     * 停用引擎：级联失效全部小程序会话与入口（数据保留、清单保留）。
     * 返回受影响小程序 id；再启用后入口按协商恢复，旧会话不复活。
     */
    fun disableEngine(): List<String> {
        if (!isEngineInstalled) return emptyList()
        val affected = HaikuoHybridRules.disableEngineCascade(
            minis.values.map { it.descriptor })
        engineEnabled = false
        engineGeneration++
        for (state in minis.values) runDisableSteps(state, notice = false)
        invalidateAllSessions()
        bridge.returnHome()
        bridge.showNotice("海阔引擎已停用，全部海阔小程序入口已隐藏，数据保留。")
        return affected
    }

    fun enableEngine(): Boolean {
        if (!isEngineInstalled) return false
        engineEnabled = true
        return true
    }

    /** 卸载单个小程序：失效会话、撤销路由、只清自己的存储命名空间。 */
    fun uninstallMini(miniPluginId: String): Boolean {
        val state = minis.remove(miniPluginId) ?: return false
        state.generation++
        invalidateSessionsOf(miniPluginId)
        bridge.cancelRequests(miniPluginId)
        bridge.revokeRoutes(miniPluginId)
        bridge.purgeStorage(HaikuoHybridRules.storageNamespace(miniPluginId))
        if (pendingOpenMiniId == miniPluginId) pendingOpenMiniId = null
        return true
    }

    /** 卸载引擎：还有小程序依赖时明示阻止；无依赖才真卸。 */
    fun uninstallEngine(): HaikuoEngineUninstallResult {
        if (!isEngineInstalled) return HaikuoEngineUninstallResult.NotInstalled
        val blockers = HaikuoHybridRules.engineUninstallBlockedBy(
            minis.values.map { it.descriptor })
        if (blockers.isNotEmpty())
            return HaikuoEngineUninstallResult.BlockedByMinis(blockers)
        engineVersionCode = null
        engineEnabled = false
        engineGeneration++
        invalidateAllSessions()
        return HaikuoEngineUninstallResult.Removed
    }

    // ---------- 内部 ----------

    private fun runDisableSteps(state: MiniState, notice: Boolean = true) {
        val id = state.descriptor.pluginId
        for (step in HaikuoHybridRules.disableMiniPlan()) {
            when (step) {
                HaikuoHybridRules.HaikuoDisableStep.INVALIDATE_SESSION -> {
                    state.generation++
                    invalidateSessionsOf(id)
                }
                HaikuoHybridRules.HaikuoDisableStep.CANCEL_REQUESTS -> bridge.cancelRequests(id)
                HaikuoHybridRules.HaikuoDisableStep.SAVE_ALLOWED_STATE -> bridge.saveAllowedState(id)
                HaikuoHybridRules.HaikuoDisableStep.REVOKE_ROUTES -> bridge.revokeRoutes(id)
                HaikuoHybridRules.HaikuoDisableStep.RETURN_HOME -> if (notice) bridge.returnHome()
                HaikuoHybridRules.HaikuoDisableStep.SHOW_NOTICE ->
                    if (notice) bridge.showNotice(
                        HaikuoHybridRules.disableNotice(state.descriptor.title))
            }
        }
    }

    private fun invalidateSessionsOf(miniPluginId: String) {
        liveSessions.values.removeAll { it.miniPluginId == miniPluginId }
    }

    private fun invalidateAllSessions() {
        liveSessions.clear()
    }

    private companion object {
        /** 小程序代次与引擎代次合成会话代次的步长（防两边代次撞车）。 */
        const val GEN_STRIDE = 1_000_000L
    }
}

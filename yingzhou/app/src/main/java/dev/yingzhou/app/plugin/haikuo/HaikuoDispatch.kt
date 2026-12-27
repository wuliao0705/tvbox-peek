package dev.yingzhou.app.plugin.haikuo

import dev.yingzhou.app.plugin.InstalledPlugin
import dev.yingzhou.app.plugin.PluginSlotEntry
import dev.yingzhou.app.plugin.modules.HaikuoEngineDescriptor
import dev.yingzhou.app.plugin.modules.HaikuoMiniProgramDescriptor

// 作者：无聊
// 接线线路E：海阔调度与宿主适配。
// 调度：先过双隔离闸门、后调规则执行器、结果映射到宿主原生面；
// 闸门拒绝时执行器绝不被调用。规则执行器由宿主注入（自研解释器/
// 现有 JS 沙箱适配），本层不引入任何第三方海阔实现代码。
// 适配：从已安装插件清单识别引擎/小程序并喂给运行时；引擎条目从
// 任何插槽结果中剔除（纵深防御：就算引擎清单误声明 zone/slot，
// 业务入口也看不到它）。

/** 规则执行器：输入小程序描述符+能力+参数 JSON，输出结果 JSON 字符串。 */
fun interface HaikuoRuleExecutor {
    fun execute(
        mini: HaikuoMiniProgramDescriptor,
        capability: String,
        argsJson: String,
    ): String
}

sealed interface HaikuoDispatchResult {
    data class Success(
        /** 宿主原生面（原生列表/详情/搜索插槽/播放器/收藏体系）。 */
        val hostSurface: String,
        val outputJson: String,
    ) : HaikuoDispatchResult

    data class Denied(val reason: HaikuoDenyReason, val message: String) :
        HaikuoDispatchResult

    /** 执行器失败明示，不吞成空白页。 */
    data class ExecutorFailed(val message: String) : HaikuoDispatchResult
}

class HaikuoDispatcher(
    private val runtime: HaikuoRuntime,
    private val gate: HaikuoSandboxGate,
    private val executor: HaikuoRuleExecutor,
    private val maxOutputBytes: Int = HaikuoSandboxGate.DEFAULT_MAX_PAYLOAD_BYTES,
) {
    fun dispatch(
        session: HaikuoSession,
        capability: String,
        argsJson: String = "{}",
        domain: String? = null,
        storageNamespace: String? = null,
    ): HaikuoDispatchResult {
        val gateResult = gate.authorize(HaikuoCallRequest(
            session = session, capability = capability, domain = domain,
            storageNamespace = storageNamespace,
            payloadBytes = argsJson.toByteArray(Charsets.UTF_8).size))
        if (gateResult is HaikuoGateResult.Denied)
            return HaikuoDispatchResult.Denied(gateResult.reason, gateResult.message)
        val allowed = gateResult as HaikuoGateResult.Allowed
        val descriptor = runtime.descriptorOf(session.miniPluginId)
            ?: return HaikuoDispatchResult.Denied(
                HaikuoDenyReason.UNKNOWN_MINI, "小程序 ${session.miniPluginId} 未注册")
        // 执行前再扫一遍规则入口声明的禁用面由导入层负责；此处只管执行与输出。
        val output = runCatching {
            executor.execute(descriptor, capability, argsJson)
        }.getOrElse {
            return HaikuoDispatchResult.ExecutorFailed(
                "「${descriptor.title}」${capability}执行失败：${it.message ?: "未知错误"}")
        }
        if (output.toByteArray(Charsets.UTF_8).size > maxOutputBytes)
            return HaikuoDispatchResult.ExecutorFailed(
                "「${descriptor.title}」${capability}结果过大，已丢弃")
        // 执行期间若被停用/更新，会话已失效，结果不得再上屏。
        if (!runtime.isSessionLive(session))
            return HaikuoDispatchResult.Denied(
                HaikuoDenyReason.SESSION_DEAD,
                "「${descriptor.title}」会话已失效，结果已丢弃")
        return HaikuoDispatchResult.Success(allowed.mapping.hostSurface, output)
    }
}

object HaikuoHostAdapter {

    /** 已安装清单是否为海阔引擎（id + haikuo_runtime 能力双认）。 */
    fun isEngine(plugin: InstalledPlugin): Boolean =
        plugin.manifest.id == HaikuoEngineDescriptor.ENGINE_PLUGIN_ID &&
            "haikuo_runtime" in plugin.manifest.capabilities

    /**
     * 已安装清单是否为海阔小程序：兼容转换产物形态
     * （entry=rule.json + zone 以 hk- 开头）或描述含引擎承载标记。
     * 引擎本身恒不算小程序。
     */
    fun isMini(plugin: InstalledPlugin): Boolean {
        if (plugin.manifest.id == HaikuoEngineDescriptor.ENGINE_PLUGIN_ID) return false
        val zone = plugin.manifest.zone ?: return false
        return plugin.manifest.entry == "rule.json" && zone.id.startsWith("hk-")
    }

    /**
     * 把已安装插件喂给运行时：引擎注册版本/启停，小程序逐个独立注册。
     * engineVersionMin 由 v2 清单解析层提供（旧轨转换产物默认 1）。
     * 返回注册错误列表（空=全部成功）；单个小程序失败不连累其它。
     */
    fun syncFromInstalled(
        runtime: HaikuoRuntime,
        plugins: List<InstalledPlugin>,
        engineVersionMinOf: (InstalledPlugin) -> Int = { 1 },
        engineVersionMaxOf: (InstalledPlugin) -> Int = { 0 },
    ): List<String> {
        val errors = mutableListOf<String>()
        plugins.firstOrNull { isEngine(it) }?.let { engine ->
            errors += runtime.registerEngine(
                versionCode = engine.manifest.versionCode.coerceAtLeast(1),
                enabled = engine.enabled)
        }
        // 同步语义是全量清单：已卸载的小程序从运行时摘掉，不留幽灵入口/会话
        val currentMiniIds = plugins.filter { isMini(it) }
            .map { it.manifest.id }.toSet()
        for (staleId in runtime.installedMiniIds.filter { it !in currentMiniIds })
            runtime.uninstallMini(staleId)
        for (plugin in plugins.filter { isMini(it) }) {
            val m = plugin.manifest
            val zone = m.zone!!
            val descriptor = HaikuoMiniProgramDescriptor(
                pluginId = m.id,
                title = m.name,
                mediaKinds = listOf("video"),
                zoneId = zone.id,
                zoneTitle = zone.title,
                zoneIcon = zone.icon,
                zoneOrder = zone.order,
                engineVersionMin = engineVersionMinOf(plugin).coerceAtLeast(1),
                engineVersionMax = engineVersionMaxOf(plugin),
                permissions = m.permissions,
                networkDomains = m.networkDomains,
                ruleEntry = m.entry)
            val existing = runtime.descriptorOf(m.id)
            when {
                existing == null ->
                    errors += runtime.registerMini(descriptor, plugin.enabled)
                existing != descriptor -> {
                    // 清单变了才更新（失效其会话）；没变重复同步不惊动会话。
                    errors += runtime.updateMini(descriptor)
                    if (plugin.enabled) runtime.enableMini(m.id)
                    else runtime.disableMini(m.id)
                }
                plugin.enabled -> runtime.enableMini(m.id)
                else -> runtime.disableMini(m.id)
            }
        }
        return errors
    }

    /**
     * 纵深防御：从插槽解析结果剔除引擎条目。
     * 引擎不可见为业务区块——哪怕清单误声明 zone/bottom_bar，
     * 底栏/首页/搜索等任何插槽都不得出现引擎入口。
     */
    fun stripEngineFromSlots(
        slots: Map<String, List<PluginSlotEntry>>,
    ): Map<String, List<PluginSlotEntry>> = slots.mapValues { (_, entries) ->
        entries.filter { it.pluginId != HaikuoEngineDescriptor.ENGINE_PLUGIN_ID }
    }
}

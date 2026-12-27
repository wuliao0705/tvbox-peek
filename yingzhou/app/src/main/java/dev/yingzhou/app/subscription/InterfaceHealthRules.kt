package dev.yingzhou.app.subscription

/**
 * 配置管理（2026-12-24 预览核对补齐）纯逻辑：
 * 纯影视接口只两种添加（链接/文件）、右上「+」直达、连通性毫秒、
 * 失败回退（候选也连不上就不切换、留在当前接口）、··· 菜单五项。
 */
object InterfaceHealthRules {
    /** 添加方式：纯影视接口只有链接与文件，不混 py/js/单站源入口。 */
    enum class AddKind(val title: String, val detail: String) {
        LINK("链接添加", "粘贴影视接口链接"),
        FILE("文件添加", "选本地配置文件"),
    }

    /** ··· 菜单动作（顺序即预览顺序）；本地文件无链接，复制/分享不摆。 */
    enum class MenuAction(val title: String) {
        UPDATE("更新"), EDIT("编辑"), COPY_LINK("复制链接"),
        COPY_SHARE("复制分享口令"), DELETE("删除"),
    }

    fun menuActions(importedFromFile: Boolean): List<MenuAction> =
        if (importedFromFile) listOf(MenuAction.UPDATE, MenuAction.EDIT, MenuAction.DELETE)
        else MenuAction.entries

    /** 一次连通性探测结果：ms<0 表示连不上。 */
    data class Probe(val configId: String, val ms: Long, val httpCode: Int = 0) {
        val reachable: Boolean get() = ms >= 0 && httpCode in 200..399
    }

    /** 连通性文案：可用报毫秒，连不上明说，未测不编数字。 */
    fun probeLabel(probe: Probe?): String = when {
        probe == null -> "未测连通性"
        probe.reachable -> "● ${probe.ms}ms 可用"
        probe.httpCode > 0 -> "连不上（HTTP ${probe.httpCode}）"
        else -> "连不上"
    }

    /**
     * 回退决策：回退开关关/当前可达 → 不切换（null）；
     * 当前连不上时挑第一个实测可达的候选；候选都连不上/未测 →
     * 不切换、留在当前接口（预览口径），绝不盲切到未知接口。
     */
    /** B 紧凑列表接口行一行元信息：站点计数+直播源+实测延迟，未测不编。 */
    fun rowMeta(runnable: Int, total: Int, live: Int, probe: Probe?): String =
        buildString {
            append("可运行 $runnable · 共 $total 个站点")
            if (live > 0) append(" · 直播源 $live")
            if (probe != null) append(" · " + probeLabel(probe))
        }

    /** 回退开关一行说明：开=切到可达接口，关=留在当前，说清不截断。 */
    fun fallbackHint(enabled: Boolean): String =
        if (enabled) "当前连不上时切到可达接口" else "已关闭，留在当前接口"

    fun fallbackTarget(currentId: String, fallbackEnabled: Boolean,
        probes: Map<String, Probe>, candidateIdsInOrder: List<String>): String? {
        if (!fallbackEnabled) return null
        val current = probes[currentId] ?: return null // 未测不判死
        if (current.reachable) return null
        return candidateIdsInOrder.firstOrNull {
            it != currentId && probes[it]?.reachable == true
        }
    }
}

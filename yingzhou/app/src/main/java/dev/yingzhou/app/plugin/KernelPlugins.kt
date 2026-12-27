package dev.yingzhou.app.plugin

// 作者：无聊
// 优化40 全 App 插件化：播放器内核注册为内核插件形态。Exo/IJK/MPV
// 与区块/接口包/主题进同一统一注册表（UnifiedRegistry），插件中心
// 同表启停与选择；选择与自动回退链都走本注册表规则，不再各处写死。
//
// 如实区分形态（不冒充真拆包）：
// - 三内核当前都是随包原生件：Exo=Media3 AAR（宿主核心，MediaSession/
//   后台播放/回退兜底都压在它身上，不可停用，防无核可播）；
//   IJK=ijkplayer-java + arm64 .so；MPV=libmpv AAR（含 .so）。
// - 停用 IJK/MPV 只摘选择/回退资格，不删 .so、不减包体积；
//   真拆包须按需模块下载（ModuleCatalog 地基：索引+sha256+验签+
//   per-arch 变体），下载 dex/.so 裸跑不做（无沙箱、Play 政策与
//   安全审计均不允许），路线见全App插件化报告。
// - 本文件纯逻辑：启停集归一、首选解析、回退链、选择校验，
//   落盘在 KernelOptionsStore，实例创建在 KernelRegistry。

/** 内核插件声明：与 ZoneModuleDecl 同语言（id/形态/可否停用/版本口径）。 */
data class KernelPluginDecl(
    /** 内核 id：exo/ijk/mpv（与 KernelRegistry.normalize 同口径）。 */
    val kernelId: String,
    /** 统一注册表 id。 */
    val pluginId: String,
    val title: String,
    val detail: String,
    /** 随包原生件构成（拆包路线依据，如实写清 .so 来源）。 */
    val bundledNative: String,
    /** 宿主核心不可停用（Exo 兜底）；其余可停用摘资格。 */
    val hostCore: Boolean,
    /** 回退链基准序（越小越先试；同当前核的偏好序见 fallbackChain）。 */
    val order: Int,
)

object KernelPlugins {
    /** 选择档「自动」：不是内核 id，按片源选核（KernelSelectionRules）。 */
    const val AUTO = "auto"
    const val EXO = "exo"
    const val IJK = "ijk"
    const val MPV = "mpv"

    val DECLARATIONS: List<KernelPluginDecl> = listOf(
        KernelPluginDecl(
            kernelId = EXO, pluginId = "builtin:kernel:exo",
            title = "Exo / Media3",
            detail = "系统硬件/软件解码 · HLS/DASH/字幕 · 起播最快 · 回退兜底",
            bundledNative = "Media3 AAR 随包（宿主核心）",
            hostCore = true, order = 0,
        ),
        KernelPluginDecl(
            kernelId = IJK, pluginId = "builtin:kernel:ijk",
            title = "IJKPlayer",
            detail = "FFmpeg 软解 + MediaCodec · 直播/老格式/杜比音轨兼容",
            bundledNative = "ijkplayer-java + arm64 .so 随包",
            hostCore = false, order = 1,
        ),
        KernelPluginDecl(
            kernelId = MPV, pluginId = "builtin:kernel:mpv",
            title = "MPV",
            detail = "libmpv + FFmpeg · MKV/ASS/多音轨/HDR · 需 Android 8.0+",
            bundledNative = "libmpv AAR（含 .so）随包",
            hostCore = false, order = 2,
        ),
    )

    fun decl(kernelId: String?): KernelPluginDecl =
        DECLARATIONS.firstOrNull { it.kernelId == normalize(kernelId) }
            ?: DECLARATIONS.first()

    /** 选择档归一：自动/Media3/MPV/IJK 四档，未知回自动。 */
    fun normalizeSelection(id: String?): String =
        dev.yingzhou.app.player.kernel.KernelSelectionRules.normalizeSelection(id)

    fun isAuto(id: String?): Boolean = normalizeSelection(id) == AUTO

    /** 内核 id 归一：未知/空一律归 Exo（与 KernelRegistry.normalize 同口径）。 */
    fun normalize(id: String?): String = when (id?.trim()?.lowercase()) {
        IJK -> IJK
        MPV -> MPV
        else -> EXO
    }

    /** 停用集归一：只认 ijk/mpv，Exo 混进来也不生效（防无核可播）。 */
    fun normalizeDisabled(disabled: Set<String>): Set<String> =
        disabled.map { normalize(it) }.filter { it != EXO }.toSet()

    fun isEnabled(kernelId: String, disabled: Set<String>): Boolean =
        isAuto(kernelId) || normalize(kernelId) == EXO ||
            normalize(kernelId) !in normalizeDisabled(disabled)

    /** 启停切换：Exo 停用请求被拒（原集不变）；其余增删停用集。 */
    fun toggle(disabled: Set<String>, kernelId: String, enabled: Boolean): Set<String> {
        val id = normalize(kernelId)
        if (id == EXO) return normalizeDisabled(disabled)
        return if (enabled) normalizeDisabled(disabled) - id
        else normalizeDisabled(disabled) + id
    }

    /**
     * 首选解析：首选启用且本机可用就用首选；否则按基准序
     * （Exo→IJK→MPV）挑第一个启用且可用的；全不可用也回 Exo
     * （宿主核心最后防线，创建失败由播放服务明示回退，不静默无核）。
     */
    fun resolvePreferred(
        preferred: String?,
        disabled: Set<String>,
        available: Set<String>,
    ): String {
        // 自动档：起播先 Media3，具体片源由播放服务按特征选核，
        // 失败走既有回退链；Media3 不可用时落基准序下一个。
        if (isAuto(preferred)) {
            if (EXO in available) return EXO
        } else {
            val pref = normalize(preferred)
            if (isEnabled(pref, disabled) && pref in available) return pref
        }
        return DECLARATIONS.sortedBy { it.order }
            .firstOrNull { isEnabled(it.kernelId, disabled) && it.kernelId in available }
            ?.kernelId ?: EXO
    }

    /**
     * 自动回退链（优化23 口径走注册表）：Exo 失败先 IJK 再 MPV；
     * IJK/MPV 失败先回 Exo 再另一个。停用/不可用/已试过一律跳过，
     * 返回有序候选（调用方取首个；链有界靠 tried 集合）。
     */
    fun fallbackChain(
        currentId: String,
        disabled: Set<String>,
        available: Set<String>,
        tried: Set<String> = emptySet(),
    ): List<String> {
        val current = normalize(currentId)
        val preference = when (current) {
            EXO -> listOf(IJK, MPV)
            IJK -> listOf(EXO, MPV)
            else -> listOf(EXO, IJK)
        }
        return preference.filter {
            it != current && it !in tried &&
                isEnabled(it, disabled) && it in available
        }
    }

    /** 手动选择校验：停用/不可用明示原因，不摆选了没反应的假入口。 */
    fun selectionError(
        kernelId: String,
        disabled: Set<String>,
        available: Set<String>,
    ): String? {
        if (isAuto(kernelId)) return null
        val id = normalize(kernelId)
        if (!isEnabled(id, disabled))
            return "${decl(id).title} 内核插件已停用，先在插件中心启用再选"
        if (id !in available)
            return "${decl(id).title} 内核本机不可用（native 库无法加载或系统版本不够）"
        return null
    }

    fun displayName(kernelId: String): String = when (normalize(kernelId)) {
        IJK -> "IJK"
        MPV -> "MPV"
        else -> "Exo"
    }

    /** 停用说明（中心明示：摘资格不减包，Exo 为何不可停）。 */
    fun disableNote(kernelId: String): String =
        if (decl(kernelId).hostCore)
            "宿主核心：媒体会话与回退兜底压在 Exo 上，不可停用"
        else
            "停用后不再被选择/自动回退选中；.so 仍随包，不减包体积，再启用即恢复"
}

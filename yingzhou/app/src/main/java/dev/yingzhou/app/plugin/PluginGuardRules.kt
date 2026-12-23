package dev.yingzhou.app.plugin

// 作者：无聊
// 优化28 插件守卫纯规则：资源上限、连续失败自动停用、签名信任分级。
// JS 与 Python 共用同一组上限（契约对等）；运行时接线见 PluginRuntime.callAny。

object PluginGuardRules {
    /** 单次调用返回 JSON 上限（字节，JS/Python 同口径）。 */
    const val MAX_OUTPUT_BYTES = 2 * 1024 * 1024
    /** 单插件同时在跑的调用上限，超限直接拒绝不排队（防搜索/首页被拖住）。 */
    const val MAX_CONCURRENT_PER_PLUGIN = 2
    /** JS 解释器栈深上限（Rhino maximumInterpreterStackDepth 现值）。 */
    const val MAX_JS_STACK_DEPTH = 1000
    /** 连续失败达到此数自动停用；成功一次清零。弱网误伤靠用户在管理页手动重新启用。 */
    const val CONSECUTIVE_FAILURE_LIMIT = 3
    /** 插件私有 KV 上限，与 PluginStore.saveKv 同口径。 */
    const val MAX_KV_KEYS = 64

    fun outputWithinLimit(text: String): Boolean =
        text.toByteArray(Charsets.UTF_8).size <= MAX_OUTPUT_BYTES

    /** 记录一次失败后的连续失败数；达到上限返回 true 表示应自动停用。 */
    fun shouldAutoDisable(consecutiveFailures: Int): Boolean =
        consecutiveFailures >= CONSECUTIVE_FAILURE_LIMIT

    enum class TrustTier { UNSIGNED_LOCAL, SIGNED_UNVERIFIED, OFFICIAL_VERIFIED }

    /**
     * 信任分级（规格条文，验签未启用前最高只能到 SIGNED_UNVERIFIED）：
     * 无签名=本地未签名试验包；有签名但未验签=来源未验证，禁止自动更新；
     * 官方仓库验签通过才算 OFFICIAL_VERIFIED（当前无验签实现，恒不返回此档）。
     */
    fun trustTier(manifest: YzPluginManifest, signatureVerified: Boolean = false): TrustTier = when {
        manifest.signature.isBlank() -> TrustTier.UNSIGNED_LOCAL
        signatureVerified -> TrustTier.OFFICIAL_VERIFIED
        else -> TrustTier.SIGNED_UNVERIFIED
    }

    fun trustLabel(tier: TrustTier): String = when (tier) {
        TrustTier.UNSIGNED_LOCAL -> "未签名本地包"
        TrustTier.SIGNED_UNVERIFIED -> "已签名·来源未验证"
        TrustTier.OFFICIAL_VERIFIED -> "官方仓库已验签"
    }

    /** 单次调用墙钟上限（JS 指令预算 / Python settrace 截止 / 协程 withTimeout 同口径）。 */
    const val TIMEOUT_MS = 15_000L

    // ---- Python 插件权限对等（优化28 登记缺失）----
    // JS 沙箱已有：未声明 network/storage 拒、域名白名单、ClassShutter 全拒。
    // Python 此前全无：http_get 不查权限/域名、storage 直写回、exec 可 import
    // 任意模块、无墙钟。现三层对等：Kotlin 传权限与域名进桥、bridge.py 执行
    // 强制、返回 kv 在 Kotlin 再按 storage 权限过滤（桥被绕过也不落盘）。

    /** Python 插件禁止 import 的模块（与 bridge.py 同表，改一处改两处）。 */
    val BLOCKED_PY_MODULES = setOf(
        "os", "sys", "subprocess", "socket", "ctypes", "importlib",
        "pathlib", "shutil", "threading", "multiprocessing", "pty",
        "webbrowser", "urllib", "http", "ftplib", "telnetlib", "smtplib",
    )

    fun canUseNetwork(permissions: Set<String>): Boolean = "network" in permissions
    fun canUseStorage(permissions: Set<String>): Boolean = "storage" in permissions

    /** 域名白名单：空=只受公网限制；非空只许声明域名及其子域（与 JS 同口径）。 */
    fun hostAllowed(domains: List<String>, host: String): Boolean {
        if (domains.isEmpty()) return true
        val h = host.lowercase()
        return domains.any { h == it || h.endsWith(".$it") }
    }

    /** 返回 kv 落盘过滤：无 storage 权限一律丢弃；有权限按上限截断。 */
    fun acceptKv(permissions: Set<String>, kv: Map<String, String>): Map<String, String> =
        if (!canUseStorage(permissions)) emptyMap()
        else kv.entries.take(MAX_KV_KEYS)
            .associate { it.key.take(64) to it.value.take(4096) }

    /** 未验签（前两档）一律禁止自动更新，只能用户手动导入新包确认。 */
    fun autoUpdateAllowed(tier: TrustTier): Boolean = tier == TrustTier.OFFICIAL_VERIFIED
}

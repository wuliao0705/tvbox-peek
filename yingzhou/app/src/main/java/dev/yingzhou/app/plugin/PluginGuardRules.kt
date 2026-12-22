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

    /** 未验签（前两档）一律禁止自动更新，只能用户手动导入新包确认。 */
    fun autoUpdateAllowed(tier: TrustTier): Boolean = tier == TrustTier.OFFICIAL_VERIFIED
}

package dev.yingzhou.app.gapfix

/**
 * 弱网判定与提示文案（优化27-C，纯逻辑可单测）。
 *
 * 此前只有「无网络」一条横幅：连着 Wi-Fi 但要网页认证、系统未验证
 * 能上网、带宽极低时，用户只看到列表转圈/失败，不知道发生了什么。
 * 这里把状态分开说清：现状 + 已缓存内容可用 + 下一步怎么办。
 * 计量网络本身不提示（省流另有口径），未知状态不误报。
 */
object WeakNetworkRules {

    enum class Notice { OFFLINE, CAPTIVE_PORTAL, UNVALIDATED, WEAK }

    /** 下行带宽低于此值（kbps）算弱网：约 1.5Mbps，海报墙与起播都会明显慢。 */
    const val WEAK_DOWNSTREAM_KBPS = 1500

    fun notice(
        offline: Boolean,
        captivePortal: Boolean,
        validated: Boolean,
        downstreamKbps: Int,
        known: Boolean = true,
    ): Notice? = when {
        !known -> null
        offline -> Notice.OFFLINE
        captivePortal -> Notice.CAPTIVE_PORTAL
        !validated -> Notice.UNVALIDATED
        downstreamKbps in 1..WEAK_DOWNSTREAM_KBPS -> Notice.WEAK
        else -> null
    }

    fun bannerText(notice: Notice, downstreamKbps: Int = 0): String = when (notice) {
        Notice.OFFLINE -> "当前无网络 · 已保存的内容仍可看，恢复网络后点重试或刷新"
        Notice.CAPTIVE_PORTAL ->
            "网络需要网页认证 · 先在浏览器完成登录，再回来点重试；已缓存内容可先看"
        Notice.UNVALIDATED ->
            "网络已连接但暂未验证能上网 · 先看已缓存内容，稍后点重试或换个网络"
        Notice.WEAK -> {
            val speed = if (downstreamKbps > 0)
                "（约 ${"%.1f".format(downstreamKbps / 1000f)} Mbps）" else ""
            "网络较弱$speed · 列表与图片可能慢，已缓存内容可先看；播放卡顿时可降画质或换线路"
        }
    }
}

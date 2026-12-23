package dev.yingzhou.app.ui.live

// 作者：无聊
// 直播预置源（2026-12-20 逐条实测可达后收录）：只收频道表能拉到且频道数>0 的公开源。
// channels 为收录日实测频道数（源方每日更新，实际以导入后「检查」为准）；
// network 标注 IPv4/IPv6/混合与需梯子，GitHub 托管源国内可能不稳一并标明。
// 未收录（实测排除）：咪咕 IPTV（只有表头 0 频道）、zbds IPv6 txt（占位 2 行）、
// YY 轮播（宣称 532 实测 3）、zbds IPv4 txt（响应截断，m3u 版已收）。

data class LivePreset(
    val name: String,
    val url: String,
    /** 分组：直连 / IPv6 / 混合 / 海外 / 连播。 */
    val group: String,
    /** 网络标注：IPv4/IPv6/混合 + 直连/需梯子/GitHub。 */
    val network: String,
    val channels: Int,
    val epg: Boolean,
) {
    /** 导入后的配置名：带网络标注，源管理里一眼分清。 */
    val label: String get() = "📺 $name · $network"
}

object LivePresets {
    val all: List<LivePreset> = listOf(
        // —— 直连（IPv4 为主，国内宽带/办公网通用）——
        LivePreset("游魂直播源", "https://www.iyouhun.com/tv/zb", "直连", "⚡直连 TXT", 7597, false),
        LivePreset("FreeTV", "https://freetv.us.ci/live.m3u", "直连", "⚡直连 IPv4", 141, true),
        LivePreset("zbds IPv4", "https://live.zbds.top/tv/iptv4.m3u", "直连", "⚡直连 IPv4", 63, true),
        LivePreset("Guovin IPv4", "https://raw.githubusercontent.com/Guovin/iptv-api/gd/output/ipv4/result.m3u", "直连", "IPv4 · GitHub", 473, true),
        LivePreset("BurningC4 精选", "https://raw.githubusercontent.com/BurningC4/Chinese-IPTV/master/TV-IPV4.m3u", "直连", "IPv4 · GitHub", 58, false),
        LivePreset("茶客源", "https://raw.githubusercontent.com/vamoschuck/TV/main/M3U", "直连", "IPv4 · GitHub", 904, true),
        LivePreset("myIPTV IPv4", "https://raw.githubusercontent.com/suxuang/myIPTV/refs/heads/main/ipv4.m3u", "直连", "IPv4 · GitHub", 1274, true),
        // —— IPv6（宽带支持 v6 优先）——
        LivePreset("Guovin IPv6", "https://raw.githubusercontent.com/Guovin/iptv-api/gd/output/ipv6/result.m3u", "IPv6", "IPv6 · GitHub", 1303, true),
        LivePreset("范明明 IPv6", "https://raw.githubusercontent.com/fanmingming/live/main/tv/m3u/ipv6.m3u", "IPv6", "IPv6 · GitHub", 82, true),
        LivePreset("myIPTV IPv6", "https://raw.githubusercontent.com/suxuang/myIPTV/refs/heads/main/ipv6.m3u", "IPv6", "IPv6 · GitHub", 862, true),
        // —— 混合（v4+v6 都有，能开哪条看哪条）——
        LivePreset("Guovin 综合", "https://raw.githubusercontent.com/Guovin/iptv-api/gd/output/result.m3u", "混合", "混合 · GitHub", 1619, true),
        LivePreset("Kimentanm", "https://raw.githubusercontent.com/Kimentanm/aptv/master/m3u/iptv.m3u", "混合", "混合 · GitHub", 122, true),
        LivePreset("BigBigGrandG 集合", "https://raw.githubusercontent.com/BigBigGrandG/IPTV-URL/release/Gather.m3u", "混合", "混合 · GitHub", 1956, false),
        LivePreset("YanG 集合", "https://raw.githubusercontent.com/YanG-1989/m3u/main/Gather.m3u", "混合", "混合 · GitHub", 123, true),
        // —— 海外/港澳台（需梯子，国内直连打不开）——
        LivePreset("iptv-org 全球", "https://iptv-org.github.io/iptv/index.m3u", "海外", "🪜需梯子", 11525, true),
        LivePreset("epg.pw 大陆", "https://epg.pw/test_channels.m3u", "海外", "🪜需梯子", 1725, true),
        LivePreset("epg.pw 港", "https://epg.pw/test_channels_hong_kong.m3u", "海外", "🪜需梯子", 45, true),
        LivePreset("epg.pw 澳", "https://epg.pw/test_channels_macau.m3u", "海外", "🪜需梯子", 19, true),
        LivePreset("epg.pw 台", "https://epg.pw/test_channels_taiwan.m3u", "海外", "🪜需梯子", 57, true),
        LivePreset("iptv-org 台湾", "https://iptv-org.github.io/iptv/countries/tw.m3u", "海外", "🪜需梯子", 32, false),
        LivePreset("epg.pw 新加坡", "https://epg.pw/test_channels_singapore.m3u", "海外", "🪜需梯子", 14, true),
        LivePreset("epg.pw 马来", "https://epg.pw/test_channels_malaysia.m3u", "海外", "🪜需梯子", 32, true),
        LivePreset("Free-TV 全球", "https://raw.githubusercontent.com/Free-TV/IPTV/master/playlist.m3u8", "海外", "🪜需梯子", 2202, true),
        // —— 连播/一起看 ——
        LivePreset("虎牙一起看", "https://sub.ottiptv.cc/huyayqk.m3u", "连播", "⚡直连 连播", 1022, false),
        LivePreset("斗鱼一起看", "https://sub.ottiptv.cc/douyuyqk.m3u", "连播", "⚡直连 连播", 919, false),
        LivePreset("哔哩哔哩直播", "https://sub.ottiptv.cc/bililive.m3u", "连播", "⚡直连 连播", 1376, false),
    )

    val groups: List<String> = listOf("直连", "IPv6", "混合", "海外", "连播")

    /**
     * 按组预分桶（优化56 路C）：预置表是静态常量，直播页此前每次
     * 重组对每组 `all.filter { it.group == group }` 全表扫描且新列表
     * 身份触发 LazyGrid 逐项比对。分桶一次、列表身份稳定。
     */
    val byGroup: Map<String, List<LivePreset>> = all.groupBy { it.group }
}

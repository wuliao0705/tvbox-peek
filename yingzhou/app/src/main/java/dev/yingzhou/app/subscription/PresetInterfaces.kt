package dev.yingzhou.app.subscription

/** 附带入口：只放 2026-12-16 实测可达的少数公开接口（70 样本实测见 live-interfaces/接口实测.md）。 */
data class PresetInterface(val name: String, val url: String, val note: String, val live: Boolean = false)

object PresetInterfaces {
    val all = listOf(
        PresetInterface("俊鸿多仓", "https://gh-proxy.org/https://raw.githubusercontent.com/junhong044/tvbox-ysc-config/main/output/多仓订阅.json", "每日更新 · 8 条线路可选"),
        PresetInterface("王二小", "https://9280.kstore.vip/newwex.json", "97 站 · 网盘4K为主"),
        PresetInterface("饭太硬", "https://raw.githubusercontent.com/xycvip/tvbox-ysc-config/main/output/fantaiying.json", "50 站 · 混合线路"),
        PresetInterface("摸鱼儿", "https://6800.kstore.vip/fish.json", "101 站 · 鱼影视线路"),
        PresetInterface("嗷呜", "https://9763.kstore.vip/aowu.json", "87 站 · 综合影视"),
        PresetInterface("小盒子", "http://xhztv.top/xhz", "常规线路"),
        PresetInterface("直播 · vbskycn", "https://live.zbds.top/tv/iptv4.m3u", "279 频道 · 带台标/EPG", live = true),
        PresetInterface("直播 · vbskycn TXT", "https://live.zbds.top/tv/iptv4.txt", "367 频道 · 互备线路", live = true),
    )
}

package dev.yingzhou.app.subscription

/** 附带入口：2026-12-16 实测（配置可达+站点形态+CMS 首页/搜索/详情/播放链）。
 * 多数接口站点全为 csp JAR 网盘站，未配网盘登录用不了；优先放含 CMS 直连站的。 */
data class PresetInterface(val name: String, val url: String, val note: String, val live: Boolean = false)

object PresetInterfaces {
    val all = listOf(
        PresetInterface("小马", "https://szyyds.cn/tv/x.json", "62 站 · 含 CMS 直连站，实测搜索/详情/播放通"),
        PresetInterface("ok线路", "https://raw.liucn.cc/box/m.json", "234 站 · 含 CMS 直连站，51 个 drpy 站不支持"),
        PresetInterface("小盒子", "http://xhztv.top/xhz", "54 站 · JAR 站为主"),
        PresetInterface("摸鱼儿", "https://6800.kstore.vip/fish.json", "101 站 · JAR 站，网盘站需先登录配置"),
        PresetInterface("王二小", "https://9280.kstore.vip/newwex.json", "97 站 · 网盘4K为主，需网盘登录"),
        PresetInterface("饭太硬", "https://raw.githubusercontent.com/xycvip/tvbox-ysc-config/main/output/fantaiying.json", "50 站 · 网盘站需先登录配置"),
        PresetInterface("嗷呜", "https://9763.kstore.vip/aowu.json", "87 站 · JAR 站为主"),
        PresetInterface("俊鸿多仓", "https://gh-proxy.org/https://raw.githubusercontent.com/junhong044/tvbox-ysc-config/main/output/多仓订阅.json", "多仓 · 8 条线路可选，代理偶有超时"),
        PresetInterface("直播 · iptv-org 中国", "https://iptv-org.github.io/iptv/countries/cn.m3u", "公开频道索引 · 带台标", live = true),
        PresetInterface("直播 · vbskycn", "https://live.zbds.top/tv/iptv4.m3u", "338 频道 · 带台标/EPG", live = true),
        PresetInterface("直播 · vbskycn TXT", "https://live.zbds.top/tv/iptv4.txt", "443 频道 · 互备线路", live = true),
    )
}

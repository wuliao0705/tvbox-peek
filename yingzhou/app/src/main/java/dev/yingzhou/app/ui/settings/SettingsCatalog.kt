package dev.yingzhou.app.ui.settings

/**
 * 设置分类目录（纯逻辑，可单测）：设置首屏只放六大分类，
 * 每个功能只归一个分类、只出现一次；搜索按标题/说明/关键词跨分类找。
 * 新增设置项先在这里登记分类与关键词，再在对应分类页加行，避免又堆回首屏。
 */
data class SettingsCategory(val key: String, val title: String, val subtitle: String, val icon: String)

data class SettingsEntry(
    val key: String, val category: String, val title: String,
    val subtitle: String, val icon: String, val keywords: String,
)

object SettingsCatalog {
    val CATEGORIES = listOf(
        SettingsCategory("content", "内容与来源", "接口、直播、网盘与各专区入口", "interfaces"),
        SettingsCategory("playback", "播放与详情", "播放器与详情页播放设置", "equalizer"),
        SettingsCategory("appearance", "外观与区块", "主题、布局与区块显示开关", "palette"),
        SettingsCategory("tools", "工具与插件", "TMDB、弹幕、插件与快捷导入", "plug"),
        SettingsCategory("data", "数据与存储", "缓存清理与数据备份恢复", "download"),
        SettingsCategory("about", "关于与诊断", "版本更新与日志排查", "info"),
    )

    val ENTRIES = listOf(
        SettingsEntry("interfaces", "content", "接口管理", "添加地址或导入文件，管理站点", "interfaces", "接口 配置 站源 tvbox 订阅 导入 地址"),
        SettingsEntry("live", "content", "直播专区", "直播源 · 分组 · 节目单 · 收藏与最近", "live", "直播 电视 节目单 epg m3u"),
        SettingsEntry("cloudpan", "content", "网盘一键登录", "夸克/UC/百度/115 等十家登录状态", "cloud-sync", "网盘 夸克 百度 115 uc 登录 cookie"),
        SettingsEntry("telegram", "content", "TG 频道", "公开频道免登录，粘贴链接刷视频", "send", "tg telegram 频道"),
        SettingsEntry("music", "content", "音乐专区", "搜索 · 榜单 · 歌单 · 歌词 · 音源", "headphones", "音乐 听歌 洛雪 歌词 榜单"),
        SettingsEntry("html", "content", "HTML 专区", "自定义页面 · fm 桥 · 网盘登录播放", "globe", "html 自定义页 webhtv 网盘"),
        SettingsEntry("blocks", "content", "更多区块", "音乐音源", "layers", "音源 更多 区块"),
        SettingsEntry("player", "playback", "播放器设置", "解码、缓冲、去广告、自动换源与后台播放", "equalizer", "播放器 解码 缓冲 去广告 换源 后台 倍速"),
        SettingsEntry("tmdb", "tools", "TMDB 详情", "资料开关、样式、Token 与代理", "info", "tmdb 详情 海报 评分 token 代理"),
        SettingsEntry("danmaku", "tools", "弹幕设置", "弹幕聚合、密度速度与服务地址", "layers", "弹幕 聚合 密度 速度 服务"),
        SettingsEntry("appearance", "appearance", "外观个性化", "主题、首页布局、底栏与字号", "palette", "外观 主题 布局 底栏 字号 日夜间 壁纸"),
        SettingsEntry("zones", "appearance", "区块显示与启用", "隐藏或恢复底栏各区块", "layers", "区块 隐藏 显示 启用 底栏 直播 阅读 音乐"),
        SettingsEntry("plugins", "tools", "插件", "安装启用更新 · 沙箱运行", "plug", "插件 plugin 安装"),
        SettingsEntry("quickimport", "tools", "快捷导入", "粘贴自动识别接口/直播/书源/音源/弹幕/备份", "touch", "快捷 导入 粘贴 剪贴板 识别 弹幕 音源 书源"),
        SettingsEntry("cache", "data", "缓存", "查看与清理图片、播放等缓存", "download", "缓存 清理 存储 空间"),
        SettingsEntry("backup", "data", "数据备份", "历史、收藏与追剧进度导出恢复", "download", "备份 恢复 导出 导入 历史 收藏"),
        SettingsEntry("update", "about", "更新与关于", "检查更新、版本与拉闸状态", "info", "更新 版本 关于 检查"),
        SettingsEntry("logs", "about", "日志", "记录开关与日志查看导出", "logs", "日志 诊断 排查 导出 错误"),
    )

    fun category(key: String): SettingsCategory? = CATEGORIES.firstOrNull { it.key == key }

    fun entriesIn(category: String): List<SettingsEntry> = ENTRIES.filter { it.category == category }

    /** 多词搜索：每个词都要命中标题/说明/关键词/分类名；空查询返回空（首屏不摊开全部）。 */
    fun search(query: String): List<SettingsEntry> {
        val tokens = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return emptyList()
        return ENTRIES.filter { entry ->
            val haystack = (entry.title + " " + entry.subtitle + " " + entry.keywords + " " +
                (category(entry.category)?.title ?: "")).lowercase()
            tokens.all { it in haystack }
        }
    }
}

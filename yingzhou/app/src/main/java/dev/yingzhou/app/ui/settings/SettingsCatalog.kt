package dev.yingzhou.app.ui.settings

/**
 * 设置分类目录（纯逻辑，可单测）：设置首屏分组列表摊开全部功能项（32 条重做），分类只作分组标题；
 * 直播/网盘/TG/音乐/更多区块入口不在设置露出（底栏与外观页仍可达）。
 * 新增设置项先在这里登记分类与关键词，再在设置列表加行。
 */
data class SettingsCategory(val key: String, val title: String, val subtitle: String, val icon: String)

data class SettingsEntry(
    val key: String, val category: String, val title: String,
    val subtitle: String, val icon: String, val keywords: String,
)

object SettingsCatalog {
    val CATEGORIES = listOf(
        SettingsCategory("content", "内容与来源", "接口管理", "interfaces"),
        SettingsCategory("playback", "播放与详情", "播放器与详情页播放设置", "equalizer"),
        SettingsCategory("appearance", "外观", "日夜、主题库、首页布局、字号与底栏区块", "palette"),
        SettingsCategory("tools", "工具与插件", "TMDB、弹幕、插件与快捷导入", "plug"),
        SettingsCategory("data", "数据与存储", "缓存清理与数据备份恢复", "download"),
        SettingsCategory("about", "关于与诊断", "版本更新与日志排查", "info"),
    )

    val ENTRIES = listOf(
        SettingsEntry("interfaces", "content", "接口管理", "添加地址或导入文件，管理站点", "interfaces", "接口 配置 站源 tvbox 订阅 导入 地址"),
        SettingsEntry("player", "playback", "播放器设置", "解码、缓冲、去广告、自动换源与后台播放", "equalizer", "播放器 解码 缓冲 去广告 换源 后台 倍速"),
        SettingsEntry("tmdb", "tools", "TMDB 详情", "资料开关、样式、Token 与代理", "info", "tmdb 详情 海报 评分 token 代理"),
        SettingsEntry("danmaku", "tools", "弹幕设置", "填写弹幕 API 地址、密度与速度", "layers", "弹幕 api 地址 密度 速度 本机"),
        SettingsEntry("appearance", "appearance", "外观个性化", "日夜、主题库、首页布局、字号与底栏区块", "palette", "外观 日夜 深色 浅色 主题 主题库 首页长什么样 布局 底栏 字号 日夜间 区块 隐藏 显示 启用 底部导航 区块显示与启用 TG 网盘 强调色 液态玻璃 评分盲开 防剧透 盲开 直播 阅读 音乐"),
        SettingsEntry("plugins", "tools", "插件中心", "映舟特色区块 · 已装/导入/区块/更新", "plug", "插件中心 plugin 插件 安装 特色区块"),
        SettingsEntry("quickimport", "tools", "快捷导入", "粘贴自动识别分享口令/接口/直播/书源/音源/弹幕/备份", "touch", "快捷 导入 粘贴 剪贴板 识别 口令 分享 弹幕 音源 书源"),
        SettingsEntry("cache", "data", "缓存", "查看与清理图片、播放等缓存", "download", "缓存 清理 存储 空间"),
        SettingsEntry("incognito", "data", "无痕模式", "开启后不记历史与进度 · 重启自动关闭", "eye-off", "无痕 隐私 incognito private 历史 进度 最近播放"),
        SettingsEntry("backup", "data", "数据备份", "历史、收藏、追剧、接口与设置导出恢复", "download", "备份 恢复 导出 导入 历史 收藏 接口 设置"),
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

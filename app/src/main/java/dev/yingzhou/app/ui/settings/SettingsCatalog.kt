package dev.yingzhou.app.ui.settings

/**
 * 设置分类目录（纯逻辑，可单测）：设置首屏「插件仓库」功能区 +
 * 单卡主行 + 分组目录其余入口，分类只作分组标题。阅读/音乐/直播/
 * 导入源/插件中心未装插件不在底栏/首页露出，安装入口只在插件
 * 仓库功能区；网盘/TG 走外观页。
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
        SettingsCategory("tools", "工具与插件", "插件仓库、TMDB、弹幕与快捷导入", "plug"),
        SettingsCategory("data", "数据与存储", "缓存清理与数据备份恢复", "download"),
        SettingsCategory("about", "关于与诊断", "版本更新与日志排查", "info"),
    )

    val ENTRIES = listOf(
        SettingsEntry("interfaces", "content", "配置管理", "影视接口 · 连通性 · 回退", "interfaces", "接口 配置 站源 tvbox 订阅 导入 地址"),
        SettingsEntry("player", "playback", "播放源", "内核 · 渲染 · 缓冲 · 字幕声音", "equalizer", "播放器 解码 缓冲 去广告 换源 后台 倍速"),
        SettingsEntry("tmdb", "tools", "TMDB 增强", "评分 · 海报 · 剧照 · 预告 · 演员", "info", "tmdb 详情 海报 评分 token 代理"),
        SettingsEntry("danmaku", "tools", "弹幕", "链接 · 显示 · 纯色 / 双色渐变", "layers", "弹幕 api 地址 密度 速度 本机"),
        SettingsEntry("appearance", "appearance", "主题个性化", "主题库 · 壁纸 · 图标包 · 调整样式", "palette", "外观 日夜 深色 浅色 主题 主题库 首页长什么样 布局 底栏 字号 日夜间 区块 隐藏 显示 启用 底部导航 区块显示与启用 TG 网盘 强调色 液态玻璃 评分盲开 防剧透 盲开 直播 阅读 音乐"),
        SettingsEntry("badge", "appearance", "徽章", "平台 · 分级 · 画质 · 徽章包", "layers", "徽章 分级 平台 画质 角标 badge"),
        SettingsEntry("categorydisplay", "appearance", "分类显示", "几卡一行 · 动态效果 · 分类小显示 · 沉浸背景", "grid", "分类 显示 几卡一行 列数 动态效果 动效 动画 小显示 沉浸 背景 筛选 二级"),
        SettingsEntry("plugins", "tools", "插件仓库", "已安装 · 可安装 · 导入文件/链接", "plug", "插件仓库 插件中心 plugin 插件 安装 区块 阅读 音乐 直播 导入源 可安装 已安装 签名"),
        SettingsEntry("quickimport", "tools", "快捷导入", "粘贴自动识别分享口令/接口/直播/书源/音源/弹幕/备份", "touch", "快捷 导入 粘贴 剪贴板 识别 口令 分享 弹幕 音源 书源"),
        SettingsEntry("cache", "data", "缓存", "查看与清理图片、播放等缓存", "download", "缓存 清理 存储 空间"),
        SettingsEntry("incognito", "data", "无痕模式", "开启后不记历史与进度 · 重启自动关闭", "eye-off", "无痕 隐私 incognito private 历史 进度 最近播放"),
        SettingsEntry("backup", "data", "备份与恢复", "接口、设置、收藏历史", "download", "备份 恢复 导出 导入 历史 收藏 追剧 接口 设置 数据"),
        SettingsEntry("update", "about", "应用更新", "软件内检测 · 下载 · 覆盖安装", "info", "更新 版本 关于 检查"),
        SettingsEntry("logs", "about", "调试日志", "诊断摘要 · 错误 · 请求", "logs", "日志 诊断 排查 导出 错误"),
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

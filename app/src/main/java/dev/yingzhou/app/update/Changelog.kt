package dev.yingzhou.app.update

/** 版本更新日志（应用更新页展示；新版发布时在最前加一条）。 */
data class ChangelogEntry(val versionName: String, val versionCode: Int, val items: List<String>)

object Changelog {
    val entries: List<ChangelogEntry> = listOf(
        ChangelogEntry("0.16.46", 80, listOf(
            "真修复回退：构建只用嵌套定版树，不再套旧补丁",
            "底栏七键主页/阅读/直播/音乐/导入源/海阔/设置，无插件中心",
        )),
        ChangelogEntry("0.16.45", 79, listOf(
            "修复 0.16.44 回退旧版：根目录与嵌套树同步定版",
            "恢复海阔单独区块与定版底栏，删除插件中心残留",
        )),
        ChangelogEntry("0.16.44", 78, listOf(
            "海阔小程序单独区块：复杂口令批量导入、分类、聚合搜索、播放",
            "底栏功能启用开关与中间键自由排序（主页/设置固定）",
            "接口 TLS/镜像兼容，导入中可返回取消；猫源镜像阶梯",
            "IJK/MPV 原生崩溃隔离回退，Exo 解码失败回退",
            "搜索串词修复、源名完整显示、默认三卡一行",
            "详情九门式、选集宽卡剧照简介、豆瓣评论优化",
            "播放控件贴边：选集左下、更多右上，横竖屏功能分工",
            "阅读布局切换、纸面预设、书源合并一页、文字清晰",
            "壁纸国内直连下载进度、用过记录、主界面背景二选一、区块清晰度",
            "音乐内置实时音源、酷我搜索榜单恢复；徽章增至 76 种多平台",
            "应用内更新：下载完跳安装权限页，授权回来自动续装；更新日志",
            "Emby/Jellyfin 源适配，多格式源识别补强",
        )),
        ChangelogEntry("0.16.43", 77, listOf(
            "点视频先进入沉浸选择界面，只留一种播放样式",
            "设置四组重排，播放内核行内展开各核真设置",
            "首页功能键重排、书阁小说/漫画双区、筛选默认展开",
            "六套新内置主题，夜间暖石墨去蓝",
            "阅读/直播/音乐/导入源四专区液态玻璃统一",
            "Guard 源单加载器修复，接口兼容补强",
            "应用内覆盖更新链回填",
        )),
        ChangelogEntry("0.16.42", 76, listOf(
            "删插件模式，恢复固定六键底栏",
            "顶部黑带修复，卡片全图完整显示",
            "首页沉浸轮播、功能行、二级分类小胶囊",
            "搜索左源栏、徽章全显、播放面板重做",
            "壁纸全链、主题库真接线",
        )),
        ChangelogEntry("0.16.41", 75, listOf(
            "全页设计升级，彩色图标块",
            "播放编码徽章、缓冲网速显示",
            "猫源兼容补强",
        )),
        ChangelogEntry("0.16.40", 74, listOf("界面与功能重置批次（此包构建有误，已被后续版本取代）")),
        ChangelogEntry("0.16.39", 73, listOf("播放页与详情页重做，单测全量通过")),
        ChangelogEntry("0.16.38", 72, listOf("正式包构建，IJK 看门狗回退")),
        ChangelogEntry("0.16.37", 71, listOf("IJK 闪退修复批次")),
        ChangelogEntry("0.16.36", 70, listOf("三内核齐全，起播与稳定性优化")),
        ChangelogEntry("0.16.35", 69, listOf("详情弹层与上下集按键调整")),
        ChangelogEntry("0.16.34", 68, listOf("阅读内嵌与导航调整")),
    )
    fun forVersion(versionName: String): ChangelogEntry? =
        entries.firstOrNull { it.versionName == versionName }
}

package dev.yingzhou.app.music

// 作者：无聊
// 音乐专区自有导航模型（纯逻辑可单测）：专区是独立新界面，有自己的
// 顶栏（返回主界面/搜索/音源快捷）与底栏四页；底栏渲染复用主界面
// GlassBottomBar 同一 dock（music 模式），只借样式不借主界面页签。
// 结构借鉴 LX Music 移动端（榜单/歌单为一级页）与 InnerTune
// （发现/歌单/我的底栏常驻），独立重写、不抄代码：
// 发现（推荐/快捷入口）/ 榜单（各音源榜单全表）/ 歌单（收藏+自建）/
// 我的（历史收听/收藏入口 + 音源专区 + 优先音质）。搜索是发现页的下级页，
// 从顶栏/搜索胶囊进，返回键先退回发现页。

enum class MusicZoneTab(val label: String, val icon: String) {
    DISCOVER("发现", "compass"),
    CHARTS("榜单", "chart"),
    LIBRARY("歌单", "list"),
    MINE("我的", "user"),
}

/** 专区内返回键的去向（子页 -> 发现页 -> 退出专区）。 */
enum class MusicBackAction { CLOSE_SUBPAGE, GO_DISCOVER, EXIT_ZONE }

object MusicNavRules {
    /**
     * @param hasSubPage 当前是否停在子页（搜索/歌单详情/收藏/最近/
     * 推荐歌单全部/自建歌单详情任一打开）。
     */
    fun backAction(tab: MusicZoneTab, hasSubPage: Boolean): MusicBackAction =
        when {
            hasSubPage -> MusicBackAction.CLOSE_SUBPAGE
            tab != MusicZoneTab.DISCOVER -> MusicBackAction.GO_DISCOVER
            else -> MusicBackAction.EXIT_ZONE
        }
}

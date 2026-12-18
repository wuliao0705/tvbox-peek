package dev.yingzhou.app.convenience

import android.content.Context

// 作者：无聊
// 区块编辑已删（2026-12-18 用户：便捷功能整页没必要）：
// 已存的排序/隐藏一律不再生效，各页恢复默认布局，避免隐藏板块无处恢复。
// 保留空壳供首页/推荐/直播调用点编译，noteSeen 不再落盘。

class SectionEditStore(@Suppress("UNUSED_PARAMETER") context: Context) {
    fun read(page: String): SectionLayout = SectionLayout.EMPTY
    fun write(page: String, layout: SectionLayout) {}
    fun reset(page: String) {}
    fun noteSeen(page: String, keys: List<String>) {}
    fun seen(page: String): List<String> = emptyList()
}

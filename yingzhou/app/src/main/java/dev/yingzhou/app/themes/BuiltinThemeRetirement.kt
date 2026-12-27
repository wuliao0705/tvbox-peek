package dev.yingzhou.app.themes

/**
 * 内置主题退役判定（哥哥 2026-12-25 定：内置主题全部删除）。
 *
 * 只认精确 id / 名称：旧版随包内置、已落盘到 filesDir/themes 的副本
 * 按此清理；用户导入/自制的「我的主题」即使 id 在 yingzhou.* 命名空间
 * （如蓝天白云 yingzhou.blue-sky-clouds、轮播三列）也不是内置，保留。
 * 默认外观不是主题包（active="" + 出厂布局），不可删、保证 App 能跑。
 */
internal object BuiltinThemeRetirement {
    /** 历代随包内置主题 id（studio.* 旧批 + yingzhou.* 9 套）。 */
    val retiredIds: Set<String> = setOf(
        // studio.* 旧批
        "studio.mist", "studio.film", "studio.paper", "studio.tide",
        "studio.neon", "studio.grove", "studio.orbit", "studio.vinyl",
        // yingzhou.* 9 套（雾白/影碟架/午夜场/青瓷书房/霓虹夜市/
        // 纸上影院/深海电台/红幕首映/桃雾），资产已从包内删除
        "yingzhou.mist-white", "yingzhou.disc-shelf", "yingzhou.midnight",
        "yingzhou.celadon-study", "yingzhou.neon-market", "yingzhou.paper-cinema",
        "yingzhou.deepsea-radio", "yingzhou.crimson-premiere", "yingzhou.peach-mist",
    )

    /** 更早批次只剩名字的内置主题。 */
    val retiredNames: Set<String> = setOf("八号放映厅", "橘园午后", "环星漫游", "纸鹤来信", "逐浪蓝潮")

    fun isRetired(id: String, name: String): Boolean =
        id in retiredIds || name in retiredNames
}

package dev.yingzhou.app.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 存量首页布局迁移（大升级 32）：旧默认 portrait/224 一次性迁到
 * cinema/400，显式设置不丢，迁移后重选旧样式永久保留。
 * 本地无 Java 工具链，未运行，随攒版打包跑全量。
 */
class HomeLayoutMigrationTest {

    @Test
    fun `缺字段回退新默认cinema`() {
        val spec = HomeLayoutSpec.parseOrNull("""{"schemaVersion":2,"id":"custom"}""")!!
        assertEquals("cinema", spec.heroStyle)
        assertEquals(400, spec.heroHeightDp)
    }

    @Test
    fun `旧默认对迁到cinema且保留其他显式设置`() {
        val stored = HomeLayoutSpec(
            id = "custom", heroStyle = "portrait", heroHeightDp = 224,
            cardStyle = "landscape", gridColumns = 2, radiusDp = 16,
        )
        val migrated = HomeLayoutSpec.migrateLegacyDefault(stored)
        assertEquals("cinema", migrated.heroStyle)
        assertEquals(400, migrated.heroHeightDp)
        assertEquals("landscape", migrated.cardStyle)
        assertEquals(2, migrated.gridColumns)
        assertEquals(16, migrated.radiusDp)
    }

    @Test
    fun `显式设置不迁移`() {
        // 改过轮播高度：是亲手调的，保留 portrait。
        assertEquals(
            "portrait",
            HomeLayoutSpec.migrateLegacyDefault(
                HomeLayoutSpec(heroStyle = "portrait", heroHeightDp = 300)
            ).heroStyle,
        )
        // 无轮播/其他轮播形态：原样保留。
        assertEquals(
            "none",
            HomeLayoutSpec.migrateLegacyDefault(
                HomeLayoutSpec(heroStyle = "none", heroHeightDp = 224)
            ).heroStyle,
        )
        assertEquals(
            "banner",
            HomeLayoutSpec.migrateLegacyDefault(
                HomeLayoutSpec(heroStyle = "banner", heroHeightDp = 224)
            ).heroStyle,
        )
        // 已是新默认：不变。
        assertEquals(
            HomeLayoutSpec(),
            HomeLayoutSpec.migrateLegacyDefault(HomeLayoutSpec()),
        )
    }

    @Test
    fun `主题解析不迁移显式portrait`() {
        // 主题文件经 parseOrNull 解析，作者显式 portrait/224 必须原样，
        // 迁移只发生在 HomeThemeStore 存储层。
        val spec = HomeLayoutSpec.parseOrNull(
            """{"schemaVersion":2,"id":"custom","heroStyle":"portrait","heroHeightDp":224}"""
        )!!
        assertEquals("portrait", spec.heroStyle)
        assertEquals(224, spec.heroHeightDp)
    }

    @Test
    fun `存储层只迁移一次重选旧样式保留`() {
        val persistence = FakePersistence(
            current = HomeLayoutSpec(heroStyle = "portrait", heroHeightDp = 224).toJson(),
        )
        val first = HomeThemeStore(persistence)
        assertEquals("cinema", first.state.value.heroStyle)
        assertEquals(400, first.state.value.heroHeightDp)
        assertTrue(persistence.migrated)
        // 迁移结果已落盘。
        assertEquals("cinema", HomeLayoutSpec.parseOrNull(persistence.current)!!.heroStyle)

        // 用户迁移后亲手重选 portrait/224：显式选择，重启不被再迁。
        first.update { it.copy(heroStyle = "portrait", heroHeightDp = 224) }
        val second = HomeThemeStore(persistence)
        assertEquals("portrait", second.state.value.heroStyle)
        assertEquals(224, second.state.value.heroHeightDp)
    }

    @Test
    fun `存储层显式布局原样加载`() {
        val persistence = FakePersistence(
            current = HomeLayoutSpec(heroStyle = "none", heroHeightDp = 224).toJson(),
        )
        val store = HomeThemeStore(persistence)
        assertEquals("none", store.state.value.heroStyle)
    }

    private class FakePersistence(var current: String?) : HomeThemePersistence {
        var migrated: Boolean = false
        override fun readCurrent(): String? = current
        override fun readLegacy(): List<String> = emptyList()
        override fun writeCurrent(json: String) { current = json }
        override fun readCinemaMigrated(): Boolean = migrated
        override fun writeCinemaMigrated() { migrated = true }
    }
}

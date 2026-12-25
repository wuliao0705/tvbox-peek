package dev.yingzhou.app.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerInterfaceStyleRulesTest {

    @Test fun defaultIsImmersiveAndUnknownFallsBack() {
        // 存量用户不换脸：未设置/空白/未知值一律一式。
        assertEquals(PlayerInterfaceStyle.IMMERSIVE, PlayerInterfaceStyleRules.DEFAULT)
        assertEquals(PlayerInterfaceStyle.IMMERSIVE, PlayerInterfaceStyleRules.parse(null))
        assertEquals(PlayerInterfaceStyle.IMMERSIVE, PlayerInterfaceStyleRules.parse(""))
        assertEquals(PlayerInterfaceStyle.IMMERSIVE, PlayerInterfaceStyleRules.parse("  "))
        assertEquals(PlayerInterfaceStyle.IMMERSIVE, PlayerInterfaceStyleRules.parse("夜航版"))
        assertEquals(PlayerInterfaceStyle.IMMERSIVE, PlayerInterfaceStyleRules.parse("STYLE_THREE"))
    }

    @Test fun parseRecognizesBothStylesAndAliases() {
        assertEquals(PlayerInterfaceStyle.IMMERSIVE, PlayerInterfaceStyleRules.parse("IMMERSIVE"))
        assertEquals(PlayerInterfaceStyle.IMMERSIVE, PlayerInterfaceStyleRules.parse(" immersive "))
        assertEquals(PlayerInterfaceStyle.IMMERSIVE, PlayerInterfaceStyleRules.parse("一式"))
        assertEquals(PlayerInterfaceStyle.IMMERSIVE, PlayerInterfaceStyleRules.parse("1"))
        assertEquals(PlayerInterfaceStyle.TABBED, PlayerInterfaceStyleRules.parse("TABBED"))
        assertEquals(PlayerInterfaceStyle.TABBED, PlayerInterfaceStyleRules.parse("tabbed"))
        assertEquals(PlayerInterfaceStyle.TABBED, PlayerInterfaceStyleRules.parse("二式"))
        assertEquals(PlayerInterfaceStyle.TABBED, PlayerInterfaceStyleRules.parse("2"))
        // 落盘只写枚举名，写读往返不丢。
        PlayerInterfaceStyle.entries.forEach { style ->
            assertEquals(style, PlayerInterfaceStyleRules.parse(
                PlayerInterfaceStyleRules.storedValue(style)))
        }
    }

    @Test fun styleTwoTabsAreFixedFourInOrder() {
        assertEquals(
            listOf(
                PlayerStyleTwoTab.OVERVIEW, PlayerStyleTwoTab.RECOMMEND,
                PlayerStyleTwoTab.SEARCH, PlayerStyleTwoTab.MATERIAL,
            ),
            PlayerInterfaceStyleRules.tabs,
        )
        assertEquals(
            listOf("简介", "推荐", "搜索", "资料"),
            PlayerInterfaceStyleRules.tabs.map { it.label },
        )
        // 恢复页签：合法名原样，未知/缺失落简介不落空白页。
        assertEquals(PlayerStyleTwoTab.SEARCH,
            PlayerInterfaceStyleRules.resolveTab("SEARCH"))
        assertEquals(PlayerStyleTwoTab.OVERVIEW,
            PlayerInterfaceStyleRules.resolveTab(null))
        assertEquals(PlayerStyleTwoTab.OVERVIEW,
            PlayerInterfaceStyleRules.resolveTab("episodes"))
    }

    @Test fun materialTabCombinesTmdbDoubanTrailersOnlyWithRealData() {
        // 三块都有数据：TMDB → 豆瓣评论 → 预览视频合一页，顺序固定。
        assertEquals(
            listOf(
                PlayerMaterialSection.TMDB,
                PlayerMaterialSection.DOUBAN_COMMENTS,
                PlayerMaterialSection.TRAILERS,
            ),
            PlayerInterfaceStyleRules.materialSections(
                showExternal = true, hasTmdb = true,
                commentCount = 12, reviewCount = 0, trailerCount = 2),
        )
        // 只有长评也算豆瓣评论块；空块不占位。
        assertEquals(
            listOf(PlayerMaterialSection.DOUBAN_COMMENTS),
            PlayerInterfaceStyleRules.materialSections(
                showExternal = true, hasTmdb = false,
                commentCount = 0, reviewCount = 3, trailerCount = 0),
        )
        assertEquals(
            listOf(PlayerMaterialSection.TRAILERS),
            PlayerInterfaceStyleRules.materialSections(
                showExternal = true, hasTmdb = false,
                commentCount = 0, reviewCount = 0, trailerCount = 1),
        )
        // 门开但全无数据：空列表，页内诚实说明不编造。
        assertTrue(PlayerInterfaceStyleRules.materialSections(
            showExternal = true, hasTmdb = false,
            commentCount = 0, reviewCount = 0, trailerCount = 0).isEmpty())
        // 外部门关（短剧等跳过类目）：有数据也不露，与一式同口径。
        assertTrue(PlayerInterfaceStyleRules.materialSections(
            showExternal = false, hasTmdb = true,
            commentCount = 12, reviewCount = 3, trailerCount = 2).isEmpty())
    }

    @Test fun synopsisSheetStaysShort() {
        // 不高：最多屏高 42%，且绝对上限 420dp，大屏不长成半屏详情。
        assertEquals(336, PlayerInterfaceStyleRules.synopsisSheetMaxHeightDp(800))
        assertEquals(420, PlayerInterfaceStyleRules.synopsisSheetMaxHeightDp(1600))
        assertEquals(420, PlayerInterfaceStyleRules.synopsisSheetMaxHeightDp(1000))
        // 小屏有下限保证可读，屏高未知用绝对上限。
        assertEquals(240, PlayerInterfaceStyleRules.synopsisSheetMaxHeightDp(400))
        assertEquals(420, PlayerInterfaceStyleRules.synopsisSheetMaxHeightDp(0))
        assertEquals(420, PlayerInterfaceStyleRules.synopsisSheetMaxHeightDp(-1))
        // 任意屏高都不超过上限比例（下限钳制的小屏除外）。
        listOf(600, 800, 1000, 1200).forEach { height ->
            val sheet = PlayerInterfaceStyleRules.synopsisSheetMaxHeightDp(height)
            assertTrue(sheet <= height * PlayerInterfaceStyleRules
                .SYNOPSIS_SHEET_MAX_FRACTION + 1)
            assertTrue(sheet <= PlayerInterfaceStyleRules.SYNOPSIS_SHEET_MAX_DP)
        }
    }

    @Test fun galleryDedupesAndZoomClamps() {
        assertEquals(
            listOf("a.jpg", "b.jpg", "c.jpg"),
            PlayerInterfaceStyleRules.galleryImages(
                listOf(" a.jpg ", "", "b.jpg", "a.jpg", "  ", "c.jpg", "b.jpg")),
        )
        assertTrue(PlayerInterfaceStyleRules.galleryImages(emptyList()).isEmpty())
        // 放大下标：空画廊 -1，正向越界钳尾，翻页到头停住不绕回。
        assertEquals(-1, PlayerInterfaceStyleRules.clampZoomIndex(0, 0))
        assertEquals(4, PlayerInterfaceStyleRules.clampZoomIndex(99, 5))
        assertEquals(2, PlayerInterfaceStyleRules.zoomIndexStep(1, 5, 1))
        assertEquals(0, PlayerInterfaceStyleRules.zoomIndexStep(0, 5, -1))
        assertEquals(4, PlayerInterfaceStyleRules.zoomIndexStep(4, 5, 1))
        // 负数是「未打开」哨兵：二式进播放页 zoomIndex 初始 -1，
        // 钳制后必须仍是 -1（不弹海报查看器盖住视频面）；只有明确
        // 点海报/图片把下标设为 >=0 才打开，关闭回 -1 后也不重开。
        assertEquals(-1, PlayerInterfaceStyleRules.clampZoomIndex(-1, 1))
        assertEquals(-1, PlayerInterfaceStyleRules.clampZoomIndex(-1, 5))
        assertEquals(-1, PlayerInterfaceStyleRules.clampZoomIndex(-3, 5))
        assertEquals(-1, PlayerInterfaceStyleRules.zoomIndexStep(-1, 5, 1))
        assertEquals(0, PlayerInterfaceStyleRules.clampZoomIndex(0, 1))
        // 捏合倍率 1–4 倍钳制，NaN 落原图；双击放大/还原互切。
        assertEquals(1f, PlayerInterfaceStyleRules.clampZoomScale(0.5f), 0f)
        assertEquals(4f, PlayerInterfaceStyleRules.clampZoomScale(9f), 0f)
        assertEquals(2f, PlayerInterfaceStyleRules.clampZoomScale(2f), 0f)
        assertEquals(1f, PlayerInterfaceStyleRules.clampZoomScale(Float.NaN), 0f)
        assertEquals(2.5f, PlayerInterfaceStyleRules.doubleTapZoomScale(1f), 0f)
        assertEquals(1f, PlayerInterfaceStyleRules.doubleTapZoomScale(2.5f), 0f)
    }

    @Test fun episodeSectionVisibilityMatchesCurrentStyle() {
        // 单集单线路（电影）整区隐藏；多集或多线路保留。
        assertEquals(false, PlayerInterfaceStyleRules.episodeSectionVisible(1, 1))
        assertEquals(false, PlayerInterfaceStyleRules.episodeSectionVisible(0, 1))
        assertEquals(true, PlayerInterfaceStyleRules.episodeSectionVisible(24, 1))
        assertEquals(true, PlayerInterfaceStyleRules.episodeSectionVisible(1, 3))
        assertEquals(true, PlayerInterfaceStyleRules.episodeSectionVisible(0, 3))
    }

    @Test fun switchingStylePreservesGroupAndEpisode() {
        // 正常选择原样带过：切一式/二式不重置线路与集。
        val counts = listOf(24, 24, 12)
        assertEquals(
            PlayerInterfaceStyleRules.PlaybackSelection(1, 17),
            PlayerInterfaceStyleRules.preservedSelection(1, 17, counts),
        )
        assertEquals(
            PlayerInterfaceStyleRules.PlaybackSelection(0, 0),
            PlayerInterfaceStyleRules.preservedSelection(0, 0, counts),
        )
        // 只钳越界（切集瞬间旧索引/线路集数变化），不跳回第一集。
        assertEquals(
            PlayerInterfaceStyleRules.PlaybackSelection(2, 11),
            PlayerInterfaceStyleRules.preservedSelection(9, 99, counts),
        )
        assertEquals(
            PlayerInterfaceStyleRules.PlaybackSelection(0, 23),
            PlayerInterfaceStyleRules.preservedSelection(-1, 99, counts),
        )
        // 空线路集数不崩；无线路落 (0,0) 由 UI 自隐藏选集区。
        assertEquals(
            PlayerInterfaceStyleRules.PlaybackSelection(1, 0),
            PlayerInterfaceStyleRules.preservedSelection(1, 5, listOf(10, 0)),
        )
        assertEquals(
            PlayerInterfaceStyleRules.PlaybackSelection(0, 0),
            PlayerInterfaceStyleRules.preservedSelection(3, 7, emptyList()),
        )
    }
}

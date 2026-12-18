package dev.yingzhou.app.data

import dev.yingzhou.app.subscription.TvBoxJson
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vod_tag=folder 文件夹型条目规则与解析保留的纯 JVM 单测。
 * 注意：本机无 JDK/SDK，这些用例未实际执行（同 ModelsTest 说明）。
 */
class FolderRulesTest {

    @Test
    fun `只有 folder 标记算文件夹`() {
        assertTrue(FolderRules.isFolderTag("folder"))
        assertTrue(FolderRules.isFolderTag(" Folder "))
        assertFalse(FolderRules.isFolderTag(""))
        assertFalse(FolderRules.isFolderTag(null))
        assertFalse(FolderRules.isFolderTag("file"))
        assertFalse(FolderRules.isFolderTag("folders"))
    }

    @Test
    fun `分类级 folder 继承给未声明条目且显式声明优先`() {
        val plain = Vod(vodId = "1", vodName = "主播甲")
        val explicitFile = Vod(vodId = "2", vodName = "视频", vodTag = "file")
        val explicitFolder = Vod(vodId = "3", vodName = "播单", vodTag = "folder")
        val out = FolderRules.inheritClassTag(listOf(plain, explicitFile, explicitFolder), "folder")
        assertTrue(out[0].isFolder)
        assertFalse(out[1].isFolder)
        assertTrue(out[2].isFolder)
    }

    @Test
    fun `分类不是 folder 时不继承`() {
        val items = listOf(Vod(vodId = "1", vodName = "影片"))
        assertSame(items, FolderRules.inheritClassTag(items, ""))
        assertFalse(FolderRules.inheritClassTag(items, "file")[0].isFolder)
    }

    @Test
    fun `点击分发只认标记不猜 id 前缀`() {
        assertEquals(
            FolderRules.OpenTarget.FOLDER,
            FolderRules.openTarget(Vod(vodId = "u:9", vodName = "主播", vodTag = "folder")),
        )
        // id 像主播但没标记：不打特判，仍进详情。
        assertEquals(
            FolderRules.OpenTarget.DETAIL,
            FolderRules.openTarget(Vod(vodId = "u:9", vodName = "主播")),
        )
        // 标了 folder 但 id 为空：无 tid 可拉，退回详情避免死页。
        assertEquals(
            FolderRules.OpenTarget.DETAIL,
            FolderRules.openTarget(Vod(vodId = "", vodName = "空文件夹", vodTag = "folder")),
        )
    }

    @Test
    fun `TvBoxJson 保留条目与分类的 vod_tag`() {
        val home = TvBoxJson.home(
            JSONObject(
                """{"class":[{"type_id":"artist","type_name":"主播","vod_tag":"folder"},
                   {"type_id":"newest","type_name":"最新"}],
                   "list":[{"vod_id":"u:1","vod_name":"迷路的番茄","vod_tag":"folder",
                            "vod_remarks":"387 作品"},
                           {"vod_id":"9","vod_name":"普通视频"}]}""",
            ),
        )
        assertTrue(home.classes[0].isFolderClass)
        assertFalse(home.classes[1].isFolderClass)
        assertTrue(home.list[0].isFolder)
        assertEquals("folder", home.list[0].vodTag)
        assertFalse(home.list[1].isFolder)
    }
}

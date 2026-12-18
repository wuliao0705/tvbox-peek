package dev.yingzhou.app.ui.drama

import dev.yingzhou.app.data.Episode
import dev.yingzhou.app.data.PlayGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DramaGalleryRulesTest {
    private fun group(name: String, vararg urls: String) =
        PlayGroup(name, urls.mapIndexed { i, u -> Episode("第${i + 1}张", u) })

    @Test fun postImagesLineIsGallery() {
        assertTrue(DramaGalleryRules.isGalleryGroup(
            group("帖子图片", "https://a.example/1.jpg", "https://a.example/2.png?w=800")))
    }
    @Test fun tokenGalleryByName() {
        assertTrue(DramaGalleryRules.isGalleryGroup(group("图集", "token1", "token2")))
    }
    @Test fun allImageUrlsGalleryRegardlessName() {
        assertTrue(DramaGalleryRules.isGalleryGroup(
            group("线路1", "https://a.example/1.webp", "https://a.example/2.jpeg")))
    }
    @Test fun videoLineNotGalleryEvenIfNameHasImage() {
        assertFalse(DramaGalleryRules.isGalleryGroup(
            group("图片高清", "https://a.example/1.m3u8", "https://a.example/2.mp4")))
    }
    @Test fun normalVideoLineUnaffected() {
        assertFalse(DramaGalleryRules.isGalleryGroup(
            group("夜未央", "https://a.example/play?id=1", "https://a.example/play?id=2")))
        assertEquals(listOf(0), DramaRules.routeOrder(listOf(
            group("夜未央", "https://a.example/1.m3u8"),
            group("帖子图片", "https://a.example/1.jpg")), 0))
    }
    @Test fun introDedup() {
        assertEquals("后续简介", DramaGalleryRules.introAfterTitle("标题甲", "标题甲。后续简介"))
        assertEquals("", DramaGalleryRules.introAfterTitle("标题甲", "标题甲"))
        assertEquals("别的简介", DramaGalleryRules.introAfterTitle("标题甲", "别的简介"))
    }
}

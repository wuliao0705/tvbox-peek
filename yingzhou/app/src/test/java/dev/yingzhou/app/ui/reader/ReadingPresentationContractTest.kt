package dev.yingzhou.app.ui.reader

import dev.yingzhou.app.data.*
import org.junit.Assert.*
import org.junit.Test

class ReadingPresentationContractTest {
    @Test fun listingFillsPresentationOnlyAndNeverCopiesChapterTokens() {
        val listing = Vod(vodId="book", vodName="Book", vodPic="cover", author="Author", latest="Chapter 9",
            wordCount="10万字", vodPlayFrom="stale", vodPlayUrl="old-token", contentType="images")
        val detail = Vod(vodId="book", vodPlayFrom="new", vodPlayUrl="new-token", contentType="video")
        val value = detail.withListing(listing)
        assertEquals("Book",value.vodName); assertEquals("Author",value.author)
        assertEquals("Chapter 9",value.latest); assertEquals("10万字",value.wordCount)
        assertEquals("new-token",value.vodPlayUrl); assertEquals("video",value.contentType)
        assertEquals("new",value.vodPlayFrom)
    }
    @Test fun foreignBookCannotFillMetadataAndFreshFieldsWin() {
        val detail = Vod(vodId="a", vodName="Fresh", author="New")
        assertEquals(detail,detail.withListing(Vod(vodId="b", vodName="Other", author="Old")))
        assertEquals("New",detail.withListing(Vod(vodId="a",author="Old")).author)
    }
    @Test fun bookFormatsHaveHonestLabelsAndUnknownUsesGenericDirectory() {
        assertEquals("章节目录",readingFormat(Vod(contentType="novel")).directory)
        assertEquals("视频选集",readingFormat(Vod(contentType="video")).directory)
        assertEquals("播放",readingFormat(Vod(contentType="video")).verb)
        assertEquals("收听",readingFormat(Vod(contentType="audio")).verb)
        assertEquals("话",readingFormat(Vod(contentType="manga")).unit)
        assertEquals("项",readingFormat(Vod()).unit)
        assertEquals("内容目录",readingFormat(Vod()).directory)
    }
    @Test fun resolvedProtocolsBeatWrongDeclarationsAndMixedItemsStayGeneric() {
        val pics = listOf(PlayGroup("A",listOf(Episode("1","pics://https://fixture.invalid/1.jpg"))))
        assertEquals("图集目录",readingFormat(Vod(contentType="video"),pics).directory)
        val mixed = pics + PlayGroup("B",listOf(Episode("1","https://fixture.invalid/1.m3u8")))
        assertEquals("多媒体",readingFormat(Vod(contentType="video"),mixed).label)
    }
    @Test fun responsiveGridNeverOverridesLargeFontOrNarrowWidths() {
        assertFalse(discoveryCanGrid(320,1f)); assertFalse(discoveryCanGrid(400,1.3f))
        assertFalse(discoveryCanGrid(800,2f)); assertTrue(discoveryCanGrid(360,1f))
    }
    @Test fun failuresAreNotPresentedAsSuccessfulEmptyResults() {
        assertEquals("加载未完成，可重试",readingDiscoveryStatus(ReadingHubState(error="failure")))
        assertEquals("正在加载书目信息…",readingDiscoveryStatus(ReadingHubState(loading=true)))
        assertEquals("当前书源暂无匹配结果",readingDiscoveryStatus(ReadingHubState(keyword="query")))
        assertEquals("已显示 1 项",readingDiscoveryStatus(ReadingHubState(books=listOf(Vod(vodId="1")))))
    }
}

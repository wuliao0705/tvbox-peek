package dev.yingzhou.app.social

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SocialTest {

    @Test fun parseForms() {
        assertEquals(
            SocialRef.BiliVideo(bvid = "BV1q4FTeBEMj"),
            SocialLinkParser.parse("看 https://www.bilibili.com/video/BV1q4FTeBEMj 好"),
        )
        assertEquals(
            SocialRef.BiliUp(12345L),
            SocialLinkParser.parse("https://space.bilibili.com/12345"),
        )
        assertEquals(
            SocialRef.DouyinVideo("7300000000000000000"),
            SocialLinkParser.parse("https://www.douyin.com/video/7300000000000000000"),
        )
        assertTrue(
            SocialLinkParser.parse("https://v.douyin.com/iAbCdEf/") is SocialRef.ShortLink,
        )
        assertTrue(
            SocialLinkParser.parse("https://b23.tv/abc123") is SocialRef.ShortLink,
        )
        assertNull(SocialLinkParser.parse("随便一句话"))
    }

    @Test fun updateDetection() {
        val sub = SocialSubscription(SocialPlatform.BILIBILI, "1", lastSeenId = "BV1")
        assertFalse(SocialLinkParser.hasUpdate(sub, "BV1"))
        assertTrue(SocialLinkParser.hasUpdate(sub, "BV2"))
        val fresh = SocialSubscription(SocialPlatform.BILIBILI, "1")
        assertFalse(SocialLinkParser.hasUpdate(fresh, "BV2"))
    }
}

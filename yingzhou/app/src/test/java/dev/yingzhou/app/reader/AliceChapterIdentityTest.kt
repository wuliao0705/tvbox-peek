package dev.yingzhou.app.reader

import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test
import java.security.MessageDigest
import java.util.Base64

class AliceChapterIdentityTest {
    private val book = "https://alicesw6.homes/api/v1/books/50691"
    private fun token(chapter: String, url: String = "https://alicesw6.homes/api/v1/chapters/$chapter"): String {
        val owner = MessageDigest.getInstance("SHA-256").digest(book.toByteArray())
            .joinToString("") { "%02x".format(it.toInt() and 255) }.take(16)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(
            JSONArray().put(owner).put(url).put("第一章").toString().toByteArray())
    }
    @Test fun tokenAndRenderedRouteMustMatchExactly() {
        val id = "52384192"; val sourceToken = token(id)
        assertEquals(id, ReadingChapterIdentity.aliceChapterNumber(book, sourceToken))
        assertTrue(ReadingChapterIdentity.validSiteChapter(book, sourceToken, id, "https://alicesw6.homes/read/$id"))
        assertTrue(ReadingChapterIdentity.validSiteChapter(book, sourceToken, id, "https://www.alicesw.com/read/$id?zh=hans"))
        assertFalse(ReadingChapterIdentity.validSiteChapter(book, sourceToken, "89663667", "https://alicesw6.homes/read/$id"))
        assertFalse(ReadingChapterIdentity.validSiteChapter(book, sourceToken, id, "https://alicesw6.homes/read/89663667"))
        assertFalse(ReadingChapterIdentity.validSiteChapter(book, sourceToken, id, "https://alicesw6.homes.evil.invalid/read/$id"))
        assertFalse(ReadingChapterIdentity.validSiteChapter("https://other.invalid/book", sourceToken, id, "https://alicesw6.homes/read/$id"))
    }
    @Test fun apiTokenMustBeExactHttpsAliceChapterEndpoint() {
        val id="52384192"
        assertEquals(id, ReadingChapterIdentity.aliceChapterNumber(book,
            token(id, "https://alicesw6.homes/api/v1/chapters/$id?lang=zh")))
        for (url in listOf("http://alicesw6.homes/api/v1/chapters/$id",
            "https://attacker.invalid/api/v1/chapters/$id", "https://alicesw6.homes/read/$id",
            "https://alicesw6.homes/api/v1/chapters/$id/extra"))
            assertNull(url, ReadingChapterIdentity.aliceChapterNumber(book, token(id,url)))
        assertNull(ReadingChapterIdentity.aliceChapterNumber(book,"malformed"))
    }
}

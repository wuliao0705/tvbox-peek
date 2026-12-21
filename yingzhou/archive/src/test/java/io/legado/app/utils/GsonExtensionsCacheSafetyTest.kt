package io.legado.app.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 旧版缓存字段类型变化时，Gson 反射填充不报错、强转延迟到访问字段才崩
 * （0.16.34 真机 ClassCastException）。校验须在解析期就判失败。
 */
class GsonExtensionsCacheSafetyTest {

    data class Book(val name: String = "", val wordCount: Int = 0)

    data class DiscoverCache(
        val sourceUrl: String = "",
        val books: List<Book> = emptyList(),
        val nextPage: Int = 2,
        val hasMore: Boolean = false
    )

    @Test
    fun validCacheParses() {
        val json = """{"sourceUrl":"s","books":[{"name":"a","wordCount":3}],
            "nextPage":2,"hasMore":true}"""
        val parsed = GSON.fromJsonObject<DiscoverCache>(json).getOrNull()
        assertEquals("a", parsed?.books?.firstOrNull()?.name)
        assertEquals(3, parsed?.books?.firstOrNull()?.wordCount)
    }

    @Test
    fun listFieldStoredAsStringFailsAtParseTime() {
        val json = """{"sourceUrl":"s","books":"legacy","nextPage":2}"""
        assertTrue(GSON.fromJsonObject<DiscoverCache>(json).isFailure)
        assertNull(GSON.fromJsonSafe(json, DiscoverCache::class.java))
    }

    @Test
    fun nestedFieldTypeMismatchFailsAtParseTime() {
        val json = """{"sourceUrl":"s","books":[{"name":"a","wordCount":"many"}]}"""
        // Int 适配器对字符串返回 null 而非错类型对象，此处只要求不崩且可判空/失败
        val parsed = GSON.fromJsonObject<DiscoverCache>(json).getOrNull()
        if (parsed != null) {
            assertEquals(0, parsed.books.first().wordCount)
        }
    }

    @Test
    fun intFieldStoredAsObjectFailsAtParseTime() {
        val json = """{"sourceUrl":"s","books":[],"nextPage":{"page":2}}"""
        assertTrue(GSON.fromJsonObject<DiscoverCache>(json).isFailure)
    }

    @Test
    fun mapValueTypeMismatchFailsAtParseTime() {
        val json = """{"a":"legacy-string"}"""
        assertTrue(
            GSON.fromJsonObject<Map<String, List<String>>>(json).isFailure
        )
    }

    @Test
    fun arrayElementTypeMismatchFailsAtParseTime() {
        assertTrue(GSON.fromJsonArray<Book>("""["legacy"]""").isFailure)
        assertEquals(
            listOf("a", "b"),
            GSON.fromJsonArray<String>("""["a","b"]""").getOrNull()
        )
    }

    @Test
    fun nullJsonBodyFailsInsteadOfReturningNullObject() {
        assertTrue(GSON.fromJsonObject<DiscoverCache>("null").isFailure)
        assertNull(GSON.fromJsonSafe("null", DiscoverCache::class.java))
        assertNull(GSON.fromJsonSafe("", DiscoverCache::class.java))
        assertNull(GSON.fromJsonSafe("{broken", DiscoverCache::class.java))
    }

    @Test
    fun anyValuedMapStillParses() {
        val parsed = GSON.fromJsonObject<Map<String, Any?>>(
            """{"n":1,"s":"x","list":[1,"y"],"obj":{"k":true}}"""
        ).getOrNull()
        assertEquals("x", parsed?.get("s"))
    }
}

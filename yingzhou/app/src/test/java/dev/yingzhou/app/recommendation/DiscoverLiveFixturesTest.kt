package dev.yingzhou.app.recommendation

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

/** Public responses captured on 2026-12-14; this test performs zero network requests. */
class DiscoverLiveFixturesTest {
    private fun text(name: String): String = requireNotNull(javaClass.classLoader?.getResourceAsStream("public-discovery/$name.json"))
        .bufferedReader(Charsets.UTF_8).use { it.readText() }

    @Test fun allFiveLiveDoubanShapesDecodeRealIdsAndPictures() {
        val kinds = mapOf("douban-recent" to DiscoverKind.MOVIE, "douban-showing" to DiscoverKind.MOVIE,
            "douban-tv" to DiscoverKind.TV, "douban-animation" to DiscoverKind.ANIMATION, "douban-variety" to DiscoverKind.VARIETY)
        kinds.forEach { (name, kind) ->
            val rows = DiscoverRepository.parseDouban(text(name), kind)
            assertEquals(name, 20, rows.size)
            rows.forEach {
                assertEquals("douban", it.provider)
                assertTrue(it.providerId.isNotBlank()); assertTrue(it.title.isNotBlank())
                assertTrue(it.poster.startsWith("https://")); assertEquals(kind, it.kind)
                assertEquals("douban:${it.providerId}", it.key)
            }
        }
    }

    @Test fun publicFilmActorsAndOriginalTitleSurviveWithoutTmdbToken() { runBlocking {
        val item = DiscoverRepository.parseDouban(text("douban-recent"), DiscoverKind.MOVIE)
            .first { it.actors.isNotEmpty() && it.directors.isNotEmpty() }
        assertTrue(item.originalTitle.isNotBlank()); assertTrue(item.date.isNotBlank())
        val repo = DiscoverRepository(Files.createTempDirectory("public-actors").toFile(), DiscoverConfig(token = ""), DiscoverRepository.publicClient())
        val detail = repo.detail(item)
        assertEquals(item.actors, detail.cast.map { it.name })
        assertEquals(item.directors, detail.crew.map { it.name })
        assertEquals(item.key, detail.title.key)
    } }
}

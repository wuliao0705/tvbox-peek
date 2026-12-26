package dev.yingzhou.app.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChangelogTest {
    @Test fun latestFirstAndNonEmpty() {
        assertEquals("0.16.44", Changelog.entries.first().versionName)
        assertTrue(Changelog.entries.all { it.items.isNotEmpty() })
        assertEquals(Changelog.entries.size,
            Changelog.entries.map { it.versionName }.distinct().size)
    }
}

package io.legado.app.ui.main.explore

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class YingzhouDiscoverLayoutTest {

    @Test
    fun `hero is first result and deduped from rest`() {
        val partition = YingzhouDiscoverLayout.partition(listOf("a", "b", "c", "d", "e"))
        assertEquals("a", partition.hero)
        assertEquals(listOf("b", "c", "d", "e"), partition.rest)
        assertEquals(5, partition.total)
    }

    @Test
    fun `no hero when too few results`() {
        val partition = YingzhouDiscoverLayout.partition(listOf("a", "b", "c"))
        assertNull(partition.hero)
        assertEquals(listOf("a", "b", "c"), partition.rest)
        assertEquals(3, partition.total)

        val empty = YingzhouDiscoverLayout.partition(emptyList<String>())
        assertNull(empty.hero)
        assertEquals(0, empty.total)
    }
}

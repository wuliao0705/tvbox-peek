package dev.yingzhou.app.ui

import org.junit.Assert.*
import org.junit.Test

// 进程被杀导航恢复编解码单测（未本地运行，随打包跑全量）。
class NavStateStoreTest {
    @Test fun roundTripTabAndStack() {
        val snap = NavSnapshot("live", listOf("search", "detail:abc", "player:abc:-1:2"))
        assertEquals(snap, NavStateStore.decode(NavStateStore.encode(snap)))
    }

    @Test fun emptyStackRoundTrip() {
        val snap = NavSnapshot("home", emptyList())
        assertEquals(snap, NavStateStore.decode(NavStateStore.encode(snap)))
    }

    @Test fun badInputReturnsNull() {
        assertNull(NavStateStore.decode(null))
        assertNull(NavStateStore.decode(""))
        assertNull(NavStateStore.decode("v9\nhome"))
        assertNull(NavStateStore.decode("garbage"))
    }

    @Test fun stackCappedKeepingTop() {
        val tokens = (1..20).map { "detail:$it" }
        val decoded = NavStateStore.decode(
            NavStateStore.encode(NavSnapshot("home", tokens)))!!
        assertEquals(NavStateStore.MAX_STACK, decoded.routeTokens.size)
        assertEquals("detail:20", decoded.routeTokens.last())
    }

    @Test fun fieldEscapeRoundTrip() {
        val raw = "a|b:c%d\ne"
        assertEquals(raw, NavStateStore.unescapeField(NavStateStore.escapeField(raw)))
    }

    @Test fun keepAliveEvictsOldestBeyondCap() {
        val keys = listOf("a", "b", "c", "d", "e")
        assertEquals(listOf("a"), NavKeepAlivePolicy.evictKeys(keys, keys))
        assertTrue(NavKeepAlivePolicy.evictKeys(keys.take(4), keys.take(4)).isEmpty())
        assertTrue(NavKeepAlivePolicy.rootTabKeepsState("home"))
        assertFalse(NavKeepAlivePolicy.rootTabKeepsState("reading"))
    }
}

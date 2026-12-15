package dev.yingzhou.app.heal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HealTest {

    @Test fun classifyStates() {
        assertEquals(ProbeState.OK, HealRules.classify(200, "{\"list\":[]}"))
        assertEquals(ProbeState.EMPTY, HealRules.classify(200, ""))
        assertEquals(ProbeState.HTTP_5XX, HealRules.classify(502, "bad gateway"))
        assertEquals(ProbeState.BLOCKED, HealRules.classify(403, "forbidden"))
        assertEquals(ProbeState.NEED_LOGIN, HealRules.classify(401, "login required"))
        assertEquals(ProbeState.TIMEOUT, HealRules.classify(0, "", "timeout"))
        assertEquals(ProbeState.DNS_FAIL, HealRules.classify(0, "", "dns"))
    }

    @Test fun rankAndPickMirror() {
        val dead = ProbeResult("https://a.example.com", ProbeState.TIMEOUT, checkedAt = 3)
        val slow = ProbeResult("https://b.example.com", ProbeState.OK, 200, 900, 2)
        val fast = ProbeResult("https://c.example.com", ProbeState.OK, 200, 120, 1)
        val ranked = HealRules.rankMirrors(listOf(dead, slow, fast))
        assertEquals("https://c.example.com", ranked[0].url)
        assertEquals(
            "https://b.example.com",
            HealRules.pickReplacement("https://c.example.com", ranked)?.url,
        )
        assertNull(HealRules.pickReplacement("https://a.example.com", listOf(dead)))
        assertTrue(HealRules.report("测试接口", ranked).contains("可用 2/3"))
    }

    @Test fun backoffCaps() {
        assertEquals(30L, HealRules.backoffSec(0))
        assertEquals(1800L, HealRules.backoffSec(20))
    }
}

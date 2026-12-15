package dev.yingzhou.app.follow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FollowTest {

    private val item = FollowItem(
        key = "k1", title = "测试剧", latestEpisode = 10, watchedEpisode = 8,
        updateWeekday = 5, addedAt = 100,
    )

    @Test fun updateAndNotify() {
        assertEquals(UpdateKind.NEW_EPISODE, FollowRules.detectUpdate(item, 11, false))
        assertEquals(UpdateKind.NONE, FollowRules.detectUpdate(item, 10, false))
        assertEquals(
            UpdateKind.FIRST_SEEN,
            FollowRules.detectUpdate(item.copy(latestEpisode = 0), 3, false),
        )
        assertTrue(FollowRules.shouldNotify(item))
        assertFalse(FollowRules.shouldNotify(item.copy(lastNotifiedEpisode = 10)))
        assertTrue(FollowRules.notifyText(item).contains("更新了 2 集"))
    }

    @Test fun resumeAndWeekday() {
        assertEquals(9, FollowRules.resumeEpisode(item))
        assertEquals(10, FollowRules.resumeEpisode(item.copy(watchedEpisode = 10)))
        val grouped = FollowRules.byWeekday(
            listOf(item, item.copy(key = "k2", updateWeekday = 0)),
        )
        assertEquals(listOf(5, 0), grouped.keys.toList())
    }
}

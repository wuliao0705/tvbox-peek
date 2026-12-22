package dev.yingzhou.app.ui.detail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import dev.yingzhou.app.ui.player.InlinePlaybackStatus

/**
 * 优化04：选集高亮/续播行/播放键跟随正在播放集的判定单测。
 * 注意：交付环境无 JDK，这些用例未实际执行，云端构建时跑。
 */
class DetailPlaybackSyncRulesTest {

    @Test
    fun `正在播第2集时高亮跟随播放集而不是续播第1集`() {
        // 截图实证：历史续播第1集（索引0），正在播放第2集（索引1）。
        val display = DetailPlaybackSyncRules.resolve(
            playingGroup = 2, playingEpisode = 1,
            selectedGroup = 2, fallbackEpisode = 0,
            episodeCount = 24, continuing = true, advancing = false,
        )
        assertEquals(1, display.highlightEpisode)
        assertEquals("播放中", display.tag)
        assertEquals("正在播放", display.locatorPrefix)
        assertFalse(display.showResumeProgress)
        assertTrue(display.playingHere)
        assertFalse(display.playingElsewhere)
    }

    @Test
    fun `切集后高亮随播放集逐集更新`() {
        for (episode in listOf(0, 1, 2, 23)) {
            val display = DetailPlaybackSyncRules.resolve(
                playingGroup = 0, playingEpisode = episode,
                selectedGroup = 0, fallbackEpisode = 0,
                episodeCount = 24, continuing = true, advancing = false,
            )
            assertEquals(episode, display.highlightEpisode)
        }
    }

    @Test
    fun `正在播放集在其他线路时本线路不亮任何一集`() {
        val display = DetailPlaybackSyncRules.resolve(
            playingGroup = 0, playingEpisode = 5,
            selectedGroup = 1, fallbackEpisode = 0,
            episodeCount = 24, continuing = true, advancing = false,
        )
        assertNull(display.highlightEpisode)
        assertNull(display.tag)
        assertNull(display.locatorPrefix)
        assertFalse(display.showResumeProgress)
        assertTrue(display.playingElsewhere)
    }

    @Test
    fun `未播放时维持续播高亮与进度`() {
        val display = DetailPlaybackSyncRules.resolve(
            playingGroup = null, playingEpisode = null,
            selectedGroup = 0, fallbackEpisode = 0,
            episodeCount = 24, continuing = true, advancing = false,
        )
        assertEquals(0, display.highlightEpisode)
        assertEquals("续播", display.tag)
        assertEquals("续播", display.locatorPrefix)
        assertTrue(display.showResumeProgress)
        assertFalse(display.playingHere)
    }

    @Test
    fun `未播放且已看完时指向下一集`() {
        val display = DetailPlaybackSyncRules.resolve(
            playingGroup = null, playingEpisode = null,
            selectedGroup = 0, fallbackEpisode = 3,
            episodeCount = 24, continuing = false, advancing = true,
        )
        assertEquals(3, display.highlightEpisode)
        assertEquals("下一集", display.tag)
        assertFalse(display.showResumeProgress)
    }

    @Test
    fun `播放集索引越界时回退续播口径不误亮`() {
        val display = DetailPlaybackSyncRules.resolve(
            playingGroup = 0, playingEpisode = 99,
            selectedGroup = 0, fallbackEpisode = 0,
            episodeCount = 24, continuing = true, advancing = false,
        )
        assertEquals(0, display.highlightEpisode)
        assertEquals("续播", display.tag)
        assertFalse(display.playingHere)
    }

    @Test
    fun `播放键播放中显示当前集状态文案`() {
        assertEquals(
            "正在播放 · 第2集",
            DetailPlaybackSyncRules.buttonText(
                playingHere = true, playingEpisodeName = "第2集",
                action = "继续播放", playTitle = "第1集", includeName = true,
            ),
        )
        assertEquals(
            "继续播放 · 第1集",
            DetailPlaybackSyncRules.buttonText(
                playingHere = false, playingEpisodeName = "第2集",
                action = "继续播放", playTitle = "第1集", includeName = true,
            ),
        )
        assertEquals(
            "正在播放",
            DetailPlaybackSyncRules.buttonText(
                playingHere = true, playingEpisodeName = "",
                action = "继续播放", playTitle = "第1集", includeName = true,
            ),
        )
    }

    @Test
    fun `载入暂停失败不再冒充播放中`() {
        fun display(status: InlinePlaybackStatus) = DetailPlaybackSyncRules.resolve(
            playingGroup = 0, playingEpisode = 1, selectedGroup = 0,
            fallbackEpisode = 0, episodeCount = 24,
            continuing = true, advancing = false, status = status)
        assertEquals("载入中", display(InlinePlaybackStatus.LOADING).tag)
        assertEquals("已暂停", display(InlinePlaybackStatus.PAUSED).tag)
        assertEquals("已暂停", display(InlinePlaybackStatus.PAUSED).locatorPrefix)
        assertEquals("播放失败", display(InlinePlaybackStatus.FAILED).tag)
        assertFalse(display(InlinePlaybackStatus.PAUSED).playingHere)
        assertEquals(InlinePlaybackStatus.FAILED,
            display(InlinePlaybackStatus.FAILED).statusHere)
        assertEquals(1, display(InlinePlaybackStatus.FAILED).highlightEpisode)
    }

    @Test
    fun `播放键暂停与失败文案可行动`() {
        assertEquals("已暂停 · 第2集", DetailPlaybackSyncRules.buttonText(
            playingHere = true, playingEpisodeName = "第2集", action = "继续播放",
            playTitle = "第1集", includeName = true,
            status = InlinePlaybackStatus.PAUSED))
        assertEquals("重试 · 第2集", DetailPlaybackSyncRules.buttonText(
            playingHere = true, playingEpisodeName = "第2集", action = "继续播放",
            playTitle = "第1集", includeName = true,
            status = InlinePlaybackStatus.FAILED))
        assertEquals("正在载入 · 第2集", DetailPlaybackSyncRules.buttonText(
            playingHere = true, playingEpisodeName = "第2集", action = "继续播放",
            playTitle = "第1集", includeName = true,
            status = InlinePlaybackStatus.LOADING))
    }
}

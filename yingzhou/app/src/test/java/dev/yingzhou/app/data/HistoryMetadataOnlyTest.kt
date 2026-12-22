package dev.yingzhou.app.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 元数据历史判定：只开过详情、没真正播放的记录不得抢占续播/起播坐标。
 * restoreHistory 与 PlayerViewModel.autoTarget 都以 isMetadataOnly 为准
 * 决定是否采用 groupIndex/episodeIndex。
 */
class HistoryMetadataOnlyTest {

    @Test fun detailOnlyRecordIsMetadataOnly() {
        // recordHistory 新建记录的形态：坐标默认值 0/0，其余播放字段全空。
        val entry = LibraryStore.HistoryEntry(
            sourceId = "s", vodId = "1", vodName = "片名",
        )
        assertTrue(entry.isMetadataOnly)
    }

    @Test fun legacyZeroZeroWithMetadataIsMetadataOnly() {
        // 旧数据同样是 0/0 + 空集字段，只带影片元数据。
        val entry = LibraryStore.HistoryEntry(
            sourceId = "s", vodId = "1", vodName = "片名",
            vodPic = "p", vodRemarks = "更新至10集", typeName = "电视剧",
            groupIndex = 0, episodeIndex = 0, updatedAt = 123L,
        )
        assertTrue(entry.isMetadataOnly)
    }

    @Test fun playedRecordIsNotMetadataOnly() {
        assertFalse(
            LibraryStore.HistoryEntry(
                sourceId = "s", vodId = "1", groupIndex = 2, episodeIndex = 5,
                episodeName = "第6集", episodeUrl = "https://x/6.m3u8",
                positionMs = 60_000L, durationMs = 2_700_000L,
            ).isMetadataOnly,
        )
    }

    @Test fun anyPlaybackEvidenceDefeatsMetadataOnly() {
        // 集地址、集名、进度、时长任一存在即视为真播放过，坐标可采用。
        assertFalse(
            LibraryStore.HistoryEntry(episodeUrl = "https://x/1.m3u8")
                .isMetadataOnly,
        )
        assertFalse(
            LibraryStore.HistoryEntry(episodeName = "第1集").isMetadataOnly,
        )
        assertFalse(
            LibraryStore.HistoryEntry(positionMs = 1L).isMetadataOnly,
        )
        assertFalse(
            LibraryStore.HistoryEntry(durationMs = 1L).isMetadataOnly,
        )
    }

    @Test fun blankStringsCountAsEmpty() {
        assertTrue(
            LibraryStore.HistoryEntry(episodeUrl = " ", episodeName = " ")
                .isMetadataOnly,
        )
    }
}

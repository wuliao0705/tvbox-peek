package dev.yingzhou.app

import dev.yingzhou.app.data.DataBackup
import dev.yingzhou.app.data.LibraryStore
import dev.yingzhou.app.follow.FollowItem
import dev.yingzhou.app.themes.ThemeDraft
import dev.yingzhou.app.ui.appearance.bottomBarTreatment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// D组 wave96 细节池第二批单测（无 JDK 本地未跑，须 CI）。
class DetailPool2Test {
    @Test fun hexWithSpacesNormalizes() {
        val draft = ThemeDraft().withColor(false, "primary", "  #e11d48 ")
        assertEquals("#E11D48", draft.light["primary"])
        assertEquals("#E11D48", ThemeDraft.mixHex(" #E11D48 ", "#FFFFFF", 0.0))
        assertTrue(ThemeDraft.contrastRatio(" #000000", "#FFFFFF ") > 20.0)
        assertNull(ThemeDraft.normalizeHex("#12345"))
    }

    @Test fun backupV2CarriesFollows() {
        val text = DataBackup.export(emptyList(), emptyList(),
            listOf(FollowItem(key = "k1", title = "剧", latestEpisode = 12,
                watchedEpisode = 8, addedAt = 100)), 1000)
        val bundle = DataBackup.parse(text)!!
        assertEquals(1, bundle.follows.size)
        assertEquals(8, bundle.follows[0].watchedEpisode)
    }

    @Test fun backupCorruptPartitionRejected() {
        assertNull(DataBackup.parse(
            """{"app":"yingzhou","backupVersion":2,"history":"bad","favorites":[]}"""))
        assertNull(DataBackup.parse(
            """{"app":"yingzhou","backupVersion":2,"history":[],"favorites":[],"follows":{}}"""))
    }

    @Test fun backupBeyondCapValidRecordsNotLost() {
        // 前 300 条同键重复、上限后一条有效：先去重再钳条数，有效记录保留。
        val dup = (1..300).map { LibraryStore.HistoryEntry(
            sourceId = "s", vodId = "dup", updatedAt = it.toLong()) }
        val tail = LibraryStore.HistoryEntry(sourceId = "s", vodId = "tail", updatedAt = 9999)
        val bundle = DataBackup.parse(DataBackup.export(dup + tail, emptyList(), 1000))!!
        assertTrue(bundle.history.any { it.vodId == "tail" })
    }

    @Test fun bottomBarDayNightTreatment() {
        val day = bottomBarTreatment(false, "liquid", wallpaper = true)
        val night = bottomBarTreatment(true, "liquid", wallpaper = true)
        assertTrue(night.baseAlpha > day.baseAlpha)
        assertTrue(day.highlightAlpha > night.highlightAlpha)
        assertEquals(0f, bottomBarTreatment(false, "minimal", false).highlightAlpha, .001f)
        assertEquals(1f, bottomBarTreatment(true, "liquid", false).baseAlpha, .001f)
    }
}

package dev.yingzhou.app.reader

import android.content.SharedPreferences
import dev.yingzhou.app.data.*
import dev.yingzhou.app.player.PlaybackItem
import java.lang.reflect.Proxy
import java.security.MessageDigest
import java.util.Base64
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

/** Real preference-store implementations; only the Android persistence interface is in memory. */
class ReaderProgressPersistenceTest {
    private val book = "https://fixture.invalid/book/1"
    private fun token() = Base64.getUrlEncoder().withoutPadding().encodeToString(JSONArray()
        .put(MessageDigest.getInstance("SHA-256").digest(book.toByteArray()).joinToString("") { "%02x".format(it.toInt() and 255) }.take(16))
        .put("https://fixture.invalid/chapter/1").put("第一章").put("").put("novel").toString().toByteArray())
    private fun item(kind: String = "LEGADO") = PlaybackItem("Book", "Chapter", PlayerData(), "source", book,
        0, 0, if (kind == "LEGADO") token() else "opaque\$token+%20", 0L, Vod(), emptyList(), "extend", sourceKind = kind)
    private fun pair(): Pair<PlaybackItem, PlaybackItem> {
        val base = item("PYTHON")
        val before = base.copy(groups = listOf(PlayGroup("line", listOf(Episode("old", base.episodeToken)))))
        val after = before.copy(episodeIndex = 1, groups = listOf(PlayGroup("line",
            listOf(Episode("inserted", "inserted"), Episode("renamed", base.episodeToken)))))
        return before to after
    }

    @Test fun legacyImagePlainAndRichKeysMigrateWithoutDeletingOldValues() {
        val item = item(); val old = ReadingChapterIdentity.legacyHash(item)
        val current = ReadingChapterIdentity.storageHash(item)
        assertNotEquals(old, current)
        val pages = Memory("p_$old" to "7,183")
        val text = Memory("text_$old" to 829, "rich_$old" to 51)
        val store = ReaderProgressStore(pages.prefs); val ui = ReaderUiPreferences(text.prefs, pages.prefs)
        assertEquals(ReaderProgressStore.Position(7, 183), store.position(item))
        assertEquals(829, ui.textOffset(item)); assertEquals(51, ui.richOffset(item))
        assertEquals("7,183", pages.values["p_$current"])
        assertEquals(829, text.values["text_$current"]); assertEquals(51, text.values["rich_$current"])
        assertEquals("7,183", pages.values["p_$old"])
        assertEquals(829, text.values["text_$old"]); assertEquals(51, text.values["rich_$old"])
    }

    @Test fun explicitZeroDestinationsWinOverLegacyOffsets() {
        val item = item(); val old = ReadingChapterIdentity.legacyHash(item); val key = ReadingChapterIdentity.storageHash(item)
        val pages = Memory("p_$old" to "7,183", "p_$key" to "0,0")
        val text = Memory("text_$old" to 829, "rich_$old" to 51, "text_$key" to 0, "rich_$key" to 0)
        assertEquals(ReaderProgressStore.Position(), ReaderProgressStore(pages.prefs).position(item))
        val ui = ReaderUiPreferences(text.prefs, pages.prefs)
        assertEquals(0, ui.textOffset(item)); assertEquals(0, ui.richOffset(item))
    }

    @Test fun pythonReorderCopiesAllThreeNamespacesAndRetainsOriginalKeys() {
        val (before, after) = pair(); val plan = requireNotNull(ReadingResumeRules.migration(before, after))
        val pages = Memory(); val text = Memory(); val store = ReaderProgressStore(pages.prefs)
        val ui = ReaderUiPreferences(text.prefs, pages.prefs)
        store.save(before, ReaderProgressStore.Position(7, 183)); ui.saveTextOffset(before, 829); ui.saveRichOffset(before, 51)
        store.migrateChapter(plan); ui.migrateChapter(plan)
        assertEquals(ReaderProgressStore.Position(7, 183), store.position(after))
        assertEquals(829, ui.textOffset(after)); assertEquals(51, ui.richOffset(after))
        assertEquals(ReaderProgressStore.Position(7, 183), store.position(before))
        assertEquals(829, ui.textOffset(before)); assertEquals(51, ui.richOffset(before))
        ui.saveTextOffset(after, 950); ui.saveRichOffset(after, 67); store.save(after, ReaderProgressStore.Position(9, 20))
        store.migrateChapter(plan); ui.migrateChapter(plan)
        assertEquals(ReaderProgressStore.Position(9, 20), store.position(after))
        assertEquals(950, ui.textOffset(after)); assertEquals(67, ui.richOffset(after))
    }

    @Test fun emptyStoresDoNotInventAReadPositionOrCrossNamespaceValues() {
        val (before, after) = pair(); val plan = requireNotNull(ReadingResumeRules.migration(before, after))
        val pages = Memory(); val text = Memory(); val store = ReaderProgressStore(pages.prefs)
        val ui = ReaderUiPreferences(text.prefs, pages.prefs)
        store.migrateChapter(plan); ui.migrateChapter(plan)
        assertFalse(store.hasPosition(after)); assertNull(ui.textOffset(after)); assertNull(ui.richOffset(after))
        ui.saveRichOffset(before, 44); ui.migrateChapter(plan)
        assertEquals(44, ui.richOffset(after)); assertNull(ui.textOffset(after)); assertFalse(store.hasPosition(after))
    }

    private class Memory(vararg initial: Pair<String, Any>) {
        val values = initial.toMap().toMutableMap()
        val prefs: SharedPreferences = proxy { method, args -> when (method) {
            "contains" -> values.containsKey(args!![0])
            "getAll" -> values.toMap()
            "getString", "getInt", "getLong", "getBoolean", "getFloat" -> values[args!![0]] ?: args[1]
            "edit" -> editor()
            else -> error("Unexpected preference method: $method")
        } }
        private fun editor(): SharedPreferences.Editor {
            val updates = mutableMapOf<String, Any?>(); val removals = mutableSetOf<String>()
            var clear = false
            lateinit var edit: SharedPreferences.Editor
            fun applyChanges() {
                if (clear) values.clear()
                removals.forEach(values::remove)
                updates.forEach { (key, value) -> if (value == null) values.remove(key) else values[key] = value }
            }
            edit = proxy { method, args -> when (method) {
                "putString", "putInt", "putLong", "putBoolean", "putFloat" -> {
                    val key = args!![0] as String; updates[key] = args[1]; removals.remove(key); edit
                }
                "remove" -> { val key = args!![0] as String; removals.add(key); updates.remove(key); edit }
                "clear" -> { clear = true; edit }
                "apply" -> { applyChanges(); null }
                "commit" -> { applyChanges(); true }
                else -> error("Unexpected editor method: $method")
            } }
            return edit
        }
        private inline fun <reified T> proxy(crossinline call: (String, Array<out Any?>?) -> Any?): T =
            Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { instance, method, args ->
                when (method.name) {
                    "equals" -> instance === args?.get(0)
                    "hashCode" -> System.identityHashCode(instance)
                    "toString" -> "MemoryReaderPreferences"
                    else -> call(method.name, args)
                }
            } as T
    }
}

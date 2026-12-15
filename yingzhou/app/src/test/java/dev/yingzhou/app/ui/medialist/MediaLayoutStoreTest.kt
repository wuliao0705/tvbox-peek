package dev.yingzhou.app.ui.medialist

import android.content.SharedPreferences
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Exercises the production store; no Android runtime or duplicated migration implementation. */
class MediaLayoutStoreTest {
    @Test fun migratesLegacyListAndCardsAndRetainsLegacyKeys() {
        for ((old, expected) in listOf("list" to MediaListLayout.ONE, "cards" to MediaListLayout.TWO)) {
            val main = MemoryPreferences()
            val legacy = MemoryPreferences("old" to old)
            val store = MediaLayoutStore(main.prefs, "layout", MediaListLayout.THREE, legacy.prefs, "old")
            assertEquals(expected, store.read())
            assertEquals(expected.preference, main.prefs.getString("layout", null))
            assertEquals(old, legacy.prefs.getString("old", null))
            legacy.prefs.edit().putString("old", "cards_3").apply()
            assertEquals(expected, store.read())
        }
    }

    @Test fun mainKeyWinsOverLegacyEvenWhenInvalidOrNull() {
        for ((value, expected) in listOf("cards_3" to MediaListLayout.THREE,
                "invalid" to MediaListLayout.ONE, null to MediaListLayout.ONE)) {
            val main = MemoryPreferences("layout" to value)
            val legacy = MemoryPreferences("old" to "cards")
            val store = MediaLayoutStore(main.prefs, "layout", MediaListLayout.ONE, legacy.prefs, "old")
            assertEquals(expected, store.read())
            assertEquals(value, main.prefs.getString("layout", null))
            assertEquals(0, legacy.stringReads)
        }
    }

    @Test fun missingOrEmptyLegacyKeyNeverReadsOrWritesLegacy() {
        for (oldKey in listOf(null, "")) {
            val main = MemoryPreferences()
            val legacy = MemoryPreferences("" to "list")
            val store = MediaLayoutStore(main.prefs, "layout", MediaListLayout.THREE, legacy.prefs, oldKey)
            assertEquals(MediaListLayout.THREE, store.read())
            assertFalse(main.prefs.contains("layout"))
            assertEquals(0, legacy.stringReads)
        }
    }

    @Test fun missingValuesUseDefaultWithoutCreatingMainKey() {
        val main = MemoryPreferences()
        val legacy = MemoryPreferences()
        val store = MediaLayoutStore(main.prefs, "layout", MediaListLayout.THREE, legacy.prefs, "old")
        assertEquals(MediaListLayout.THREE, store.read())
        assertFalse(main.prefs.contains("layout"))
    }

    @Test fun invalidLegacyValueMigratesConfiguredDefaultNotHardcodedTwo() {
        val main = MemoryPreferences()
        val legacy = MemoryPreferences("old" to "invalid")
        val store = MediaLayoutStore(main.prefs, "layout", MediaListLayout.THREE, legacy.prefs, "old")
        assertEquals(MediaListLayout.THREE, store.read())
        assertEquals("cards_3", main.prefs.getString("layout", null))
        assertEquals("invalid", legacy.prefs.getString("old", null))
    }

    @Test fun historyAndFavoriteKeysAndNotificationsAreIndependent() {
        val main = MemoryPreferences()
        val history = MediaLayoutStore(main.prefs, "history", MediaListLayout.ONE)
        val favorite = MediaLayoutStore(main.prefs, "favorite", MediaListLayout.TWO)
        val historyEvents = mutableListOf<MediaListLayout>()
        val favoriteEvents = mutableListOf<MediaListLayout>()
        val stopHistory = history.observe { historyEvents.add(it) }
        val stopFavorite = favorite.observe { favoriteEvents.add(it) }
        history.write(MediaListLayout.THREE)
        assertEquals(MediaListLayout.TWO, favorite.read())
        assertEquals(listOf(MediaListLayout.TWO), favoriteEvents)
        favorite.write(MediaListLayout.ONE)
        assertEquals(MediaListLayout.THREE, history.read())
        assertEquals(listOf(MediaListLayout.ONE, MediaListLayout.THREE), historyEvents)
        assertEquals(listOf(MediaListLayout.TWO, MediaListLayout.ONE), favoriteEvents)
        assertEquals("cards_3", main.prefs.getString("history", null))
        assertEquals("list", main.prefs.getString("favorite", null))
        stopHistory()
        stopFavorite()
    }

    @Test fun separatePreferenceFilesWithSameKeyStayIndependent() {
        val first = MemoryPreferences()
        val second = MemoryPreferences()
        MediaLayoutStore(first.prefs, "layout", MediaListLayout.TWO).write(MediaListLayout.THREE)
        assertEquals(MediaListLayout.ONE,
            MediaLayoutStore(second.prefs, "layout", MediaListLayout.ONE).read())
        assertFalse(second.prefs.contains("layout"))
    }

    @Test fun twoSubscribersReceiveWritesFromEitherStoreAndExternalEditor() {
        val main = MemoryPreferences()
        val first = MediaLayoutStore(main.prefs, "layout", MediaListLayout.TWO)
        val second = MediaLayoutStore(main.prefs, "layout", MediaListLayout.TWO)
        val firstEvents = mutableListOf<MediaListLayout>()
        val secondEvents = mutableListOf<MediaListLayout>()
        val stopFirst = first.observe { firstEvents.add(it) }
        val stopSecond = second.observe { secondEvents.add(it) }
        first.write(MediaListLayout.THREE)
        second.write(MediaListLayout.ONE)
        main.prefs.edit().putString("layout", "cards").apply()
        main.prefs.edit().putString("unrelated", "list").apply()
        val expected = listOf(MediaListLayout.TWO, MediaListLayout.THREE, MediaListLayout.ONE, MediaListLayout.TWO)
        assertEquals(expected, firstEvents)
        assertEquals(expected, secondEvents)
        stopFirst()
        first.write(MediaListLayout.THREE)
        assertEquals(expected, firstEvents)
        assertEquals(expected + MediaListLayout.THREE, secondEvents)
        stopSecond()
        assertTrue(main.listeners.isEmpty())
    }

    @Test fun observeRereadsAfterMainAndLegacyListenerRegistration() {
        val main = MemoryPreferences()
        val legacy = MemoryPreferences()
        val store = MediaLayoutStore(main.prefs, "layout", MediaListLayout.TWO, legacy.prefs, "old")
        assertEquals(MediaListLayout.TWO, store.read())
        legacy.afterRegister = { legacy.putSilently("old", "list") }
        val events = mutableListOf<MediaListLayout>()
        val stop = store.observe { events.add(it) }
        // The migration's synchronous main-key event must not duplicate the initial emission.
        assertEquals(listOf(MediaListLayout.ONE), events)
        assertEquals("list", main.prefs.getString("layout", null))
        stop()

        val another = MemoryPreferences()
        val anotherStore = MediaLayoutStore(another.prefs, "layout", MediaListLayout.TWO)
        assertEquals(MediaListLayout.TWO, anotherStore.read())
        another.afterRegister = { another.putSilently("layout", "cards_3") }
        val anotherEvents = mutableListOf<MediaListLayout>()
        val stopAnother = anotherStore.observe { anotherEvents.add(it) }
        assertEquals(listOf(MediaListLayout.THREE), anotherEvents)
        stopAnother()
    }

    @Test fun legacyUpdatesMigrateOnlyUntilMainKeyExistsAndUnsubscribeRemovesBothListeners() {
        val main = MemoryPreferences()
        val legacy = MemoryPreferences()
        val store = MediaLayoutStore(main.prefs, "layout", MediaListLayout.THREE, legacy.prefs, "old")
        val events = mutableListOf<MediaListLayout>()
        val stop = store.observe { events.add(it) }
        assertEquals(1, main.listeners.size)
        assertEquals(1, legacy.listeners.size)
        legacy.prefs.edit().putString("unrelated", "cards").apply()
        assertFalse(main.prefs.contains("layout"))
        legacy.prefs.edit().putString("old", "list").apply()
        assertEquals(listOf(MediaListLayout.THREE, MediaListLayout.ONE), events)
        legacy.prefs.edit().putString("old", "cards").apply()
        assertEquals(listOf(MediaListLayout.THREE, MediaListLayout.ONE), events)
        stop()
        stop() // Unsubscribe is safe when disposal is repeated.
        assertTrue(main.listeners.isEmpty())
        assertTrue(legacy.listeners.isEmpty())
        main.prefs.edit().remove("layout").apply()
        legacy.prefs.edit().putString("old", "cards_3").apply()
        assertEquals(listOf(MediaListLayout.THREE, MediaListLayout.ONE), events)
        assertFalse(main.prefs.contains("layout"))
    }

    @Test fun keyRemovalAndClearNotificationsRefreshDefault() {
        val main = MemoryPreferences("layout" to "cards_3")
        val store = MediaLayoutStore(main.prefs, "layout", MediaListLayout.ONE)
        val events = mutableListOf<MediaListLayout>()
        val stop = store.observe { events.add(it) }
        main.prefs.edit().remove("layout").apply()
        store.write(MediaListLayout.TWO)
        main.prefs.edit().clear().apply()
        assertEquals(listOf(MediaListLayout.THREE, MediaListLayout.ONE, MediaListLayout.TWO, MediaListLayout.ONE), events)
        stop()
    }

    @Test fun samePreferenceFileCanHoldBothMainAndLegacyKeys() {
        val main = MemoryPreferences("old" to "cards")
        val store = MediaLayoutStore(main.prefs, "layout", MediaListLayout.THREE, main.prefs, "old")
        val events = mutableListOf<MediaListLayout>()
        val stop = store.observe { events.add(it) }
        assertEquals(1, main.listeners.size)
        assertEquals(listOf(MediaListLayout.TWO), events)
        assertEquals("cards", main.prefs.getString("old", null))
        main.prefs.edit().putString("old", "list").apply()
        assertEquals(listOf(MediaListLayout.TWO), events)
        stop()
        assertTrue(main.listeners.isEmpty())
    }

    @Test fun writePersistsCanonicalValuesForEveryLayout() {
        val main = MemoryPreferences()
        val store = MediaLayoutStore(main.prefs, "layout", MediaListLayout.TWO)
        for (layout in MediaListLayout.entries) {
            store.write(layout)
            assertEquals(layout.preference, main.prefs.getString("layout", null))
            assertEquals(layout, store.read())
        }
    }

    /** Only Android interfaces are loaded; all state and listener delivery live on the JVM. */
    private class MemoryPreferences(vararg initial: Pair<String, String?>) {
        private val values = initial.toMap().toMutableMap()
        val listeners = linkedSetOf<SharedPreferences.OnSharedPreferenceChangeListener>()
        var afterRegister: (() -> Unit)? = null
        var stringReads = 0
        val prefs: SharedPreferences = proxy { method, args ->
            when (method) {
                "contains" -> values.containsKey(args!![0] as String)
                "getString" -> {
                    stringReads++
                    values[args!![0] as String] ?: args[1]
                }
                "getAll" -> values.toMap()
                "edit" -> editor()
                "registerOnSharedPreferenceChangeListener" -> {
                    listeners.add(args!![0] as SharedPreferences.OnSharedPreferenceChangeListener)
                    val hook = afterRegister
                    afterRegister = null
                    hook?.invoke()
                    null
                }
                "unregisterOnSharedPreferenceChangeListener" -> {
                    listeners.remove(args!![0] as SharedPreferences.OnSharedPreferenceChangeListener)
                    null
                }
                else -> error("Unexpected SharedPreferences call: $method")
            }
        }

        fun putSilently(key: String, value: String) { values[key] = value }

        private fun editor(): SharedPreferences.Editor {
            val updates = linkedMapOf<String, String?>()
            val removals = linkedSetOf<String>()
            var clear = false
            lateinit var result: SharedPreferences.Editor
            fun applyChanges() {
                val before = values.toMap()
                if (clear) values.clear()
                removals.forEach { values.remove(it) }
                updates.forEach { (key, value) ->
                    if (value == null) values.remove(key) else values[key] = value
                }
                val changed = (before.keys + values.keys).filter { before[it] != values[it] }
                if (clear) notifyChanged(null)
                else changed.forEach { notifyChanged(it) }
            }
            result = proxy { method, args ->
                when (method) {
                    "putString" -> {
                        val key = args!![0] as String
                        updates[key] = args[1] as String?
                        removals.remove(key)
                        result
                    }
                    "remove" -> {
                        val key = args!![0] as String
                        removals.add(key)
                        updates.remove(key)
                        result
                    }
                    "clear" -> { clear = true; result }
                    "apply" -> { applyChanges(); null }
                    "commit" -> { applyChanges(); true }
                    else -> error("Unexpected Editor call: $method")
                }
            }
            return result
        }

        private fun notifyChanged(key: String?) {
            listeners.toList().forEach { it.onSharedPreferenceChanged(prefs, key) }
        }

        private inline fun <reified T> proxy(crossinline call: (String, Array<out Any?>?) -> Any?): T =
            Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { instance, method, args ->
                when (method.name) {
                    "equals" -> instance === args?.get(0)
                    "hashCode" -> System.identityHashCode(instance)
                    "toString" -> "MemoryPreferencesProxy"
                    else -> call(method.name, args)
                }
            } as T
    }
}

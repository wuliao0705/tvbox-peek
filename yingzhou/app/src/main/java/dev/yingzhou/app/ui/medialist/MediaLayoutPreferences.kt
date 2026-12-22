package dev.yingzhou.app.ui.medialist

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import dev.yingzhou.app.data.getStringSafe

/** Density values stay stable in preferences and are independent of display labels. */
internal enum class MediaListLayout(val preference: String, val columns: Int) {
    ONE("list", 1), TWO("cards_2", 2), THREE("cards_3", 3);

    companion object {
        fun fromPreference(value: String?, default: MediaListLayout = TWO): MediaListLayout = when (value?.lowercase()) {
            "list", "list_1", "1", "one" -> ONE
            "cards", "cards_2", "2", "two" -> TWO
            "cards_3", "3", "three" -> THREE
            else -> default
        }
    }
}

/** Owns persisted values, one-way migration and live updates independently of Compose. */
internal class MediaLayoutStore(
    private val prefs: SharedPreferences,
    private val key: String,
    private val default: MediaListLayout,
    private val legacy: SharedPreferences? = null,
    private val legacyKey: String? = null,
) {
    fun read(): MediaListLayout {
        if (prefs.contains(key)) return MediaListLayout.fromPreference(prefs.getStringSafe(key, null), default)
        val old = if (!legacyKey.isNullOrEmpty()) legacy?.getStringSafe(legacyKey, null) else null
        if (old != null) {
            val migrated = MediaListLayout.fromPreference(old, default)
            write(migrated)
            return migrated
        }
        return default
    }

    fun write(layout: MediaListLayout) {
        prefs.edit().putString(key, layout.preference).apply()
    }

    fun observe(callback: (MediaListLayout) -> Unit): () -> Unit {
        var active = true
        var last: MediaListLayout? = null
        fun refresh() {
            val value = read()
            // Migration can synchronously notify the main listener; emit each value only once.
            if (active && value != last) {
                last = value
                callback(value)
            }
        }
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { store, changed ->
            if (active && ((store === prefs && (changed == key || changed == null)) ||
                    (store === legacy && !legacyKey.isNullOrEmpty() &&
                        (changed == legacyKey || changed == null) && !prefs.contains(key)))) {
                refresh()
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        if (legacy !== prefs) legacy?.registerOnSharedPreferenceChangeListener(listener)
        // Close the read-before-subscribe window, including changes during registration.
        refresh()
        return {
            active = false
            prefs.unregisterOnSharedPreferenceChangeListener(listener)
            if (legacy !== prefs) legacy?.unregisterOnSharedPreferenceChangeListener(listener)
        }
    }
}

/** Stores each screen independently and live-syncs mounted panes; optional migration is read once. */
@Composable
internal fun rememberMediaListLayout(
    preferenceFile: String,
    key: String,
    default: MediaListLayout,
    legacyPreferenceFile: String? = null,
    legacyKey: String? = null,
): Pair<MediaListLayout, (MediaListLayout) -> Unit> {
    val context = LocalContext.current.applicationContext
    val prefs = remember(context, preferenceFile) { context.getSharedPreferences(preferenceFile, Context.MODE_PRIVATE) }
    val legacy = remember(context, legacyPreferenceFile, legacyKey) {
        legacyPreferenceFile?.takeIf { !legacyKey.isNullOrEmpty() }
            ?.let { context.getSharedPreferences(it, Context.MODE_PRIVATE) }
    }
    val store = remember(prefs, key, default, legacy, legacyKey) {
        MediaLayoutStore(prefs, key, default, legacy, legacyKey)
    }
    var layout by remember(store) { mutableStateOf(store.read()) }
    DisposableEffect(store) {
        val unsubscribe = store.observe { layout = it }
        onDispose { unsubscribe() }
    }
    return layout to { value ->
        layout = value
        store.write(value)
    }
}

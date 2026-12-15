package dev.yingzhou.app.ui.drama

import android.content.Context
import dev.yingzhou.app.player.PlaybackDisplayOptions
import dev.yingzhou.app.player.PlaybackDisplayPreferences

internal const val DRAMA_DISPLAY_PREFS = "drama-display-v1"

/** Seed only absent short-drama values; never read or write the regular player's namespace. */
internal fun dramaDisplayPreferences(context: Context): PlaybackDisplayPreferences {
    val prefs = context.applicationContext.getSharedPreferences(DRAMA_DISPLAY_PREFS, Context.MODE_PRIVATE)
    val editor = prefs.edit()
    if (!prefs.contains("dm-font")) editor.putFloat("dm-font", 14f)
    if (!prefs.contains("dm-area")) editor.putFloat("dm-area", .35f)
    if (!prefs.contains("dm-density")) editor.putInt("dm-density", 12)
    editor.apply()
    return PlaybackDisplayPreferences(context, prefsName = DRAMA_DISPLAY_PREFS)
}

package dev.yingzhou.app.themes

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import org.json.JSONObject

/** Both import preview and the real app use this same color override path. */
object ThemeColors {
    fun encode(map: Map<String, Long>): String = if (map.isEmpty()) "" else JSONObject().apply {
        map.forEach { (key, color) -> put(key, "#%06X".format(java.util.Locale.ROOT, color and 0xffffff)) }
    }.toString()
    fun decode(text: String): Map<String, Long> = runCatching {
        if (text.isBlank()) emptyMap() else JSONObject(text).let { j ->
            j.keys().asSequence().filter { it in ThemeManifest.roles }.associateWith { key ->
                val v = j.getString(key); require(Regex("#[0-9a-fA-F]{6}").matches(v));0xff000000L or v.substring(1).toLong(16)
            }
        }
    }.getOrDefault(emptyMap())
    fun apply(base: ColorScheme, map: Map<String, Long>): ColorScheme {
        if (map.isEmpty()) return base
        fun c(role: String, original: Color) = map[role]?.let { Color(it.toInt()) } ?: original
        return base.copy(primary=c("primary",base.primary),onPrimary=c("onPrimary",base.onPrimary),
            primaryContainer=c("primaryContainer",base.primaryContainer),onPrimaryContainer=c("onPrimaryContainer",base.onPrimaryContainer),
            background=c("background",base.background),onBackground=c("onBackground",base.onBackground),
            surface=c("surface",base.surface),onSurface=c("onSurface",base.onSurface),
            surfaceVariant=c("surfaceVariant",base.surfaceVariant),onSurfaceVariant=c("onSurfaceVariant",base.onSurfaceVariant),
            outline=c("outline",base.outline),outlineVariant=c("outlineVariant",base.outlineVariant),
            surfaceTint=c("primary",base.surfaceTint),secondary=c("primary",base.secondary),onSecondary=c("onPrimary",base.onSecondary),
            secondaryContainer=c("primaryContainer",base.secondaryContainer),onSecondaryContainer=c("onPrimaryContainer",base.onSecondaryContainer),
            tertiary=c("primary",base.tertiary),onTertiary=c("onPrimary",base.onTertiary),
            tertiaryContainer=c("primaryContainer",base.tertiaryContainer),onTertiaryContainer=c("onPrimaryContainer",base.onTertiaryContainer),
            surfaceContainer=c("surface",base.surfaceContainer),surfaceContainerLow=c("surface",base.surfaceContainerLow),
            surfaceContainerHigh=c("surfaceVariant",base.surfaceContainerHigh),surfaceContainerHighest=c("surfaceVariant",base.surfaceContainerHighest),
            surfaceContainerLowest=c("background",base.surfaceContainerLowest))
    }
}

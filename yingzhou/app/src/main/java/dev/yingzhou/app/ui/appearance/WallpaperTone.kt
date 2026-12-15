package dev.yingzhou.app.ui.appearance

import android.graphics.BitmapFactory
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class WallpaperTone(val mean: Float, val darkPixel: Float, val lightPixel: Float)

internal fun wallpaperInkIsDark(tone: WallpaperTone, opacity: Float, scrim: Float, baseDark: Boolean): Boolean {
    val base = if (baseDark) .08f else .97f
    return ((tone.mean * opacity + base * (1f - opacity)) * (1f - scrim)) >= .46f
}

/** Sample a small software thumbnail off the UI thread. Never retain a full-size bitmap. */
@Composable
internal fun rememberWallpaperTone(path: String?): WallpaperTone? {
    val result by produceState<WallpaperTone?>(null, path) {
        value = null
        if (path == null) return@produceState
        value = withContext(Dispatchers.IO) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path, bounds)
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 96) sample *= 2
                val bitmap = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
                    ?: return@runCatching null
                try {
                    val values = ArrayList<Float>(256)
                    for (y in 0 until bitmap.height step maxOf(1, bitmap.height / 24)) {
                        for (x in 0 until bitmap.width step maxOf(1, bitmap.width / 24)) {
                            val p = bitmap.getPixel(x, y)
                            values += (.2126f * ((p ushr 16) and 255) + .7152f * ((p ushr 8) and 255) + .0722f * (p and 255)) / 255f
                        }
                    }
                    values.sort()
                    WallpaperTone(values.average().toFloat(), values[(values.size * .10f).toInt()],
                        values[(values.lastIndex * .90f).toInt()])
                } finally { bitmap.recycle() }
            }.getOrNull()
        }
    }
    return result
}

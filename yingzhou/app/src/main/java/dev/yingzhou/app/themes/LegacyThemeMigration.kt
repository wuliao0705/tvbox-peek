package dev.yingzhou.app.themes

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import dev.yingzhou.app.ui.appearance.AppearanceState
import dev.yingzhou.app.ui.appearance.AppearanceStore
import dev.yingzhou.app.ui.appearance.wallpaperSampleSize
import dev.yingzhou.app.ui.home.HomeThemeStore
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

/** Upgrade only. ThemeLibrary converts the legacy records to home-only snapshots before opening
 * the startup gate. An undo in 0.7 saved the *previous* key, not the key being applied. */
internal class LegacyThemeMigration(private val app: Context, private val items: List<LibraryTheme>) {
    private val themes = File(app.filesDir, "themes")
    private val appearance = File(app.filesDir, "appearance")

    fun migrate(active: String, pending: JSONObject?, undo: JSONObject?) {
        // If the old transaction was interrupted, recover to the selection in pending. A
        // snapshot of another package is not evidence of the user's original preferences.
        val key = pending?.optString("active") ?: active
        val record = if (pending != null && key.isEmpty()) pending else undo ?: return
        if (record.optString("active") != "") return
        val saved = record.optJSONObject("appearance") ?: return
        val store = AppearanceStore.get(app)
        val now = store.state.value
        val item = when {
            key.isNotEmpty() -> items.firstOrNull { it.key == key }
            pending == null -> null
            active.isNotEmpty() -> items.firstOrNull { it.key == active }
            // 0.7 wrote home before committing active. Do not guess from a generic palette.
            else -> items.singleOrNull { it.manifest.home == HomeThemeStore.get(app).state.value &&
                it.manifest.matchesColors(now) && it.manifest.matchesControls(now) }
        } ?: return
        val m = item.manifest
        val colors = m.matchesColors(now)
        val image = if (m.wallpaper == null) {
            now.wallpaperPath == null && colors && (m.light.isNotEmpty() || m.dark.isNotEmpty() || m.matchesControls(now))
        } else {
            val path = now.wallpaperPath
            path != null && sameWallpaper(File(item.folder, m.wallpaper), File(path))
        }
        // Palette selection in the app also clears BOTH overrides. Never restore just one
        // component of that group. Empty maps on a plain theme are weak evidence by themselves.
        val restoreColors = colors && (m.light.isNotEmpty() || m.dark.isNotEmpty() || (image && m.matchesControls(now)))
        val colorState = if (restoreColors) saved.colorsOrNull(now) ?: now else now
        val next = if (image) restoreWallpaper(record, saved, m, colorState) else colorState
        if (next == now) return
        // No importWallpaper/removeWallpaper: both can delete the currently selected file.
        // Check again under the lock used by AppearanceStore.update after any expensive IO.
        synchronized(store) {
            if (store.state.value == now) {
                check(store.update { next }) { "旧版个人外观恢复失败，请重试" }
            }
        }
    }

    private fun ThemeManifest.matchesColors(s: AppearanceState) = s.palette == palette &&
        s.customLight == ThemeColors.encode(light) && s.customDark == ThemeColors.encode(dark)

    private fun ThemeManifest.matchesControls(s: AppearanceState) = s.themeMode == mode && s.fontScale == fontScale &&
        s.bottomBarStyle == navigation && s.wallpaperOpacity == wallpaperOpacity &&
        s.wallpaperBlur == wallpaperBlur && s.wallpaperScrim == wallpaperScrim

    private fun JSONObject.colorsOrNull(s: AppearanceState): AppearanceState? = runCatching {
        val palette = getString("palette")
        require(palette in setOf("ocean", "slate", "teal"))
        fun color(key: String) = getString(key).also { text ->
            require(text.isEmpty() || ThemeColors.encode(ThemeColors.decode(text)) == text)
        }
        s.copy(palette = palette, customLight = color("light"), customDark = color("dark"))
    }.getOrNull()

    private fun restoreWallpaper(record: JSONObject, saved: JSONObject, m: ThemeManifest, s: AppearanceState): AppearanceState {
        // Missing fields in a damaged journal are not evidence of an empty wallpaper.
        val oldPath = saved.opt("wallpaper") as? String ?: return s
        val name = record.opt("wallpaperBackup") as? String ?: return s
        // 0.7 simply nulled the path for themes without art; the original may still exist.
        val path = when {
            oldPath.isEmpty() && name.isEmpty() -> null
            oldPath.isEmpty() -> return s
            else -> personalFile(oldPath, name)?.path ?: return s
        }
        fun effect(key: String, current: Float, applied: Float, max: Float): Float =
            saved.optDouble(key, Double.NaN).toFloat().takeIf { current == applied && it in 0f..max } ?: current
        return s.copy(wallpaperPath = path,
            wallpaperOpacity = effect("opacity", s.wallpaperOpacity, m.wallpaperOpacity, 1f),
            wallpaperBlur = effect("blur", s.wallpaperBlur, m.wallpaperBlur, 32f),
            wallpaperScrim = effect("scrim", s.wallpaperScrim, m.wallpaperScrim, .85f))
    }

    private fun personalFile(oldPath: String, name: String): File? {
        val original = File(oldPath)
        if (original.parentFile?.canonicalFile != appearance.canonicalFile ||
            !original.name.startsWith("wallpaper-") || original.extension != "jpg") return null
        if (original.isFile && original.canonicalFile == File(appearance.canonicalFile, original.name)) return original
        if (!name.startsWith("restore-") || !name.endsWith(".jpg") || '/' in name || '\\' in name) return null
        val backup = File(themes, name)
        if (!backup.isFile || backup.canonicalFile != File(themes.canonicalFile, name) ||
            backup.length() !in 1L..20L * 1024 * 1024) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(backup.path, bounds)
        if (bounds.outWidth !in 1..1920 || bounds.outHeight !in 1..1920) return null
        // Copy the already processed JPEG losslessly. Never overwrite an existing photo.
        check(appearance.isDirectory || appearance.mkdirs()) { "无法恢复个人壁纸目录" }
        val dest = File(appearance, "wallpaper-${UUID.randomUUID()}.jpg")
        backup.inputStream().use { input -> FileOutputStream(dest).use { input.copyTo(it); it.fd.sync() } }
        return dest
    }

    /** 0.7 re-encoded even PNG artwork on import. Neither path, effects nor timestamps are
     * proof. Only accept an exact byte match (original or the old JPEG-90 conversion). */
    private fun sameWallpaper(asset: File, current: File): Boolean = try {
        asset.isFile && asset.length() in 1L..ThemeArchive.MAX_ASSET.toLong() && current.isFile &&
            current.length() in 1L..20L * 1024 * 1024 && matchesDigest(asset, current)
    } catch (_: Exception) { false } catch (_: OutOfMemoryError) { false }

    private fun matchesDigest(asset: File, current: File): Boolean {
        fun digest(file: File): ByteArray {
            val hash = MessageDigest.getInstance("SHA-256")
            file.inputStream().buffered().use { input ->
                val buffer = ByteArray(16384)
                while (true) {
                    val size = input.read(buffer)
                    if (size < 0) break
                    hash.update(buffer, 0, size)
                }
            }
            return hash.digest()
        }
        val expected = digest(current)
        if (asset.length() == current.length() && digest(asset).contentEquals(expected)) return true
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(asset.path, bounds)
        val options = BitmapFactory.Options().apply { inSampleSize = wallpaperSampleSize(bounds.outWidth, bounds.outHeight) }
        val decoded = BitmapFactory.decodeFile(asset.path, options) ?: return false
        var scaled: Bitmap? = null
        try {
            val ratio = (1920f / max(decoded.width, decoded.height)).coerceAtMost(1f)
            scaled = if (ratio < 1f) Bitmap.createScaledBitmap(decoded,
                (decoded.width * ratio).roundToInt().coerceAtLeast(1),
                (decoded.height * ratio).roundToInt().coerceAtLeast(1), true) else decoded
            val hash = MessageDigest.getInstance("SHA-256")
            val sink = object : OutputStream() {
                override fun write(b: Int) = hash.update(b.toByte())
                override fun write(b: ByteArray, off: Int, len: Int) = hash.update(b, off, len)
            }
            return scaled.compress(Bitmap.CompressFormat.JPEG, 90, sink) && hash.digest().contentEquals(expected)
        } finally {
            if (scaled !== decoded) scaled?.recycle()
            decoded.recycle()
        }
    }
}

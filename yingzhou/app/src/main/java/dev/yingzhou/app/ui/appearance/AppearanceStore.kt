package dev.yingzhou.app.ui.appearance

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.IOException
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

/** Limits the actual stream, including providers that report an incorrect or unknown size. */
internal fun copyWallpaperBounded(input: InputStream, output: OutputStream, limit: Long = 20L * 1024 * 1024): Long {
    val buffer = ByteArray(16 * 1024)
    var total = 0L
    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        if (count == 0) continue
        total += count
        if (total > limit) throw IOException("图片超过 20 MiB，请选择较小图片")
        output.write(buffer, 0, count)
    }
    if (total == 0L) throw IOException("图片为空，请重新选择")
    return total
}

internal fun wallpaperSampleSize(width: Int, height: Int): Int {
    require(width > 0 && height > 0) { "图片格式不受支持" }
    var sample = 1
    while (max(width, height) / sample > 2048 ||
        (width.toLong() / sample) * (height.toLong() / sample) > 4_000_000) sample *= 2
    return sample
}

/** Owns only files/appearance/wallpaper-*.jpg. User source documents are never deleted. */
class AppearanceStore private constructor(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("appearance_v1", Context.MODE_PRIVATE)
    private val folder = File(app.filesDir, "appearance")
    private val imports = Mutex()
    private fun owned(path: String?): File? = path?.let { value -> runCatching {
        val file = File(value).canonicalFile
        file.takeIf { it.parentFile == folder.canonicalFile && it.name.startsWith("wallpaper-") && it.extension == "jpg" }
    }.getOrNull() }
    // A versioned one-time migration distinguishes the old implicit teal default from
    // teal explicitly chosen after this release. Keep all saved dark/light/system choices.
    private fun readPalette(): String {
        val versioned = prefs.getString("palette_schema", null) == "blue_white_v2"
        val saved = prefs.getString("palette", null)
        val palette = if (!versioned && (saved == null || saved == "teal")) "ocean" else saved ?: "ocean"
        if (!versioned) runCatching {
            prefs.edit().putString("palette", palette)
                .putString("palette_schema", "blue_white_v2").commit()
        }
        return palette
    }
    private fun read(): AppearanceState = runCatching {
        AppearanceState(
            themeMode = prefs.getString("theme", "light").orEmpty(),
            palette = readPalette(),
            fontScale = prefs.getFloat("font", .95f),
            bottomBarStyle = prefs.getString("bar", "liquid").orEmpty(),
            wallpaperPath = owned(prefs.getString("wallpaper", null))?.takeIf { it.isFile }?.path,
            wallpaperEnabled = migratedWallpaperEnabled(
                prefs.contains("wallpaper_enabled"), prefs.getBoolean("wallpaper_enabled", false),
                owned(prefs.getString("wallpaper", null))?.isFile == true),
            // Defaults affect missing keys only; even the old defaults saved by a user survive.
            wallpaperOpacity = prefs.getFloat("opacity", DEFAULT_WALLPAPER_OPACITY),
            wallpaperBlur = prefs.getFloat("blur", DEFAULT_WALLPAPER_BLUR),
            wallpaperScrim = prefs.getFloat("scrim", DEFAULT_WALLPAPER_SCRIM),
            customLight = prefs.getString("theme_light", "").orEmpty(),
            customDark = prefs.getString("theme_dark", "").orEmpty(),
            accent = prefs.getString("accent", "").orEmpty(),
            glassEnabled = prefs.getBoolean("glass", true),
            hiddenNav = dev.yingzhou.app.ui.NavTabs.parseHidden(
                prefs.getString("hidden_nav", "").orEmpty())).normalized()
    }.getOrDefault(AppearanceState())
    private val current = MutableStateFlow(read())
    val state: StateFlow<AppearanceState> = current.asStateFlow()
    private var persisted = current.value

    /** Slider preview avoids synchronous disk writes for every pointer event. */
    @Synchronized
    fun preview(transform: (AppearanceState) -> AppearanceState) {
        current.value = transform(current.value).normalized().let { next ->
            next.copy(wallpaperPath = owned(next.wallpaperPath)?.takeIf { it.isFile }?.path)
        }
    }

    @Synchronized
    fun persistPreview(): Boolean {
        if (update { it }) return true
        current.value = persisted
        return false
    }

    @Synchronized
    fun update(transform: (AppearanceState) -> AppearanceState): Boolean {
        val next = transform(current.value).normalized().let { state ->
            state.copy(wallpaperPath = owned(state.wallpaperPath)?.takeIf { it.isFile }?.path)
        }
        // Publish before disk I/O, so every collector sees the same selection immediately.
        // A failed durable write rolls the theme and the controls back together.
        current.value = next
        val saved = runCatching {
            prefs.edit().putString("theme", next.themeMode).putString("palette", next.palette)
                .putString("palette_schema", "blue_white_v2")
                .putFloat("font", next.fontScale).putString("bar", next.bottomBarStyle)
                .putString("wallpaper", next.wallpaperPath).putBoolean("wallpaper_enabled", next.wallpaperEnabled && next.wallpaperPath != null)
                .putFloat("opacity", next.wallpaperOpacity)
                .putFloat("blur", next.wallpaperBlur).putFloat("scrim", next.wallpaperScrim)
                .putString("theme_light", next.customLight).putString("theme_dark", next.customDark)
                .putString("accent", next.accent).putBoolean("glass", next.glassEnabled)
                .putString("hidden_nav", dev.yingzhou.app.ui.NavTabs.encodeHidden(next.hiddenNav)).commit()
        }.getOrDefault(false)
        if (saved) persisted = next else current.value = persisted
        return saved
    }

    @Synchronized
    fun removeWallpaper(): Boolean {
        val previous = owned(current.value.wallpaperPath)
        if (!update { it.copy(wallpaperPath = null) }) return false
        previous?.delete()
        return true
    }

    suspend fun importWallpaper(uri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        imports.withLock {
            var raw: File? = null
            var target: File? = null
            var decoded: Bitmap? = null
            var scaled: Bitmap? = null
            try {
                check(folder.isDirectory || folder.mkdirs()) { "无法创建背景目录" }
                raw = File.createTempFile("import-", ".tmp", folder)
                app.contentResolver.openInputStream(uri)?.use { input ->
                    raw.outputStream().use { output -> copyWallpaperBounded(input, output) }
                } ?: throw IOException("无法读取图片，请重新选择")
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(raw.path, bounds)
                val sample = wallpaperSampleSize(bounds.outWidth, bounds.outHeight)
                decoded = BitmapFactory.decodeFile(raw.path, BitmapFactory.Options().apply { inSampleSize = sample })
                    ?: throw IOException("图片解码失败")
                val ratio = (1920f / max(decoded.width, decoded.height)).coerceAtMost(1f)
                scaled = if (ratio < 1f) Bitmap.createScaledBitmap(decoded,
                    (decoded.width * ratio).roundToInt().coerceAtLeast(1),
                    (decoded.height * ratio).roundToInt().coerceAtLeast(1), true) else decoded
                target = File(folder, "wallpaper-${UUID.randomUUID()}.jpg")
                target.outputStream().use { output -> check(scaled.compress(Bitmap.CompressFormat.JPEG, 90, output)) { "图片保存失败" } }
                val savedPath = target.path
                synchronized(this@AppearanceStore) {
                    val previous = owned(current.value.wallpaperPath)
                    check(update { it.copy(wallpaperPath = savedPath, wallpaperEnabled = true) }) { "外观保存失败，请重试" }
                    previous?.delete()
                }
                target = null
                Result.success(Unit)
            } catch (e: Exception) {
                Result.failure(e)
            } catch (_: OutOfMemoryError) {
                Result.failure(IOException("图片过大，无法解码，请选择较小图片"))
            } finally {
                raw?.delete(); target?.delete()
                if (scaled !== decoded) scaled?.recycle()
                decoded?.recycle()
            }
        }
    }

    companion object {
        @Volatile private var instance: AppearanceStore? = null
        fun get(context: Context): AppearanceStore = instance ?: synchronized(this) {
            instance ?: AppearanceStore(context).also { instance = it }
        }
    }
}

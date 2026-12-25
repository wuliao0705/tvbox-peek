package dev.yingzhou.app.ui.appearance

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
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
import dev.yingzhou.app.data.getBooleanSafe
import dev.yingzhou.app.data.getFloatSafe
import dev.yingzhou.app.data.getStringSafe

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
        val versioned = prefs.getStringSafe("palette_schema", null) == "blue_white_v2"
        val saved = prefs.getStringSafe("palette", null)
        val palette = if (!versioned && (saved == null || saved == "teal")) "ocean" else saved ?: "ocean"
        if (!versioned) runCatching {
            // 初始化在主线程路径上，迁移标记用 apply 异步落盘，不同步等磁盘。
            prefs.edit().putString("palette", palette)
                .putString("palette_schema", "blue_white_v2").apply()
        }
        return palette
    }
    // 日夜模式：默认跟随系统。旧版隐式默认 light 已被整套保存落盘，
    // 无标记的存量 light 一次性迁到 system 并打标记；之后手动选择
    // （含再选浅色）带标记持久化，重启不回浅色。见 migratedThemeMode。
    private fun readThemeMode(): String {
        val versioned = prefs.getStringSafe("theme_schema", null) == "system_default_v2"
        val mode = migratedThemeMode(versioned, prefs.getStringSafe("theme", null))
        if (!versioned) runCatching {
            prefs.edit().putString("theme", mode)
                .putString("theme_schema", "system_default_v2").apply()
        }
        return mode
    }
    // 发现区块已删除：存量 hidden_nav 里的 recommend 归一化剔除。见 NavTabs.migratedHidden。
    private fun readHiddenNav(): Set<String> {
        val versioned = prefs.getStringSafe("hidden_nav_schema", null) == "recommend_hidden_v1"
        val hidden = dev.yingzhou.app.ui.NavTabs.migratedHidden(
            versioned, prefs.getStringSafe("hidden_nav", ""))
        if (!versioned) runCatching {
            prefs.edit()
                .putString("hidden_nav", dev.yingzhou.app.ui.NavTabs.encodeHidden(hidden))
                .putString("hidden_nav_schema", "recommend_hidden_v1").apply()
        }
        return hidden
    }
    // 逐字段独立读取：单个字段类型损坏只回退该字段，不整套外观回默认。
    private fun <T> field(default: T, read: () -> T): T = runCatching(read).getOrDefault(default)
    private fun read(): AppearanceState {
        val wallpaperFile = field<File?>(null) {
            owned(prefs.getStringSafe("wallpaper", null))?.takeIf { it.isFile } }
        return AppearanceState(
            themeMode = field("system") { readThemeMode() },
            palette = field("ocean") { readPalette() },
            fontScale = field(.95f) { prefs.getFloatSafe("font", .95f) },
            bottomBarStyle = field("liquid") { prefs.getStringSafe("bar", "liquid").orEmpty() },
            bottomBarLabelMode = field("icon-text") { prefs.getStringSafe("bar_label", "icon-text").orEmpty() },
            bottomBarIconSize = field("normal") { prefs.getStringSafe("bar_icon", "normal").orEmpty() },
            bottomBarSelectedTile = field(true) { prefs.getBooleanSafe("bar_tile", true) },
            wallpaperPath = wallpaperFile?.path,
            wallpaperEnabled = migratedWallpaperEnabled(
                field(false) { prefs.contains("wallpaper_enabled") },
                field(false) { prefs.getBooleanSafe("wallpaper_enabled", false) },
                wallpaperFile != null),
            wallpaperOpacity = field(DEFAULT_WALLPAPER_OPACITY) { prefs.getFloatSafe("opacity", DEFAULT_WALLPAPER_OPACITY) },
            wallpaperBlur = field(DEFAULT_WALLPAPER_BLUR) { prefs.getFloatSafe("blur", DEFAULT_WALLPAPER_BLUR) },
            wallpaperScrim = field(DEFAULT_WALLPAPER_SCRIM) { prefs.getFloatSafe("scrim", DEFAULT_WALLPAPER_SCRIM) },
            customLight = field("") { prefs.getStringSafe("theme_light", "").orEmpty() },
            customDark = field("") { prefs.getStringSafe("theme_dark", "").orEmpty() },
            accent = field("") { prefs.getStringSafe("accent", "").orEmpty() },
            glassEnabled = field(true) { prefs.getBooleanSafe("glass", true) },
            hiddenNav = field(emptySet()) { readHiddenNav() },
            blindRatingEnabled = field(false) { prefs.getBooleanSafe("blind_rating", false) }).normalized()
    }
    private val current = MutableStateFlow(read())
    val state: StateFlow<AppearanceState> = current.asStateFlow()
    private var persisted = current.value

    /** Slider preview avoids synchronous disk writes for every pointer event. */
    @Synchronized
    fun preview(transform: (AppearanceState) -> AppearanceState) {
        val before = current.value
        current.value = transform(before).normalized().let { next ->
            // 路径没变就不做 canonical/文件检查：滑杆拖动每帧都走这里。
            if (next.wallpaperPath == before.wallpaperPath) next
            else next.copy(wallpaperPath = owned(next.wallpaperPath)?.takeIf { it.isFile }?.path)
        }
    }

    // 离页提交走 Store 自有 IO 作用域：onDispose 在主线程同步 commit 会卡返回动画，
    // 页面作用域离页即取消也不能用。串行单线程保证与点击保存的先后顺序。
    private val writeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    fun persistPreviewAsync() {
        writeScope.launch { persistPreview() }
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
            prefs.edit().putString("theme", next.themeMode)
                .putString("theme_schema", "system_default_v2").putString("palette", next.palette)
                .putString("palette_schema", "blue_white_v2")
                .putFloat("font", next.fontScale).putString("bar", next.bottomBarStyle)
                .putString("bar_label", next.bottomBarLabelMode).putString("bar_icon", next.bottomBarIconSize)
                .putBoolean("bar_tile", next.bottomBarSelectedTile)
                .putString("wallpaper", next.wallpaperPath).putBoolean("wallpaper_enabled", next.wallpaperEnabled && next.wallpaperPath != null)
                .putFloat("opacity", next.wallpaperOpacity)
                .putFloat("blur", next.wallpaperBlur).putFloat("scrim", next.wallpaperScrim)
                .putString("theme_light", next.customLight).putString("theme_dark", next.customDark)
                .putString("accent", next.accent).putBoolean("glass", next.glassEnabled)
                .putString("hidden_nav", dev.yingzhou.app.ui.NavTabs.encodeHidden(next.hiddenNav))
                .putString("hidden_nav_schema", "recommend_hidden_v1")
                .putBoolean("blind_rating", next.blindRatingEnabled).commit()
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

    suspend fun importWallpaper(uri: Uri): Result<Unit> =
        importWallpaperStream { app.contentResolver.openInputStream(uri) }

    /** 网络壁纸库下载后走同一导入链（限流 20MiB、解码缩放、启用）。 */
    suspend fun importWallpaperStream(open: () -> InputStream?): Result<Unit> = withContext(Dispatchers.IO) {
        imports.withLock {
            var raw: File? = null
            var target: File? = null
            var decoded: Bitmap? = null
            var scaled: Bitmap? = null
            try {
                check(folder.isDirectory || folder.mkdirs()) { "无法创建背景目录" }
                raw = File.createTempFile("import-", ".tmp", folder)
                open()?.use { input ->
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
                // 缩放完成后原图不再需要，压缩期间不让两张大位图同时占内存。
                if (scaled !== decoded) { decoded.recycle(); decoded = null }
                target = File(folder, "wallpaper-${UUID.randomUUID()}.jpg")
                target.outputStream().use { output -> check(scaled.compress(Bitmap.CompressFormat.JPEG, 90, output)) { "图片保存失败" } }
                val savedPath = target.path
                synchronized(this@AppearanceStore) {
                    val previous = owned(current.value.wallpaperPath)
                    check(update { it.copy(wallpaperPath = savedPath, wallpaperEnabled = true) }) { "外观保存失败，请重试" }
                    // 新文件已提交：先转移所有权再删旧图，删旧图抛异常也不能让
                    // finally 把已提交的新图删掉留下无效路径。
                    target = null
                    runCatching { previous?.delete() }
                }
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

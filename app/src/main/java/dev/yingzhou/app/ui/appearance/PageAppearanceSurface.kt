package dev.yingzhou.app.ui.appearance

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.ui.YzImmersiveBackdrop
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

internal val LocalPanelAlpha = compositionLocalOf { pageAppearanceAlpha(true, true) }

/** 面板透明度跟随壁纸真状态：无壁纸不透明，有壁纸 dense 面板 .42、普通面 .06。 */
@Composable
private fun resolvedAlpha(dense: Boolean): Float =
    pageAppearanceAlpha(LocalWallpaperActive.current, dense)

/** A local panel color; translucent over the wallpaper when one is active. */
@Composable
fun pageAppearanceColor(dense: Boolean = false,
    surface: Color = MaterialTheme.colorScheme.background): Color = surface.copy(
    alpha = resolvedAlpha(dense))

/** 根表面真正用到的壁纸字段投影：滑杆拖动只重组背景层，不牵动整页内容。 */
private data class WallpaperInputs(
    val path: String?,
    val opacity: Float,
    val blur: Float,
    val scrim: Float,
)

private fun AppearanceState.toWallpaperInputs() = WallpaperInputs(
    path = activeWallpaperPath, opacity = wallpaperOpacity,
    blur = wallpaperBlur, scrim = wallpaperScrim)

/**
 * 单槽解码缓存：根表面常驻，换图/开关壁纸不重复解码同一文件；
 * 键含修改时间与大小，同路径换内容（重新导入）不会命中旧图。
 */
private object WallpaperBitmapCache {
    private var key: String? = null
    private var bitmap: ImageBitmap? = null

    @Synchronized fun get(cacheKey: String): ImageBitmap? =
        if (key == cacheKey) bitmap else null

    @Synchronized fun put(cacheKey: String, value: ImageBitmap?) {
        key = cacheKey
        bitmap = value
    }
}

/**
 * 全页沉浸根表面：内容与底栏/安全区共用同一层背景。
 * 壁纸启用且有图（LocalWallpaperActive 为门，预览/短剧等本地关掉的
 * 子树不画）时，在主题氛围层之上、内容之下全屏铺满壁纸图
 * （Crop，alpha=wallpaperOpacity，blur=wallpaperBlur dp），再叠一层
 * 黑色 scrim（alpha=wallpaperScrim）保文字可读；图片在 IO 线程异步
 * 解码并缓存（导入时已限 1920px），解码失败只回退氛围背景不崩。
 * Modifier.blur 在 API<31 为 no-op（minSdk 24，与项目已有 blur 用法
 * 一致），低版本靠 opacity/scrim 兜底。dense=true（密集/预览页）
 * 不画壁纸、氛围收敛；普通页全强度。
 */
@Composable
fun PageAppearanceSurface(modifier: Modifier = Modifier, dense: Boolean = false,
    // 主界面/播放界面等不受壁纸影响的区域传 false：不铺图，只留主题氛围底。
    wallpaperEnabled: Boolean = true,
    pageSurface: Color = MaterialTheme.colorScheme.background,
    contentColor: Color = MaterialTheme.colorScheme.onBackground,
    content: @Composable BoxScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    // 日夜按实际底色亮度判定：主题把背景改深时，即使浅色模式也走夜间氛围，
    // 与 Theme.kt 系统栏图标的判定口径一致。
    val dark = pageSurface.luminance() < .5f
    val context = LocalContext.current
    val store = remember(context) { AppearanceStore.get(context) }
    val wallpaper by remember(store) {
        store.state.map { it.toWallpaperInputs() }.distinctUntilChanged()
    }.collectAsState(initial = store.state.value.toWallpaperInputs())
    val wallpaperPath = if (wallpaperEnabled && !dense && LocalWallpaperActive.current) wallpaper.path else null
    val bitmap by produceState<ImageBitmap?>(null, wallpaperPath) {
        val path = wallpaperPath
        if (path == null) {
            value = null
        } else {
            value = withContext(Dispatchers.IO) {
                runCatching {
                    val file = File(path)
                    val cacheKey = "$path|${file.lastModified()}|${file.length()}"
                    WallpaperBitmapCache.get(cacheKey) ?: BitmapFactory.decodeFile(path)
                        ?.asImageBitmap()
                        .also { WallpaperBitmapCache.put(cacheKey, it) }
                }.getOrNull()
            }
        }
    }
    Surface(modifier = modifier, color = pageSurface, contentColor = contentColor,
        tonalElevation = 0.dp) {
        Box(Modifier.fillMaxSize()) {
            YzImmersiveBackdrop(
                base = pageSurface,
                glow = colors.primary,
                secondaryGlow = colors.tertiary,
                dark = dark,
                modifier = Modifier.fillMaxSize(),
                intensity = if (dense) .55f else 1f,
            )
            // 日夜处理真接线（此前 wallpaperTreatment 只在单测里、从未消费）：
            // 夜间亮图自动压暗+黑遮罩+加模糊防刺眼；日间遮罩改白色提亮，
            // 黑遮罩压在浅色壁纸上只会把页眉文字区弄脏、对比更差。
            val treatment = wallpaperTreatment(dark, wallpaper.opacity,
                wallpaper.scrim, wallpaper.blur)
            val showing = wallpaperPath != null && bitmap != null
            if (showing) {
                Image(
                    bitmap = bitmap!!,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize().then(
                        if (treatment.blur > 0f) Modifier.blur(treatment.blur.dp) else Modifier),
                    contentScale = ContentScale.Crop,
                    alpha = treatment.opacity,
                )
                if (treatment.scrim > 0f) {
                    Box(Modifier.fillMaxSize().background(
                        (if (dark) Color.Black else Color.White)
                            .copy(alpha = treatment.scrim)))
                }
            }
            // 玻璃面板透明度跟随真壁纸状态：透出壁纸但保文字对比
            // （日 .80/夜 .86）；无壁纸/禁区/dense 恒不透明。
            CompositionLocalProvider(
                // 禁区/无图时下游（底栏等）也按无壁纸档，不透、不压暗。
                LocalWallpaperActive provides showing,
                LocalPanelAlpha provides if (showing) treatment.panelAlpha else 1f) {
                Box(Modifier.fillMaxSize(), content = content)
            }
        }
    }
}

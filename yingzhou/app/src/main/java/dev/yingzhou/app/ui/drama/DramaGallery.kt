package dev.yingzhou.app.ui.drama

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import dev.yingzhou.app.data.PlayGroup
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 08 图集识别：帖子图片/图集类线路不是播放线路，是图片集合。
 * 双条件：线路名特征 + 集地址图片特征；地址全是图片时不看线路名；
 * 线路名命中但地址是明确视频时不误判。规则通用，不认源名。
 */
internal object DramaGalleryRules {
    private val nameMarks = listOf(
        "帖子图片", "图集", "图片", "相册", "写真", "gallery", "photos", "photo", "images", "pics")
    private val imageExt = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "avif", "heic", "heif")
    private val videoExt = setOf("mp4", "m3u8", "mkv", "webm", "mov", "avi", "flv", "ts", "mpd")

    fun extensionOf(url: String): String {
        val clean = url.trim().substringBefore('#').substringBefore('?')
        val tail = clean.substringAfterLast('/', "")
        return tail.substringAfterLast('.', "").lowercase()
    }
    fun isImageUrl(url: String): Boolean =
        (url.startsWith("http://", true) || url.startsWith("https://", true)) &&
            extensionOf(url) in imageExt
    fun isVideoUrl(url: String): Boolean = extensionOf(url) in videoExt
    fun nameLooksGallery(name: String): Boolean {
        val n = name.lowercase()
        return nameMarks.any { n.contains(it) }
    }
    fun isGalleryGroup(group: PlayGroup): Boolean {
        val urls = group.episodes.map { it.url }.filter { it.isNotBlank() }
        if (urls.isEmpty()) return false
        val images = urls.count { isImageUrl(it) }
        val videos = urls.count { isVideoUrl(it) }
        if (videos > 0 && videos >= images) return false
        if (images == urls.size) return true
        // 名称命中且地址不明确是视频（token 型地址点开再探测还原）。
        // token 型地址无扩展名可判：名称命中且未被视频占多数（上方已排除）即图集。
        return nameLooksGallery(group.name)
    }
    /** 标题与简介重复：简介以标题开头时剥掉标题前缀，只显一份。 */
    fun introAfterTitle(title: String, content: String): String {
        val t = title.trim().trim('…', '。', ' ')
        var body = content.trim()
        val next = body.getOrNull(t.length)
        if (t.length >= 2 && body.startsWith(t) &&
            (t.length >= 4 || next == null || next in "。，, …：:")) {
            body = body.removePrefix(t).trimStart('。', '，', ',', ' ', '…', '：', ':')
        }
        return if (body == t) "" else body
    }
}

internal data class DramaGallery(
    val title: String,
    val groupName: String,
    val images: List<String>,
    val headers: Map<String, String> = emptyMap(),
)

/** 图集查看器：横滑翻页、双指缩放、页码、保存到相册。 */
@Composable
internal fun DramaGalleryViewer(gallery: DramaGallery, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var note by remember(gallery) { mutableStateOf("") }
    var saving by remember(gallery) { mutableStateOf(false) }
    val pager = rememberPagerState { gallery.images.size }
    var zoomed by remember(gallery) { mutableStateOf(false) }
    BackHandler { onClose() }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(pager, modifier = Modifier.fillMaxSize(), userScrollEnabled = !zoomed) { page ->
            var scale by remember(gallery, page) { mutableFloatStateOf(1f) }
            var offset by remember(gallery, page) { mutableStateOf(Offset.Zero) }
            LaunchedEffect(scale, pager.currentPage) {
                if (page == pager.currentPage) zoomed = scale > 1.01f
            }
            val state = rememberTransformableState { zoom, pan, _ ->
                scale = (scale * zoom).coerceIn(1f, 5f)
                offset = if (scale <= 1f) Offset.Zero else offset + pan
            }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                AsyncImage(
                    model = coil.request.ImageRequest.Builder(context)
                        .data(gallery.images[page])
                        .apply { gallery.headers.forEach { (k, v) -> setHeader(k, v) } }
                        .crossfade(true).build(),
                    contentDescription = "${gallery.title} 第${page + 1}张",
                    modifier = Modifier.fillMaxSize()
                        .graphicsLayer(scaleX = scale, scaleY = scale,
                            translationX = offset.x, translationY = offset.y)
                        .pointerInput(gallery, page) {
                            detectTapGestures(onDoubleTap = {
                                if (scale > 1.01f) { scale = 1f; offset = Offset.Zero }
                                else scale = 2.5f
                            })
                        }
                        .transformable(state),
                    contentScale = ContentScale.Fit)
            }
        }
        Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().statusBarsPadding()
            .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClose) {
                Icon(dev.yingzhou.app.ui.appGlyph("close"), "关闭图集", tint = Color.White)
            }
            Column(Modifier.weight(1f)) {
                Text(gallery.title, color = Color.White, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium)
                Text("${gallery.groupName} · 图集", color = Color.White.copy(alpha = .72f),
                    style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
            TextButton(enabled = !saving, onClick = {
                saving = true; note = ""
                scope.launch {
                    note = saveGalleryImage(context, gallery.images[pager.currentPage],
                        gallery.headers)
                    saving = false
                }
            }) { Text(if (saving) "保存中" else "保存图片", color = Color.White) }
        }
        Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
            .padding(bottom = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (note.isNotBlank()) Text(note, color = Color.White,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.clip(RoundedCornerShape(999.dp))
                    .background(Color.Black.copy(alpha = .55f))
                    .padding(horizontal = 14.dp, vertical = 6.dp))
            Text("${pager.currentPage + 1} / ${gallery.images.size}", color = Color.White,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(top = 8.dp).clip(RoundedCornerShape(999.dp))
                    .background(Color.Black.copy(alpha = .45f))
                    .padding(horizontal = 14.dp, vertical = 5.dp))
        }
    }
}

/** 保存当前图到系统相册（MediaStore，免存储权限）；失败如实返回原因。 */
private suspend fun saveGalleryImage(
    context: Context, url: String, headers: Map<String, String>): String =
    withContext(Dispatchers.IO) {
        runCatching {
            val ext = DramaGalleryRules.extensionOf(url).ifBlank { "jpg" }
            val mime = when (ext) {
                "png" -> "image/png"; "webp" -> "image/webp"; "gif" -> "image/gif"
                else -> "image/jpeg"
            }
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 15000; conn.readTimeout = 30000
            conn.setRequestProperty("User-Agent", "Mozilla/5.0")
            headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            val bytes = conn.inputStream.use { it.readBytes() }
            require(bytes.isNotEmpty()) { "图片为空" }
            val name = "yingzhou-${System.currentTimeMillis()}.$ext"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, mime)
                if (Build.VERSION.SDK_INT >= 29) {
                    put(MediaStore.Images.Media.RELATIVE_PATH,
                        Environment.DIRECTORY_PICTURES + "/映舟")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("相册写入失败")
            try {
                resolver.openOutputStream(uri)?.use { it.write(bytes) } ?: error("相册写入失败")
            } catch (e: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                throw e
            }
            if (Build.VERSION.SDK_INT >= 29) {
                values.clear(); values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            "已保存到相册"
        }.getOrElse { "保存失败：" + dev.yingzhou.app.diagnostics.HumanError.sanitize(it.message, "网络错误") }
    }

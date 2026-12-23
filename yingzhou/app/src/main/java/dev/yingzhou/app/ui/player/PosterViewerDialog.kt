package dev.yingzhou.app.ui.player

import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.ui.SvgIcon

/** Poster preview owns no player or source slot; dismissing it returns to the same playback. */
@Composable
internal fun PosterViewerDialog(vod: Vod, onDismiss: () -> Unit) {
    var scale by remember(vod.vodPic) { mutableFloatStateOf(1f) }
    var offset by remember(vod.vodPic) { mutableStateOf(Offset.Zero) }
    var failed by remember(vod.vodPic) { mutableStateOf(false) }
    var loading by remember(vod.vodPic) { mutableStateOf(vod.vodPic.isNotBlank()) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val posterRequest = remember(context, vod.vodPic, vod.vodPicHeaders) {
        dev.yingzhou.app.ui.imaging.CoverUrl.request(context, vod.vodPic,
            vod.vodPicHeaders, originalSize = true)
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false,
        decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(Color(0xF508101D)).statusBarsPadding().navigationBarsPadding()) {
            Box(Modifier.fillMaxSize().pointerInput(vod.vodPic) {
                detectTransformGestures { _, pan, zoom, _ ->
                    scale = (scale * zoom).coerceIn(1f, 5f)
                    val x = size.width * (scale - 1f) / 2
                    val y = size.height * (scale - 1f) / 2
                    offset = Offset((offset.x + pan.x).coerceIn(-x, x), (offset.y + pan.y).coerceIn(-y, y))
                }
            }.pointerInput(vod.vodPic) {
                detectTapGestures(onDoubleTap = { scale = if (scale > 1f) 1f else 2f; offset = Offset.Zero })
            }, contentAlignment = Alignment.Center) {
                if (vod.vodPic.isNotBlank()) AsyncImage(
                    model = posterRequest,
                    contentDescription = "${vod.vodName}完整封面", contentScale = ContentScale.Fit,
                    onLoading = { loading = true; failed = false },
                    onError = { loading = false; failed = true }, onSuccess = { loading = false; failed = false },
                    modifier = Modifier.fillMaxSize().graphicsLayer {
                        scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y
                    })
                if (loading) Column(horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    dev.yingzhou.app.ui.YzLoadingSpinner(size = 24.dp, color = Color.White)
                    Text("正在加载完整封面…", color = Color.White, style = MaterialTheme.typography.bodyMedium)
                }
                if (failed || vod.vodPic.isBlank()) Text("封面暂未加载，返回后可重新打开", color = Color.White,
                    modifier = Modifier.padding(24.dp), style = MaterialTheme.typography.bodyMedium)
            }
            // 优化53：顶栏压暗加深保标题可读，关闭/复位触控 ≥48；
            // 底部提示进胶囊，不裸浮在封面上。
            Row(Modifier.align(Alignment.TopCenter).fillMaxWidth()
                .background(Color.Black.copy(alpha = .72f)).padding(6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDismiss,
                    modifier = Modifier.size(48.dp)) {
                    SvgIcon("close", "关闭封面", tint = Color.White) }
                Text(vod.vodName, Modifier.weight(1f), color = Color.White, maxLines = 1,
                    style = MaterialTheme.typography.titleSmall)
                TextButton(onClick = { scale = 1f; offset = Offset.Zero },
                    modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("复位", color = Color.White) }
            }
            Text("双击或双指缩放",
                Modifier.align(Alignment.BottomCenter).padding(18.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = .64f))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                color = Color.White, style = MaterialTheme.typography.labelSmall)
        }
    }
}

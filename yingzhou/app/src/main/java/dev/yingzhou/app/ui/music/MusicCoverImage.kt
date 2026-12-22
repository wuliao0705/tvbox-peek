package dev.yingzhou.app.ui.music

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import dev.yingzhou.app.music.MusicCover
import dev.yingzhou.app.ui.SvgIcon
import dev.yingzhou.app.ui.imaging.CoverUrl

// 作者：无聊
// 封面真显示组件：按候选链逐条试（自带/raw picUrl -> 洛雪 pic ->
// 酷我），单条先走 CoverUrl 的 Referer 重试（防盗链图床），仍失败
// 自动切下一候选，全失败/无候选才显示占位图标，不再一片空白。
// 以前各处裸 AsyncImage(song.cover)：picUrl 字段没解析到、死链、
// 防盗链任何一环断了就是空白块。

@Composable
fun MusicCoverImage(
    candidates: List<String>,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    placeholderIcon: String = "music-note",
    placeholderSize: Dp = 36.dp,
    /** 某候选确认加载失败时回调（播放器据此剔除死链并回写本地库）。 */
    onCandidateFailed: ((String) -> Unit)? = null,
    /** 模糊氛围底传小值（如 160）只解码小图；0 = 按布局尺寸。 */
    targetPx: Int = 0,
) {
    // 统一走 MusicCover.candidates：归一/去重之外，http 图先试
    // https 同址再回落原址（此前 UI 直传候选绕过了升级，旧图床
    // http 封面在高版本 Android 上被明文策略拦成空白）。
    val urls = remember(candidates) { MusicCover.candidates(candidates) }
    // index = 当前候选，retry = 同候选的 Referer 重试档（CoverUrl attempt）。
    var index by remember(urls) { mutableIntStateOf(0) }
    var retry by remember(urls) { mutableIntStateOf(0) }
    // 优化24：占位面=静默玻璃底+水痕+弱图标（旧版裸图标浮在透明底，
    // 无封面时像破图）；真图成功后卸掉占位层（17 过度绘制口径）。
    var loaded by remember(urls) { mutableStateOf(false) }
    Box(modifier.background(
            MaterialTheme.colorScheme.surfaceContainerHigh
                .copy(alpha = .65f)),
        contentAlignment = Alignment.Center) {
        if (!loaded) {
            MusicWaterLines(
                Modifier.fillMaxSize(),
                MaterialTheme.colorScheme.primary)
            SvgIcon(placeholderIcon, null, Modifier.size(placeholderSize),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
                    .copy(alpha = .75f))
        }
        val url = urls.getOrNull(index)
        if (url != null) {
            val context = LocalContext.current
            AsyncImage(
                model = remember(context, url, retry, targetPx) {
                    CoverUrl.request(context, url, attempt = retry, targetPx = targetPx,
                        onError = {
                            if (retry == 0) {
                                retry = 1
                            } else {
                                onCandidateFailed?.invoke(url)
                                loaded = false
                                index += 1
                                retry = 0
                            }
                        })
                },
                contentDescription = contentDescription,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                onSuccess = { loaded = true },
            )
        }
    }
}

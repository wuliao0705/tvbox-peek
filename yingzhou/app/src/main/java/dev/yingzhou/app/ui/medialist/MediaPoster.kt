package dev.yingzhou.app.ui.medialist

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.yingzhou.app.ui.LocalThemeDark
import dev.yingzhou.app.ui.YzAlpha
import dev.yingzhou.app.ui.YzElevation
import dev.yingzhou.app.ui.YzShape
import dev.yingzhou.app.ui.YzWakeMark
import dev.yingzhou.app.ui.yzEdgeBrush
import dev.yingzhou.app.ui.yzSheenBrush

/**
 * 海报共享件（全 App 封面同源）：船头形裁切 + 渐变占位 + crossfade 渐入（关动画时关）
 * + 渐变描边压在图上 + 底缘压暗渐变（角标/叠字可读）+ 顶缘光泽。
 * 占位与真图同明暗节奏，列表滚动加载不闪白、不跳高（2:3 固定比）。
 */
@Composable
internal fun MediaPoster(pic: String, title: String, modifier: Modifier,
    badges: List<String> = emptyList()) {
    val c = MaterialTheme.colorScheme
    val dark = LocalThemeDark.current
    val shape = YzShape.prowPoster
    // 优化17：真图到后卸掉占位层。此前占位渐变+水痕+首字在真图底下
    // 永久参与绘制，海报墙每张多两层过度绘制；渐变刷也缓存不再逐次新建。
    var loaded by remember(pic) { androidx.compose.runtime.mutableStateOf(false) }
    val placeholderBrush = remember(c.primaryContainer, c.surfaceContainerHigh, c.surfaceContainer) {
        Brush.linearGradient(listOf(
            c.primaryContainer.copy(alpha = .60f),
            c.surfaceContainerHigh.copy(alpha = .88f),
            c.surfaceContainer.copy(alpha = .95f)))
    }
    val sheenBrush = remember(dark) { yzSheenBrush(dark) }
    val scrimBrush = remember {
        Brush.verticalGradient(listOf(
            Color.Transparent, Color.Black.copy(alpha = YzAlpha.scrim * .72f)))
    }
    val edgeBrush = remember(dark, c.primary, c.outlineVariant) {
        yzEdgeBrush(dark, c.primary, c.outlineVariant)
    }
    BoxWithConstraints(modifier.aspectRatio(2f / 3f)
        .shadow(YzElevation.card, shape, clip = false,
            ambientColor = c.primary.copy(alpha = if (dark) .28f else .18f),
            spotColor = c.primary.copy(alpha = if (dark) .22f else .14f))
        .clip(shape)
        // 占位渐变：主色容器斜切到容器色，图未到时也是完整的玻璃面。
        .then(if (loaded) Modifier else Modifier.background(placeholderBrush)),
        contentAlignment = Alignment.Center) {
        if (!loaded) Column(horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp)) {
            YzWakeMark(height = 15.dp, color = c.primary.copy(alpha = .60f))
            Text(title.take(2), style = MaterialTheme.typography.titleMedium.copy(
                    letterSpacing = 1.sp),
                fontWeight = FontWeight.Bold,
                color = c.onSurfaceVariant.copy(alpha = .85f), maxLines = 1)
        }
        if (pic.isNotBlank()) {
            val context = LocalContext.current
            var attempt by remember(pic) { mutableIntStateOf(0) }
            // 优化23：按实际布局宽分档解码（64dp 列表行走 180 档，
            // 标准网格仍 360 档与预取同键），不再恒定 360×540。
            val density = androidx.compose.ui.platform.LocalDensity.current.density
            val bucketW = PosterSizeRules.bucketWidthPx(maxWidth.value, density)
            AsyncImage(model = remember(context, pic, attempt, bucketW) {
                    // crossfade 走 CoverUrl 全局口径（系统关动画时关），不再请求级强开覆盖。
                    dev.yingzhou.app.ui.imaging.CoverUrl.request(context, pic, attempt = attempt,
                        onError = { if (attempt == 0) attempt = 1 })
                        .newBuilder()
                        .size(bucketW, PosterSizeRules.bucketHeightPx(bucketW)).build()
                },
                contentDescription = null, contentScale = ContentScale.Crop,
                onSuccess = { loaded = true },
                modifier = Modifier.fillMaxSize())
        }
        // 顶缘光泽 + 底缘压暗：图上叠玻璃反光与 scrim，角标白字恒可读。
        // 优化56 路C：两层叠 Box 合并为一个 drawBehind（海报墙每张
        // 少一个布局/绘制节点，滚动组合与绘制同省）；绘制内容与旧版
        // 逐项一致——全幅 sheen + 底部 40% scrim，顺序不变。
        Box(Modifier.matchParentSize().androidx.compose.ui.draw.drawBehind {
            drawRect(sheenBrush)
            // translate 后再画 scrim：渐变原点与旧 40% 高 Box 对齐，
            // 不平移会取到渐变尾段、底缘压暗过重。
            val scrimH = size.height * .40f
            withTransform({ translate(left = 0f, top = size.height - scrimH) }) {
                drawRect(scrimBrush,
                    size = androidx.compose.ui.geometry.Size(size.width, scrimH))
            }
        })
        // 渐变描边压在最上层：真图边缘也有玻璃框，与卡片同语言。
        Box(Modifier.matchParentSize()
            .border(1.dp, edgeBrush, shape))
        if (badges.isNotEmpty()) {
            // 窄缩略图(60dp 列表)只放一枚且限宽，避免双角标溢出被裁、盖满封面顶部。
            // maxWidth 是 BoxWithConstraintsScope 的，进 Row 后隐式接收者冲突，先捕获。
            val posterMaxWidth = maxWidth
            Row(Modifier.align(Alignment.TopStart).padding(6.dp).fillMaxWidth(.92f),
                horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                badges.take(if (posterMaxWidth < 90.dp) 1 else 2).forEach { badge ->
                    Text(badge, style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold, color = Color.White,
                        modifier = Modifier.weight(1f, fill = false)
                            .clip(YzShape.prowBadge)
                            .background(Brush.linearGradient(listOf(
                                Color.Black.copy(alpha = .62f),
                                c.primary.copy(alpha = .45f))))
                            .border(1.dp, Color.White.copy(alpha = .22f),
                                YzShape.prowBadge)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
internal fun MediaTitle(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium.copy(
            letterSpacing = (-0.1).sp, lineHeight = 20.sp),
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface, maxLines = 2,
        overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun MediaCaption(text: String) {
    if (text.isNotBlank()) Text(text, Modifier.padding(top = 3.dp),
        style = MaterialTheme.typography.labelSmall.copy(lineHeight = 16.sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .88f),
        maxLines = 2, overflow = TextOverflow.Ellipsis)
}

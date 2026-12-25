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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yingzhou.app.ui.LocalThemeDark
import dev.yingzhou.app.ui.YzElevation
import dev.yingzhou.app.ui.YzShape
import dev.yingzhou.app.ui.YzWakeMark
import dev.yingzhou.app.ui.yzEdgeBrush

/**
 * 海报共享件（全 App 封面同源）：统一 12dp 圆角 + 渐变占位 +
 * crossfade 渐入（关动画时关）+ 渐变描边。
 * 卡片图全图口径（哥哥 2026-12-25）：前景 Fit 完整显示全部内容
 * （不裁主体/海报片名），空边同图模糊氛围底填满；图内不铺底部
 * 渐变，画质/集数等徽章移到图外下方一行，不压海报关键文字，
 * 也不遮卡下方标题。占位与真图同明暗节奏（2:3 固定比不跳高）。
 */
@Composable
internal fun MediaPoster(pic: String, title: String, modifier: Modifier,
    badges: List<String> = emptyList(), badgeMinRows: Int = 0) {
    val c = MaterialTheme.colorScheme
    val dark = LocalThemeDark.current
    val shape = YzShape.prowPoster
    // 优化17：真图到后卸掉占位层。此前占位渐变+水痕+首字在真图底下
    // 永久参与绘制，海报墙每张多两层过度绘制；渐变刷也缓存不再逐次新建。
    var loaded by remember(pic) { androidx.compose.runtime.mutableStateOf(false) }
    // 无海报标题氛围占位（定稿预览）：强主色渐变+完整标题，不再浅灰空白卡。
    val placeholderBrush = remember(c.primary, c.tertiary) {
        Brush.linearGradient(listOf(
            c.primary.copy(alpha = .92f),
            c.tertiary.copy(alpha = .88f)))
    }
    val edgeBrush = remember(dark, c.primary, c.outlineVariant) {
        yzEdgeBrush(dark, c.primary, c.outlineVariant)
    }
    Column(modifier) {
    BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(2f / 3f)
        .shadow(YzElevation.card, shape, clip = false,
            ambientColor = c.primary.copy(alpha = if (dark) .28f else .18f),
            spotColor = c.primary.copy(alpha = if (dark) .22f else .14f))
        .clip(shape)
        // 占位渐变：主色容器斜切到容器色，图未到时也是完整的玻璃面。
        .then(if (loaded) Modifier else Modifier.background(placeholderBrush)),
        contentAlignment = Alignment.Center) {
        if (!loaded) Column(Modifier.padding(horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp)) {
            YzWakeMark(height = 13.dp, color = c.onPrimary.copy(alpha = .78f))
            Text(dev.yingzhou.app.ui.search.posterPlaceholderTitle(title),
                style = MaterialTheme.typography.titleSmall.copy(letterSpacing = .5.sp),
                fontWeight = FontWeight.Bold,
                color = c.onPrimary, maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
        if (pic.isNotBlank()) {
            val context = LocalContext.current
            var attempt by remember(pic) { mutableIntStateOf(0) }
            // 优化23：按实际布局宽分档解码（64dp 列表行走 180 档，
            // 标准网格仍 360 档与预取同键），不再恒定 360×540。
            val density = androidx.compose.ui.platform.LocalDensity.current.density
            val bucketW = PosterSizeRules.bucketWidthPx(maxWidth.value, density)
            CardArtworkImage(model = remember(context, pic, attempt, bucketW) {
                    // crossfade 走 CoverUrl 全局口径（系统关动画时关），不再请求级强开覆盖。
                    dev.yingzhou.app.ui.imaging.CoverUrl.request(context, pic, attempt = attempt,
                        onError = { if (attempt == 0) attempt = 1 })
                        .newBuilder()
                        .size(bucketW, PosterSizeRules.bucketHeightPx(bucketW)).build()
                },
                contentDescription = null,
                onSuccess = { loaded = true },
                modifier = Modifier.fillMaxSize())
        }
        // 渐变描边压在最上层：真图边缘也有玻璃框，与卡片同语言。
        Box(Modifier.matchParentSize()
            .border(1.dp, edgeBrush, shape))
    }
    // 徽章在图外下方全显（不截断）：不压海报片名/主体，不遮标题；
    // 样式/大小/排列/分组单枚开关由共享 BadgeRow+MediaBadges 真消费。
    if (badges.isNotEmpty() || badgeMinRows > 0) {
        // 网格等高：徽章区至少预留固定行高（单排 1 行/双排 2 行），
        // 无徽章的卡也占同样高度；徽章更多时整行一起长高不截断。
        val settings = dev.yingzhou.app.data.BadgeSettingsState.current.normalized()
        val rows = maxOf(badgeMinRows,
            if (settings.layout == dev.yingzhou.app.data.BadgeLayout.DOUBLE_ROW) 2 else 1)
        Box(Modifier.padding(top = 4.dp).fillMaxWidth()
            .heightIn(min = (rows * (settings.sizePx + 10)).dp)) {
            if (badges.isNotEmpty()) BadgeRow(badges, Modifier.fillMaxWidth())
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

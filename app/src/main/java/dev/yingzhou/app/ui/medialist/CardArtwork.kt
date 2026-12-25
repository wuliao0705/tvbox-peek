package dev.yingzhou.app.ui.medialist

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage

/**
 * 卡片图全图规则（哥哥 2026-12-25 定稿）：各卡片图重新设计，
 * 要能看到全部内容，下方文字不要被遮挡。
 *
 * 落法：前景图恒 [ContentScale.Fit] 完整显示（不裁主体/海报片名、
 * 不拉伸变形）；比例与卡框不一致留下的空边，用同一张图放大裁切
 * + 模糊 + 压暗作氛围底填满，不摆空白边。集数/正片/分类名/
 * 选集状态等文字一律移到图外下方，不再压海报底部；图内不再
 * 铺底部渐变 scrim 盖关键文字。
 */
internal object CardArtworkRules {
    /** 前景完整显示：恒 Fit，任何卡形都不裁切前景图。 */
    const val FOREGROUND_FIT = true

    /** 氛围底模糊半径（dp）：只作填边，不与前景抢主体。 */
    const val BACKDROP_BLUR_DP = 18

    /** 氛围底不透明度：压暗后前景完整图边缘一眼可分。 */
    const val BACKDROP_ALPHA = .55f

    /** 图内底部渐变高度占比：0 = 不铺，集数等文字已移到图外。 */
    const val BOTTOM_SCRIM_FRACTION = 0f

    /** 集数/正片/分类名等说明文字位置：恒在图外下方。 */
    const val CAPTION_BELOW_ARTWORK = true

    /**
     * Fit 后前景图在卡框内的实际尺寸（纯逻辑，可单测）：
     * 按原图比例完整塞进卡框，宽高都不超框、不裁切。
     * 入参非法（<=0）回 0 尺寸，调用方走占位。
     */
    fun fitSize(
        containerWidth: Float,
        containerHeight: Float,
        imageAspectRatio: Float,
    ): Pair<Float, Float> {
        if (containerWidth <= 0f || containerHeight <= 0f ||
            imageAspectRatio <= 0f || !imageAspectRatio.isFinite()
        ) return 0f to 0f
        val containerRatio = containerWidth / containerHeight
        return if (imageAspectRatio > containerRatio) {
            containerWidth to containerWidth / imageAspectRatio
        } else {
            containerHeight * imageAspectRatio to containerHeight
        }
    }
}

/**
 * 卡片全图：氛围底（同图 Crop+模糊+压暗填边）+ 前景 Fit 完整图。
 * [model] 可为 Coil ImageRequest 或地址字符串，前景与氛围底共用
 * 同一 model 走同一缓存键，不多下载一份。[onSuccess]/[onError]
 * 只挂前景，调用方据此卸占位/重试，语义与旧单图一致。
 * 调用方负责外层圆角裁切与占位层（本件只画图，不画文字）。
 */
@Composable
internal fun CardArtworkImage(
    model: Any?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    onSuccess: (() -> Unit)? = null,
    onError: (() -> Unit)? = null,
) {
    Box(modifier) {
        // 氛围底：同图放大裁切填满卡框，模糊压暗后只剩色调，
        // 前景完整图的空边不再是空白/纯色块。
        AsyncImage(
            model = model,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
                .blur(CardArtworkRules.BACKDROP_BLUR_DP.dp),
            alpha = CardArtworkRules.BACKDROP_ALPHA,
        )
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .18f)))
        // 前景：完整显示全部内容，不裁主体、不裁海报片名、不拉伸。
        AsyncImage(
            model = model,
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
            onSuccess = { onSuccess?.invoke() },
            onError = { onError?.invoke() },
        )
    }
}

package dev.yingzhou.app.ui.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import dev.yingzhou.app.ui.medialist.CardArtworkImage
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.ui.PosterPlaceholder
import dev.yingzhou.app.ui.YzMotion
import dev.yingzhou.app.ui.appearance.legibleInk

internal fun Color.legibleOn(base: Color) = Color(legibleInk(toArgb().toLong(), base.toArgb().toLong(), 4.5).toInt())

private val studioWhitespace = Regex("""\s+""")
private val studioFullYear = Regex(
    """^((?:18|19|20|21)\d{2})(?:年|[-/.](?:0?[1-9]|1[0-2])[-/.](?:0?[1-9]|[12]\d|3[01]))$"""
)

private fun studioField(value: String): String {
    val text = value.trim().replace(studioWhitespace, " ")
    return when {
        text.equals("null", ignoreCase = true) -> ""
        text.equals("n/a", ignoreCase = true) -> ""
        text == "--" -> ""
        else -> text
    }
}

private fun studioDisplayYear(value: String): String {
    val year = studioField(value)
    if (year == "0" || year == "0000") return ""
    return studioFullYear.matchEntire(year)?.groupValues?.get(1) ?: year
}

@Immutable
internal data class StudioDisplayCopy(
    val title: String,
    val remark: String,
    val meta: String,
    val heroMeta: String,
)

@Composable
internal fun rememberStudioCopy(vod: Vod): StudioDisplayCopy {
    return remember(
        vod.vodName,
        vod.vodRemarks,
        vod.subtitle,
        vod.typeName,
        vod.vodYear,
        vod.vodArea,
    ) {
        val title = studioField(vod.vodName).ifBlank { "未命名影片" }
        val remark = studioField(vod.vodRemarks).ifBlank {
            studioField(vod.subtitle)
        }
        val type = studioField(vod.typeName)
        val year = studioDisplayYear(vod.vodYear)
        val area = studioField(vod.vodArea)
        val meta = listOf(type, year, area)
            .filter { it.isNotBlank() && it !in remark && it != title }
            .distinct()
            .joinToString(" · ")
        val heroMeta = listOf(remark, type, year)
            .filter { it.isNotBlank() && it != title }
            .distinct()
            .joinToString(" · ")
        StudioDisplayCopy(
            title = title,
            remark = remark,
            meta = meta,
            heroMeta = heroMeta,
        )
    }
}

/**
 * 图片只承担装饰作用，片名和详情操作由外层卡片提供。
 * 请求状态和地址绑定，避免 Lazy 复用时沿用上一张海报的失败状态。
 */
@Composable
internal fun StudioPoster(
    model: String,
    title: String,
    modifier: Modifier = Modifier,
) {
    val c = MaterialTheme.colorScheme
    val address = remember(model) { model.trim() }
    val initials = remember(title) {
        title.take(4).dropLastWhile { it.isHighSurrogate() }.ifBlank { "映舟" }
    }
    val placeholderBrush = remember(c.surfaceVariant, c.surface) {
        Brush.verticalGradient(
            listOf(
                c.surfaceVariant.copy(alpha = .86f),
                c.surfaceVariant.copy(alpha = .52f),
                c.surface.copy(alpha = .82f),
            ),
        )
    }
    Box(
        modifier.background(c.surfaceVariant)
            .clearAndSetSemantics { },
    ) {
        key(address) {
            var ready by remember { mutableStateOf(false) }
            var failed by remember { mutableStateOf(false) }

            if (address.isBlank() || failed) {
                PosterPlaceholder(Modifier.fillMaxSize(), initials)
            } else {
                if (!ready) {
                    Box(
                        Modifier.fillMaxSize().background(placeholderBrush),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier.fillMaxWidth(.32f)
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(c.onSurfaceVariant.copy(alpha = .12f)),
                        )
                    }
                }
                // 卡片图全图：前景 Fit 完整显示，空边模糊氛围底填满。
                CardArtworkImage(
                    model = address,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    onSuccess = { ready = true },
                    onError = {
                        ready = false
                        failed = true
                    },
                )
            }
        }
    }
}

@Composable
internal fun StudioCard(vod: Vod, spec: HomeLayoutSpec, featured: Boolean, modifier: Modifier, open: () -> Unit) {
    val d = spec.detail
    val c = MaterialTheme.colorScheme
    val radius = d.n("cardRadius",spec.radiusDp.toFloat()).dp
    // 夜航船头形卡：主题 card 半径派生对角。
    val shape = remember(radius) { nightSailShape(radius) }
    val base = d.tint("cardFill", c.surface)
    val fill = if (d.has("cardFill")) base.copy(alpha = d.n("cardOpacity")) else Color.Transparent
    val pad = d.n("cardPaddingDp").dp
    val list = spec.cardStyle == "list"
    val overlay = !list && (spec.cardStyle == "overlay" || featured)
    val ratio = spec.coverAspectRatio
    val badge = d.s("badge")
    val copy = rememberStudioCopy(vod)
    val remark = copy.remark
    val meta = copy.meta
    val titleSize = dev.yingzhou.app.ui.medialist.PageDesignRules.cardTitleSp(d.n("cardTitleSp") * spec.fontScale * if (featured) 1.24f else 1f, featured)
    val metaSize = dev.yingzhou.app.ui.medialist.PageDesignRules.cardMetaSp(d.n("cardMetaSp") * spec.fontScale)
    val titleLines = when(d.s("cardLines")) { "three" -> 3; "two" -> 2; else -> 1 }
    val weight = when(d.s("cardWeight")) { "bold" -> FontWeight.Bold; "normal" -> FontWeight.Normal; else -> FontWeight.Medium }
    val border = if(spec.borderWidthDp > 0) Modifier.border(spec.borderWidthDp.dp,c.outline.copy(.32f),shape) else Modifier
    val interaction = remember(vod.vodId, vod.vodName) {
        MutableInteractionSource()
    }
    val pressed by interaction.collectIsPressedAsState()
    // 优化17：按压缩放只在图层阶段读，不逐帧重组整张卡。
    val pressScale = animateFloatAsState(
        targetValue = if (pressed) .982f else 1f,
        animationSpec = tween(durationMillis = if (pressed) YzMotion.pressIn else YzMotion.pressOut),
    )
    val effectiveBacking = fill.compositeOver(c.surface)
    // 优化46：全部卡形标题下方显示真实简介两行（主题 cardSynopsis 可调），
    // 元信息（类型·年份·地区）单独一行，不再拿 meta 冒充简介。
    val synopsis = remember(vod.vodContent, vod.vodActor, vod.vodDirector, vod.vodName) {
        CardSynopsisRules.synopsis(vod)
    }
    val synopsisLines = CardSynopsisRules.synopsisLines(d.s("cardSynopsis"))
    // overlay 大卡（杂志头条）信息压图底；普通 overlay 卡信息移到图下方，
    // 简介不遮海报、读得清（哥哥定简介在视频下方）。
    val overlayInArt = overlay && featured
    val shell = modifier.fillMaxWidth()
        .graphicsLayer {
            scaleX = pressScale.value
            scaleY = pressScale.value
        }
        .shadow(maxOf(d.n("cardShadowDp"), 3f).dp,shape)
        .clip(shape)
        .background(fill)
        .then(border)
        .clickable(
            interactionSource = interaction,
            indication = LocalIndication.current,
            role = Role.Button,
            onClickLabel = "查看详情",
            onClick = open,
        )
    val info: @Composable () -> Unit = {
        val ink = d.tint("cardInk",if(overlayInArt) Color.White else c.onSurface)
        val backing = if(overlayInArt) (if(ink.luminance()>.23f) Color.Black else Color.White) else effectiveBacking
        val stripBrush = remember(backing) {
            Brush.verticalGradient(
                0f to Color.Transparent,
                .26f to backing.copy(alpha = .48f),
                .64f to backing.copy(alpha = .78f),
                1f to backing.copy(alpha = .92f),
            )
        }
        val strip = if (overlayInArt) Modifier.background(stripBrush).padding(top=30.dp) else Modifier
        val horizontalPad = when {
            overlayInArt -> maxOf(pad, 8.dp)
            list -> maxOf(pad, 8.dp)
            else -> pad
        }
        val verticalPad = if (overlayInArt) maxOf(pad, 7.dp) else pad
        val titleInk = remember(ink, backing) { ink.legibleOn(backing) }
        val configuredMetaInk = d.tint("cardMetaInk",if (overlayInArt) ink else c.onSurfaceVariant)
        val metaInk = remember(configuredMetaInk, backing) {
            configuredMetaInk.legibleOn(backing)
        }
        Column(
            Modifier.fillMaxWidth().then(strip)
                .padding(horizontal = horizontalPad, vertical = verticalPad),
            verticalArrangement=Arrangement.spacedBy(3.dp),
        ) {
            if (overlayInArt && badge == "bottom" && remark.isNotBlank()) {
                Box(
                    Modifier.fillMaxWidth().padding(bottom = 2.dp),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    StudioBadge(remark, d)
                }
            }
            Text(copy.title,Modifier.fillMaxWidth(),fontSize=titleSize.sp,lineHeight=(titleSize*1.32f).sp,
                minLines = if (!overlayInArt && !list) titleLines else 1,
                maxLines=titleLines, fontWeight=weight, textAlign=d.align("cardAlign"),color=titleInk,overflow=TextOverflow.Ellipsis)
            if (meta.isNotBlank()) Text(meta, Modifier.fillMaxWidth(),fontSize=metaSize.sp,lineHeight=(metaSize*1.35f).sp,
                color=metaInk,
                maxLines=1, textAlign=d.align("cardAlign"),overflow=TextOverflow.Ellipsis)
            // 优化55 字号层级：简介比元信息大 1sp、行距更松、墨色取
            // 标题墨 82%——旧版两者同字号同色糊成一团，分不清哪行是简介。
            if (synopsisLines > 0 && synopsis.isNotBlank()) Text(synopsis, Modifier.fillMaxWidth(),
                fontSize=(metaSize + 1f).sp,lineHeight=((metaSize + 1f)*1.45f).sp,
                color=titleInk.copy(alpha = .82f),
                minLines=synopsisLines, maxLines=synopsisLines,
                textAlign=d.align("cardAlign"),overflow=TextOverflow.Ellipsis)
            if((badge=="below" || badge=="bottomEnd" || badge.isBlank()) && remark.isNotBlank() && !overlayInArt) StudioBadge(remark,d)
        }
    }
    val art: @Composable (Modifier) -> Unit = { frame ->
        Box(frame.clip(shape).background(c.surfaceVariant)) {
            StudioPoster(
                model = vod.vodPic,
                title = copy.title,
                modifier = Modifier.fillMaxSize(),
            )
            // 图内不铺底部渐变：集数/备注在图外下方，不压海报关键文字。
            if (vod.isFolder) FolderBadge(Modifier.align(Alignment.TopEnd).padding(5.dp))
            if (overlayInArt) Box(Modifier.align(Alignment.BottomStart)) { info() }
            if (remark.isNotBlank() && badge in setOf("topStart", "topEnd") &&
                !(overlayInArt && badge == "bottom")) {
                // 22轮23：备注角标配 topEnd 且是文件夹时改左上，
                // 不与固定右上的文件夹角标同角重叠。
                val anchor = when {
                    badge == "topStart" -> Alignment.TopStart
                    badge == "topEnd" && vod.isFolder -> Alignment.TopStart
                    badge == "topEnd" -> Alignment.TopEnd
                    else -> Alignment.BottomEnd
                }
                Box(
                    Modifier.align(anchor)
                        .padding(5.dp)
                        .widthIn(max = 180.dp),
                ) {
                    StudioBadge(remark,d)
                }
            }
        }
    }
    if(list) Row(shell.padding(6.dp),verticalAlignment=Alignment.CenterVertically) {
        art(Modifier.width(68.dp).aspectRatio(ratio)); Column(Modifier.weight(1f)) { info() }
    } else Column(shell) {
        val minHeight=if(overlayInArt) with(androidx.compose.ui.platform.LocalDensity.current) {
            val badgeHeight = if (remark.isNotBlank() && badge != "none") {
                (d.n("badgeSp") * 1.45f).sp.toDp() + 12.dp
            } else {
                0.dp
            }
            val descriptionHeight =
                (if (meta.isNotBlank()) (metaSize * 1.35f).sp.toDp() + 3.dp else 0.dp) +
                (if (synopsisLines > 0 && synopsis.isNotBlank())
                    ((metaSize + 1f) * 1.45f * synopsisLines).sp.toDp() + 3.dp else 0.dp)
            (titleSize * 1.32f * titleLines).sp.toDp() +
                descriptionHeight + badgeHeight +
                maxOf(pad, 7.dp) * 2 + 26.dp
        } else 0.dp
        if (overlayInArt) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val artRatio = if (featured) 2.15f else ratio
                val naturalHeight = maxWidth / artRatio
                art(
                    Modifier.fillMaxWidth()
                        .height(maxOf(minHeight, naturalHeight)),
                )
            }
        } else {
            art(Modifier.fillMaxWidth().heightIn(min=minHeight).aspectRatio(if(featured) 2.15f else ratio))
        }
        if (!overlayInArt) info()
    }
}

@Composable
private fun StudioBadge(value: String,d: HomeDetail) {
    val scheme = MaterialTheme.colorScheme
    val fill = d.tint("badgeFill", scheme.surfaceContainerHigh)
    val size=d.n("badgeSp").coerceIn(10f, 11.5f)
    val opacity = d.n("badgeOpacity")
    val shape = RoundedCornerShape(dev.yingzhou.app.ui.medialist.PageDesignRules.radiusDp(d.n("badgeRadiusDp"), dev.yingzhou.app.ui.medialist.PageDesignRules.RADIUS_BADGE_DP).dp)
    val ink = d.tint("badgeInk", scheme.onSurface).legibleOn(fill)
    val shadowColor = if (ink.luminance() > .23f) {
        Color.Black.copy(alpha = .62f)
    } else {
        Color.White.copy(alpha = .62f)
    }
    Text(value,Modifier.widthIn(max = 200.dp)
        .clip(shape)
        .background(fill.copy(opacity),shape)
        .padding(horizontal=d.n("badgePaddingDp").dp,vertical=3.dp),color=ink,
        style=MaterialTheme.typography.labelSmall.copy(
            shadow = Shadow(color = shadowColor, blurRadius = 3f),
        ),fontSize=size.sp,lineHeight=(size*1.3f).sp,
        fontWeight = FontWeight.Medium,
        maxLines=1,overflow=TextOverflow.Ellipsis)
}

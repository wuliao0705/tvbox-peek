package dev.yingzhou.app.ui.home

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import coil.compose.AsyncImage
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.ui.PosterPlaceholder
import dev.yingzhou.app.ui.appearance.legibleInk

internal fun Color.legibleOn(base: Color) = Color(legibleInk(toArgb().toLong(), base.toArgb().toLong(), 4.5).toInt())

@Composable
internal fun StudioCard(vod: Vod, spec: HomeLayoutSpec, featured: Boolean, modifier: Modifier, open: () -> Unit) {
    val d = spec.detail
    val c = MaterialTheme.colorScheme
    val radius = d.n("cardRadius",spec.radiusDp.toFloat()).dp
    val shape = RoundedCornerShape(radius)
    val base = d.tint("cardFill", c.surface)
    val fill = if (d.has("cardFill")) base.copy(alpha = d.n("cardOpacity")) else Color.Transparent
    val pad = d.n("cardPaddingDp").dp
    val list = spec.cardStyle == "list"
    val overlay = spec.cardStyle == "overlay" || featured
    val ratio = d.n("coverRatio", when (spec.cardStyle) {
        "square" -> 1f
        "landscape" -> 16f/9f
        else -> 2f/3f
    })
    val badge = d.s("badge")
    val remark = vod.vodRemarks.ifBlank { vod.subtitle }
    val meta = listOf(vod.typeName,vod.vodYear,vod.vodArea).filter { it.isNotBlank() && it !in remark }.distinct().joinToString(" · ")
    val titleSize = d.n("cardTitleSp") * spec.fontScale * if (featured) 1.24f else 1f
    val titleLines = when(d.s("cardLines")) { "three" -> 3; "two" -> 2; else -> 1 }
    val weight = when(d.s("cardWeight")) { "bold" -> FontWeight.Bold; "normal" -> FontWeight.Normal; else -> FontWeight.Medium }
    val border = if(spec.borderWidthDp > 0) Modifier.border(spec.borderWidthDp.dp,c.outline.copy(.32f),shape) else Modifier
    val shell = modifier.fillMaxWidth().shadow(d.n("cardShadowDp").dp,shape).clip(shape).background(fill).then(border).clickable(onClick=open)
    val info: @Composable () -> Unit = {
        val ink = d.tint("cardInk",if(overlay) Color.White else c.onSurface)
        val backing = if(overlay) (if(ink.luminance()>.23f) Color.Black else Color.White) else base
        val strip = if (overlay) Modifier.background(Brush.verticalGradient(listOf(Color.Transparent,backing.copy(.45f),backing.copy(.72f)))).padding(top=20.dp) else Modifier
        Column(Modifier.fillMaxWidth().then(strip).padding(horizontal = if (overlay || list) pad else 0.dp, vertical = pad),verticalArrangement=Arrangement.spacedBy(3.dp)) {
            Text(vod.vodName,Modifier.fillMaxWidth(),fontSize=titleSize.sp,lineHeight=(titleSize*1.32f).sp,
                maxLines=titleLines, fontWeight=weight, textAlign=d.align("cardAlign"),color=ink.legibleOn(backing),overflow=TextOverflow.Ellipsis)
            val desc = if (list) vod.vodContent.take(400).replace(Regex("<[^>]*>"),"").trim().ifBlank { meta } else meta
            if (desc.isNotBlank()) Text(desc, Modifier.fillMaxWidth(),fontSize=d.n("cardMetaSp").sp,lineHeight=(d.n("cardMetaSp")*1.35f).sp,
                color=d.tint("cardMetaInk",if (overlay) ink else c.onSurfaceVariant).legibleOn(backing),
                maxLines=if(list) 2 else 1, textAlign=d.align("cardAlign"),overflow=TextOverflow.Ellipsis)
            if(badge=="below" && remark.isNotBlank()) StudioBadge(remark,d)
        }
    }
    val art: @Composable (Modifier) -> Unit = { frame ->
        Box(frame.clip(shape).background(c.surfaceVariant)) {
            if(vod.vodPic.isBlank()) PosterPlaceholder(Modifier.fillMaxSize(),vod.vodName.take(4))
            else AsyncImage(vod.vodPic,null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
            if (overlay) Box(Modifier.align(Alignment.BottomStart)) { info() }
            if (remark.isNotBlank() && badge !in setOf("none","below")) {
                val anchor = when(badge) {
                    "topStart" -> Alignment.TopStart
                    "topEnd" -> Alignment.TopEnd
                    else -> Alignment.BottomEnd
                }
                val extra = if (overlay && badge=="bottom") with(androidx.compose.ui.platform.LocalDensity.current) {
                    (titleSize*1.32f*titleLines+(if(meta.isBlank()) 0f else d.n("cardMetaSp")*1.35f)).sp.toDp()+pad*2+6.dp
                } else 0.dp
                Box(Modifier.align(anchor).padding(bottom=extra).padding(5.dp)) { StudioBadge(remark,d) }
            }
        }
    }
    if(list) Row(shell.padding(6.dp),verticalAlignment=Alignment.CenterVertically) {
        art(Modifier.width(78.dp).aspectRatio(ratio)); Column(Modifier.weight(1f)) { info() }
    } else Column(shell) {
        val minHeight=if(overlay) with(androidx.compose.ui.platform.LocalDensity.current) {
            (titleSize*1.32f*titleLines+d.n("cardMetaSp")*1.4f+d.n("badgeSp")*1.45f).sp.toDp()+pad*2+38.dp
        } else 0.dp
        art(Modifier.fillMaxWidth().heightIn(min=minHeight).aspectRatio(if(featured) 2.15f else ratio))
        if (!overlay) info()
    }
}

@Composable
private fun StudioBadge(value: String,d: HomeDetail) {
    val fill = d.tint("badgeFill",Color.Black)
    val size=d.n("badgeSp")
    Text(value,Modifier.background(fill.copy(d.n("badgeOpacity")),RoundedCornerShape(d.n("badgeRadiusDp").dp))
        .padding(horizontal=d.n("badgePaddingDp").dp,vertical=3.dp),color=d.tint("badgeInk",Color.White).legibleOn(fill),
        style=MaterialTheme.typography.labelSmall.copy(shadow=Shadow.None),fontSize=size.sp,lineHeight=(size*1.3f).sp,
        maxLines=1,overflow=TextOverflow.Ellipsis)
}

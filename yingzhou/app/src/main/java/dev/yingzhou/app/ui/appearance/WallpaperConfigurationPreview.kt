package dev.yingzhou.app.ui.appearance

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import java.io.File

/** Deliberately bounded preview: personal imagery never becomes the studio page background. */
@Composable
internal fun WallpaperConfigurationPreview(path: String, opacity: Float, blur: Float, scrim: Float) {
    // 日夜一起适配：夜间预览压暗加遮罩，与保留壁纸参数的夜间处理一致。
    val treatment = wallpaperTreatment(
        dev.yingzhou.app.ui.LocalThemeDark.current, opacity, scrim, blur)
    Box(Modifier.fillMaxWidth().height(160.dp).clip(RoundedCornerShape(12.dp))
        .background(MaterialTheme.colorScheme.surfaceVariant)) {
        AsyncImage(model = File(path), contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.matchParentSize().alpha(treatment.opacity).blur(treatment.blur.dp))
        Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = treatment.scrim)))
        Text("壁纸预览", Modifier.align(Alignment.BottomStart).padding(12.dp)
            .background(Color.Black.copy(alpha=.65f), RoundedCornerShape(5.dp)).padding(horizontal=9.dp,vertical=5.dp),
            color=Color.White, style=MaterialTheme.typography.labelMedium)
    }
}

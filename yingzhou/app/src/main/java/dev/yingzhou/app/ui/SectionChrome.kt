package dev.yingzhou.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 各区块沉浸页头：强调线 + 大标题 + 弱化说明，右侧动作槽。
 * 层级靠字号跃升（24sp 大标题对 13.5sp 说明）、字重与留白拉开，
 * 顶部光晕从标题后透出，标题像浮在环境光里；不叠色块头卡。
 * eyebrow 可选（小字眉题，如专区名），不传则只有强调线，不编造文案。
 * 底部一条向右渐隐的发丝线收尾，把页头与滚动内容分层又不切断氛围。
 */
@Composable
fun YzPageHeader(
    title: String,
    subtitle: String = "",
    modifier: Modifier = Modifier,
    eyebrow: String = "",
    actions: @Composable () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    Column(
        // 顶部安全区在页头内兜底：safeDrawing 含挖孔；调用方已加 statusBarsPadding 时
        // inset 消费机制只补差额，不会重复垫高。漏加的调用方也不会被状态栏遮挡。
        modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
            .fillMaxWidth(),
    ) {
        Row(
            Modifier.fillMaxWidth()
                .padding(start = YzSpace.page, end = 10.dp, top = 16.dp, bottom = 12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.width(20.dp).height(4.dp)
                            .clip(RoundedCornerShape(YzRadius.chip))
                            .background(yzAccentBrush(colors.primary, colors.tertiary)),
                    )
                    if (eyebrow.isNotBlank()) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            eyebrow,
                            style = MaterialTheme.typography.labelMedium.copy(
                                letterSpacing = 1.2.sp,
                            ),
                            fontWeight = FontWeight.SemiBold,
                            color = colors.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Text(
                    title,
                    style = MaterialTheme.typography.displaySmall.copy(
                        letterSpacing = (-0.5).sp,
                    ),
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 8.dp),
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            // 动作与大标题首行对齐，不再沉到说明行高度。
            Box(Modifier.padding(top = 10.dp)) { actions() }
        }
        YzHairline(Modifier.padding(start = YzSpace.page, end = YzSpace.page))
    }
}

/**
 * 子页页头（返回 + 标题 + 计数/动作）：取代各页原生 TopAppBar 自绘。
 * 透明底让氛围光晕透出，返回键是统一玻璃圆钮，底部发丝线收尾；
 * 与 YzPageHeader 同边距、同安全区口径，一级/二级页头左缘对齐。
 * actions 为 RowScope，调用方直接放 YzIconButton/MediaAction 等动作钮。
 */
@Composable
fun YzSubPageHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    count: Int? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
            .fillMaxWidth(),
    ) {
        Row(
            Modifier.fillMaxWidth()
                .padding(start = YzSpace.chipGap, end = YzSpace.chipGap,
                    top = YzSpace.chipGap, bottom = YzSpace.chipGap),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(YzSpace.tight),
        ) {
            if (onBack != null) {
                YzIconButton("arrow", "返回", onBack)
            } else {
                Spacer(Modifier.width(YzSpace.itemGap))
            }
            Column(Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(YzSpace.chipGap),
                ) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (count != null) Text(
                        count.toString(),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                if (subtitle.isNotBlank()) Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            actions()
        }
        YzHairline(Modifier.padding(start = YzSpace.page, end = YzSpace.page))
    }
}

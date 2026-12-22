package dev.yingzhou.app.ui.appearance

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.ui.SvgIcon
import dev.yingzhou.app.ui.YzPageHeader
import dev.yingzhou.app.ui.YzAlpha
import dev.yingzhou.app.ui.YzElevation
import dev.yingzhou.app.ui.YzRadius
import dev.yingzhou.app.ui.YzSpace

/**
 * 专区页共享视觉层（音乐/HTML/短剧/收藏历史/外观/设置，作者：无聊）。
 *
 * 全 App 沉浸重构里这几页此前各写一套：实色 Card、surfaceVariant 灰块、
 * TopAppBar 平条、16dp 页边距、空态大小不一，拼在一起就是修修补补感。
 * 这里把唯一配方收拢，页面只调用、不再自绘：
 * - 玻璃卡：surfaceContainerLow→surface 纵向微渐变（.92 不透明，氛围
 *   背景只在卡外透出）+ outlineVariant 发丝描边 + YzRadius 圆角；
 * - 子页头：复用主页同源 YzPageHeader（强调线+眉题+大标题），返回收进
 *   右侧玻璃胶囊，与设置六分类页头同一口径，不再叠 TopAppBar 实色条；
 * - 空/错/载：同一玻璃光晕圆 + 标题/说明/行动按钮，日夜与短剧深色
 *   舞台都靠当前 colorScheme 自适应，不写死颜色。
 * 底栏避让仍由各页用 LocalBottomBarClearance 给滚动尾部留白，
 * 本文件不碰导航与播放逻辑。
 */

/** 玻璃卡表面修饰：给已有 Row/Column 套统一玻璃面，不改变其内部布局。 */
@Composable
fun Modifier.yzGlassCard(radius: Dp = YzRadius.card): Modifier {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(radius)
    // 与 YzGlassCard 同一配方：yzCardBrush 卡面 + YzAlpha 描边 + 主色微阴影，
    // 只是这里是 Modifier 形态（给已有 Row/Column 套面）且圆角可换 dock/chip。
    return this.shadow(YzElevation.card, shape, clip = false,
            ambientColor = colors.primary.copy(alpha = .18f),
            spotColor = colors.primary.copy(alpha = .14f))
        .clip(shape)
        .background(dev.yingzhou.app.ui.yzCardBrush(
            colors.surfaceContainerHigh, colors.surfaceContainer))
        .border(1.dp, colors.outlineVariant.copy(alpha = YzAlpha.border), shape)
}

/** 玻璃卡容器：可选整卡点击（48dp 以上触摸面由内容高度保证）。 */
@Composable
fun ZoneGlassCard(
    modifier: Modifier = Modifier,
    radius: Dp = YzRadius.card,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier.fillMaxWidth().yzGlassCard(radius)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier),
        content = content,
    )
}

/** 页头玻璃胶囊动作（返回/排序/导入等带字动作，与设置页头同形）。 */
@Composable
fun ZoneHeaderPill(label: String, icon: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(YzRadius.chip)
    Surface(
        onClick = onClick, shape = shape,
        color = colors.surfaceContainerHigh.copy(alpha = .55f),
        contentColor = colors.onSurface,
        modifier = Modifier.heightIn(min = 44.dp)
            .border(1.dp, colors.outlineVariant.copy(alpha = .55f), shape),
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SvgIcon(icon, null, Modifier.size(18.dp), tint = colors.primary)
            Text(label, style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * 专区子页头：紧凑 YzPageHeader（优化15），返回改左置图标钮
 * （与系统返回手势同侧，不再右侧大胶囊占宽），动作贴右缘。
 * onBack 为空时不显示返回（根页）。backLabel 作无障碍描述保留。
 */
@Composable
fun ZoneSubHeader(
    title: String,
    subtitle: String = "",
    eyebrow: String = "",
    onBack: (() -> Unit)? = null,
    backLabel: String = "返回",
    collapseFraction: Float = 0f,
    actions: @Composable () -> Unit = {},
) {
    YzPageHeader(
        title, subtitle, eyebrow = eyebrow, collapseFraction = collapseFraction,
        leading = {
            if (onBack != null) dev.yingzhou.app.ui.YzIconButton("arrow", backLabel, onBack)
        },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) { actions() }
    }
}

/**
 * 统一空/错/载状态（优化21 与 CommonUi 状态面对齐）：同一张玻璃状态卡、
 * 同一船头图标座（76dp prowSeat）、整宽主行动 + 弱次行动，不再自绘
 * 84dp 光晕圆 + 裸 M3 Button 与 EmptyBlock 两套面。
 * busy=true 时座内转加载圈且不显示按钮（加载态与空态同形不跳版）；
 * error=true 时座与图标走 error 色。深色舞台（短剧）靠当前 colorScheme
 * 自适应。嵌在列表尾部或整页居中都可用，整页由调用方居中。
 */
@Composable
fun ZoneEmptyState(
    title: String,
    hint: String = "",
    icon: ImageVector,
    modifier: Modifier = Modifier,
    busy: Boolean = false,
    error: Boolean = false,
    actionLabel: String = "",
    onAction: (() -> Unit)? = null,
    secondaryLabel: String = "",
    onSecondary: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val accent = if (error) colors.error else colors.primary
    Box(
        modifier.fillMaxWidth().padding(horizontal = YzSpace.page, vertical = 24.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        contentAlignment = Alignment.Center,
    ) {
        dev.yingzhou.app.ui.YzGlassCard(
            Modifier.fillMaxWidth().widthIn(max = 420.dp),
            contentPadding = YzSpace.statePadding, elevated = true,
        ) {
            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.size(76.dp)
                        .shadow(YzElevation.raised, dev.yingzhou.app.ui.YzShape.prowSeat,
                            clip = false,
                            ambientColor = accent.copy(alpha = YzAlpha.glow),
                            spotColor = accent.copy(alpha = YzAlpha.glow))
                        .clip(dev.yingzhou.app.ui.YzShape.prowSeat)
                        .background(Brush.radialGradient(listOf(
                            accent.copy(alpha = .26f), accent.copy(alpha = .07f))))
                        .border(1.dp, dev.yingzhou.app.ui.yzEdgeBrush(
                            dev.yingzhou.app.ui.LocalThemeDark.current, accent,
                            colors.outlineVariant),
                            dev.yingzhou.app.ui.YzShape.prowSeat),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.size(58.dp)
                            .clip(dev.yingzhou.app.ui.YzShape.prowSeat)
                            .border(1.dp, accent.copy(alpha = .28f),
                                dev.yingzhou.app.ui.YzShape.prowSeat)
                            .background(dev.yingzhou.app.ui.yzSheenBrush(
                                dev.yingzhou.app.ui.LocalThemeDark.current)),
                    )
                    if (busy) CircularProgressIndicator(
                        Modifier.size(28.dp), color = accent, strokeWidth = 2.5.dp,
                        trackColor = accent.copy(alpha = .16f))
                    else Icon(icon, null, Modifier.size(30.dp), tint = accent)
                }
                Spacer(Modifier.height(YzSpace.cardGap))
                Text(
                    title, style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { heading() },
                )
                if (hint.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        hint, style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant, textAlign = TextAlign.Center,
                    )
                }
                if (!busy && actionLabel.isNotBlank() && onAction != null) {
                    Spacer(Modifier.height(YzSpace.heroGap))
                    dev.yingzhou.app.ui.YzPrimaryButton(
                        actionLabel, onAction, Modifier.fillMaxWidth())
                }
                if (!busy && secondaryLabel.isNotBlank() && onSecondary != null) {
                    Spacer(Modifier.height(4.dp))
                    dev.yingzhou.app.ui.YzGhostButton(secondaryLabel, onSecondary)
                }
            }
        }
    }
}

/** 行内加载：小圈 + 弱化说明，列表尾部「加载更多」与忙碌行共用。 */
@Composable
fun ZoneLoadingRow(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = YzSpace.page, vertical = 16.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        Spacer(Modifier.size(10.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

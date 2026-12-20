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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
        modifier = Modifier.heightIn(min = 48.dp)
            .border(1.dp, colors.outlineVariant.copy(alpha = .55f), shape),
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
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
 * 专区子页头：YzPageHeader + 右侧动作槽 + 返回胶囊。
 * eyebrow 写所属专区（如「设置」），标题层级与主页/推荐/HTML 一致；
 * onBack 为空时不显示返回（根页）。actions 在返回胶囊左侧。
 */
@Composable
fun ZoneSubHeader(
    title: String,
    subtitle: String = "",
    eyebrow: String = "",
    onBack: (() -> Unit)? = null,
    backLabel: String = "返回",
    actions: @Composable () -> Unit = {},
) {
    YzPageHeader(title, subtitle, eyebrow = eyebrow) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            actions()
            if (onBack != null) ZoneHeaderPill(backLabel, "arrow", onBack)
        }
    }
}

/**
 * 统一空/错/载状态：玻璃光晕圆（84dp）+ 标题 + 说明 + 主/次行动。
 * busy=true 时圆内转加载圈且不显示按钮（加载态与空态同形不跳版）；
 * error=true 时光晕与图标走 error 色。嵌在列表尾部或整页居中都可用，
 * 整页时由调用方给 fillMaxSize 并居中，本组件只管自身排版。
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
    Column(
        modifier.fillMaxWidth()
            .padding(horizontal = 36.dp, vertical = 40.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(84.dp).clip(CircleShape)
                .background(Brush.radialGradient(listOf(
                    accent.copy(alpha = .20f),
                    colors.surfaceContainerHigh.copy(alpha = .35f),
                )))
                .border(1.dp, colors.outlineVariant.copy(alpha = .55f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (busy) CircularProgressIndicator(
                Modifier.size(30.dp), color = accent, strokeWidth = 2.5.dp)
            else Icon(icon, null, Modifier.size(34.dp), tint = accent)
        }
        Spacer(Modifier.height(18.dp))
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
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = onAction, modifier = Modifier.heightIn(min = 50.dp),
                shape = RoundedCornerShape(YzRadius.chip),
            ) { Text(actionLabel, fontWeight = FontWeight.SemiBold) }
        }
        if (!busy && secondaryLabel.isNotBlank() && onSecondary != null) {
            TextButton(onClick = onSecondary, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(secondaryLabel)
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

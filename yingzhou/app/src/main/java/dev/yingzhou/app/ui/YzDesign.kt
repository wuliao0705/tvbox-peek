package dev.yingzhou.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.Icon
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 全 App 设计令牌（沉浸升级）：页边距 18、区块间距拉开，圆角整体放大一档——
 * 大圆角 + 大留白是沉浸感的骨架，卡片浮在氛围背景上靠圆角与间距分层，
 * 不靠描边色块。页面只用这里的数值，避免各写一套造成土味参差。
 */
object YzSpace {
    /** 页面左右边距：页头、区块标题、内容列表三者必须同值，左缘才对齐。 */
    val page = 18.dp
    val sectionGap = 28.dp
    val cardGap = 14.dp
    val itemGap = 10.dp
    val tight = 4.dp
    /** 页头/主视觉与首个区块之间的呼吸距。 */
    val heroGap = 20.dp
    /** 卡片内边距（玻璃卡/分组卡统一）。 */
    val cardPadding = 16.dp
    /** 空/错/载状态卡内边距。 */
    val statePadding = 24.dp
    /** chip 行、按钮行横向间距。 */
    val chipGap = 8.dp
    /** 列表行纵向间距。 */
    val rowGap = 12.dp
}

/**
 * 圆角阶梯（全 App 唯一口径）：8 / 12 / 14 / 18 / 24 / 28 / 胶囊。
 * 页面出现 6/9/10/16/20/22dp 等阶梯外数值即视为自绘漂移，迁移时取最近档：
 * 小角标→xs、搜索框/小卡→small、控件/海报→control/poster、卡片→card、
 * 主视觉→hero、浮层/dock→sheet/dock、chip/按钮→chip。
 * MaterialTheme.shapes 由 Theme.kt 按同一阶梯派生，原生 M3 组件自动跟随。
 */
object YzRadius {
    /** 海报角标等微型标签。 */
    val badge = 4.dp
    /** 小缩略图、密集网格单元。 */
    val xs = 8.dp
    /** 搜索框、小卡、图标座（紧凑档）。 */
    val small = 12.dp
    val card = 18.dp
    val poster = 14.dp
    val chip = 999.dp
    val sheet = 28.dp
    /** 输入框/分段控件/快捷入口图标座等中型控件。 */
    val control = 14.dp
    /** 主视觉大卡/轮播/详情头图。 */
    val hero = 24.dp
    /** 悬浮玻璃 dock 与浮层。 */
    val dock = 28.dp
}

/**
 * 透明度令牌：玻璃、描边、发丝线、禁用态全 App 同值。
 * 日夜差异只在玻璃透度（夜间背景深、需更实才可读），其余共用。
 */
object YzAlpha {
    val glassLight = .78f
    val glassDark = .80f
    val frostedLight = .86f
    val frostedDark = .88f
    /** 玻璃卡/chip 描边。 */
    val border = .45f
    /** 分隔发丝线。 */
    val hairline = .35f
    /** 禁用态文字/图标。 */
    val disabled = .38f
    /** 海报上叠字/角标的压暗底。 */
    val scrim = .58f
}

/** 阴影阶梯：卡片轻浮、浮层/dock 高浮；颜色由调用方取主色低透明。 */
object YzElevation {
    val card = 3.dp
    val raised = 8.dp
}

/** 区块标题：标题左、弱化副题/动作右，层级靠字重与留白，不靠色块。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YzSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    actionLabel: String = "",
    onAction: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().padding(horizontal = YzSpace.page),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(YzSpace.itemGap),
    ) {
        // 区块锚点：主色渐变小竖条，与页头强调线同源，滚动中一眼定位新区块。
        Box(
            Modifier.width(4.dp).height(18.dp).clip(RoundedCornerShape(YzRadius.chip))
                .background(
                    Brush.verticalGradient(
                        listOf(colors.primary, lerp(colors.primary, colors.tertiary, .65f)))),
        )
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (subtitle.isNotBlank()) {
            Text(
                subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (actionLabel.isNotBlank() && onAction != null) {
            Text(
                actionLabel,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clip(RoundedCornerShape(YzRadius.chip))
                    .clickable(onClick = onAction)
                    .minimumInteractiveComponentSize().padding(horizontal = YzSpace.rowGap, vertical = YzSpace.itemGap),
            )
        }
    }
}

/** 克制标签：静默底色小字，选中才上强调色，不用描边大胶囊堆叠。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YzChip(label: String, selected: Boolean, modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null, enabled: Boolean = true, icon: String? = null) {
    val c = MaterialTheme.colorScheme
    val ink = if (selected) c.onPrimary else c.onSurfaceVariant
    Box(
        modifier
            .then(if (onClick != null) Modifier.minimumInteractiveComponentSize() else Modifier)
            .clip(RoundedCornerShape(YzRadius.chip))
            .background(
                if (selected) yzSelectedBrush(c.primary)
                else yzQuietBrush(c.surfaceContainerHigh, c.surfaceContainer))
            .border(1.dp,
                if (selected) Color.White.copy(alpha = .28f)
                else c.outlineVariant.copy(alpha = YzAlpha.border),
                RoundedCornerShape(YzRadius.chip))
            .then(if (onClick != null && enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .then(if (onClick != null) Modifier.semantics { this.selected = selected } else Modifier)
            .heightIn(min = 36.dp)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (icon != null) SvgIcon(icon, null, Modifier.size(16.dp),
                tint = if (enabled) ink else ink.copy(alpha = YzAlpha.disabled))
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (enabled) ink else ink.copy(alpha = YzAlpha.disabled),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 图标尺寸三档：行内 18 / 标准 22 / 页头与空态 26。触摸目标永远 ≥48，不随图标缩小。 */
object YzIcon {
    val inline = 18.dp
    val standard = 22.dp
    val header = 26.dp
    val touch = 48.dp
}

/**
 * 带标签快捷键（豆瓣/Archive 式宫格入口）：图标上、文字下，一眼知道去哪。
 * 取代无标签小图标横滑条——找不到入口、靠猜图标是土味与难用的主因。
 */
@Composable
fun YzQuickAction(
    icon: String,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    description: String = label,
    compact: Boolean = false,
) {
    val c = MaterialTheme.colorScheme
    Column(
        modifier.clip(RoundedCornerShape(YzRadius.card))
            .clickable(onClick = onClick)
            .semantics { contentDescription = description }
            .heightIn(min = if (compact) 52.dp else 60.dp)
            .padding(vertical = if (compact) 6.dp else 8.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 5.dp),
    ) {
        val seat = RoundedCornerShape(if (compact) YzRadius.small else YzRadius.control)
        Box(
            Modifier.size(if (compact) 36.dp else 44.dp).clip(seat)
                .background(
                    if (selected) yzSelectedBrush(c.primary)
                    else yzQuietBrush(c.surfaceContainerHigh, c.surfaceContainer))
                .border(1.dp,
                    if (selected) Color.White.copy(alpha = .28f)
                    else c.outlineVariant.copy(alpha = YzAlpha.border), seat),
            contentAlignment = Alignment.Center,
        ) {
            SvgIcon(icon, null, Modifier.size(if (compact) 19.dp else YzIcon.standard),
                tint = if (selected) c.onPrimary else c.onSurface)
        }
        Text(
            label,
            style = if (compact) MaterialTheme.typography.labelSmall
                else MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) c.onSurface else c.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 文字页签（下划线式）：一级视图切换用它，不用一排 FilterChip。
 * chip 只留给筛选条件；页签与筛选混排同形是层级混乱的来源。
 */
@Composable
fun YzTextTabs(
    labels: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    // 调用方已给页边距时传 0.dp，避免双重内边距使页签与内容左缘对不齐。
    horizontalPadding: Dp = YzSpace.page,
) {
    val c = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().selectableGroup().horizontalScroll(rememberScrollState())
            .padding(horizontal = horizontalPadding),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        labels.forEachIndexed { index, label ->
            val active = index == selected
            Box(
                Modifier.heightIn(min = YzIcon.touch)
                    .selectable(active, role = Role.Tab, onClick = { onSelect(index) }),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    Modifier.padding(vertical = 12.dp),
                    maxLines = 1,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    color = if (active) c.onSurface else c.onSurfaceVariant,
                )
                if (active) Box(
                    Modifier.align(Alignment.BottomCenter).width(26.dp).height(3.5.dp)
                        .clip(RoundedCornerShape(YzRadius.chip))
                        .background(yzAccentBrush(c.primary, c.tertiary)),
                )
            }
        }
    }
}

/** 评分：SVG 星 + 数字，替代各页手写的「★」字符（字形随字体漂移、大小不一）。 */
@Composable
fun YzRating(score: String, modifier: Modifier = Modifier, tint: Color? = null) {
    val color = tint ?: MaterialTheme.colorScheme.primary
    Row(
        modifier.semantics { contentDescription = "评分 $score" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        SvgIcon("favorite-filled", null, Modifier.size(14.dp), tint = color)
        Text(
            score,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = color,
            maxLines = 1,
        )
    }
}

/** 统一图标钮：48 触摸目标 + 22 图标 + 无障碍描述必填，杜绝 32/36dp 小钮误触。 */
@Composable
fun YzIconButton(
    icon: String,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selected: Boolean = false,
    tint: Color? = null,
) {
    val c = MaterialTheme.colorScheme
    val ink = tint ?: if (selected) c.primary else c.onSurfaceVariant
    Box(
        modifier.size(YzIcon.touch).clip(CircleShape)
            // 极淡玻璃盘：在氛围背景与海报上都立得住，又不抢内容。
            .background(
                if (selected) c.primaryContainer.copy(alpha = .72f)
                else c.surfaceContainerHigh.copy(alpha = .42f))
            .border(1.dp, c.outlineVariant.copy(alpha = YzAlpha.hairline), CircleShape)
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        SvgIcon(icon, null, Modifier.size(YzIcon.standard),
            tint = if (enabled) ink else ink.copy(alpha = YzAlpha.disabled))
    }
}

/** 分组小标题：设置/列表页的层级锚点，弱化小字 + 留白，不加色块。 */
@Composable
fun YzGroupLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.padding(start = YzSpace.page, end = YzSpace.page, top = 8.dp, bottom = 4.dp),
        style = MaterialTheme.typography.labelLarge.copy(letterSpacing = .6.sp),
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/**
 * 玻璃卡：全 App 内容卡的唯一面（分组/状态/列表卡共用）。
 * 渐变玻璃面 + 发丝描边 + 主色微阴影，浮在氛围背景上；
 * onClick 非空时整卡可点。页面不再自绘 clip+background+border 三件套。
 */
@Composable
fun YzGlassCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    contentPadding: Dp = YzSpace.cardPadding,
    content: @Composable () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(YzRadius.card)
    Box(
        modifier
            .shadow(YzElevation.card, shape, clip = false,
                ambientColor = c.primary.copy(alpha = .18f),
                spotColor = c.primary.copy(alpha = .14f))
            .clip(shape)
            .background(yzCardBrush(c.surfaceContainerHigh, c.surfaceContainer))
            .border(1.dp, c.outlineVariant.copy(alpha = YzAlpha.border), shape)
            .then(if (onClick != null && enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(contentPadding),
    ) { content() }
}

/**
 * 分段控件：玻璃轨道 + 选中胶囊（与 chip 同选中渐变）。
 * 二至四选一的互斥切换用它；多选筛选仍用 YzChip，页签仍用 YzTextTabs。
 */
@Composable
fun YzSegmented(
    labels: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    icons: List<String?> = emptyList(),
    // 工具栏内嵌时传 false：按内容宽，不等分拉满整行。
    fillWidth: Boolean = true,
) {
    val c = MaterialTheme.colorScheme
    val track = RoundedCornerShape(YzRadius.chip)
    Row(
        modifier.clip(track)
            .background(yzQuietBrush(c.surfaceContainerHigh, c.surfaceContainer))
            .border(1.dp, c.outlineVariant.copy(alpha = YzAlpha.border), track)
            .selectableGroup()
            .padding(YzSpace.tight),
        horizontalArrangement = Arrangement.spacedBy(YzSpace.tight),
    ) {
        labels.forEachIndexed { index, label ->
            val active = index == selected
            Box(
                Modifier.then(if (fillWidth) Modifier.weight(1f) else Modifier)
                    .heightIn(min = 44.dp)
                    .clip(track)
                    .then(if (active) Modifier.background(yzSelectedBrush(c.primary)) else Modifier)
                    .selectable(active, role = Role.RadioButton, onClick = { onSelect(index) })
                    .padding(horizontal = YzSpace.rowGap, vertical = YzSpace.itemGap),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    icons.getOrNull(index)?.let { glyph ->
                        SvgIcon(glyph, null, Modifier.size(16.dp),
                            tint = if (active) c.onPrimary else c.onSurfaceVariant)
                    }
                    Text(
                        label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (active) c.onPrimary else c.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** 主按钮：选中渐变胶囊 + 48 触摸目标，全 App 主行动同形。 */
@Composable
fun YzPrimaryButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: String? = null,
) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(YzRadius.chip)
    Box(
        modifier.heightIn(min = YzIcon.touch).clip(shape)
            .background(if (enabled) yzSelectedBrush(c.primary)
                else Brush.horizontalGradient(listOf(
                    c.surfaceContainerHigh.copy(alpha = .6f),
                    c.surfaceContainer.copy(alpha = .6f))))
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 20.dp, vertical = YzSpace.rowGap),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (icon != null) SvgIcon(icon, null, Modifier.size(YzIcon.inline),
                tint = if (enabled) c.onPrimary else c.onSurfaceVariant.copy(alpha = YzAlpha.disabled))
            Text(label, style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = if (enabled) c.onPrimary
                    else c.onSurfaceVariant.copy(alpha = YzAlpha.disabled),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** 次按钮（tonal）：静默玻璃胶囊 + 主色字，状态卡重试/空态行动共用。 */
@Composable
fun YzTonalButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(YzRadius.chip)
    Box(
        modifier.heightIn(min = YzIcon.touch).clip(shape)
            .background(yzQuietBrush(c.surfaceContainerHigh, c.surfaceContainer))
            .border(1.dp, c.outlineVariant.copy(alpha = YzAlpha.border), shape)
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 20.dp, vertical = YzSpace.rowGap),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = if (enabled) c.primary else c.onSurfaceVariant.copy(alpha = YzAlpha.disabled),
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** 文字按钮：无面主色字，弱行动（查看全部/取消类）用，不与主次按钮抢层级。 */
@Composable
fun YzGhostButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val c = MaterialTheme.colorScheme
    Box(
        modifier.heightIn(min = YzIcon.touch)
            .clip(RoundedCornerShape(YzRadius.chip))
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = YzSpace.cardPadding, vertical = YzSpace.rowGap),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = if (enabled) c.primary else c.onSurfaceVariant.copy(alpha = YzAlpha.disabled),
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * 发丝分隔线：两端渐隐，与页头收尾线同源。
 * 取代各页 HorizontalDivider 自配 alpha/粗细（0.5/1dp、.35/.4/.45 混用）。
 */
@Composable
fun YzHairline(modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    Box(
        modifier.fillMaxWidth().height(1.dp)
            .background(
                Brush.horizontalGradient(
                    listOf(
                        Color.Transparent,
                        c.outlineVariant.copy(alpha = YzAlpha.hairline + .15f),
                        Color.Transparent,
                    ),
                ),
            ),
    )
}

/** 图标钮 ImageVector 版：与 glyph 版同玻璃圆盘，供已持有 ImageVector 的调用方。 */
@Composable
fun YzIconButton(
    image: ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selected: Boolean = false,
    tint: Color? = null,
) {
    val c = MaterialTheme.colorScheme
    val ink = tint ?: if (selected) c.primary else c.onSurfaceVariant
    Box(
        modifier.size(YzIcon.touch).clip(CircleShape)
            .background(
                if (selected) c.primaryContainer.copy(alpha = .72f)
                else c.surfaceContainerHigh.copy(alpha = .42f))
            .border(1.dp, c.outlineVariant.copy(alpha = YzAlpha.hairline), CircleShape)
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(image, null, Modifier.size(YzIcon.standard),
            tint = if (enabled) ink else ink.copy(alpha = YzAlpha.disabled))
    }
}

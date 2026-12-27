package dev.yingzhou.app.ui.medialist

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yingzhou.app.data.BadgeLayout
import dev.yingzhou.app.data.BadgeSettingsState
import dev.yingzhou.app.data.BadgeStyle
import dev.yingzhou.app.ui.YzShape
import dev.yingzhou.app.ui.yzLiquidEdgeBrush
import dev.yingzhou.app.ui.yzLiquidGoldBrush
import dev.yingzhou.app.ui.yzLiquidQuietBrush
import dev.yingzhou.app.ui.yzLiquidSheenBrush

/**
 * 共享徽章行（2026-12-25 徽章全显示）：首页/搜索/推荐/卡片共用，
 * 真消费徽章设置——样式（液态玻璃/实心/描边）、大小（sizePx）、
 * 排列（单排横滑/双排按每行枚数分行/轮播横滑）、无识别隐藏。
 * 传入的徽章已由 MediaBadges 按分组/单枚开关/置顶过滤排序，
 * 这里一枚不截断；设置改动经 BadgeSettingsState 快照立即重组。
 */
@Composable
internal fun BadgeRow(
    badges: List<String>,
    modifier: Modifier = Modifier,
    accentFirst: Boolean = false,
    showEmptyPlaceholder: Boolean = false,
) {
    val settings = BadgeSettingsState.current.normalized()
    if (badges.isEmpty()) {
        if (showEmptyPlaceholder && !settings.hideWhenEmpty) Text(
            "无徽章识别",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .7f),
            modifier = modifier,
        )
        return
    }
    when (settings.layout) {
        BadgeLayout.SINGLE_ROW, BadgeLayout.CAROUSEL -> Row(
            modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            badges.forEachIndexed { index, badge ->
                BadgeChip(badge, accent = accentFirst && index == 0)
            }
        }
        BadgeLayout.DOUBLE_ROW -> Column(
            modifier,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            settings.rows(badges).forEachIndexed { rowIndex, row ->
                // 双排按枚数分行不按宽度：窄卡里一行徽章会溢出裁切，
                // 每行横滑兜底，徽章一枚不丢。
                Row(Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    row.forEachIndexed { index, badge ->
                        BadgeChip(badge,
                            accent = accentFirst && rowIndex == 0 && index == 0)
                    }
                }
            }
        }
    }
}

/** 单枚徽章芯片：样式/字号读徽章设置，accent 为主色强调（如来源）。 */
@Composable
internal fun BadgeChip(label: String, accent: Boolean = false) {
    val settings = BadgeSettingsState.current.normalized()
    val c = MaterialTheme.colorScheme
    val shape = YzShape.prowBadge
    // 液态玻璃：渐变基底+斜向受光+渐变高光描边，不再平涂半透明。
    val ink = when {
        accent -> c.onPrimary
        settings.style == BadgeStyle.OUTLINE -> c.onSurfaceVariant
        settings.style == BadgeStyle.SOLID -> c.onSurface
        else -> c.onSurface
    }
    Text(
        label,
        fontSize = settings.sizePx.sp,
        lineHeight = (settings.sizePx + 4).sp,
        fontWeight = FontWeight.SemiBold,
        color = ink,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.clip(shape)
            .background(when {
                accent -> yzLiquidGoldBrush(c)
                settings.style == BadgeStyle.SOLID ->
                    yzLiquidQuietBrush(c)
                settings.style == BadgeStyle.OUTLINE ->
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Transparent))
                else -> yzLiquidQuietBrush(c)
            })
            .background(yzLiquidSheenBrush())
            .border(1.dp, yzLiquidEdgeBrush(c, selected = accent), shape)
            .padding(horizontal = 5.dp, vertical = 2.dp),
    )
}

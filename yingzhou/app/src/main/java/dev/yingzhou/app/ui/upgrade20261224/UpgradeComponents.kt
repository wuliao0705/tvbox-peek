package dev.yingzhou.app.ui.upgrade20261224

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * UI 大升级少量新建 Compose 组件（只用现有依赖：compose ui + material3）。
 * 均为规则层的薄呈现：尺寸取自 [UiTokens20261224]，数据取自规则对象；
 * 未接线到现有页面，接线缺口见施工报告。
 */

/** 标题版卡：无封面/封面差时以标题排版 + 来源标识代替，不用模糊拉伸图充数。 */
@Composable
fun TitleCoverCard(
    spec: MetadataFallback.TitleCardSpec,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
            .padding(16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = spec.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            if (spec.showSourceBadge && spec.sourceLabel.isNotBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = spec.sourceLabel,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 双源评分徽标行：每源独立徽标带来源与量纲，不融合；空列表不占位。 */
@Composable
fun RatingBadgeRow(
    badges: List<MetadataFallback.RatingBadge>,
    modifier: Modifier = Modifier,
) {
    if (badges.isEmpty()) return
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        badges.forEach { badge ->
            Text(
                text = badge.displayText,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                maxLines = 1,
            )
        }
    }
}

/**
 * 子模块底栏壳：统一 64dp，本模块槽位 + 最右明文「返回主页」。
 * 槽位点击由接线方传入；返回主页走 [PageSpecs.returnHomeBehavior]。
 */
@Composable
fun ModuleBottomBar(
    spec: BottomBarLayoutSpec,
    onSlotClick: (String) -> Unit,
    onReturnHome: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(spec.heightDp.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        spec.slots.forEach { slot ->
            val isReturnHome = spec.hasReturnHome && slot == spec.returnHomeLabel
            TextButton(
                onClick = { if (isReturnHome) onReturnHome() else onSlotClick(slot) },
                modifier = Modifier.heightIn(min = UiTokens20261224.MIN_TOUCH_DP.dp),
            ) {
                Text(text = slot, maxLines = 1)
            }
        }
    }
}

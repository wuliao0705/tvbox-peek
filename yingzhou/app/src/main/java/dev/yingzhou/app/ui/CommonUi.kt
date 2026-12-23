package dev.yingzhou.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 全 App 状态面（加载/错误/空）：同一张船头玻璃状态卡、同一船头图标座、
 * 整宽主行动（拇指最大触摸面），
 * 页面只传文案与行动，不再自绘。fill=false 时只占内容高（嵌列表/分区内），
 * fill=true 时占满并居中。颜色全部取主题，日夜/换主题自动跟随。
 * 内页空状态口径（优化53）：整页空用 EmptyBlock、分区/列表内空用
 * InlineEmptyState，文案只写真实状态（如真实条目数为 0），行动按钮给
 * 真实下一步入口；状态卡横屏限宽 YzInnerSpec.dialogMaxWidth 居中。
 */
@Composable
private fun YzStateShell(
    fill: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    BoxWithConstraints(
        modifier.then(if (fill) Modifier.fillMaxSize() else Modifier.fillMaxWidth()),
    ) {
        // 限高容器（网格行 240dp 等）走紧凑档：收外边距与卡内边距，
        // 状态卡不溢出不裁切；全屏/大容器保持呼吸感。
        val bounded = maxHeight != androidx.compose.ui.unit.Dp.Infinity
        val compact = bounded && maxHeight < 300.dp
        Box(
            Modifier.then(if (fill && bounded) Modifier.fillMaxSize() else Modifier.fillMaxWidth())
                .padding(
                    horizontal = YzSpace.page,
                    vertical = if (compact) YzSpace.chipGap else YzSpace.statePadding,
                ),
            contentAlignment = Alignment.Center,
        ) {
            YzGlassCard(
                Modifier.widthIn(max = YzInnerSpec.dialogMaxWidth),
                contentPadding = if (compact) YzSpace.cardPadding else YzSpace.statePadding,
                elevated = true,
            ) {
                Column(
                    Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) { content() }
            }
        }
    }
}

/** 状态座共享壳：外圈渐变描边 + 内圈光晕 + 色影，空/错/载共用一面。 */
@Composable
private fun YzStateSeatShell(glow: Color, content: @Composable () -> Unit) {
    val c = MaterialTheme.colorScheme
    Box(
        Modifier.size(76.dp)
            .shadow(YzElevation.raised, YzShape.prowSeat, clip = false,
                ambientColor = glow.copy(alpha = YzAlpha.glow),
                spotColor = glow.copy(alpha = YzAlpha.glow))
            .clip(YzShape.prowSeat)
            .background(Brush.radialGradient(
                listOf(glow.copy(alpha = .26f), glow.copy(alpha = .07f))))
            .border(1.dp, yzEdgeBrush(LocalThemeDark.current, glow,
                c.outlineVariant), YzShape.prowSeat),
        contentAlignment = Alignment.Center,
    ) {
        // 内圈发丝环：双环层次让座像嵌在玻璃里的徽章而非平涂色块。
        Box(
            Modifier.size(58.dp).clip(YzShape.prowSeat)
                .border(1.dp, glow.copy(alpha = .28f), YzShape.prowSeat)
                .background(yzSheenBrush(LocalThemeDark.current)),
        )
        content()
    }
}

/** 状态图标座：船头形光晕座，空/错共用（错态换 error 色）。 */
@Composable
private fun YzStateIconSeat(icon: ImageVector, tint: Color, glow: Color) {
    YzStateSeatShell(glow) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(30.dp), tint = tint)
    }
}

@Composable
fun LoadingBlock(text: String = "加载中…", modifier: Modifier = Modifier, fill: Boolean = true) {
    val c = MaterialTheme.colorScheme
    // 微高容器（分页加载行 72dp）：只放转圈+文字，不塞状态卡。
    BoxWithConstraints(modifier) {
        if (maxHeight != androidx.compose.ui.unit.Dp.Infinity && maxHeight < 140.dp) {
            Row(
                Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                YzLoadingSpinner(size = YzSpinnerSize.inline)
                Spacer(Modifier.width(YzSpace.itemGap))
                Text(text, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            }
            return@BoxWithConstraints
        }
        YzStateShell(fill, Modifier.then(if (fill) Modifier.fillMaxSize() else Modifier.fillMaxWidth())) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        ) {
            YzStateSeatShell(c.primary) {
                YzLoadingSpinner()
            }
            Spacer(Modifier.height(YzSpace.cardGap))
            Text(
                text, style = MaterialTheme.typography.bodyMedium,
                color = c.onSurfaceVariant, textAlign = TextAlign.Center,
            )
        }
        }
    }
}

@Composable
fun ErrorBlock(
    message: String,
    detail: String = "",
    onRetry: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    fill: Boolean = true,
    // 统一错误模型差距2：次行动位（检查地址/换源/去配置），旧调用方不传不变。
    secondaryLabel: String = "",
    onSecondary: (() -> Unit)? = null,
    retryLabel: String = "重试",
) {
    val c = MaterialTheme.colorScheme
    YzStateShell(fill, modifier) {
        YzStateIconSeat(appGlyph("alert"), c.error, c.error)
        Spacer(Modifier.height(YzSpace.cardGap))
        Text(
            dev.yingzhou.app.diagnostics.HumanError.sanitize(message, "出了点问题"),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading(); liveRegion = LiveRegionMode.Assertive },
        )
        if (detail.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                dev.yingzhou.app.diagnostics.HumanError.sanitize(detail, ""),
                style = MaterialTheme.typography.bodySmall,
                color = c.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 6,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (onRetry != null) {
            Spacer(Modifier.height(YzSpace.heroGap))
            // 行动整宽落位：状态卡内最高频按键给最大触摸面，拇指不用瞄准。
            YzPrimaryButton(retryLabel, onRetry, Modifier.fillMaxWidth())
        }
        if (secondaryLabel.isNotBlank() && onSecondary != null) {
            Spacer(Modifier.height(YzSpace.itemGap))
            YzTonalButton(secondaryLabel, onSecondary, Modifier.fillMaxWidth())
        }
    }
}

@Composable
fun EmptyBlock(
    text: String,
    hint: String = "",
    icon: ImageVector = appGlyph("cloud-off"),
    modifier: Modifier = Modifier,
    actionLabel: String = "",
    onAction: (() -> Unit)? = null,
    fill: Boolean = true,
) {
    val c = MaterialTheme.colorScheme
    YzStateShell(fill, modifier) {
        YzStateIconSeat(icon, c.primary, c.primary)
        Spacer(Modifier.height(YzSpace.cardGap))
        Text(
            text, style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        if (hint.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                hint,
                style = MaterialTheme.typography.bodyMedium,
                color = c.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        // 空态自带下一步入口：整宽主行动，用户不必自己猜去哪添加/导入。
        if (actionLabel.isNotBlank() && onAction != null) {
            Spacer(Modifier.height(YzSpace.heroGap))
            YzPrimaryButton(actionLabel, onAction, Modifier.fillMaxWidth())
        }
    }
}

/**
 * 紧凑空态：嵌在列表/分区内部时用（不占满屏）。
 * 玻璃卡 + 图标座 + 标题/说明 + 可选行动按钮，一眼知道「这里空、点哪补」。
 */
@Composable
fun InlineEmptyState(
    title: String,
    hint: String = "",
    icon: ImageVector = appGlyph("cloud-off"),
    modifier: Modifier = Modifier,
    actionLabel: String = "",
    onAction: (() -> Unit)? = null,
) {
    val c = MaterialTheme.colorScheme
    YzGlassCard(modifier.fillMaxWidth(), contentPadding = YzSpace.cardPadding) {
        // 22轮20：窄卡且有行动按钮时按钮下移整行，说明不再被压成窄列。
        BoxWithConstraints {
        val narrowAction = maxWidth < 340.dp &&
            actionLabel.isNotBlank() && onAction != null
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(YzSpace.rowGap),
        ) {
            Box(
                Modifier.size(46.dp)
                    .shadow(YzElevation.card, YzShape.prowControl, clip = false,
                        ambientColor = c.primary.copy(alpha = .22f),
                        spotColor = c.primary.copy(alpha = .16f))
                    .clip(YzShape.prowControl)
                    .background(
                        Brush.radialGradient(
                            listOf(c.primary.copy(alpha = .24f), c.primary.copy(alpha = .06f)),
                        ),
                    )
                    .border(1.dp, yzEdgeBrush(LocalThemeDark.current, c.primary,
                        c.outlineVariant), YzShape.prowControl),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(YzIcon.standard),
                    tint = c.primary)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.semantics { heading() })
                if (hint.isNotBlank()) Text(
                    hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = c.onSurfaceVariant,
                )
            }
            if (!narrowAction && actionLabel.isNotBlank() && onAction != null) {
                YzTonalButton(actionLabel, onAction)
            }
        }
        if (narrowAction) Row(Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End) {
            YzTonalButton(actionLabel, onAction!!)
        }
        }
        }
    }
}

/** 封面占位块：图片加载失败时显示，避免列表高度跳动。玻璃渐变与卡面同源。 */
@Composable
fun PosterPlaceholder(modifier: Modifier = Modifier, label: String = "") {
    val c = MaterialTheme.colorScheme
    val shape = YzShape.prowPoster
    Box(
        modifier
            .shadow(YzElevation.card, shape, clip = false,
                ambientColor = c.primary.copy(alpha = .16f),
                spotColor = c.primary.copy(alpha = .12f))
            .clip(shape)
            // 占位渐变：主色容器斜切到容器色，与真海报同明暗节奏，加载不闪白。
            .background(Brush.linearGradient(listOf(
                c.primaryContainer.copy(alpha = .55f),
                c.surfaceContainerHigh.copy(alpha = .85f),
                c.surfaceContainer.copy(alpha = .92f))))
            .border(1.dp, yzEdgeBrush(LocalThemeDark.current, c.primary,
                c.outlineVariant), shape),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.matchParentSize().background(yzSheenBrush(LocalThemeDark.current)))
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            YzWakeMark(height = 16.dp, color = c.primary.copy(alpha = .55f))
            Spacer(Modifier.height(YzSpace.tight))
            Icon(
                appGlyph("film"),
                contentDescription = null,
                modifier = Modifier.size(YzIcon.standard),
                tint = c.onSurfaceVariant,
            )
            if (label.isNotBlank()) {
                Spacer(Modifier.height(YzSpace.tight))
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = c.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
fun LabelValueRow(label: String, value: String, modifier: Modifier = Modifier) {
    if (value.isBlank()) return
    Row(modifier.fillMaxWidth().padding(vertical = YzSpace.tight),
        verticalAlignment = Alignment.Top) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 1.sp),
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(64.dp).padding(top = 2.dp),
        )
        Text(value, style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f))
    }
}

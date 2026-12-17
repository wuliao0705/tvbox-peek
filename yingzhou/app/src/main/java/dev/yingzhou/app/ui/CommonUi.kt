package dev.yingzhou.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.FilledTonalButton
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** 统一的加载/错误/空态组件，避免每个页面各写一套。 */
@Composable
fun LoadingBlock(text: String = "加载中…", modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
            CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
            Spacer(Modifier.height(12.dp))
            Text(text, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun ErrorBlock(
    message: String,
    detail: String = "",
    onRetry: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(56.dp).clip(CircleShape)
                .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = .55f)),
                contentAlignment = Alignment.Center) {
                Icon(
                    dev.yingzhou.app.ui.appGlyph("alert"),
                    contentDescription = null,
                    modifier = Modifier.size(YzIcon.header),
                    tint = MaterialTheme.colorScheme.error,
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                dev.yingzhou.app.diagnostics.HumanError.sanitize(message, "出了点问题"),
                style = MaterialTheme.typography.titleSmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading(); liveRegion = LiveRegionMode.Assertive },
            )
            if (detail.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    dev.yingzhou.app.diagnostics.HumanError.sanitize(detail, ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (onRetry != null) {
                Spacer(Modifier.height(16.dp))
                FilledTonalButton(onClick = onRetry, modifier = Modifier.heightIn(min = YzIcon.touch)) { Text("重试") }
            }
        }
    }
}

@Composable
fun EmptyBlock(
    text: String,
    hint: String = "",
    icon: ImageVector = dev.yingzhou.app.ui.appGlyph("cloud-off"),
    modifier: Modifier = Modifier,
    actionLabel: String = "",
    onAction: (() -> Unit)? = null,
) {
    Box(modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(56.dp).clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .55f)),
                contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(YzIcon.header),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(12.dp))
            Text(text, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
            if (hint.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            // 空态自带下一步入口：用户不必自己猜去哪添加/导入。
            if (actionLabel.isNotBlank() && onAction != null) {
                Spacer(Modifier.height(16.dp))
                FilledTonalButton(onClick = onAction, modifier = Modifier.heightIn(min = YzIcon.touch)) { Text(actionLabel) }
            }
        }
    }
}

/**
 * 紧凑空态：嵌在列表/分区内部时用（不占满屏）。
 * 图标圆 + 标题/说明 + 可选行动按钮，一眼知道「这里空、点哪补」。
 */
@Composable
fun InlineEmptyState(
    title: String,
    hint: String = "",
    icon: ImageVector = dev.yingzhou.app.ui.appGlyph("cloud-off"),
    modifier: Modifier = Modifier,
    actionLabel: String = "",
    onAction: (() -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth()
            .clip(RoundedCornerShape(YzRadius.card))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .38f))
            .padding(horizontal = YzSpace.page, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(40.dp).clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .65f)),
            contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(YzIcon.inline),
                tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (hint.isNotBlank()) Text(
                hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (actionLabel.isNotBlank() && onAction != null) {
            FilledTonalButton(onClick = onAction, modifier = Modifier.heightIn(min = YzIcon.touch)) { Text(actionLabel) }
        }
    }
}

/** 封面占位块：图片加载失败时显示，避免列表高度跳动。 */
@Composable
fun PosterPlaceholder(modifier: Modifier = Modifier, label: String = "") {
    Box(
        modifier
            .clip(RoundedCornerShape(YzRadius.poster))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                dev.yingzhou.app.ui.appGlyph("film"),
                contentDescription = null,
                modifier = Modifier.size(YzIcon.standard),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (label.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
fun LabelValueRow(label: String, value: String, modifier: Modifier = Modifier) {
    if (value.isBlank()) return
    Row(modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(56.dp),
        )
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

package dev.yingzhou.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.diagnostics.EmptyKind
import dev.yingzhou.app.diagnostics.RetryScope
import dev.yingzhou.app.diagnostics.UiError
import dev.yingzhou.app.diagnostics.UiErrors

// 统一错误模型呈现（规范 §2/§5 差距 2/3）：ErrorBlock 扩次行动、
// 部分成功共享横幅、真空四分型。视觉与 CommonUi 状态卡同源，不另造一面。

/**
 * UiError 状态卡：标题/说明/主行动（按 retryScope）+ 次行动（如检查地址/换源）。
 * 不可重试不渲染假重试键；traceId 小字展示供报障引用。
 */
@Composable
fun UiErrorBlock(
    error: UiError,
    onPrimary: (() -> Unit)? = null,
    secondaryLabel: String = "",
    onSecondary: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    fill: Boolean = true,
) {
    val c = MaterialTheme.colorScheme
    Column(
        modifier.then(if (fill) Modifier.fillMaxWidth() else Modifier)
            .padding(horizontal = YzSpace.page, vertical = YzSpace.statePadding),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        YzGlassCard(Modifier.widthIn(max = 420.dp), elevated = true) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    error.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics {
                        heading(); liveRegion = LiveRegionMode.Assertive
                    },
                )
                if (error.detail.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        error.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = c.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
                if (error.sourceName.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "来源：${error.sourceName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
                val primary = error.primaryActionLabel
                if (primary.isNotBlank() && onPrimary != null) {
                    Spacer(Modifier.height(YzSpace.heroGap))
                    YzPrimaryButton(primary, onPrimary, Modifier.fillMaxWidth())
                }
                if (secondaryLabel.isNotBlank() && onSecondary != null) {
                    Spacer(Modifier.height(YzSpace.itemGap))
                    YzTonalButton(secondaryLabel, onSecondary, Modifier.fillMaxWidth())
                }
                Spacer(Modifier.height(YzSpace.itemGap))
                Text(
                    "编号 ${error.traceId}",
                    style = MaterialTheme.typography.labelSmall,
                    color = c.onSurfaceVariant,
                )
            }
        }
    }
}

/** 部分成功横幅：成功区照常呈现，横幅明示计数，主行动只重试失败部分。 */
@Composable
fun PartialSuccessBanner(
    successCount: Int,
    failureCount: Int,
    onRetryFailed: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    if (failureCount <= 0) return
    val c = MaterialTheme.colorScheme
    YzGlassCard(modifier.fillMaxWidth().padding(horizontal = YzSpace.page)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                UiErrors.partialSummary(successCount, failureCount),
                style = MaterialTheme.typography.bodySmall,
                color = c.onSurfaceVariant,
                modifier = Modifier.weight(1f)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
            if (onRetryFailed != null) {
                YzTonalButton("重试失败部分", onRetryFailed)
            }
        }
    }
}

/** 真空四分型状态卡：标题/说明/主行动随 EmptyKind，不再一句「暂无数据」。 */
@Composable
fun EmptyKindBlock(
    kind: EmptyKind,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    titleOverride: String = "",
    hintOverride: String = "",
) {
    EmptyBlock(
        text = titleOverride.ifBlank { kind.title },
        hint = hintOverride.ifBlank { kind.hint },
        modifier = modifier,
        actionLabel = if (onAction != null) kind.actionLabel else "",
        onAction = onAction,
    )
}

/** retryScope 是否该渲染主行动（NONE 不给假键）。 */
fun UiError.showsPrimaryAction(): Boolean = retryScope != RetryScope.NONE

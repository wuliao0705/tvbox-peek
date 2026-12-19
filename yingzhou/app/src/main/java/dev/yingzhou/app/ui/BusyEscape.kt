package dev.yingzhou.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.coroutines.delay

/** busy 连续锁住关闭的最长时长：超过后放行关闭，避免操作挂死时弹窗/页面无路可退。 */
const val BUSY_ESCAPE_TIMEOUT_MILLIS = 30_000L

const val BUSY_ESCAPE_HINT = "已等待超过 30 秒，可先关闭；操作可能仍在后台继续，结果以最新状态为准。"

/**
 * busy 逃生口：[busy] 连续为 true 满 30 秒后返回 true，调用方据此放行关闭
 * （onDismissRequest / 返回键 / 取消按钮），并展示 [BusyEscapeHint] 提示后台可能继续。
 * busy 变回 false（操作结束或新一轮操作开始）即重置计时，不跨操作累计。
 */
@Composable
fun rememberBusyEscape(busy: Boolean): Boolean {
    var escaped by remember { mutableStateOf(false) }
    LaunchedEffect(busy) {
        escaped = false
        if (busy) {
            delay(BUSY_ESCAPE_TIMEOUT_MILLIS)
            escaped = true
        }
    }
    return busy && escaped
}

/** 逃生口放行时的统一提示文案，只在 [rememberBusyEscape] 为 true 时展示。 */
@Composable
fun BusyEscapeHint(modifier: Modifier = Modifier) {
    Text(BUSY_ESCAPE_HINT, modifier = modifier,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

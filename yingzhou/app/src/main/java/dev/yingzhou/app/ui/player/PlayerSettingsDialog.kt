package dev.yingzhou.app.ui.player

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** Landscape-aware bounded sheet. Existing callback/content contracts are unchanged. */
@Composable
internal fun PlayerSettingsDialog(
    onDismissRequest: () -> Unit,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit = {},
) {
    Dialog(onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(8.dp)) {
            val landscape = maxWidth > maxHeight
            Surface(Modifier.align(if (landscape) Alignment.CenterEnd else Alignment.Center)
                .widthIn(max = 560.dp).fillMaxWidth().heightIn(max = 680.dp).fillMaxHeight(.96f),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surface, contentColor = MaterialTheme.colorScheme.onSurface) {
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                        CompositionLocalProvider(LocalTextStyle provides MaterialTheme.typography.titleMedium) { title() }
                    }
                    HorizontalDivider(thickness = .5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                    Box(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 20.dp, vertical = 6.dp)) {
                        CompositionLocalProvider(LocalTextStyle provides MaterialTheme.typography.bodyMedium) { text() }
                    }
                    HorizontalDivider(thickness = .5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                        dismissButton()
                        confirmButton()
                    }
                }
            }
        }
    }
}

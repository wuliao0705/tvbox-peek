package dev.yingzhou.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.themes.ThemeLibrary
import kotlinx.coroutines.CancellationException

/** Restore interrupted theme transactions before appearance or page state becomes visible. */
@Composable
fun ThemeStartupGate(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val library = remember(context) { ThemeLibrary.get(context) }
    var ready by remember(library) { mutableStateOf(false) }
    var failed by remember(library) { mutableStateOf(false) }
    var attempt by remember(library) { mutableIntStateOf(0) }
    LaunchedEffect(library, attempt) {
        failed = false
        try {
            if (attempt == 0) library.awaitLoaded() else library.retryRecovery()
            ready = true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }
    if (ready) {
        content()
        return
    }
    // This fixed startup surface deliberately does not collect a possibly partial appearance.
    MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF2563EB),
        background = Color(0xFFF5F8FF), onBackground = Color(0xFF172033))) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .systemBarsPadding().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center) {
            Text("映舟", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(20.dp))
            if (failed) {
                Text("外观恢复尚未完成", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text("恢复完成后进入首页，你的站源、历史和收藏仍保留。",
                    style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(20.dp))
                Button(onClick = { attempt++ }) { Text("重新恢复") }
            } else {
                CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp)
                Spacer(Modifier.height(16.dp))
                Text("正在准备外观…", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

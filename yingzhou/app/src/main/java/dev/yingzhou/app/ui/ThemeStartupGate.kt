package dev.yingzhou.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.themes.ThemeLibrary
import kotlinx.coroutines.CancellationException

/** Restore interrupted theme transactions before appearance or page state becomes visible. */
@Composable
fun ThemeStartupGate(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val library = remember(context) { ThemeLibrary.get(context) }
    var ready by remember(library) { mutableStateOf(false) }
    // R6 逃生：恢复反复失败时允许跳过、以默认外观进入，不把用户困在启动页。
    // 跳过只是本次进程降级：不写主题事务日志、不清 pending，主题库仍是
    // 未加载态（themes 空/active 空），根主题走外观设置兜底色与默认布局，
    // 不消费半恢复的主题包；下次启动仍会先尝试恢复。主题切换/导入等
    // 写操作仍被 ThemeLibrary.awaitLoaded/ready() 挡住，不会硬闯半恢复。
    var skipped by remember(library) { mutableStateOf(false) }
    var failed by remember(library) { mutableStateOf(false) }
    var attempt by remember(library) { mutableIntStateOf(0) }
    LaunchedEffect(library, attempt) {
        failed = false
        try {
            // 超时也进恢复页：主题恢复若卡死在 IO 上，不能让启动页无限转圈。
            kotlinx.coroutines.withTimeout(20_000) {
                if (attempt == 0) library.awaitLoaded() else library.retryRecovery()
            }
            ready = true
        } catch (e: CancellationException) {
            if (e is kotlinx.coroutines.TimeoutCancellationException) failed = true else throw e
        } catch (_: Throwable) {
            failed = true
        }
    }
    if (ready || skipped) {
        content()
        return
    }
    // 启动面跟随日夜：读已保存模式（system 时看系统），夜间不再闪白屏；
    // 只取模式不收集可能未恢复完的完整外观。
    val appearance by remember(context) {
        dev.yingzhou.app.ui.appearance.AppearanceStore.get(context)
    }.state.collectAsState()
    val dark = dev.yingzhou.app.ui.appearance.appearanceIsDarkAt(
        appearance.themeMode, androidx.compose.foundation.isSystemInDarkTheme(),
        java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY))
    // 主题恢复前只能用固定日夜色（例外：此时读不到主题包），
    // 但字体阶梯/间距/按钮与全 App 同源，进首页不跳版式。
    // 启动面同样跟随强调色（此前写死海蓝，选紫罗兰后启动闪蓝）。
    MaterialTheme(colorScheme = applyAccentColorScheme(
        if (dark) darkColorScheme(primary = Color(0xFFA9C7FF),
            background = Color(0xFF10151D), onBackground = Color(0xFFF0F3F8))
        else lightColorScheme(primary = Color(0xFF2563EB),
            background = Color(0xFFF5F8FF), onBackground = Color(0xFF172033)),
        appearance.accent, dark),
        typography = yingzhouTypography(wallpaperRequested = false, dark = dark)) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .systemBarsPadding().padding(YzSpace.sectionGap), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center) {
            Text("映舟", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(YzSpace.heroGap))
            if (failed) {
                Text("外观恢复尚未完成", style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive })
                Spacer(Modifier.height(8.dp))
                Text("恢复完成后进入首页，你的站源、历史和收藏仍保留。" +
                    "也可以跳过恢复、以默认外观先进入，主题切换暂时不可用，下次启动会再尝试恢复。",
                    style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(YzSpace.heroGap))
                YzPrimaryButton("重新恢复", onClick = { attempt++ })
                Spacer(Modifier.height(8.dp))
                YzTonalButton("跳过恢复，以默认外观进入", onClick = { skipped = true })
            } else {
                CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.5.dp)
                Spacer(Modifier.height(YzSpace.cardPadding))
                Text("正在准备外观…", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

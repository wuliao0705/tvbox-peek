package dev.yingzhou.app.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.ui.appearance.AppearanceScreen
import dev.yingzhou.app.ui.appearance.pageAppearanceColor
import dev.yingzhou.app.ui.home.HomeViewModel

private val studioPages = listOf("主题库", "首页布局", "壁纸与显示", "主题制作")
private val studioIcons = listOf(dev.yingzhou.app.ui.appGlyph("palette"), dev.yingzhou.app.ui.appGlyph("grid"), dev.yingzhou.app.ui.appGlyph("image"), dev.yingzhou.app.ui.appGlyph("edit"))

/** Existing indices deep-link into a feature; the default entry is the 3-action hub. */
@Composable
fun AppearanceCenter(onBack: () -> Unit, homeVm: HomeViewModel, initialTab: Int = -1) {
    var page by rememberSaveable(initialTab) { mutableIntStateOf(initialTab.coerceIn(-1, studioPages.lastIndex)) }
    val holder = rememberSaveableStateHolder()
    val focus = LocalFocusManager.current
    val nav = StudioNav(page = if (page == -1) -1 else page, back = {
        if (page == -1) onBack() else page = -1
    }, select = { next ->
        focus.clearFocus()
        page = next.coerceIn(studioPages.indices)
    })
    BackHandler(enabled = page != -1) {
        focus.clearFocus()
        page = -1
    }
    if (page == -1) StudioHub(nav) else holder.SaveableStateProvider(page) {
        when (page) {
            0 -> ThemeLibraryScreen(nav, homeVm)
            1 -> HomeThemeScreen(nav, homeVm)
            2 -> AppearanceScreen(nav)
            else -> ThemeMakerScreen(onBack = nav.back)
        }
    }
}

internal class StudioNav(val page: Int, val back: () -> Unit, val select: (Int) -> Unit)

@Composable
private fun StudioHub(nav: StudioNav) {
    StudioFrame(nav, remember { SnackbarHostState() }, hub = true) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("个性化设置", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
            Text("主题、首页与显示方式", Modifier.padding(top = 4.dp, bottom = 16.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            studioPages.forEachIndexed { index, label ->
                StudioFeatureRow(label, listOf("浏览与管理主题", "调整首页布局与预览", "壁纸开关、字号与日夜模式",
                    "套用内置主题改配色布局，保存即应用")[index],
                    studioIcons[index], index < studioPages.lastIndex) { nav.select(index) }
            }
        }
    }
}

@Composable
private fun StudioFeatureRow(title: String, subtitle: String, icon: ImageVector,
    divider: Boolean, onClick: () -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 64.dp).padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
                Text(subtitle, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(dev.yingzhou.app.ui.appGlyph("chevron"), null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .6f))
        }
        if (divider) HorizontalDivider(Modifier.padding(start = 36.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .35f))
    }
}

/** App navigation owns the wallpaper and the one root tint; this frame stays transparent. */
@Composable
internal fun StudioFrame(
    nav: StudioNav,
    snack: SnackbarHostState,
    busy: Boolean = false,
    hub: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable () -> Unit,
) {
    BackHandler(enabled = busy) { /* Let the current file operation finish. */ }
    val colors = MaterialTheme.colorScheme
    Scaffold(containerColor = Color.Transparent, snackbarHost = { SnackbarHost(snack) },
        topBar = {
            Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(
                WindowInsetsSides.Top + WindowInsetsSides.Horizontal)), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.widthIn(max = 720.dp).fillMaxWidth().heightIn(min = 56.dp)
                    .padding(start = 4.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = nav.back, enabled = !busy) {
                        Icon(dev.yingzhou.app.ui.appGlyph("arrow"), "返回")
                    }
                    Text(if (hub) "外观个性化" else studioPages.getOrElse(nav.page) { "外观个性化" },
                        Modifier.weight(1f), style = MaterialTheme.typography.titleLarge,
                        color = colors.onSurface, fontWeight = FontWeight.Medium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    actions()
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
                else HorizontalDivider(color = colors.outlineVariant.copy(alpha = .4f))
            }
        }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding(),
            contentAlignment = Alignment.TopCenter) {
            Box(Modifier.widthIn(max = 720.dp).fillMaxSize()) { content() }
        }
    }
}

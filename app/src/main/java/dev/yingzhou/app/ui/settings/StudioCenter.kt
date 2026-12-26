package dev.yingzhou.app.ui.settings

import dev.yingzhou.app.ui.yzLiquidGlassBackdrop

import dev.yingzhou.app.ui.YzSwitch

import dev.yingzhou.app.ui.appearance.yzGlassCard
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yingzhou.app.convenience.ZoneVisibilityStore
import dev.yingzhou.app.convenience.Zones
import dev.yingzhou.app.ui.NavTabs
import dev.yingzhou.app.ui.appearance.AppearanceBottomBarSection
import dev.yingzhou.app.ui.appearance.AppearanceDisplaySection
import dev.yingzhou.app.ui.appearance.AppearanceThemeSection
import dev.yingzhou.app.ui.appearance.AppearanceWallpaperSection
import dev.yingzhou.app.ui.appearance.wallpaperStatusLabel
import dev.yingzhou.app.ui.appearance.AppearanceState
import dev.yingzhou.app.ui.appearance.AppearanceStore
import dev.yingzhou.app.ui.home.HomeViewModel
import kotlin.math.roundToInt

private val studioPages = listOf("主题库", "首页长什么样", "日夜与强调色", "壁纸", "字号 · 玻璃 · 防剧透", "底部导航栏")

/** 外观中心（优化14）：顶层按心智分组直达，仅主题库/首页布局两个子页。 */
@Composable
fun AppearanceCenter(onBack: () -> Unit, homeVm: HomeViewModel) {
    var page by rememberSaveable { mutableIntStateOf(-1) }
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
            2 -> StudioSubPage(nav) { AppearanceThemeSection(it) }
            3 -> StudioSubPage(nav) { AppearanceWallpaperSection(it) }
            4 -> StudioSubPage(nav) { AppearanceDisplaySection(it) }
            5 -> StudioSubPage(nav) { AppearanceBottomBarSection(it) }
            // 页号已 coerce 进 studioPages 范围，走到这里说明页表与分支脱节：
            // 明说不存在，绝不兜底进错页冒充。
            else -> StudioSubPage(nav) { StudioNote("页面不存在，请返回重试。") }
        }
    }
}

internal class StudioNav(val page: Int, val back: () -> Unit, val select: (Int) -> Unit)

/**
 * 主题个性化（2026-12-25 预览收口）：入口列表，点一项进独立页，
 * 不再一页平铺大卡；不摆底栏区块预览/开关——底栏只主页/设置，
 * 阅读/直播/音乐/导入源装插件才多键（插件仓库管）。
 */
@Composable
private fun StudioHub(nav: StudioNav) {
    val context = LocalContext.current
    val state by remember(context) { AppearanceStore.get(context) }.state.collectAsState()
    val library by remember(context) { dev.yingzhou.app.themes.ThemeLibrary.get(context) }
        .state.collectAsState()
    val currentTheme = library.themes.firstOrNull { it.key == library.active }
    val layout by remember(context) { dev.yingzhou.app.ui.home.HomeThemeStore.get(context) }
        .state.collectAsState()
    val snack = remember { SnackbarHostState() }
    StudioFrame(nav, snack, hub = true) {
        Column(Modifier.fillMaxSize()
            .yzLiquidGlassBackdrop(MaterialTheme.colorScheme)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page)
            .padding(top = SettingsVisualRules.PAGE_TOP_DP.dp,
                bottom = 16.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current),
            verticalArrangement = Arrangement.spacedBy(SettingsVisualRules.SECTION_GAP_DP.dp)) {
            // 哥哥 2026-12-26：主题个性化按用途分两组液态玻璃，不再一坨平铺；
            // 「更多入口」TG 频道/网盘一键登录整组删除（后期看情形再加回，
            // 两页本体与路由保留，只断此入口）。
            SettingsSection("主题与布局", description = "主题包与首页长什么样") {
                SettingsValueRow("主题库", "内置主题 · 我的主题 · 预览、套用、导入",
                    currentTheme?.manifest?.name ?: "默认主题",
                    icon = "palette") { nav.select(0) }
                SettingsDivider()
                SettingsValueRow("首页长什么样", "沉浸 / 轮播 / 三卡一行 · 布局编辑",
                    dev.yingzhou.app.ui.home.HomeThemeOptions.presets
                        .firstOrNull { it.id == layout.id }?.title ?: "自定义",
                    icon = "grid") { nav.select(1) }
            }
            SettingsSection("显示效果", description = "日夜、壁纸、字号、玻璃与底栏") {
                SettingsValueRow("日夜与强调色", "日夜模式 · 强调色",
                    themeModeLabel(state.themeMode), icon = "contrast") { nav.select(2) }
                SettingsDivider()
                SettingsValueRow("壁纸", "从相册选图 · 不透明 / 模糊 / 深色遮罩",
                    wallpaperStatusLabel(state), icon = "image") { nav.select(3) }
                SettingsDivider()
                SettingsValueRow("字号 · 玻璃 · 防剧透", "全 App 字号 · 液态玻璃 · 评分盲开",
                    "${(state.fontScale * 100).roundToInt()}%", icon = "font-size") { nav.select(4) }
                SettingsDivider()
                SettingsValueRow("底部导航栏", "样式 · 图标文字 · 选中效果",
                    when (state.bottomBarStyle) {
                        "frosted" -> "磨砂玻璃"; "minimal" -> "实色极简"; else -> "液态玻璃"
                    }, icon = "layers") { nav.select(5) }
            }
            StudioNote("底栏固定六键：主页、阅读、直播、音乐、导入源、设置。")
        }
    }
}

@Composable
private fun StudioSubPage(nav: StudioNav, content: @Composable (SnackbarHostState) -> Unit) {
    val snack = remember { SnackbarHostState() }
    StudioFrame(nav, snack) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page)
            .padding(top = SettingsVisualRules.PAGE_TOP_DP.dp,
                bottom = 16.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current),
            verticalArrangement = Arrangement.spacedBy(SettingsVisualRules.SECTION_GAP_DP.dp)) {
            content(snack)
        }
    }
}

private fun themeModeLabel(mode: String) = when (mode) {
    "light" -> "浅色"; "dark" -> "深色"; "schedule" -> "定时日夜"; else -> "跟随系统"
}

/** 分组标题：心智分组名 + 一句说明里面有什么，不用猜。 */
@Composable
private fun StudioGroupTitle(title: String, summary: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
        Text(summary, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 子页入口行：当前值 + 里面有什么写在脸上，整行可点。 */
@Composable
private fun StudioEntryCard(title: String, subtitle: String, icon: ImageVector,
    modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(modifier.yzGlassCard()
        .clickable(role = Role.Button, onClick = onClick)
        .heightIn(min = SettingsInnerPageRules.ROW_MIN_DP.dp).padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = SettingsVisualRules.ROW_PAD_V_DP.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(icon, null, Modifier.size(20.dp), tint = colors.primary)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold, color = colors.onSurface, maxLines = 1)
            Text(subtitle, style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Icon(dev.yingzhou.app.ui.appGlyph("chevron"), null, Modifier.size(16.dp),
            tint = colors.onSurfaceVariant.copy(alpha = .6f))
    }
}

/**
 * 外观页框：页头与全 App 同一 ZoneSubHeader（强调线+眉题+大标题+返回胶囊），
 * 内容限宽与设置主页同为 840 居中；氛围背景由根层提供，本框保持透明。
 */
@Composable
internal fun StudioFrame(
    nav: StudioNav,
    snack: SnackbarHostState,
    busy: Boolean = false,
    hub: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable () -> Unit,
) {
    // busy 锁返回最多 30 秒：超时放行离开并提示后台可能继续，不把用户困在页面里。
    val busyEscape = dev.yingzhou.app.ui.rememberBusyEscape(busy)
    BackHandler(enabled = busy && !busyEscape) { /* Let the current file operation finish. */ }
    Scaffold(
        // 顶部只垫一次：页头/TopAppBar 自带状态栏安全区，Scaffold 不再叠一层空区（哥哥 2026-12-26）。
        contentWindowInsets = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom),containerColor = Color.Transparent, snackbarHost = { SnackbarHost(snack) },
        topBar = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.widthIn(max = SettingsInnerPageRules.MAX_WIDTH_DP.dp).fillMaxWidth()) {
                    SettingsSubPageHeader(
                        title = if (hub) "主题个性化"
                            else studioPages.getOrElse(nav.page) { "外观个性化" },
                        subtitle = if (hub) "主题、壁纸、日夜与字号，一处调好" else "",
                        eyebrow = if (hub) "设置" else "外观个性化",
                        onBack = if (busy && !busyEscape) null else nav.back,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (busy) CircularProgressIndicator(
                                Modifier.size(20.dp), strokeWidth = 2.dp)
                            actions()
                        }
                    }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
                if (busyEscape) dev.yingzhou.app.ui.BusyEscapeHint(
                    Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            }
        }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding(),
            contentAlignment = Alignment.TopCenter) {
            Box(Modifier.widthIn(max = SettingsInnerPageRules.MAX_WIDTH_DP.dp).fillMaxSize()) { content() }
        }
    }
}

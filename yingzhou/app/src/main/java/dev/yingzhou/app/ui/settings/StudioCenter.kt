package dev.yingzhou.app.ui.settings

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
import dev.yingzhou.app.ui.appearance.AppearanceDisplaySection
import dev.yingzhou.app.ui.appearance.AppearanceThemeSection
import dev.yingzhou.app.ui.appearance.AppearanceState
import dev.yingzhou.app.ui.appearance.AppearanceStore
import dev.yingzhou.app.ui.home.HomeViewModel
import kotlin.math.roundToInt

private val studioPages = listOf("主题库", "首页长什么样")

/** 外观中心（优化14）：顶层按心智分组直达，仅主题库/首页布局两个子页。 */
@Composable
fun AppearanceCenter(onBack: () -> Unit, homeVm: HomeViewModel,
    onTelegram: () -> Unit = {}, onCloudPan: () -> Unit = {}) {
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
    if (page == -1) StudioHub(nav, onTelegram, onCloudPan) else holder.SaveableStateProvider(page) {
        when (page) {
            0 -> ThemeLibraryScreen(nav, homeVm)
            else -> HomeThemeScreen(nav, homeVm)
        }
    }
}

internal class StudioNav(val page: Int, val back: () -> Unit, val select: (Int) -> Unit)

/**
 * 外观个性化顶层页（优化14 重组）：旧版三入口卡（主题库/首页布局/
 * 显示与阅读）把日夜、字号埋进猜谜子页，用户找不到。现按心智分组
 * 一页直达：实时预览 → 主题与日夜（日夜/强调色一拨即变+主题库入口）
 * → 首页长什么样（布局子页入口）→ 字号·玻璃·防剧透 → 底栏区块。
 * 每个设置只有一个家；hiddenNav 双写旧存储不变。
 */
@Composable
private fun StudioHub(nav: StudioNav, onTelegram: () -> Unit = {}, onCloudPan: () -> Unit = {}) {
    val context = LocalContext.current
    val store = remember(context) { AppearanceStore.get(context) }
    val state by store.state.collectAsState()
    val zoneStore = remember(context) { ZoneVisibilityStore(context) }
    var zoneTick by remember { mutableIntStateOf(0) }
    fun zoneVisible(zone: String) = zoneTick.let { zoneStore.visible(zone) }
    fun toggleBlock(key: String, shown: Boolean) {
        store.update { it.copy(hiddenNav = if (shown) it.hiddenNav - key else it.hiddenNav + key) }
        zoneStore.setVisible(key, shown); zoneTick++
    }
    val hiddenCount = NavTabs.normalizeHidden(state.hiddenNav).size +
        listOf(Zones.TELEGRAM, Zones.CLOUD_PAN).count { !zoneVisible(it) }
    val library by remember(context) { dev.yingzhou.app.themes.ThemeLibrary.get(context) }
        .state.collectAsState()
    val currentTheme = library.themes.firstOrNull { it.key == library.active }
    val layout by remember(context) { dev.yingzhou.app.ui.home.HomeThemeStore.get(context) }
        .state.collectAsState()
    val snack = remember { SnackbarHostState() }
    StudioFrame(nav, snack, hub = true) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page)
            .padding(top = 12.dp,
                bottom = 32.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            AppearancePreviewCard(state, currentTheme?.manifest?.name)
            StudioGroupTitle("主题与日夜", "切日夜、换强调色就在这里一拨即变；整套主题进主题库")
            AppearanceThemeSection(snack)
            StudioEntryCard("主题库",
                "当前「${currentTheme?.manifest?.name ?: "默认主题"}」· 共 ${library.themes.size} 个" +
                    " · 预览、套用、导入、导出与管理整套主题",
                dev.yingzhou.app.ui.appGlyph("palette"), Modifier.fillMaxWidth()) { nav.select(0) }
            StudioGroupTitle("首页长什么样", "首页方案、轮播、片目列数、间距、分类、筛选、角标与配色")
            StudioEntryCard("首页布局",
                "当前：${dev.yingzhou.app.ui.home.HomeThemeOptions.presets
                    .firstOrNull { it.id == layout.id }?.title ?: "自定义"} · " +
                    "${dev.yingzhou.app.ui.home.HomeThemeOptions.heroes
                        .firstOrNull { it.value == layout.heroStyle }?.label ?: ""} · " +
                    "${dev.yingzhou.app.ui.home.HomeThemeOptions.cards
                        .firstOrNull { it.value == layout.cardStyle }?.label ?: ""} · " +
                    "${layout.effectiveColumns} 列 · 带实时预览与撤销",
                dev.yingzhou.app.ui.appGlyph("grid"), Modifier.fillMaxWidth()) { nav.select(1) }
            StudioGroupTitle("字号 · 玻璃 · 防剧透", "全 App 字号、底栏液态玻璃、详情评分盲开")
            AppearanceDisplaySection(snack)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("底栏区块", style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                    Text(if (hiddenCount == 0) "全部区块显示中 · 首页与设置常驻"
                        else "已隐藏 $hiddenCount 项 · 首页与设置常驻，防锁死",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(enabled = hiddenCount > 0, onClick = {
                    store.update { it.copy(hiddenNav = emptySet()) }
                    (NavTabs.HIDEABLE + Zones.TELEGRAM + Zones.CLOUD_PAN)
                        .forEach { zoneStore.setVisible(it, true) }
                    zoneTick++
                }) { Text("全部恢复") }
            }
            StudioPanel {
                Column(Modifier.padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 6.dp)) {
                    NavTabs.HIDEABLE.forEachIndexed { index, key ->
                        if (index > 0) Spacer(Modifier.height(2.dp))
                        BlockSwitchRow(
                            icon = dev.yingzhou.app.ui.appGlyph(NavTabs.ICONS[key] ?: "grid"),
                            title = NavTabs.LABELS[key] ?: key,
                            summary = (NavTabs.DESCRIPTIONS[key] ?: "") +
                                if (key in state.hiddenNav) " · 已隐藏" else " · 底栏显示中",
                            checked = key !in state.hiddenNav,
                        ) { shown -> toggleBlock(key, shown) }
                    }
                    Spacer(Modifier.height(2.dp))
                    BlockSwitchRow(dev.yingzhou.app.ui.appGlyph("send"), "TG 频道",
                        if (zoneVisible(Zones.TELEGRAM)) "入口显示中" else "入口已隐藏",
                        zoneVisible(Zones.TELEGRAM)) { shown ->
                        zoneStore.setVisible(Zones.TELEGRAM, shown); zoneTick++
                    }
                    // 32 条：TG/网盘入口不在设置露出，改从这里打开，无死路。
                    TextButton(onClick = onTelegram) { Text("打开 TG 频道") }
                    Spacer(Modifier.height(2.dp))
                    BlockSwitchRow(dev.yingzhou.app.ui.appGlyph("cloud-sync"), "网盘一键登录",
                        if (zoneVisible(Zones.CLOUD_PAN)) "入口显示中" else "入口已隐藏",
                        zoneVisible(Zones.CLOUD_PAN)) { shown ->
                        zoneStore.setVisible(Zones.CLOUD_PAN, shown); zoneTick++
                    }
                    TextButton(onClick = onCloudPan) { Text("打开网盘一键登录") }
                }
            }
            StudioNote("隐藏的区块数据保留，回到这里重新启用即可；" +
                "正在看的页面被隐藏时会自动回到首页。")
        }
    }
}

private fun themeModeLabel(mode: String) = when (mode) {
    "light" -> "浅色"; "dark" -> "深色"; "schedule" -> "定时日夜"; else -> "跟随系统"
}

/** 当前外观实时预览：状态 chips + 底栏形态（随显隐开关即时变化）。 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun AppearancePreviewCard(state: AppearanceState, themeName: String?) {
    val colors = MaterialTheme.colorScheme
    val visible = NavTabs.visible(state.hiddenNav)
    val tabIcons = mapOf("home" to "home", "settings" to "settings") + NavTabs.ICONS
    StudioPanel {
        Column(Modifier.padding(dev.yingzhou.app.ui.YzSpace.page), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("当前外观 · 实时预览", style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold, color = colors.onSurface)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PreviewChip("主题 ${themeName ?: "默认"}")
                PreviewChip(themeModeLabel(state.themeMode))
                PreviewChip(if (state.glassEnabled) "液态玻璃" else "实色底栏")
                PreviewChip("字号 ${(state.fontScale * 100).roundToInt()}%")
                PreviewChip("强调色 ${AppearanceState.ACCENT_OPTIONS
                    .firstOrNull { it.first == state.accent }?.second ?: "跟随主题"}")
            }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.dock))
                .background(colors.surfaceContainerHigh.copy(alpha = .55f))
                .padding(horizontal = 6.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                visible.forEach { key ->
                    val selected = key == "home"
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Icon(dev.yingzhou.app.ui.appGlyph(tabIcons[key] ?: "grid"), null,
                            Modifier.size(18.dp),
                            tint = if (selected) colors.primary else colors.onSurfaceVariant)
                        Text(NavTabs.LABELS[key] ?: key, fontSize = 10.sp, maxLines = 1,
                            textAlign = TextAlign.Center,
                            color = if (selected) colors.primary else colors.onSurfaceVariant)
                    }
                }
            }
            StudioNote("底栏 ${visible.size} 个区块 · 强调色 ${
                AppearanceState.ACCENT_OPTIONS.firstOrNull { it.first == state.accent }?.second
                    ?: "跟随主题"}，下方开关一拨这里立刻变。")
        }
    }
}

@Composable
private fun PreviewChip(label: String) {
    dev.yingzhou.app.ui.YzChip(label, selected = false)
}

@Composable
private fun BlockSwitchRow(icon: ImageVector, title: String, summary: String,
    checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth()
        .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
        .heightIn(min = SettingsInnerPageRules.SECONDARY_ROW_MIN_DP.dp).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(20.dp),
                tint = if (checked) colors.primary else colors.onSurfaceVariant.copy(alpha = .55f))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium,
                color = if (checked) colors.onSurface else colors.onSurfaceVariant)
            Text(summary, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        YzSwitch(checked = checked, onCheckedChange = null)
    }
}

/** 分组标题：心智分组名 + 一句说明里面有什么，不用猜。 */
@Composable
private fun StudioGroupTitle(title: String, summary: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium,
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
        .heightIn(min = SettingsInnerPageRules.ROW_MIN_DP.dp).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Icon(icon, null, Modifier.size(24.dp), tint = colors.primary)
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
    Scaffold(containerColor = Color.Transparent, snackbarHost = { SnackbarHost(snack) },
        topBar = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.widthIn(max = SettingsInnerPageRules.MAX_WIDTH_DP.dp).fillMaxWidth()) {
                    SettingsSubPageHeader(
                        title = if (hub) "外观个性化"
                            else studioPages.getOrElse(nav.page) { "外观个性化" },
                        subtitle = if (hub) "日夜、主题、首页布局与底栏区块，改动立即生效" else "",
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

package dev.yingzhou.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.yingzhou.app.themes.LibraryTheme
import dev.yingzhou.app.themes.ThemeDraft
import dev.yingzhou.app.themes.ThemeManifest
import dev.yingzhou.app.ui.home.HomeThemeOptions
import dev.yingzhou.app.ui.home.HomeViewModel
import java.io.File
import kotlin.math.roundToInt

// 作者：无聊
// 主题制作界面：草稿模型 ThemeDraft 的可视化编辑。预览不是 mock——
// 草稿实时序列化过 ThemeManifest 校验后喂给真实首页 LiveHomePreview，
// 所见即套用效果；保存同样先全量校验，失败把具体原因摆出来不静默。

private val ROLE_LABELS = listOf(
    "primary" to "主色", "background" to "背景", "surface" to "卡片底",
    "onBackground" to "正文", "surfaceVariant" to "次级面", "primaryContainer" to "选中底",
    "onPrimary" to "主色上文字", "onPrimaryContainer" to "选中文字", "onSurface" to "卡片文字",
    "onSurfaceVariant" to "次级文字", "outline" to "描边", "outlineVariant" to "发丝线",
)

@Composable
internal fun ThemeMakerDialog(
    initial: ThemeDraft, homeVm: HomeViewModel, busy: Boolean,
    onDismiss: () -> Unit, onSave: (ThemeDraft, Boolean) -> Unit,
) {
    var draft by remember(initial) { mutableStateOf(initial) }
    var editingDark by remember(initial) { mutableStateOf(initial.mode == "dark") }
    var showAllRoles by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    val clipboard = LocalClipboardManager.current
    val colors = MaterialTheme.colorScheme
    val parsed = remember(draft) {
        runCatching { ThemeManifest.parse(draft.toJson().toByteArray(Charsets.UTF_8)) }
    }
    var lastValid by remember { mutableStateOf<ThemeManifest?>(null) }
    LaunchedEffect(parsed) { parsed.getOrNull()?.let { lastValid = it } }
    val previewManifest = parsed.getOrNull() ?: lastValid
    val warnings = remember(draft) { draft.contrastWarnings() }
    fun save(apply: Boolean) {
        val error = draft.validate()
        if (error != null) notice = error else onSave(draft, apply)
    }
    Dialog(onDismissRequest = { if (!busy) onDismiss() }, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
        dismissOnClickOutside = false)) {
        Surface(Modifier.fillMaxSize(), color = colors.surface) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 3.dp, end = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss, enabled = !busy) {
                        Icon(dev.yingzhou.app.ui.appGlyph("arrow"), "退出制作")
                    }
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("制作主题", style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("真实首页预览 · 保存进主题库后再决定是否套用",
                            style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
                    }
                    Button(enabled = !busy, onClick = { save(true) },
                        contentPadding = PaddingValues(horizontal = 15.dp, vertical = 10.dp)) {
                        if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        else Icon(dev.yingzhou.app.ui.appGlyph("check"), null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("保存并套用", style = MaterialTheme.typography.labelLarge)
                    }
                }
                // 预览区：真实首页 + 真实底栏，深浅跟随正在编辑的那一套。
                Box(Modifier.fillMaxWidth().height(264.dp).clipToBounds()) {
                    if (previewManifest != null) {
                        LiveHomePreview(
                            entry = LibraryTheme("draft-preview", previewManifest, File("")),
                            homeVm = homeVm, dark = editingDark, layout = null, compact = false)
                    } else {
                        Box(Modifier.fillMaxSize().background(colors.surfaceContainerLow),
                            contentAlignment = Alignment.Center) {
                            Text("草稿暂不合法，修正下方字段后预览恢复",
                                color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    Surface(Modifier.align(Alignment.TopEnd).padding(10.dp),
                        color = colors.surface.copy(alpha = .88f), shape = RoundedCornerShape(999.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, colors.outlineVariant)) {
                        Row(Modifier.padding(horizontal = 4.dp, vertical = 2.dp)) {
                            listOf(false to "浅色", true to "深色").forEach { (dark, label) ->
                                TextButton(onClick = { editingDark = dark },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                                    Text(label, style = MaterialTheme.typography.labelLarge,
                                        color = if (editingDark == dark) colors.primary else colors.onSurfaceVariant,
                                        fontWeight = if (editingDark == dark) FontWeight.SemiBold else FontWeight.Normal)
                                }
                            }
                        }
                    }
                }
                LazyColumn(Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    item {
                        MakerSection("基本") {
                            MakerField("主题名称", draft.name, 48) { draft = draft.copy(name = it) }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.weight(1f)) {
                                    MakerField("主题 ID（小写英文）", draft.id, 64) { draft = draft.copy(id = it) }
                                }
                                TextButton(onClick = {
                                    draft = draft.copy(id = ThemeDraft.suggestedId(
                                        draft.name, (System.currentTimeMillis() % 100000).toInt()))
                                }) { Text("自动生成") }
                            }
                            MakerField("作者", draft.author, 80) { draft = draft.copy(author = it) }
                            MakerField("简介", draft.description, 500) { draft = draft.copy(description = it) }
                            MakerField("版本 x.y.z", draft.version, 24) { draft = draft.copy(version = it) }
                            if (draft.sourceHadWallpaper) StudioNote(
                                "原主题带壁纸图片：制作保存只保留显示参数，图片不随草稿走；" +
                                    "需要壁纸请导出原主题 .yzpack 后改包内 theme.json。")
                            if (draft.detailJson != null) StudioNote(
                                "已保留原主题的轮播/卡片细节搭配（detail），保存不会抹掉。")
                        }
                    }
                    item {
                        MakerSection(if (editingDark) "配色 · 深色套" else "配色 · 浅色套") {
                            val roles = if (showAllRoles) ROLE_LABELS else ROLE_LABELS.take(6)
                            roles.forEach { (role, label) ->
                                val map = if (editingDark) draft.dark else draft.light
                                ColorRoleRow(label, map[role] ?: "#000000") { hex ->
                                    draft = draft.withColor(editingDark, role, hex)
                                }
                            }
                            TextButton(onClick = { showAllRoles = !showAllRoles }) {
                                Text(if (showAllRoles) "收起其余角色" else "展开全部 12 个颜色角色")
                            }
                            StudioNote("改主色/背景/正文时关联角色会自动跟随；HEX 可直接输入如 #C2437B。")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { draft = draft.deriveOtherMode(editingDark) }) {
                                    Text(if (editingDark) "由深色生成浅色套" else "由浅色生成深色套", style = MaterialTheme.typography.labelLarge)
                                }
                                if (warnings.isNotEmpty()) OutlinedButton(onClick = { draft = draft.fixContrast() }) {
                                    Text("一键修正对比度", style = MaterialTheme.typography.labelLarge)
                                }
                            }
                            warnings.forEach { warning ->
                                Text(warning, style = MaterialTheme.typography.bodySmall, color = colors.error)
                            }
                        }
                    }
                    item {
                        MakerSection("布局") {
                            MakerLabel("首页形态")
                            OptionChips(HomeThemeOptions.forms.map { it.value to it.label }, draft.homeForm) {
                                draft = draft.copy(homeForm = it)
                            }
                            MakerLabel("轮播")
                            OptionChips(HomeThemeOptions.heroes.map { it.value to it.label }, draft.heroStyle) {
                                draft = draft.copy(heroStyle = it)
                            }
                            if (draft.heroStyle != "none") StudioSlider("轮播高度",
                                draft.heroHeightDp.toFloat(), 140f..460f, "${draft.heroHeightDp} dp",
                                finish = {}) { draft = draft.copy(heroHeightDp = it.roundToInt()) }
                            MakerLabel("片目卡片")
                            OptionChips(HomeThemeOptions.cards.map { it.value to it.label }, draft.cardStyle) {
                                draft = draft.copy(cardStyle = it)
                            }
                            if (draft.cardStyle !in setOf("list", "landscape")) {
                                MakerLabel("列数")
                                OptionChips(listOf("2" to "2 列", "3" to "3 列", "4" to "4 列"),
                                    draft.gridColumns.toString()) { draft = draft.copy(gridColumns = it.toInt()) }
                            }
                            MakerLabel("分类筛选")
                            OptionChips(HomeThemeOptions.filters.map { it.value to it.label }, draft.filterStyle) {
                                draft = draft.copy(filterStyle = it)
                            }
                            MakerLabel("首页色调")
                            OptionChips(HomeThemeOptions.tones.map { it.value to it.label }, draft.tone) {
                                draft = draft.copy(tone = it)
                            }
                            StudioSlider("通用圆角", draft.radiusDp.toFloat(), 8f..20f,
                                "${draft.radiusDp} dp", finish = {}) {
                                draft = draft.copy(radiusDp = it.roundToInt())
                            }
                            StudioSlider("边框", draft.borderWidthDp, 0f..1f,
                                "%.1f dp".format(draft.borderWidthDp), finish = {}) {
                                draft = draft.copy(borderWidthDp = (it * 10).roundToInt() / 10f)
                            }
                        }
                    }
                    item {
                        MakerSection("外观与字体") {
                            MakerLabel("深浅偏好（套用后仍尊重你的日夜设置）")
                            OptionChips(listOf("system" to "跟随系统", "light" to "浅色", "dark" to "深色"),
                                draft.mode) { draft = draft.copy(mode = it) }
                            MakerLabel("基础配色（未填角色的兜底）")
                            OptionChips(listOf("ocean" to "海蓝", "teal" to "青绿", "slate" to "石板灰"),
                                draft.palette) { draft = draft.copy(palette = it) }
                            MakerLabel("底栏样式")
                            OptionChips(listOf("liquid" to "液体玻璃", "frosted" to "磨砂", "minimal" to "极简发丝线"),
                                draft.navigation) { draft = draft.copy(navigation = it) }
                            StudioSlider("全局字号", draft.fontScale, .85f..1.15f,
                                "${(draft.fontScale * 100).roundToInt()}%", finish = {}) {
                                draft = draft.copy(fontScale = (it * 100).roundToInt() / 100f)
                            }
                            StudioSlider("首页字号", draft.effectiveHomeFontScale, .9f..1.1f,
                                "${(draft.effectiveHomeFontScale * 100).roundToInt()}%", finish = {}) {
                                draft = draft.copy(homeFontScale = (it * 100).roundToInt() / 100f)
                            }
                        }
                    }
                    item {
                        MakerSection("保存与分享") {
                            parsed.exceptionOrNull()?.let { error ->
                                Text(dev.yingzhou.app.diagnostics.HumanError.describe(error, "草稿暂不合法"),
                                    style = MaterialTheme.typography.bodySmall, color = colors.error)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(enabled = !busy, onClick = { save(false) }) { Text("保存到主题库") }
                                OutlinedButton(enabled = !busy, onClick = {
                                    val error = draft.validate()
                                    if (error != null) notice = error
                                    else {
                                        clipboard.setText(AnnotatedString(draft.toJson()))
                                        notice = "主题 JSON 已复制，可粘贴分享或在另一台设备粘贴导入。"
                                    }
                                }) { Text("复制 JSON") }
                            }
                            OutlinedButton(enabled = !busy, onClick = {
                                val text = clipboard.getText()?.text.orEmpty()
                                runCatching {
                                    ThemeDraft.fromManifest(ThemeManifest.parse(
                                        text.trim().toByteArray(Charsets.UTF_8)))
                                }.onSuccess { imported ->
                                    draft = imported.copyAsNew()
                                    notice = "已载入剪贴板主题并改为副本，改完保存即可。"
                                }.onFailure { error ->
                                    notice = dev.yingzhou.app.diagnostics.HumanError
                                        .describe(error, "剪贴板里不是可导入的主题 JSON")
                                }
                            }) { Text("粘贴 JSON 继续编辑") }
                        }
                    }
                }
            }
        }
    }
    notice?.let { message ->
        AlertDialog(onDismissRequest = { notice = null }, title = { Text("主题制作") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { notice = null }) { Text("知道了") } })
    }
}

@Composable
private fun MakerSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    StudioPanel {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

@Composable
private fun MakerLabel(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun MakerField(label: String, value: String, max: Int, onChange: (String) -> Unit) {
    OutlinedTextField(value, { onChange(it.take(max)) }, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(label) }, shape = RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.card))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OptionChips(options: List<Pair<String, String>>, selected: String, onPick: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (value, label) ->
            dev.yingzhou.app.ui.YzChip(label, selected = selected == value, onClick = { onPick(value) })
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColorRoleRow(label: String, hex: String, onPick: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    var text by remember(hex) { mutableStateOf(hex) }
    val valid = ThemeDraft.isHexColor(text)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(34.dp).clip(CircleShape)
                .background(parseHexColor(hex) ?: colors.surfaceVariant)
                .border(1.dp, colors.outlineVariant, CircleShape))
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            OutlinedTextField(text, { input ->
                text = input.take(7)
                ThemeDraft.normalizeHex(input)?.let(onPick)
            }, Modifier.width(118.dp), singleLine = true, isError = !valid,
                textStyle = MaterialTheme.typography.bodyMedium,
                shape = RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.card))
        }
        // 无障碍扫漏（优化27-C）：色点视觉 26dp 不变，触控区补到 44dp
        // 并带语义（此前读屏只读到无名可点区域）；FlowRow 换行防窄屏溢出。
        FlowRow(horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            ThemeDraft.SWATCHES.forEach { swatch ->
                val selected = swatch.equals(hex, true)
                Box(Modifier.size(44.dp)
                    .semantics {
                        contentDescription = "$label 选择颜色 $swatch" +
                            if (selected) "，已选中" else ""
                        this.selected = selected
                    }
                    .clickable(role = androidx.compose.ui.semantics.Role.Button) {
                        onPick(swatch)
                    },
                    contentAlignment = Alignment.Center) {
                    Box(Modifier.size(26.dp).clip(CircleShape)
                        .background(parseHexColor(swatch) ?: Color.Gray)
                        .border(if (selected) 2.dp else 1.dp,
                            if (selected) colors.primary else colors.outlineVariant,
                            CircleShape))
                }
            }
        }
    }
}

private fun parseHexColor(hex: String): Color? =
    ThemeDraft.normalizeHex(hex)?.let { Color((0xFF000000L or it.substring(1).toLong(16)).toInt()) }

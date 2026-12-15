package dev.yingzhou.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yingzhou.app.themes.ThemeArchive
import dev.yingzhou.app.themes.ThemeDraft
import dev.yingzhou.app.themes.ThemeLibrary
import kotlinx.coroutines.launch

// 作者：无聊
// 主题制作：可视化调色/布局/字体/圆角，实时预览，保存进主题库，导出导入 JSON。

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ThemeMakerScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var draft by remember { mutableStateOf(ThemeDraft()) }
    var darkEdit by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var importText by remember { mutableStateOf("") }
    val colors = if (darkEdit) draft.dark else draft.light

    fun setColor(role: String, hex: String) {
        draft = if (darkEdit) draft.copy(dark = draft.dark + (role to hex))
        else draft.copy(light = draft.light + (role to hex))
    }

    Scaffold(containerColor = Color.Transparent, topBar = {
        TopAppBar(title = { Text("主题制作") },
            navigationIcon = { IconButton(onClick = onBack) {
                dev.yingzhou.app.ui.SvgIcon("arrow", "返回", Modifier.size(22.dp)) } },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent))
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { ThemePreview(draft, darkEdit) }
            item {
                SettingsSection("基本") {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(draft.name, { draft = draft.copy(name = it.take(48)) },
                            label = { Text("主题名称") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(draft.id, { draft = draft.copy(id = it.lowercase().take(64)) },
                            label = { Text("主题 ID（小写英文）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(draft.author, { draft = draft.copy(author = it.take(80)) },
                            label = { Text("作者") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        ChipRow("深浅模式", listOf("system" to "跟随系统", "light" to "浅色", "dark" to "深色"),
                            draft.mode) { draft = draft.copy(mode = it) }
                        ChipRow("底栏样式", listOf("liquid" to "液态", "frosted" to "毛玻璃", "minimal" to "极简"),
                            draft.navigation) { draft = draft.copy(navigation = it) }
                    }
                }
            }
            item {
                SettingsSection("配色", description = "点色板换色；正文对比度不足会提醒") {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        ChipRow("编辑", listOf("light" to "浅色套", "dark" to "深色套"),
                            if (darkEdit) "dark" else "light") { darkEdit = it == "dark" }
                        listOf("primary" to "主色", "background" to "背景", "surface" to "卡片",
                            "onBackground" to "正文", "surfaceVariant" to "次级面").forEach { (role, label) ->
                            ColorRoleRow(label, colors[role] ?: "#000000") { setColor(role, it) }
                        }
                        draft.contrastWarnings().forEach {
                            Text(it, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
            item {
                SettingsSection("布局") {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        ChipRow("首页轮播", listOf("immersive" to "沉浸大图", "banner" to "横幅",
                            "portrait" to "竖版", "deck" to "卡组", "none" to "无"),
                            draft.heroStyle) { draft = draft.copy(heroStyle = it) }
                        ChipRow("卡片样式", listOf("posterGrid" to "海报网格", "landscape" to "横卡",
                            "list" to "列表", "magazine" to "杂志", "overlay" to "叠字"),
                            draft.cardStyle) { draft = draft.copy(cardStyle = it) }
                        ChipRow("筛选样式", listOf("compact" to "紧凑", "chips" to "胶囊", "expanded" to "展开"),
                            draft.filterStyle) { draft = draft.copy(filterStyle = it) }
                        SliderRow("网格列数", draft.gridColumns.toFloat(), 2f..4f, 1) {
                            draft = draft.copy(gridColumns = it.toInt())
                        }
                        SliderRow("圆角 ${draft.radiusDp}dp", draft.radiusDp.toFloat(), 8f..20f, 11) {
                            draft = draft.copy(radiusDp = it.toInt())
                        }
                        SliderRow("字体缩放", draft.fontScale, 0.85f..1.15f, 5) {
                            draft = draft.copy(fontScale = it)
                        }
                    }
                }
            }
            item {
                SettingsSection("保存与分享") {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            val error = draft.validate()
                            if (error != null) { message = error; return@Button }
                            scope.launch {
                                runCatching {
                                    val contents = ThemeArchive.read(draft.toJson().toByteArray(Charsets.UTF_8))
                                    ThemeLibrary.get(context).importContents(contents)
                                }.onSuccess { message = "已保存到主题库：${draft.name}，去外观页应用" }
                                    .onFailure { message = it.message ?: "保存失败" }
                            }
                        }, modifier = Modifier.fillMaxWidth()) { Text("保存到主题库") }
                        OutlinedButton(onClick = {
                            clipboard.setText(AnnotatedString(draft.toJson()))
                            message = "主题 JSON 已复制，可分享给别人导入"
                        }, modifier = Modifier.fillMaxWidth()) { Text("导出 JSON 到剪贴板") }
                        OutlinedTextField(importText, { importText = it },
                            label = { Text("粘贴主题 JSON 导入编辑") }, minLines = 2, maxLines = 5,
                            modifier = Modifier.fillMaxWidth())
                        OutlinedButton(onClick = {
                            runCatching {
                                val manifest = dev.yingzhou.app.themes.ThemeManifest.parse(
                                    importText.toByteArray(Charsets.UTF_8))
                                draft = ThemeDraft.fromManifest(manifest)
                                message = "已导入 ${manifest.name}，可继续编辑"
                            }.onFailure { message = it.message ?: "导入失败" }
                        }, enabled = importText.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                            Text("导入编辑")
                        }
                        if (message.isNotBlank()) Text(message, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChipRow(label: String, options: List<Pair<String, String>>, selected: String,
    onSelect: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (value, text) ->
                FilterChip(selected = selected == value, onClick = { onSelect(value) },
                    label = { Text(text) })
            }
        }
    }
}

@Composable
private fun SliderRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>,
    steps: Int, onChange: (Float) -> Unit) {
    Column {
        Text(label, style = MaterialTheme.typography.labelLarge)
        Slider(value = value, onValueChange = onChange, valueRange = range, steps = steps)
    }
}

@Composable
private fun ColorRoleRow(label: String, current: String, onPick: (String) -> Unit) {
    var hexText by remember(current) { mutableStateOf(current) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(28.dp).clip(CircleShape).background(parseHex(current))
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape))
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            OutlinedTextField(hexText, {
                hexText = it
                if (ThemeDraft.isHexColor(it.trim())) onPick(it.trim().uppercase())
            }, singleLine = true, modifier = Modifier.width(120.dp),
                textStyle = MaterialTheme.typography.bodySmall)
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(ThemeDraft.SWATCHES) { swatch ->
                Box(Modifier.size(30.dp).clip(CircleShape).background(parseHex(swatch))
                    .border(if (swatch.equals(current, true)) 2.dp else 1.dp,
                        if (swatch.equals(current, true)) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.outlineVariant, CircleShape)
                    .clickable { onPick(swatch) })
            }
        }
    }
}

private fun parseHex(hex: String): Color =
    if (ThemeDraft.isHexColor(hex)) Color(0xFF000000 or hex.substring(1).toLong(16)) else Color.Gray

/** 实时预览：首页 hero + 海报网格 + 底栏 mock，与草稿字段同源。 */
@Composable
private fun ThemePreview(draft: ThemeDraft, dark: Boolean) {
    val map = if (dark) draft.dark else draft.light
    val bg = parseHex(map["background"] ?: "#FFFFFF")
    val surface = parseHex(map["surface"] ?: "#FFFFFF")
    val primary = parseHex(map["primary"] ?: "#0B6BCB")
    val onBg = parseHex(map["onBackground"] ?: "#000000")
    val radius = draft.radiusDp.dp
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(bg).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("预览 · ${draft.name}", color = onBg, fontSize = (15 * draft.fontScale).sp)
        if (draft.heroStyle != "none") {
            Box(Modifier.fillMaxWidth().height(110.dp).clip(RoundedCornerShape(radius))
                .background(primary.copy(alpha = .85f)).padding(12.dp)) {
                Column(Modifier.align(Alignment.BottomStart)) {
                    Text("映舟精选", color = Color.White, fontSize = (18 * draft.fontScale).sp)
                    Text("评分 8.7 · 2026 · 剧情", color = Color.White.copy(alpha = .85f),
                        fontSize = (12 * draft.fontScale).sp)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(draft.gridColumns) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(Modifier.fillMaxWidth().aspectRatio(0.72f).clip(RoundedCornerShape(radius))
                        .background(surface).border(1.dp, primary.copy(alpha = .35f),
                            RoundedCornerShape(radius)))
                    Text("影片标题", color = onBg, fontSize = (11 * draft.fontScale).sp, maxLines = 1)
                }
            }
        }
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(surface)
            .padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            listOf("首页", "推荐", "短剧", "阅读", "设置").forEachIndexed { index, label ->
                Text(label, color = if (index == 0) primary else onBg.copy(alpha = .6f),
                    fontSize = (12 * draft.fontScale).sp)
            }
        }
    }
}

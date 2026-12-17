package dev.yingzhou.app.ui.settings

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yingzhou.app.themes.LibraryTheme
import dev.yingzhou.app.themes.ThemeArchive
import dev.yingzhou.app.themes.ThemeDraft
import dev.yingzhou.app.themes.ThemeLibrary
import dev.yingzhou.app.themes.ThemeManifest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// 作者：无聊
// 主题制作：从内置/已存主题一键套用或以此改，调色/布局/字体/圆角实时预览，
// 保存并立即应用到全 App，导出 .yzpack 文件 / 分享 JSON / 文件与粘贴导入。

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ThemeMakerScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val library = remember(context) { ThemeLibrary.get(context) }
    val libState by library.state.collectAsState()
    // 草稿跨旋转/进程回收保留：以清单 JSON 存取，与导出协议同源，不另造格式。
    var draft by rememberSaveable(stateSaver = Saver<ThemeDraft, String>(
        save = { it.toJson() },
        restore = { runCatching {
            ThemeDraft.fromManifest(ThemeManifest.parse(it.toByteArray(Charsets.UTF_8)))
        }.getOrDefault(ThemeDraft()) },
    )) { mutableStateOf(ThemeDraft()) }
    var darkEdit by rememberSaveable { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var importText by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val colors = if (darkEdit) draft.dark else draft.light

    LaunchedEffect(library) {
        runCatching { library.installBuiltins() }
    }

    fun act(success: (String) -> Unit, block: suspend () -> String) {
        if (busy) return
        busy = true
        scope.launch {
            runCatching { block() }
                .onSuccess { message = it; success(it) }
                .onFailure { message = dev.yingzhou.app.diagnostics.HumanError.describe(it, "操作失败") }
            busy = false
        }
    }

    fun save(apply: Boolean) {
        val error = draft.validate()
        if (error != null) { message = error; return }
        act({}) {
            // 解包/解析/入库走 IO：act 的作用域在主线程，16MiB 包解析会卡界面。
            val item = withContext(Dispatchers.IO) {
                library.importContents(ThemeArchive.read(draft.toJson().toByteArray(Charsets.UTF_8)))
            }
            if (apply) {
                library.apply(item.key)
                "已保存并应用「${draft.name}」，全 App 配色/布局/字体/圆角已跟随"
            } else "已保存到主题库：${draft.name}，在主题库点套用即可"
        }
    }

    val exporter = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) act({}) {
            val error = draft.validate()
            check(error == null) { error ?: "主题无效" }
            val bytes = withContext(Dispatchers.IO) {
                ThemeArchive.write(
                    ThemeManifest.parse(draft.toJson().toByteArray(Charsets.UTF_8)), emptyMap())
            }
            withContext(Dispatchers.IO) {
                context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) }
                    ?: error("导出失败")
            }
            "已导出 ${draft.id}.yzpack，可分享给别人导入"
        }
    }
    val importer = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) act({}) {
            val bytes = withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(uri)?.use {
                    ThemeArchive.bounded(it, ThemeArchive.MAX_PACKAGE)
                } ?: error("文件读取失败")
            }
            val contents = withContext(Dispatchers.IO) { ThemeArchive.read(bytes) }
            // 导入编辑一律另存副本，保存不会与原主题同 ID 混在库里分不清。
            draft = ThemeDraft.fromManifest(contents.manifest).copyAsNew()
            if (contents.manifest.wallpaper != null)
                "已导入「${contents.manifest.name}」副本编辑（原壁纸不带入草稿，保存后为纯配色主题）"
            else "已导入「${contents.manifest.name}」副本，可继续编辑后保存应用"
        }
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
            if (message.isNotBlank()) item {
                Text(message, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary)
            }
            item {
                SettingsSection("从现有主题开始",
                    description = "套用立即生效；以此改载入草稿，保存为新主题不覆盖原版") {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (libState.themes.isEmpty()) {
                            Text("主题库加载中…", style = MaterialTheme.typography.bodySmall)
                        }
                        for (item in libState.themes) {
                            ExistingThemeRow(item, active = item.key == libState.active, busy = busy,
                                onApply = {
                                    act({}) {
                                        library.apply(item.key)
                                        "已套用「${item.manifest.name}」"
                                    }
                                },
                                onEdit = {
                                    draft = ThemeDraft.fromManifest(item.manifest).copyAsNew()
                                    message = "已载入「${item.manifest.name}」副本，改完保存并应用"
                                })
                        }
                        OutlinedButton(onClick = {
                            draft = ThemeDraft(); message = "已重置为新主题草稿"
                        }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("空白新建") }
                    }
                }
            }
            item {
                SettingsSection("基本") {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(draft.name, { draft = draft.copy(name = it.take(48)) },
                            label = { Text("主题名称") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(draft.id, { draft = draft.copy(id = it.lowercase().take(64)) },
                            label = { Text("主题 ID（小写英文）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(draft.author, { draft = draft.copy(author = it.take(80)) },
                            label = { Text("作者") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(draft.description, { draft = draft.copy(description = it.take(200)) },
                            label = { Text("简介") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        ChipRow("深浅模式（分享时带上；套用不覆盖你的日夜设置）",
                            listOf("system" to "跟随系统", "light" to "浅色", "dark" to "深色"),
                            draft.mode) { draft = draft.copy(mode = it) }
                        ChipRow("底栏样式", listOf("liquid" to "液态", "frosted" to "毛玻璃", "minimal" to "极简"),
                            draft.navigation) { draft = draft.copy(navigation = it) }
                    }
                }
            }
            item {
                SettingsSection("配色", description = "点色板换色，关联角色自动跟随；对比度不足会提醒") {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        ChipRow("编辑", listOf("light" to "浅色套", "dark" to "深色套"),
                            if (darkEdit) "dark" else "light") { darkEdit = it == "dark" }
                        listOf("primary" to "主色", "background" to "背景", "surface" to "卡片",
                            "onBackground" to "正文", "surfaceVariant" to "次级面").forEach { (role, label) ->
                            ColorRoleRow(label, colors[role] ?: "#000000") { hex ->
                                draft = draft.withColor(darkEdit, role, hex)
                            }
                        }
                        draft.contrastWarnings().forEach {
                            Text(it, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
            item {
                SettingsSection("布局与字体") {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        ChipRow("首页轮播", listOf("immersive" to "沉浸大图", "banner" to "横幅",
                            "portrait" to "竖版", "deck" to "卡组", "none" to "无"),
                            draft.heroStyle) { draft = draft.copy(heroStyle = it) }
                        ChipRow("卡片样式", listOf("posterGrid" to "海报网格", "landscape" to "横卡",
                            "list" to "列表", "magazine" to "杂志", "overlay" to "叠字"),
                            draft.cardStyle) { draft = draft.copy(cardStyle = it) }
                        ChipRow("筛选样式", listOf("compact" to "紧凑", "chips" to "胶囊", "expanded" to "展开"),
                            draft.filterStyle) { draft = draft.copy(filterStyle = it) }
                        SliderRow("轮播高度 ${draft.heroHeightDp}dp", draft.heroHeightDp.toFloat(), 140f..360f, 21) {
                            draft = draft.copy(heroHeightDp = it.toInt())
                        }
                        SliderRow("网格列数", draft.gridColumns.toFloat(), 2f..4f, 1) {
                            draft = draft.copy(gridColumns = it.toInt())
                        }
                        SliderRow("圆角 ${draft.radiusDp}dp（全 App 卡片/按钮）", draft.radiusDp.toFloat(), 8f..20f, 11) {
                            draft = draft.copy(radiusDp = it.toInt())
                        }
                        SliderRow("字体缩放（全 App）", draft.fontScale, 0.85f..1.15f, 5) {
                            draft = draft.copy(fontScale = it)
                        }
                        ChipRow("首页色调", listOf("inherit" to "跟随全局", "white" to "纯白", "ice" to "冰蓝"),
                            draft.tone) { draft = draft.copy(tone = it) }
                        SliderRow("卡片边框 ${"%.1f".format(draft.borderWidthDp)}dp",
                            draft.borderWidthDp, 0f..1f, 9) {
                            draft = draft.copy(borderWidthDp = it)
                        }
                    }
                }
            }
            item {
                SettingsSection("保存、应用与分享") {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { save(apply = true) }, enabled = !busy,
                            modifier = Modifier.fillMaxWidth()) { Text("保存并立即应用") }
                        OutlinedButton(onClick = { save(apply = false) }, enabled = !busy,
                            modifier = Modifier.fillMaxWidth()) { Text("只保存到主题库") }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = {
                                val error = draft.validate()
                                if (error != null) message = error
                                else exporter.launch("${draft.id}.yzpack")
                            }, enabled = !busy, modifier = Modifier.weight(1f)) { Text("导出文件") }
                            OutlinedButton(onClick = {
                                val error = draft.validate()
                                if (error != null) { message = error; return@OutlinedButton }
                                val send = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, "映舟主题：${draft.name}")
                                    putExtra(Intent.EXTRA_TEXT, draft.toJson())
                                }
                                runCatching {
                                    context.startActivity(Intent.createChooser(send, "分享主题 JSON"))
                                }.onFailure { message = "没有可用的分享应用" }
                            }, enabled = !busy, modifier = Modifier.weight(1f)) { Text("分享 JSON") }
                            OutlinedButton(onClick = {
                                val error = draft.validate()
                                if (error != null) { message = error; return@OutlinedButton }
                                clipboard.setText(AnnotatedString(draft.toJson()))
                                message = "主题 JSON 已复制，可粘贴分享"
                            }, enabled = !busy, modifier = Modifier.weight(1f)) { Text("复制 JSON") }
                        }
                        OutlinedButton(onClick = { importer.launch(arrayOf("*/*")) }, enabled = !busy,
                            modifier = Modifier.fillMaxWidth()) { Text("从文件导入编辑（.yzpack / .yztheme / JSON）") }
                        OutlinedTextField(importText, { importText = it },
                            label = { Text("粘贴主题 JSON 导入编辑") }, minLines = 2, maxLines = 5,
                            modifier = Modifier.fillMaxWidth())
                        OutlinedButton(onClick = {
                            runCatching {
                                val manifest = ThemeManifest.parse(importText.toByteArray(Charsets.UTF_8))
                                draft = ThemeDraft.fromManifest(manifest).copyAsNew()
                                message = "已导入 ${manifest.name} 副本，可继续编辑"
                            }.onFailure { message = dev.yingzhou.app.diagnostics.HumanError.describe(it, "导入失败") }
                        }, enabled = importText.isNotBlank() && !busy, modifier = Modifier.fillMaxWidth()) {
                            Text("导入编辑")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExistingThemeRow(item: LibraryTheme, active: Boolean, busy: Boolean,
    onApply: () -> Unit, onEdit: () -> Unit) {
    val manifest = item.manifest
    val swatch = parseHex("#%06X".format((manifest.light["primary"] ?: 0xFF0B6BCBL) and 0xFFFFFF))
    Row(verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(26.dp).clip(CircleShape).background(swatch)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape))
        Column(Modifier.weight(1f)) {
            Text(manifest.name + if (active) "（当前）" else "",
                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text("${manifest.author} · ${manifest.id}", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        TextButton(onClick = onApply, enabled = !busy && !active) { Text("套用") }
        TextButton(onClick = onEdit, enabled = !busy) { Text("以此改") }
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
            items(ThemeDraft.SWATCHES, key = { it }) { swatch ->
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

/** 实时预览：首页 hero + 海报网格 + 按钮/设置行/阅读段落 + 底栏，与草稿字段同源。 */
@Composable
private fun ThemePreview(draft: ThemeDraft, dark: Boolean) {
    val map = if (dark) draft.dark else draft.light
    val bg = parseHex(map["background"] ?: "#FFFFFF")
    val surface = parseHex(map["surface"] ?: "#FFFFFF")
    val variant = parseHex(map["surfaceVariant"] ?: "#EEEEEE")
    val primary = parseHex(map["primary"] ?: "#0B6BCB")
    val onPrimary = parseHex(map["onPrimary"] ?: "#FFFFFF")
    val onBg = parseHex(map["onBackground"] ?: "#000000")
    val radius = draft.radiusDp.dp
    val scale = draft.fontScale / 0.95f
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(bg).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("预览 · ${draft.name}", color = onBg, fontSize = (15 * scale).sp,
            fontWeight = FontWeight.SemiBold)
        if (draft.heroStyle != "none") {
            val heroFactor = when (draft.heroStyle) {
                "banner", "flat" -> 4.2f; "split", "deck" -> 3.2f; else -> 2.4f
            }
            Box(Modifier.fillMaxWidth().height((draft.heroHeightDp / heroFactor).dp)
                .clip(RoundedCornerShape(radius))
                .background(primary.copy(alpha = .85f)).padding(12.dp)) {
                Column(Modifier.align(Alignment.BottomStart)) {
                    Text("映舟精选 · " + when (draft.heroStyle) {
                        "immersive" -> "沉浸大图"; "banner" -> "横幅"; "portrait" -> "竖版"
                        "deck" -> "卡组"; "split" -> "分栏"; "stacked" -> "叠层"; else -> "平铺"
                    }, color = Color.White, fontSize = (18 * scale).sp)
                    Text("评分 8.7 · 2026 · 剧情", color = Color.White.copy(alpha = .85f),
                        fontSize = (12 * scale).sp)
                }
            }
        }
        // 筛选样式预览：紧凑一行小字 / 胶囊 / 展开两行，跟着草稿变。
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("全部", "电影", "剧集", "动漫").forEachIndexed { i, label ->
                val chip = draft.filterStyle != "compact"
                Box(Modifier.clip(RoundedCornerShape(if (chip) 999.dp else 4.dp))
                    .background(if (i == 0) primary else variant)
                    .padding(horizontal = if (chip) 12.dp else 6.dp, vertical = 4.dp)) {
                    Text(label, color = if (i == 0) onPrimary else onBg,
                        fontSize = (11 * scale).sp, maxLines = 1)
                }
            }
            if (draft.filterStyle == "expanded") Text("更多筛选 ›", color = primary,
                fontSize = (11 * scale).sp, modifier = Modifier.padding(top = 4.dp))
        }
        // 卡片样式预览：海报网格/横卡/列表/杂志/叠字各长各样，不再一律竖海报。
        when (draft.cardStyle) {
            "list" -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(2) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.width(44.dp).aspectRatio(0.72f)
                            .clip(RoundedCornerShape(radius)).background(surface)
                            .border(draft.borderWidthDp.dp, primary.copy(alpha = .35f),
                                RoundedCornerShape(radius)))
                        Column {
                            Text("影片标题", color = onBg, fontSize = (13 * scale).sp, maxLines = 1)
                            Text("评分 8.7 · 剧情", color = onBg.copy(alpha = .6f),
                                fontSize = (11 * scale).sp, maxLines = 1)
                        }
                    }
                }
            }
            "landscape", "magazine" -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(2) { i ->
                    Column(Modifier.weight(if (draft.cardStyle == "magazine" && i == 0) 1.6f else 1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(Modifier.fillMaxWidth().aspectRatio(1.5f)
                            .clip(RoundedCornerShape(radius)).background(surface)
                            .border(draft.borderWidthDp.dp, primary.copy(alpha = .35f),
                                RoundedCornerShape(radius)))
                        Text("影片标题", color = onBg, fontSize = (11 * scale).sp, maxLines = 1)
                    }
                }
            }
            else -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(draft.gridColumns) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(Modifier.fillMaxWidth()
                            .aspectRatio(if (draft.cardStyle == "square") 1f else 0.72f)
                            .clip(RoundedCornerShape(radius))
                            .background(surface).border(draft.borderWidthDp.dp,
                                primary.copy(alpha = .35f), RoundedCornerShape(radius))) {
                            if (draft.cardStyle == "overlay") Text("影片标题",
                                color = onBg, fontSize = (11 * scale).sp, maxLines = 1,
                                modifier = Modifier.align(Alignment.BottomStart)
                                    .padding(6.dp))
                        }
                        if (draft.cardStyle != "overlay")
                            Text("影片标题", color = onBg, fontSize = (11 * scale).sp, maxLines = 1)
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.clip(RoundedCornerShape(radius)).background(primary)
                .padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text("开始播放", color = onPrimary, fontSize = (13 * scale).sp)
            }
            Box(Modifier.clip(RoundedCornerShape(radius)).background(variant)
                .padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text("收藏", color = onBg, fontSize = (13 * scale).sp)
            }
            Box(Modifier.clip(CircleShape).background(primary.copy(alpha = .16f))
                .padding(horizontal = 12.dp, vertical = 6.dp)) {
                Text("国产剧", color = primary, fontSize = (12 * scale).sp)
            }
        }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(radius)).background(surface)
            .padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("设置行示例", color = onBg, fontSize = (14 * scale).sp, fontWeight = FontWeight.Medium)
            Text("阅读段落示例：夜色漫过江面，船影在雾里缓缓靠岸，灯火一盏盏亮起来。",
                color = onBg.copy(alpha = .78f), fontSize = (13 * scale).sp, lineHeight = (19 * scale).sp)
        }
        // 底栏样式预览：液态=悬浮胶囊，毛玻璃=半透明直条，极简=细线文字。
        val navShape = if (draft.navigation == "liquid") RoundedCornerShape(24.dp)
            else RoundedCornerShape(6.dp)
        val navBg = when (draft.navigation) {
            "frosted" -> surface.copy(alpha = .55f)
            "minimal" -> bg
            else -> surface
        }
        Row(Modifier.fillMaxWidth().clip(navShape).background(navBg)
            .then(if (draft.navigation == "minimal")
                Modifier.border(1.dp, variant, navShape) else Modifier)
            .padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            listOf("首页", "推荐", "短剧", "阅读", "设置").forEachIndexed { index, label ->
                Text(label, color = if (index == 0) primary else onBg.copy(alpha = .6f),
                    fontSize = (12 * scale).sp,
                    fontWeight = if (index == 0) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
        Text("底栏 · " + when (draft.navigation) {
            "frosted" -> "毛玻璃"; "minimal" -> "极简"; else -> "液态玻璃"
        } + "　色调 · " + when (draft.tone) {
            "white" -> "纯白"; "ice" -> "冰蓝"; else -> "跟随全局"
        }, color = onBg.copy(alpha = .55f), fontSize = (11 * scale).sp)
    }
}

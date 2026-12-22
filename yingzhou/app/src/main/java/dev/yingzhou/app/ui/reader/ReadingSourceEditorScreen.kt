package dev.yingzhou.app.ui.reader

import dev.yingzhou.app.ui.yzOutlinedTextFieldColors

import dev.yingzhou.app.ui.YzShape

import dev.yingzhou.app.ui.YzSwitch

import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.yingzhou.app.reader.legado.BookRules
import dev.yingzhou.app.reader.legado.LegadoStore
import dev.yingzhou.app.reader.legado.SourceEditModel
import dev.yingzhou.app.reader.legado.SourceFieldKind
import dev.yingzhou.app.subscription.TvBoxJson
import dev.yingzhou.app.ui.player.SearchSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/**
 * Full-screen book-source editor: Archive-style tabs
 * （基本/搜索/发现/详情/目录/正文/高级）, form <-> raw JSON switching,
 * save-time validation, and live search/discover tests against the saved rule.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReadingSourceEditorScreen(
    source: SearchSource,
    rawJson: String,
    dismiss: () -> Unit,
    notify: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var current by remember(source.id) { mutableStateOf(source) }
    var original by remember(source.id) { mutableStateOf(rawJson) }
    var values by remember(source.id) { mutableStateOf(SourceEditModel.extract(rawJson)) }
    var jsonMode by remember { mutableStateOf(false) }
    var jsonText by remember(source.id) { mutableStateOf(SourceEditModel.pretty(rawJson)) }
    var tab by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf("") }
    var keyword by remember { mutableStateOf("斗破苍穹") }
    var confirmClose by remember { mutableStateOf(false) }
    var debugging by remember { mutableStateOf<SearchSource?>(null) }

    fun dirty(): Boolean = if (jsonMode)
        runCatching { SourceEditModel.pretty(jsonText) != SourceEditModel.pretty(original) }
            .getOrDefault(true)
    else values != SourceEditModel.extract(original)

    fun currentJson(): String = if (jsonMode) jsonText else SourceEditModel.apply(original, values)

    fun validation(): SourceEditModel.Validation =
        SourceEditModel.validate(SourceEditModel.extract(currentJson()))

    /** Validate + persist; returns the saved source or null after reporting. */
    suspend fun save(): SearchSource? {
        val json = try { currentJson() } catch (e: Exception) {
            report = "JSON 格式错误：${e.message?.take(160)}"; return null
        }
        val check = try { validation() } catch (e: Exception) {
            report = "JSON 格式错误：${e.message?.take(160)}"; return null
        }
        if (!check.ok) {
            report = check.errors.joinToString("\n") { "· $it" }
            return null
        }
        val saved = try { LegadoStore.replace(current, json) } catch (e: CancellationException) { throw e }
            catch (e: Exception) { report = e.message?.take(240) ?: "保存失败，请重试"; return null }
        current = saved
        original = LegadoStore.read(saved.id)
        values = SourceEditModel.extract(original)
        jsonText = SourceEditModel.pretty(original)
        if (check.warnings.isNotEmpty())
            report = "已保存。提醒：\n" + check.warnings.joinToString("\n") { "· $it" }
        return saved
    }

    fun task(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try { block() } catch (e: CancellationException) { throw e }
                catch (e: Exception) { report = e.message?.take(300) ?: "操作失败，请重试" }
                finally { busy = false }
        }
    }

    Dialog(onDismissRequest = { if (dirty()) confirmClose = true else dismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = colors.surface) {
            Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                    navigationIcon = {
                        IconButton(onClick = { if (dirty()) confirmClose = true else dismiss() }) {
                            Icon(dev.yingzhou.app.ui.appGlyph("left"), "返回")
                        }
                    },
                    title = {
                        Column {
                            Text("编辑书源", style = MaterialTheme.typography.titleLarge,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(values["bookSourceName"].orEmpty().ifBlank { current.name },
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                        }
                    },
                    actions = {
                        TextButton(enabled = !busy, onClick = {
                            // Switching views round-trips through the model so
                            // neither side silently drops the other's edits.
                            try {
                                if (jsonMode) values = SourceEditModel.extract(jsonText)
                                else jsonText = SourceEditModel.pretty(currentJson())
                                jsonMode = !jsonMode
                            } catch (e: Exception) {
                                report = "JSON 格式错误，修正后才能切换：${e.message?.take(160)}"
                            }
                        }) {
                            Icon(dev.yingzhou.app.ui.appGlyph("code"), null, Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp)); Text(if (jsonMode) "表单" else "JSON")
                        }
                        Button(enabled = !busy, onClick = {
                            report = ""; task { if (save() != null && report.isBlank()) notify("已保存书源") }
                        }) { Text("保存") }
                        Spacer(Modifier.width(8.dp))
                    })
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (jsonMode) {
                    Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("书源 JSON", style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold)
                        Text("原始规则，保存时校验；表单未覆盖的字段也在这里改。",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant)
                        OutlinedTextField(jsonText, { jsonText = it },
                            Modifier.weight(1f).fillMaxWidth(),
                            shape = YzShape.prowControl,
                            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), colors = yzOutlinedTextFieldColors())
                    }
                } else {
                    // Archive-style tab strip: pill tabs on one scrollable row,
                    // selected tab filled, the rest quiet — no clipped labels.
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SourceEditModel.tabs.forEachIndexed { index, title ->
                            val selected = tab == index
                            Surface(onClick = { tab = index },
                                modifier = Modifier.semantics { this.selected = selected },
                                shape = RoundedCornerShape(50),
                                color = if (selected) colors.primaryContainer
                                    else colors.surfaceVariant.copy(.45f),
                                contentColor = if (selected) colors.onPrimaryContainer
                                    else colors.onSurfaceVariant) {
                                Text(title, Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (selected) FontWeight.SemiBold
                                        else FontWeight.Normal)
                            }
                        }
                    }
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp)) {
                        // Grouped fields, Archive edit-page style: a section
                        // header, then its fields in one quiet card with the
                        // label above each input (never a floating label
                        // clipped by the field border).
                        SourceEditModel.sectionsOf(SourceEditModel.tabs[tab])
                            .forEach { (section, specs) ->
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(Modifier.size(width = 3.dp, height = 16.dp)
                                        .background(colors.primary, RoundedCornerShape(2.dp)))
                                    Text(section, style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold, color = colors.primary)
                                    Text("${specs.size} 项",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.onSurfaceVariant)
                                }
                                if (section == "登录") {
                                    val declared = listOf("loginUrl", "loginUi", "loginCheckJs")
                                        .any { values[it].orEmpty().isNotBlank() }
                                    Text(if (declared)
                                        "已声明登录能力：管理页、发现页与阅读页会显示登录入口。"
                                        else "未填登录字段：各处不显示登录入口；填任一字段后显示。",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant)
                                }
                                Surface(shape = RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.card),
                                    color = colors.surfaceVariant.copy(.30f)) {
                                    Column(Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                        specs.forEach { spec ->
                                            val value = values[spec.path].orEmpty()
                                            if (spec.kind == SourceFieldKind.BOOLEAN) {
                                                Row(Modifier.fillMaxWidth(),
                                                    verticalAlignment = Alignment.CenterVertically) {
                                                    Column(Modifier.weight(1f)) {
                                                        Text(spec.label,
                                                            style = MaterialTheme.typography.bodyLarge)
                                                        Text(spec.path,
                                                            style = MaterialTheme.typography.labelSmall
                                                                .copy(fontFamily = FontFamily.Monospace),
                                                            color = colors.onSurfaceVariant)
                                                        if (spec.hint.isNotBlank()) Text(spec.hint,
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = colors.onSurfaceVariant)
                                                    }
                                                    YzSwitch(value.equals("true", true), { on ->
                                                        values = values + (spec.path to on.toString())
                                                    })
                                                }
                                            } else {
                                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    Row(verticalAlignment = Alignment.Bottom) {
                                                        Text(spec.label,
                                                            Modifier.weight(1f),
                                                            style = MaterialTheme.typography.labelLarge,
                                                            fontWeight = FontWeight.Medium,
                                                            maxLines = 2,
                                                            overflow = TextOverflow.Ellipsis)
                                                        if (spec.path !in spec.label) Text(spec.path,
                                                            style = MaterialTheme.typography.labelSmall
                                                                .copy(fontFamily = FontFamily.Monospace),
                                                            color = colors.onSurfaceVariant,
                                                            maxLines = 1)
                                                    }
                                                    OutlinedTextField(value,
                                                        { values = values + (spec.path to it) },
                                                        Modifier.fillMaxWidth(),
                                                        shape = YzShape.prowControl,
                                                        colors = OutlinedTextFieldDefaults.colors(
                                                            focusedContainerColor = colors.surface,
                                                            unfocusedContainerColor = colors.surface,
                                                            focusedBorderColor = colors.primary,
                                                            unfocusedBorderColor =
                                                                colors.outlineVariant.copy(alpha = .55f)),
                                                        placeholder = if (spec.hint.isBlank()) null else
                                                            ({ Text(spec.hint, maxLines = 2,
                                                                overflow = TextOverflow.Ellipsis) }),
                                                        singleLine = spec.kind != SourceFieldKind.LONG_TEXT,
                                                        minLines = if (spec.kind == SourceFieldKind.LONG_TEXT) 4 else 1,
                                                        maxLines = if (spec.kind == SourceFieldKind.LONG_TEXT) 12 else 1,
                                                        textStyle = if (spec.path.startsWith("rule") ||
                                                            spec.path in setOf("jsLib", "header", "loginUi", "loginUrl"))
                                                            MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace)
                                                            else MaterialTheme.typography.bodyLarge)
                                                    if (spec.hint.isNotBlank() && value.isNotBlank())
                                                        Text(spec.hint,
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = colors.onSurfaceVariant)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        Text("未在表单中的原始字段（如 customButton、eventListener）保存时原样保留，可切到 JSON 查看。",
                            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                }
                Surface(color = colors.surface.copy(.92f),
                    border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = .55f))) {
                    Column(Modifier.navigationBarsPadding()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(keyword, { keyword = it.take(64) },
                                Modifier.weight(1f), singleLine = true,
                                shape = YzShape.prowControl,
                                placeholder = { Text("测试关键词") },
                                label = { Text("测试关键词") }, colors = yzOutlinedTextFieldColors())
                        }
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(enabled = !busy && keyword.isNotBlank(),
                                modifier = Modifier.weight(1f), onClick = {
                                task {
                                    val saved = save() ?: return@task
                                    val data = withTimeout(65_000) {
                                        BookRules.call(saved.id, "search", keyword = keyword.trim())
                                    }
                                    val books = TvBoxJson.list(data)
                                    report = if (books.isEmpty())
                                        "搜索测试完成：未返回书籍，请检查搜索地址与列表规则（或先登录）"
                                    else "搜索测试成功：返回 ${books.size} 本，第一本「${books.first().vodName}」"
                                }
                            }) { Text("测搜索") }
                            OutlinedButton(enabled = !busy,
                                modifier = Modifier.weight(1f), onClick = {
                                task {
                                    val saved = save() ?: return@task
                                    val data = withTimeout(65_000) { BookRules.explore(saved.id) }
                                    val home = TvBoxJson.home(data)
                                    report = "发现测试完成：${home.classes.size} 个分类、${home.list.size} 本书目" +
                                        if (home.classes.isEmpty() && home.list.isEmpty())
                                            "，请检查发现地址与列表规则（或先登录）" else ""
                                }
                            }) { Text("测发现") }
                            OutlinedButton(enabled = !busy,
                                modifier = Modifier.weight(.7f), onClick = {
                                report = try {
                                    val check = validation()
                                    buildString {
                                        if (check.ok) append("校验通过") else
                                            append(check.errors.joinToString("\n") { "· $it" })
                                        if (check.warnings.isNotEmpty()) {
                                            if (isNotEmpty()) append("\n")
                                            append(check.warnings.joinToString("\n") { "提醒：$it" })
                                        }
                                    }
                                } catch (e: Exception) { "JSON 格式错误：${e.message?.take(160)}" }
                            }) { Text("校验") }
                        }
                        OutlinedButton(enabled = !busy && keyword.isNotBlank(),
                            modifier = Modifier.fillMaxWidth(), onClick = {
                            task { save()?.let { debugging = it } }
                        }) { Text("调试链路（校验→搜索→详情→目录→正文）") }
                        Text("测试会先保存当前修改，再用保存后的规则联网验证。",
                            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                }
            }
        }
    }
    if (report.isNotBlank()) AlertDialog(onDismissRequest = { report = "" },
        title = { Text("书源校验 / 测试") }, text = {
            Text(report, Modifier.verticalScroll(rememberScrollState()))
        }, confirmButton = { TextButton(onClick = { report = "" }) { Text("确定") } })
    debugging?.let { saved ->
        ReadingSourceDebugDialog(saved.id, saved.name, keyword.trim()) { debugging = null }
    }
    if (confirmClose) AlertDialog(onDismissRequest = { confirmClose = false },
        title = { Text("放弃未保存的修改？") },
        text = { Text("当前编辑尚未保存，返回将丢失这些修改。") },
        confirmButton = { TextButton(onClick = { confirmClose = false; dismiss() }) {
            Text("放弃修改", color = colors.error) } },
        dismissButton = { TextButton(onClick = { confirmClose = false }) { Text("继续编辑") } })
}

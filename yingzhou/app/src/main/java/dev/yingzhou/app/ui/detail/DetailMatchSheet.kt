package dev.yingzhou.app.ui.detail

import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.recommendation.TitleDetailRepository
import dev.yingzhou.app.recommendation.TmdbCandidate
import kotlinx.coroutines.launch

/**
 * 06 智能分流未匹配弹层：跳过进原生 / 手动搜索匹配 / 此源不再提示。
 * 只在 TMDB 已配置、非跳过类目、未匹配且该源未设不再提示时由详情页弹出一次。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TmdbUnmatchedSheet(
    title: String,
    onSkip: () -> Unit,
    onManualSearch: () -> Unit,
    onNoPromptSource: () -> Unit,
) {
    // 优化53：走共享 YzBottomSheet（不透明 surface+紧凑把手），
    // 裸 ModalBottomSheet 在自定义主题下透底叠字。
    dev.yingzhou.app.ui.YzBottomSheet(onDismissRequest = onSkip) {
        // 小高屏（横屏/分屏/大字体）限高+滚动，三个按钮都可达不被裁。
        val maxSheetHeight =
            (LocalConfiguration.current.screenHeightDp * 0.85f).dp
        Column(
            Modifier.fillMaxWidth().heightIn(max = maxSheetHeight)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("未找到匹配", style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold)
            Text(
                "未能自动匹配到「$title」的影视信息。可以跳过直接使用原生详情，"
                    + "或手动搜索选择正确的条目。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            // 优化53：三行动分级——手动匹配主行动实心、跳过次级、
            // 不再提示弱行动（旧版三颗同权重文字钮分不清主次）。
            androidx.compose.material3.Button(onClick = onManualSearch,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                shape = dev.yingzhou.app.ui.YzShape.prowButton) {
                Text("手动搜索匹配") }
            androidx.compose.material3.FilledTonalButton(onClick = onSkip,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                shape = dev.yingzhou.app.ui.YzShape.prowButton) {
                Text("跳过，使用原生详情") }
            TextButton(onClick = onNoPromptSource, modifier = Modifier.fillMaxWidth()
                .heightIn(min = 48.dp)) { Text("此源不再提示") }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/** 手动搜索选片：真实 TMDB 候选列表，点选即保存覆盖并刷新详情。 */
@Composable
internal fun TmdbManualMatchDialog(
    initialQuery: String,
    onPick: (TmdbCandidate) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var query by remember(initialQuery) { mutableStateOf(initialQuery) }
    var loading by remember(initialQuery) { mutableStateOf(false) }
    var searched by remember(initialQuery) { mutableStateOf(false) }
    var candidates by remember(initialQuery) { mutableStateOf<List<TmdbCandidate>>(emptyList()) }
    var searchError by remember(initialQuery) { mutableStateOf("") }

    val search: () -> Unit = {
        if (!loading && query.isNotBlank()) {
            loading = true
            scope.launch {
                try {
                    val result = TitleDetailRepository(context)
                        .searchTmdbCandidates(query)
                    candidates = result.candidates
                    searchError = result.error
                    searched = true
                } finally {
                    loading = false
                }
            }
        }
    }
    LaunchedEffect(initialQuery) { search() }

    AlertDialog(
        onDismissRequest = onDismiss,
        // 优化53：容器色显式不透明，与全内页弹层同一口径。
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("手动匹配 TMDB") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = query, onValueChange = { query = it },
                        singleLine = true, modifier = Modifier.weight(1f),
                        label = { Text("片名") },
                        trailingIcon = if (query.isNotEmpty()) ({ IconButton(onClick = { query = "" }) {
                            Icon(dev.yingzhou.app.ui.appGlyph("close"), "清空片名") } }) else null,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { search() }),
                        colors = dev.yingzhou.app.ui.yzOutlinedTextFieldColors(),
                        shape = dev.yingzhou.app.ui.YzShape.prowControl,
                    )
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = search, enabled = !loading,
                        modifier = Modifier.heightIn(min = 48.dp)) { Text("搜索") }
                }
                when {
                    loading -> Row(
                        Modifier.fillMaxWidth().padding(vertical = 16.dp),
                        horizontalArrangement = Arrangement.Center,
                    ) { CircularProgressIndicator(Modifier.size(28.dp)) }
                    searched && candidates.isEmpty() -> Text(
                        searchError.ifBlank {
                            "没有搜到候选条目，换个片名再试，或跳过使用原生详情。"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    else -> LazyColumn(Modifier.heightIn(max = 380.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(candidates, key = { it.mediaType + ":" + it.tmdbId }) { c ->
                            Row(
                                Modifier.fillMaxWidth()
                                    .clip(dev.yingzhou.app.ui.YzShape.prowControl)
                                    .background(MaterialTheme.colorScheme
                                        .surfaceContainerLow)
                                    .clickable { onPick(c) }
                                    .heightIn(min = 56.dp)
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(c.title.ifBlank { c.originalTitle },
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        listOf(
                                            if (c.mediaType == "tv") "剧集" else "电影",
                                            c.year,
                                            if (c.rating.isNotBlank()) "TMDB ${c.rating}" else "",
                                            c.originalTitle.takeIf { it != c.title }.orEmpty(),
                                        ).filter { it.isNotBlank() }.joinToString(" · "),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Text("选择", color = MaterialTheme.colorScheme.primary,
                                    style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

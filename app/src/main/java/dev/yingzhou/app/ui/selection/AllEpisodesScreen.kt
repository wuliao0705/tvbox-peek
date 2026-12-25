package dev.yingzhou.app.ui.selection

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.yingzhou.app.ui.medialist.CardArtworkImage
import dev.yingzhou.app.data.PlayGroup
import dev.yingzhou.app.ui.YzSpace
import dev.yingzhou.app.ui.appGlyph
import dev.yingzhou.app.ui.player.PlayerSourceRow
import dev.yingzhou.app.ui.rememberYzTapHaptic
import dev.yingzhou.app.ui.yzPressScale

// 作者：无聊
/**
 * 全部选集新界面（播放预览施工59 路B，对照预览「全部选集」屏）：
 * 页头（返回 + 全部选集 + 片名/共N集/更新备注/线路）→ 线路行
 * （多线路可切，单线路只在副标题显示）→ 工具行（列表/宫格切换、
 * 正倒序、展开全部简介、集数跳转）→ 20 集分组 chips → 本组集区。
 * 列表行 = 16:9 图区 + 第N集/标题/简介（展开收起）；
 * 宫格 = 集号格 + 集名小字。当前集高亮 + 状态标记，点集直接
 * onSelect(线路, 原始集索引) 起播，不跳页不重编号。
 * 图区降级复用 [EpisodeCardRules.resolveArt]：真单集剧照/真帧
 * 才称剧照，多集共享海报跳过海报级落集号氛围底，不冒充。
 * 简介只认 [infos] 里的真单集资料，无资料不摆展开钮、不编简介。
 * 宿主决定容器（播放下半区整屏 / 选集弹层内页），本屏只填满。
 */
@Composable
fun AllEpisodesScreen(
    groups: List<PlayGroup>,
    selectedGroup: Int,
    selectedEpisode: Int,
    onSelect: (Int, Int) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = "",
    remarks: String = "",
    posterUrl: String = "",
    infos: Map<Int, AllEpisodeInfo> = emptyMap(),
    infoNote: String = "",
    statusLabel: String? = "正在播放",
    resumeEpisode: Int? = null,
    resumeFraction: Float? = null,
    initialGroup: Int = selectedGroup,
    onReload: (() -> Unit)? = null,
    onFindSource: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    var browseGroup by rememberSaveable(selectedGroup, initialGroup) {
        mutableIntStateOf(initialGroup)
    }
    val safeGroup = browseGroup.coerceIn(0, groups.lastIndex.coerceAtLeast(0))
    val episodes = groups.getOrNull(safeGroup)?.episodes.orEmpty()
    val total = episodes.size
    val browsingSelected = safeGroup == selectedGroup
    var group by rememberSaveable(safeGroup, total) {
        mutableIntStateOf(
            AllEpisodesRules.initialGroup(browsingSelected, selectedEpisode, total))
    }
    val safeEpisodeGroup = group.coerceIn(
        0, (AllEpisodesRules.groupCount(total) - 1).coerceAtLeast(0))
    var mode by rememberSaveable { mutableStateOf(AllEpisodesMode.LIST) }
    var descending by rememberSaveable { mutableIntStateOf(0) }
    var expandAll by rememberSaveable(safeGroup) { mutableStateOf(false) }
    var synopsisOverrides by remember(safeGroup) {
        mutableStateOf<Set<Int>>(emptySet())
    }
    var jumpText by rememberSaveable { mutableStateOf("") }
    var jumpError by remember { mutableStateOf<String?>(null) }
    var jumpHighlight by remember { mutableStateOf<Int?>(null) }
    // 待滚动的展示位置（打开定位当前集/跳转/切组切序后锚定），
    // 消费后清空，用户手动滚动不被拽回。
    var scrollRequest by remember(safeGroup, total) {
        mutableStateOf<Int?>(
            if (browsingSelected && selectedEpisode in 0 until total) {
                AllEpisodesRules.positionOf(
                    total, AllEpisodesRules.groupOf(selectedEpisode),
                    descending = descending == 1, episode = selectedEpisode)
                    .takeIf { it >= 0 }
            } else {
                null
            })
    }
    val ordered = AllEpisodesRules.orderedIndices(
        total, safeEpisodeGroup, descending == 1)
    val anyOverview = episodes.indices.any {
        infos[it]?.overview?.isNotBlank() == true
    }
    val keyboard = LocalSoftwareKeyboardController.current

    fun anchorScroll(episode: Int?) {
        val position = episode?.let {
            AllEpisodesRules.positionOf(
                total, safeEpisodeGroup, descending == 1, it)
        } ?: -1
        scrollRequest = if (position >= 0) position else 0
    }

    fun doJump() {
        val target = AllEpisodesRules.parseJump(jumpText, total)
        if (target == null) {
            jumpError = AllEpisodesRules.jumpError(total)
            return
        }
        jumpError = null
        jumpHighlight = target
        group = AllEpisodesRules.groupOf(target)
        scrollRequest = AllEpisodesRules.positionOf(
            total, AllEpisodesRules.groupOf(target), descending == 1, target)
            .coerceAtLeast(0)
        keyboard?.hide()
    }

    Column(modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp)
                .padding(start = 4.dp, end = YzSpace.page),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val backInteraction = remember { MutableInteractionSource() }
            IconButton(
                onClick = onBack, interactionSource = backInteraction,
                modifier = Modifier.yzPressScale(backInteraction, .9f),
            ) {
                Icon(appGlyph("left"), "返回选集")
            }
            Column(Modifier.weight(1f)) {
                Text(
                    if (total > 0) "全部选集 · $total" else "全部选集",
                    fontSize = SelectionPresentation.PAGE_TITLE_SP.sp, lineHeight = 22.sp,
                    fontWeight = FontWeight.Bold, maxLines = 1)
                val subtitle = AllEpisodesRules.headerSubtitle(
                    title = title, total = total, remarks = remarks,
                    lineName = groups.getOrNull(safeGroup)?.name
                        ?.ifBlank { "线路${safeGroup + 1}" }.orEmpty())
                if (subtitle.isNotEmpty()) Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (anyOverview) ToolPill(
                label = if (expandAll) "收起简介" else "展开简介",
                description = if (expandAll) "收起全部单集简介" else "展开全部单集简介",
            ) { expandAll = !expandAll; synopsisOverrides = emptySet() }
            Text(
                "完成", style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold, color = colors.primary,
                modifier = Modifier.clip(RoundedCornerShape(50))
                    .clickable(role = Role.Button, onClickLabel = "完成选集") { onBack() }
                    .padding(horizontal = 10.dp, vertical = 12.dp))
        }
        if (groups.size > 1) {
            PlayerSourceRow(groups, safeGroup) { target ->
                browseGroup = target
                jumpHighlight = null
                jumpError = null
                val targetTotal = groups.getOrNull(target)?.episodes?.size ?: 0
                group = AllEpisodesRules.initialGroup(
                    target == selectedGroup, selectedEpisode, targetTotal)
                scrollRequest = if (target == selectedGroup &&
                    selectedEpisode in 0 until targetTotal
                ) {
                    AllEpisodesRules.positionOf(
                        targetTotal, AllEpisodesRules.groupOf(selectedEpisode),
                        descending == 1, selectedEpisode).coerceAtLeast(0)
                } else {
                    0
                }
            }
        }
        // 工具行：形态切换 / 排序 / 展开全部简介 / 跳转，窄屏横滑不挤压。
        LazyRow(
            contentPadding = PaddingValues(
                horizontal = YzSpace.page, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            item(key = "mode") {
                Row(
                    Modifier.clip(RoundedCornerShape(50))
                        .background(colors.surfaceContainerHigh)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    ModeSegment("列表", "list", mode == AllEpisodesMode.LIST) {
                        if (mode != AllEpisodesMode.LIST) {
                            mode = AllEpisodesMode.LIST
                            anchorScroll(jumpHighlight ?: selectedEpisode
                                .takeIf { browsingSelected })
                        }
                    }
                    ModeSegment("宫格", "grid", mode == AllEpisodesMode.GRID) {
                        if (mode != AllEpisodesMode.GRID) {
                            mode = AllEpisodesMode.GRID
                            anchorScroll(jumpHighlight ?: selectedEpisode
                                .takeIf { browsingSelected })
                        }
                    }
                }
            }
            if (browsingSelected && selectedEpisode in 0 until total) item(key = "locate") {
                ToolPill(label = "定位", description = "定位到当前集") {
                    group = AllEpisodesRules.groupOf(selectedEpisode)
                    scrollRequest = AllEpisodesRules.positionOf(
                        total, AllEpisodesRules.groupOf(selectedEpisode),
                        descending == 1, selectedEpisode).coerceAtLeast(0)
                }
            }
            if (total > 1) item(key = "sort") {
                ToolPill(
                    label = if (descending == 1) "排序 倒序" else "排序 正序",
                    description = if (descending == 1) {
                        "切换为正序选集"
                    } else {
                        "切换为倒序选集"
                    },
                ) {
                    descending = if (descending == 1) 0 else 1
                    val anchor = jumpHighlight ?: selectedEpisode
                        .takeIf { browsingSelected }
                    val position = anchor?.let {
                        AllEpisodesRules.positionOf(
                            total, safeEpisodeGroup, descending == 1, it)
                    } ?: -1
                    scrollRequest = if (position >= 0) position else 0
                }
            }
            if (anyOverview) item(key = "expand") {
                ToolPill(
                    label = if (expandAll) "收起全部简介" else "展开全部简介",
                    description = if (expandAll) {
                        "收起全部单集简介"
                    } else {
                        "展开全部单集简介"
                    },
                ) {
                    expandAll = !expandAll
                    synopsisOverrides = emptySet()
                }
            }
            if (total > 1) item(key = "jump") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = colors.surfaceContainerHigh,
                        contentColor = colors.onSurface,
                        modifier = Modifier.heightIn(min = 48.dp)
                            .border(
                                1.dp,
                                if (jumpError != null) colors.error
                                else colors.outlineVariant.copy(alpha = .6f),
                                RoundedCornerShape(50)),
                    ) {
                        BasicTextField(
                            value = jumpText,
                            onValueChange = {
                                jumpText = it.take(12)
                                jumpError = null
                            },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium
                                .copy(color = colors.onSurface),
                            cursorBrush = SolidColor(colors.primary),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Number,
                                imeAction = ImeAction.Go),
                            keyboardActions = KeyboardActions(
                                onGo = { doJump() }),
                            modifier = Modifier.width(128.dp)
                                .semantics { contentDescription = "跳转集数" },
                            decorationBox = { inner ->
                                Box(
                                    Modifier.padding(
                                        horizontal = 14.dp, vertical = 12.dp),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    if (jumpText.isEmpty()) Text(
                                        "跳转到集数",
                                        style = MaterialTheme.typography
                                            .bodyMedium,
                                        color = colors.onSurfaceVariant)
                                    inner()
                                }
                            },
                        )
                    }
                    ToolPill(label = "跳转", description = "跳转到输入的集数") {
                        doJump()
                    }
                }
            }
        }
        if (infoNote.isNotBlank() && !anyOverview) Text(
            infoNote, style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = YzSpace.page, vertical = 2.dp))
        jumpError?.let { error ->
            Text(
                error,
                style = MaterialTheme.typography.bodySmall,
                color = colors.error,
                modifier = Modifier.padding(
                    horizontal = YzSpace.page, vertical = 2.dp))
        }
        // 20 集分组 chips：只有一组时不摆空壳。
        if (AllEpisodesRules.groupCount(total) > 1) {
            val chipState = rememberLazyListState()
            LaunchedEffect(safeEpisodeGroup) {
                chipState.scrollToItem(safeEpisodeGroup)
            }
            LazyRow(
                state = chipState,
                contentPadding = PaddingValues(
                    horizontal = YzSpace.page, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(
                    AllEpisodesRules.groupCount(total),
                    key = { it },
                ) { index ->
                    val selected = index == safeEpisodeGroup
                    val interaction = remember { MutableInteractionSource() }
                    Surface(
                        onClick = {
                            group = index
                            jumpHighlight = null
                            val position = if (browsingSelected) {
                                AllEpisodesRules.positionOf(
                                    total, index, descending == 1,
                                    selectedEpisode)
                            } else {
                                -1
                            }
                            scrollRequest = if (position >= 0) position else 0
                        },
                        interactionSource = interaction,
                        shape = RoundedCornerShape(50),
                        color = if (selected) colors.primary
                            else colors.surfaceContainerHigh,
                        contentColor = if (selected) colors.onPrimary
                            else colors.onSurfaceVariant,
                        modifier = Modifier.heightIn(min = 48.dp)
                            .yzPressScale(interaction, .94f)
                            .semantics {
                                this.selected = selected
                                contentDescription = "第 " +
                                    AllEpisodesRules.groupLabel(total, index)
                            },
                    ) {
                        Box(
                            Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                AllEpisodesRules.groupLabel(total, index),
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.Bold
                                    else FontWeight.Normal)
                        }
                    }
                }
            }
        }
        when {
            episodes.isEmpty() -> Column(
                Modifier.fillMaxWidth().weight(1f).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    "当前线路暂无选集",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant)
                if (onReload != null || onFindSource != null) {
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (onReload != null) ToolPill("重新加载", "重新加载选集") {
                            onReload()
                        }
                        if (onFindSource != null) {
                            ToolPill("找其他片源", "找其他片源") { onFindSource() }
                        }
                    }
                }
            }
            mode == AllEpisodesMode.GRID -> {
                val columns = AllEpisodesRules.gridColumns(
                    LocalConfiguration.current.screenWidthDp.toFloat() -
                        YzSpace.page.value * 2)
                val gridState = remember(safeGroup) {
                    androidx.compose.foundation.lazy.LazyListState()
                }
                LaunchedEffect(scrollRequest, mode, safeGroup, total) {
                    val target = scrollRequest ?: return@LaunchedEffect
                    val row = (target / columns).coerceAtLeast(0)
                    if (row > 0) gridState.animateScrollToItem(row)
                    else gridState.scrollToItem(0)
                    scrollRequest = null
                }
                LazyColumn(
                    Modifier.fillMaxWidth().weight(1f), state = gridState,
                    contentPadding = PaddingValues(
                        horizontal = YzSpace.page, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val chunked = ordered.chunked(columns)
                    items(chunked.size, key = { it }) { rowIndex ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            chunked[rowIndex].forEach { index ->
                                val episode = episodes[index]
                                val info = infos[index]
                                AllEpisodeCell(
                                    index = index,
                                    label = AllEpisodesRules.rowTitle(
                                        info?.title.orEmpty(), episode.name,
                                        index),
                                    current = browsingSelected &&
                                        index == selectedEpisode,
                                    located = index == jumpHighlight,
                                    enabled = episode.url.isNotBlank(),
                                    statusLabel = statusLabel,
                                    onClick = { onSelect(safeGroup, index) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            repeat(columns - chunked[rowIndex].size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
            else -> {
                val listState = remember(safeGroup) {
                    androidx.compose.foundation.lazy.LazyListState()
                }
                LaunchedEffect(scrollRequest, mode, safeGroup, total) {
                    val target = scrollRequest ?: return@LaunchedEffect
                    if (target > 0) listState.animateScrollToItem(target)
                    else listState.scrollToItem(0)
                    scrollRequest = null
                }
                LazyColumn(
                    Modifier.fillMaxWidth().weight(1f), state = listState,
                    contentPadding = PaddingValues(
                        horizontal = YzSpace.page, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(ordered, key = { it }) { index ->
                        val episode = episodes[index]
                        val info = infos[index]
                        AllEpisodeRow(
                            index = index,
                            episodeName = episode.name,
                            info = info,
                            titleForAmbient = title,
                            posterUrl = posterUrl,
                            posterShared = total > 1,
                            current = browsingSelected &&
                                index == selectedEpisode,
                            located = index == jumpHighlight,
                            enabled = episode.url.isNotBlank(),
                            statusLabel = statusLabel,
                            progressFraction = if (index == resumeEpisode) {
                                resumeFraction
                            } else {
                                null
                            },
                            synopsisExpanded = AllEpisodesRules
                                .isSynopsisExpanded(
                                    index, expandAll, synopsisOverrides),
                            onToggleSynopsis = {
                                synopsisOverrides = AllEpisodesRules
                                    .toggleSynopsis(synopsisOverrides, index)
                            },
                            onClick = { onSelect(safeGroup, index) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ModeSegment(
    label: String, glyph: String, selected: Boolean, onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        interactionSource = interaction,
        shape = RoundedCornerShape(50),
        color = if (selected) colors.primary else Color.Transparent,
        contentColor = if (selected) colors.onPrimary
            else colors.onSurfaceVariant,
        modifier = Modifier.heightIn(min = 42.dp)
            .yzPressScale(interaction, .94f)
            .semantics {
                this.selected = selected
                contentDescription = "${label}形态选集"
            },
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(appGlyph(glyph), null, Modifier.size(16.dp))
            Text(
                label, style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold
                    else FontWeight.Medium)
        }
    }
}

@Composable
private fun ToolPill(label: String, description: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        interactionSource = interaction,
        shape = RoundedCornerShape(50),
        color = colors.surfaceContainerHigh,
        contentColor = colors.onSurfaceVariant,
        modifier = Modifier.heightIn(min = 48.dp)
            .yzPressScale(interaction, .94f)
            .semantics { contentDescription = description },
    ) {
        Box(
            Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                label, style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
}

/** 宫格集格：大集号 + 集名小字；当前集实心主色 + 状态字。 */
@Composable
private fun AllEpisodeCell(
    index: Int,
    label: String,
    current: Boolean,
    located: Boolean,
    enabled: Boolean,
    statusLabel: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val tapHaptic = rememberYzTapHaptic()
    val shape = RoundedCornerShape(12.dp)
    val subLabel = when {
        !enabled -> "不可播"
        current && !statusLabel.isNullOrBlank() -> statusLabel
        else -> label
    }
    Surface(
        onClick = { tapHaptic(); onClick() },
        enabled = enabled,
        interactionSource = interaction,
        shape = shape,
        color = if (current) colors.primary else colors.surfaceContainerHigh,
        contentColor = when {
            current -> colors.onPrimary
            !enabled -> colors.outline
            else -> colors.onSurface
        },
        modifier = modifier.heightIn(min = 64.dp)
            .then(
                if (located && !current) {
                    Modifier.border(1.5.dp, colors.primary, shape)
                } else {
                    Modifier
                })
            .yzPressScale(interaction, .94f)
            .semantics {
                this.selected = current
                contentDescription = "第 ${index + 1} 集" +
                    (subLabel.takeIf { it.isNotBlank() }
                        ?.let { "，$it" }.orEmpty())
            },
    ) {
        Column(
            Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                "${index + 1}",
                fontFamily = FontFamily.Monospace, fontSize = 17.sp,
                fontWeight = FontWeight.Bold, maxLines = 1)
            if (subLabel.isNotBlank()) Text(
                subLabel,
                style = MaterialTheme.typography.labelSmall,
                color = when {
                    current -> colors.onPrimary.copy(alpha = .85f)
                    !enabled -> colors.outline
                    else -> colors.onSurfaceVariant
                },
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** 列表集行：图区（降级规则同剧照卡）+ 集号/标题/简介展开收起。 */
@Composable
private fun AllEpisodeRow(
    index: Int,
    episodeName: String,
    info: AllEpisodeInfo?,
    titleForAmbient: String,
    posterUrl: String,
    posterShared: Boolean,
    current: Boolean,
    located: Boolean,
    enabled: Boolean,
    statusLabel: String?,
    progressFraction: Float?,
    synopsisExpanded: Boolean,
    onToggleSynopsis: () -> Unit,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val tapHaptic = rememberYzTapHaptic()
    val shape = RoundedCornerShape(14.dp)
    val rowTitle = AllEpisodesRules.rowTitle(
        info?.title.orEmpty(), episodeName, index)
    val overview = info?.overview?.trim().orEmpty()
    val meta = listOf(
        info?.runtimeLabel?.trim().orEmpty(),
        info?.airDateLabel?.trim().orEmpty(),
    ).filter { it.isNotEmpty() }.joinToString(" · ")
    Surface(
        onClick = { tapHaptic(); onClick() },
        enabled = enabled,
        interactionSource = interaction,
        shape = shape,
        color = if (current) colors.primary.copy(alpha = .24f)
            else colors.surfaceContainerLow,
        contentColor = colors.onSurface,
        modifier = Modifier.fillMaxWidth()
            .border(
                if (current || located) 1.5.dp else 1.dp,
                if (current || located) colors.primary
                else colors.outlineVariant.copy(alpha = .5f),
                shape)
            .yzPressScale(interaction, .99f)
            .semantics {
                this.selected = current
                contentDescription = "第 ${index + 1} 集" +
                    (rowTitle.takeIf { it.isNotBlank() }
                        ?.let { "，$it" }.orEmpty()) +
                    when {
                        !enabled -> "，不可播"
                        current && !statusLabel.isNullOrBlank() ->
                            "，$statusLabel"
                        else -> ""
                    }
            },
    ) {
        Row(
            Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 集号座（截图式）：左小方座只放集号。
            Box(
                Modifier.size(36.dp).clip(RoundedCornerShape(9.dp))
                    .background(colors.surfaceContainerHigh.copy(alpha = .8f)),
                contentAlignment = Alignment.Center,
            ) {
                Text("${index + 1}", fontFamily = FontFamily.Monospace,
                    fontSize = 15.sp, fontWeight = FontWeight.Bold,
                    color = if (enabled) colors.onSurface else colors.outline)
            }
            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    rowTitle.ifBlank { "第 ${index + 1} 集" },
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (enabled) colors.onSurface
                        else colors.onSurfaceVariant.copy(alpha = .6f),
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (overview.isNotBlank()) {
                    Text(
                        overview,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = if (synopsisExpanded) Int.MAX_VALUE else 2,
                        overflow = TextOverflow.Ellipsis)
                    Text(
                        if (synopsisExpanded) "收起简介 ▴" else "展开简介 ▾",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium, color = colors.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.badge))
                            .clickable(
                                role = Role.Button,
                                onClickLabel = if (synopsisExpanded) {
                                    "收起第 ${index + 1} 集简介"
                                } else {
                                    "展开第 ${index + 1} 集简介"
                                },
                            ) { onToggleSynopsis() }
                            .padding(vertical = 4.dp, horizontal = 2.dp))
                }
                if (meta.isNotBlank()) Text(
                    meta, style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                when {
                    !enabled -> Text("不可播",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.outline)
                    current && !statusLabel.isNullOrBlank() -> Text(
                        statusLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold, color = colors.primary)
                }
            }
            if (current) Icon(
                appGlyph("check"), "当前集",
                Modifier.size(22.dp), tint = colors.primary)
            // 剧照在右（截图式），真剧照才显图，无图集号氛围底不冒充。
            EpisodeArtThumb(
                episodeNumber = index + 1,
                titleForAmbient = titleForAmbient,
                stillUrl = info?.stillUrl.orEmpty(),
                posterUrl = posterUrl,
                posterShared = posterShared,
                runtimeLabel = info?.runtimeLabel.orEmpty(),
                progressFraction = progressFraction,
                enabled = enabled,
                modifier = Modifier.width(104.dp),
            )
        }
    }
}

/**
 * 列表行图区：与 [EpisodeStillCard] 同一套四级降级
 * （真剧照/真帧/非共享海报氛围/集号氛围），横版 16:9。
 */
@Composable
private fun EpisodeArtThumb(
    episodeNumber: Int,
    titleForAmbient: String,
    stillUrl: String,
    posterUrl: String,
    posterShared: Boolean,
    runtimeLabel: String,
    progressFraction: Float?,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val art = EpisodeCardRules.resolveArt(
        stillUrl = stillUrl, frameUrl = "",
        posterUrl = posterUrl, posterShared = posterShared)
    val code = EpisodeCardRules.episodeCode(episodeNumber)
    val progress = EpisodeCardRules.progressOrNull(progressFraction)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                .clip(dev.yingzhou.app.ui.YzShape.prowControl)
                .background(ambientBrush(
                    EpisodeCardRules.ambientFamily(titleForAmbient))),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                code,
                fontFamily = FontFamily.Monospace, fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White.copy(alpha = if (enabled) .82f else .4f))
            if (art.url.isNotBlank()) {
                // 全图完整显示，不裁剧照/海报主体与片名。
                CardArtworkImage(
                    model = art.url,
                    contentDescription = when (art.level) {
                        EpisodeCardRules.ArtLevel.STILL,
                        EpisodeCardRules.ArtLevel.FRAME ->
                            "第 $episodeNumber 集剧照"
                        else -> null
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        // 集号/时长/进度在图外下方，不压图、不遮右侧集名简介。
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(code, fontFamily = FontFamily.Monospace, fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = colors.onSurfaceVariant, maxLines = 1)
            Spacer(Modifier.weight(1f))
            if (runtimeLabel.isNotBlank()) Text(
                runtimeLabel, fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.onSurfaceVariant, maxLines = 1)
        }
        if (progress != null) Box(
            Modifier.fillMaxWidth().height(3.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(colors.onSurface.copy(alpha = .18f)),
        ) {
            Box(
                Modifier.fillMaxWidth(progress).height(3.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(colors.primary))
        }
    }
}

package dev.yingzhou.app.ui.music

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.yingzhou.app.music.LyricSettings
import dev.yingzhou.app.music.MusicPlayer
import dev.yingzhou.app.music.MusicRepeatMode
import dev.yingzhou.app.music.MusicRepository
import dev.yingzhou.app.ui.InlineEmptyState
import dev.yingzhou.app.ui.SvgIcon
import kotlinx.coroutines.launch

// 作者：无聊
// 歌曲详情（全屏新界面）：点任意歌曲进来。封面大图（候选链真显示：
// 自带/raw picUrl -> 洛雪 pic -> 酷我 -> 占位）/ 歌词页（同步滚动、
// 点行跳转、字号/行距/滚动/翻译设置持久化）/ 播放控制。
// 播放状态一律看 player.state.wantPlay（意图），取链/缓冲期也能暂停。

@Composable
fun MusicSongDetailScreen(
    repository: MusicRepository,
    player: MusicPlayer,
    onClose: () -> Unit,
    onMessage: (String) -> Unit,
) {
    val state by player.state.collectAsStateWithLifecycle()
    val song = state.current
    var showLyrics by remember { mutableStateOf(false) }
    var showQueue by remember { mutableStateOf(false) }
    var showLyricSettings by remember { mutableStateOf(false) }
    var lyricSettings by remember {
        mutableStateOf(repository.library.lyricSettings)
    }
    fun updateLyricSettings(next: LyricSettings) {
        lyricSettings = next.clamped()
        repository.library.lyricSettings = lyricSettings
    }
    var favorite by remember(song?.key) {
        mutableStateOf(song?.let { repository.library.isFavorite(it) } ?: false)
    }
    BackHandler {
        when {
            showLyricSettings -> showLyricSettings = false
            showQueue -> showQueue = false
            showLyrics -> showLyrics = false
            else -> onClose()
        }
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
        ) {
            // ---- 顶栏 ----
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = {
                    if (showLyrics) showLyrics = false else onClose()
                }) {
                    SvgIcon("arrow", if (showLyrics) "回封面" else "返回",
                        Modifier.size(22.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        if (showLyrics) "歌词" else "歌曲详情",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        song?.let {
                            listOf(it.source, state.quality)
                                .filter { s -> s.isNotBlank() }.joinToString(" · ")
                        }.orEmpty().ifBlank { "音乐专区" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                TextButton(onClick = { showLyrics = !showLyrics }) {
                    Text(if (showLyrics) "封面" else "歌词")
                }
                // 打开设置同时切到歌词页，字号/行距改动当场可见。
                IconButton(onClick = {
                    showLyricSettings = !showLyricSettings
                    if (showLyricSettings) showLyrics = true
                }) {
                    SvgIcon("settings", "歌词设置", Modifier.size(22.dp),
                        tint = if (showLyricSettings)
                            MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { showQueue = !showQueue }) {
                    SvgIcon("list", "播放队列", Modifier.size(22.dp),
                        tint = if (showQueue) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            if (showLyricSettings) {
                LyricSettingsPanel(
                    settings = lyricSettings,
                    hasTranslation = state.lyricLines.any {
                        it.translation.isNotBlank()
                    },
                    onChange = ::updateLyricSettings,
                )
            }

            if (song == null) {
                InlineEmptyState(
                    "暂无播放", "先在榜单、推荐或搜索里点一首歌。",
                    icon = dev.yingzhou.app.ui.appGlyph("headphones"),
                    modifier = Modifier.padding(24.dp),
                )
                return@Column
            }

            // ---- 主体：封面页 / 歌词页 ----
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (showLyrics) {
                    LyricPage(player, lyricSettings, Modifier.fillMaxSize())
                } else {
                    Column(
                        Modifier.fillMaxSize().padding(horizontal = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Box(
                            Modifier.fillMaxWidth().aspectRatio(1f)
                                .clip(RoundedCornerShape(24.dp))
                                .background(Brush.linearGradient(listOf(
                                    MaterialTheme.colorScheme.primaryContainer,
                                    MaterialTheme.colorScheme.secondaryContainer,
                                    MaterialTheme.colorScheme.tertiaryContainer,
                                )))
                                .clickable { showLyrics = true },
                            contentAlignment = Alignment.Center,
                        ) {
                            MusicCoverImage(
                                candidates = state.coverCandidates
                                    .ifEmpty { listOf(song.cover, state.coverUrl) },
                                contentDescription = song.title,
                                modifier = Modifier.fillMaxSize(),
                                placeholderIcon = "headphones",
                                placeholderSize = 96.dp,
                                onCandidateFailed = player::onCoverFailed,
                            )
                        }
                        Spacer(Modifier.height(20.dp))
                        Text(song.title, style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold, maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            listOf(song.artist, song.album)
                                .filter { it.isNotBlank() }.joinToString(" · ")
                                .ifBlank { "未知歌手" },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        val currentLyric = state.lyricLines
                            .getOrNull(state.lyricIndex)
                        val currentLine = currentLyric?.text.orEmpty()
                        Spacer(Modifier.height(12.dp))
                        Text(
                            when {
                                state.isLoading && !state.wantPlay -> "已暂停取链，点播放继续"
                                state.isLoading -> "取链中…"
                                currentLine.isNotBlank() -> currentLine
                                state.lyricLines.isNotEmpty() -> "点封面看歌词"
                                else -> "暂无歌词 · 点封面进歌词页"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable { showLyrics = true }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                        if (lyricSettings.showTranslation &&
                            !currentLyric?.translation.isNullOrBlank()) {
                            Text(
                                currentLyric!!.translation,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 12.dp),
                            )
                        }
                    }
                }
            }

            if (state.error.isNotBlank()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(state.error, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.weight(1f), maxLines = 2,
                        overflow = TextOverflow.Ellipsis)
                    TextButton(onClick = { player.playAt(state.index) }) {
                        Text("重试")
                    }
                }
            }

            // ---- 进度 + 控制 ----
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp)
                    .padding(bottom = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                var sliderValue by remember(song.key) { mutableFloatStateOf(0f) }
                var scrubbing by remember { mutableStateOf(false) }
                LaunchedEffect(state.positionMs, state.durationMs, scrubbing) {
                    if (!scrubbing && state.durationMs > 0) {
                        sliderValue = (state.positionMs.toFloat() / state.durationMs)
                            .coerceIn(0f, 1f)
                    }
                }
                Slider(
                    value = sliderValue,
                    onValueChange = { scrubbing = true; sliderValue = it },
                    onValueChangeFinished = {
                        player.seekTo((sliderValue * state.durationMs).toLong())
                        scrubbing = false
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(formatDuration(state.positionMs),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        "${state.index + 1} / ${state.queue.size} · " +
                            when (state.repeatMode) {
                                MusicRepeatMode.SEQUENCE -> "顺序播放"
                                MusicRepeatMode.SHUFFLE -> "随机播放"
                                MusicRepeatMode.ONE -> "单曲循环"
                            },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(formatDuration(state.durationMs),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    IconButton(onClick = { player.cycleRepeatMode() },
                        modifier = Modifier.size(48.dp)) {
                        SvgIcon(
                            when (state.repeatMode) {
                                MusicRepeatMode.SHUFFLE -> "sort"
                                else -> "repeat"
                            },
                            "循环模式", Modifier.size(24.dp),
                            tint = if (state.repeatMode == MusicRepeatMode.SEQUENCE)
                                MaterialTheme.colorScheme.onSurfaceVariant
                            else MaterialTheme.colorScheme.primary,
                        )
                    }
                    IconButton(onClick = { player.previous() },
                        modifier = Modifier.size(56.dp)) {
                        SvgIcon("previous", "上一首", Modifier.size(34.dp))
                    }
                    FilledIconButton(
                        onClick = { player.togglePlay() },
                        modifier = Modifier.size(68.dp), shape = CircleShape,
                    ) {
                        if (state.isLoading && state.wantPlay) {
                            CircularProgressIndicator(
                                Modifier.size(28.dp),
                                color = MaterialTheme.colorScheme.onPrimary)
                        } else {
                            SvgIcon(
                                if (state.wantPlay) "pause" else "play",
                                if (state.wantPlay) "暂停" else "播放",
                                Modifier.size(34.dp))
                        }
                    }
                    IconButton(onClick = { player.next() },
                        modifier = Modifier.size(56.dp)) {
                        SvgIcon("next", "下一首", Modifier.size(34.dp))
                    }
                    IconButton(
                        onClick = {
                            favorite = repository.library.toggleFavorite(song)
                            onMessage(if (favorite) "已收藏" else "已取消收藏")
                        },
                        modifier = Modifier.size(48.dp),
                    ) {
                        SvgIcon(
                            if (favorite) "heart-filled" else "heart",
                            if (favorite) "取消收藏" else "收藏",
                            Modifier.size(24.dp),
                            tint = if (favorite) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (showQueue) {
                    LazyColumn(Modifier.fillMaxWidth().height(208.dp)) {
                        itemsIndexed(state.queue, key = { _, s -> s.key }) { index, item ->
                            SongRow(item, repository, player,
                                isCurrent = index == state.index,
                                onPlay = { player.playAt(index) },
                                onMessage = onMessage)
                        }
                    }
                }
            }
        }
    }
}

/**
 * 歌词设置面板（详情页顶栏齿轮展开）：字号/行距滑杆、自动滚动与
 * 显示翻译开关，改动即持久化（MusicLibraryStore.lyricSettings），
 * 下次进详情页/重启 App 都保持。无翻译的歌开关禁用并说明。
 */
@Composable
private fun LyricSettingsPanel(
    settings: LyricSettings,
    hasTranslation: Boolean,
    onChange: (LyricSettings) -> Unit,
) {
    Surface(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("歌词设置", style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f))
                TextButton(onClick = { onChange(LyricSettings()) }) {
                    Text("恢复默认")
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("字号", style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.width(64.dp))
                Slider(
                    value = settings.fontSizeSp,
                    onValueChange = { onChange(settings.copy(fontSizeSp = it)) },
                    valueRange = LyricSettings.MIN_FONT_SP..
                        LyricSettings.MAX_FONT_SP,
                    steps = (LyricSettings.MAX_FONT_SP -
                        LyricSettings.MIN_FONT_SP).toInt() - 1,
                    modifier = Modifier.weight(1f),
                )
                Text("${settings.fontSizeSp.toInt()}",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.width(32.dp),
                    textAlign = TextAlign.End)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("行距", style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.width(64.dp))
                Slider(
                    value = settings.lineSpacing,
                    onValueChange = {
                        onChange(settings.copy(lineSpacing = it))
                    },
                    valueRange = LyricSettings.MIN_LINE_SPACING..
                        LyricSettings.MAX_LINE_SPACING,
                    modifier = Modifier.weight(1f),
                )
                Text("%.1f".format(settings.lineSpacing),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.width(32.dp),
                    textAlign = TextAlign.End)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("自动滚动", style = MaterialTheme.typography.bodyMedium)
                    Text("关掉后歌词停在原地，可手动翻看",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(
                    checked = settings.autoScroll,
                    onCheckedChange = {
                        onChange(settings.copy(autoScroll = it))
                    },
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("显示翻译", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        if (hasTranslation) "翻译行显示在原文下方"
                        else "本首歌的音源没有返回翻译歌词",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(
                    checked = settings.showTranslation && hasTranslation,
                    onCheckedChange = {
                        onChange(settings.copy(showTranslation = it))
                    },
                    enabled = hasTranslation,
                )
            }
            // 预览：按当前字号/行距/翻译开关实时呈现。
            Text(
                "歌词预览这一行",
                fontSize = (settings.fontSizeSp + 3).sp,
                lineHeight = ((settings.fontSizeSp + 3) *
                    settings.lineSpacing).sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
                    .padding(top = 4.dp),
            )
            if (settings.showTranslation) {
                Text(
                    "Lyric preview line",
                    fontSize = (settings.fontSizeSp - 3).coerceAtLeast(11f).sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                        .padding(bottom = 4.dp),
                )
            }
        }
    }
}

/**
 * 歌词页：同步滚动高亮当前行，点任意行跳转到该时间。
 * 字号/行距/自动滚动/翻译显隐全看 settings（详情页齿轮可调）；
 * 手动翻看时不抢滚动，右下「回到当前行」一键归位。
 */
@Composable
private fun LyricPage(
    player: MusicPlayer,
    settings: LyricSettings,
    modifier: Modifier = Modifier,
) {
    val state by player.state.collectAsStateWithLifecycle()
    if (state.lyricLines.isEmpty()) {
        Box(modifier.padding(24.dp), contentAlignment = Alignment.Center) {
            InlineEmptyState(
                if (state.isLoading) "歌词加载中" else "暂无歌词",
                if (state.isLoading) "取链完成后歌词会同步滚动。"
                else "这首歌的音源没有返回歌词，播放不受影响。",
                icon = dev.yingzhou.app.ui.appGlyph("music-note"),
            )
        }
        return
    }
    val listState = rememberLazyListState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    LaunchedEffect(state.lyricIndex, settings.autoScroll) {
        if (settings.autoScroll && state.lyricIndex >= 0 &&
            !listState.isScrollInProgress) {
            listState.animateScrollToItem(
                (state.lyricIndex - 3).coerceAtLeast(0))
        }
    }
    val activeSize = settings.fontSizeSp + 4f
    val lineGap = ((settings.lineSpacing - 1f) * 16f).dp
    Box(modifier) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(lineGap),
            contentPadding = PaddingValues(vertical = 32.dp),
        ) {
            itemsIndexed(
                state.lyricLines,
                key = { index, line -> index.toString() + "|" + line.timeMs },
            ) { index, line ->
                val active = index == state.lyricIndex
                if (line.text.isBlank()) {
                    SvgIcon("music-note", "间奏", Modifier.size(18.dp)
                        .clickable { player.seekTo(line.timeMs) },
                        tint = if (active) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Column(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { player.seekTo(line.timeMs) }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            line.text,
                            fontSize = (if (active) activeSize
                                else settings.fontSizeSp).sp,
                            lineHeight = ((if (active) activeSize
                                else settings.fontSizeSp) *
                                settings.lineSpacing).sp,
                            fontWeight = if (active) FontWeight.SemiBold
                                else FontWeight.Normal,
                            color = if (active)
                                MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        if (settings.showTranslation &&
                            line.translation.isNotBlank()) {
                            Text(
                                line.translation,
                                fontSize = (settings.fontSizeSp - 3f)
                                    .coerceAtLeast(11f).sp,
                                lineHeight = ((settings.fontSizeSp - 3f)
                                    .coerceAtLeast(11f) *
                                    settings.lineSpacing).sp,
                                color = if (active)
                                    MaterialTheme.colorScheme.primary
                                        .copy(alpha = 0.75f)
                                else MaterialTheme.colorScheme
                                    .onSurfaceVariant.copy(alpha = 0.75f),
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }
        if (state.lyricIndex >= 0) {
            FilledTonalButton(
                onClick = {
                    scope.launch {
                        listState.animateScrollToItem(
                            (state.lyricIndex - 3).coerceAtLeast(0))
                    }
                },
                modifier = Modifier.align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 12.dp),
            ) {
                SvgIcon("music-note", null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("回到当前行")
            }
        }
    }
}

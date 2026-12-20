package dev.yingzhou.app.ui.music

import dev.yingzhou.app.ui.YzSlider

import dev.yingzhou.app.ui.YzSwitch

import androidx.activity.compose.BackHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.imageLoader
import coil.request.ImageRequest
import dev.yingzhou.app.music.MusicCoverColor
import dev.yingzhou.app.music.LyricSettings
import dev.yingzhou.app.music.MusicPlayer
import dev.yingzhou.app.music.MusicRepeatMode
import dev.yingzhou.app.music.MusicSleepMode
import dev.yingzhou.app.music.MusicSleepTimerRules
import dev.yingzhou.app.music.EqualizerPresetPolicy
import dev.yingzhou.app.music.MusicSpeedRules
import dev.yingzhou.app.ui.YzChip
import dev.yingzhou.app.music.MusicRepository
import dev.yingzhou.app.ui.InlineEmptyState
import dev.yingzhou.app.ui.SvgIcon
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin

// 作者：无聊
// 歌曲详情（全屏新界面，酷我/酷狗式播放页）：点任意歌曲进来。
// 封面页=唱片式圆形封面（播放时转动、唱针随播放落下，候选链真显示：
// 自带/raw picUrl -> 洛雪 pic -> 酷我 -> 占位）+ 歌名歌手 + 当前/下一
// 歌词行 + 功能行（收藏/歌词/队列/音质切换/歌词设置，只接真功能）；
// 歌词页（同步滚动、点行跳转、字号/行距/滚动/翻译设置持久化）/ 播放控制。
// 播放状态一律看 player.state.wantPlay（意图），取链/缓冲期也能暂停。
// 2026-12-17 层级重做：歌名歌手上置唱片上方、歌词预览收进胶囊面、
// 上/下一首 tonal 圆钮、队列占主体区（不再挤压底部控制区）、
// 歌词按距当前行远近淡化+当前行底衬。
// 同日补：顶栏封面/歌词分段切换（点唱片/预览胶囊同效）、封面取色
// 染氛围底（MusicCoverColor，借 InnerTune 思路独立重写）、队列态
// 顶栏标题/返回与主体一致、歌词设置显示行数与偏移上下限。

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
    var showQuality by remember { mutableStateOf(false) }
    var showSleepTimer by remember { mutableStateOf(false) }
    var lyricSettings by remember {
        mutableStateOf(repository.library.lyricSettings)
    }
    fun updateLyricSettings(next: LyricSettings) {
        lyricSettings = next.clamped()
        repository.library.lyricSettings = lyricSettings
    }
    // 唱片转动：真出声才转，暂停停在当前角度（不回正）。
    val discAngle = remember { Animatable(0f) }
    LaunchedEffect(state.wantPlay, state.isPlaying) {
        if (state.wantPlay && state.isPlaying) {
            while (true) {
                discAngle.animateTo(
                    discAngle.value + 360f,
                    tween(24_000, easing = LinearEasing),
                )
            }
        }
    }
    val coverCandidates = state.coverCandidates
        .ifEmpty { listOf(song?.cover.orEmpty(), state.coverUrl) }
    val coverAccent = rememberCoverAccent(coverCandidates)
    val libraryChanges by repository.library.changes.collectAsStateWithLifecycle()
    var favorite by remember(song?.key, libraryChanges) {
        mutableStateOf(song?.let { repository.library.isFavorite(it) } ?: false)
    }
    BackHandler {
        when {
            showSleepTimer -> showSleepTimer = false
            showLyricSettings -> showLyricSettings = false
            showQueue -> showQueue = false
            showLyrics -> showLyrics = false
            else -> onClose()
        }
    }
    if (showQuality) {
        val options = (song?.qualities.orEmpty()
            .map { dev.yingzhou.app.music.MusicQuality.normalize(it) }
            .filter { dev.yingzhou.app.music.MusicQuality.rank(it) > 0 }
            .distinct()
            .ifEmpty { listOf("128k", "320k", "flac") })
            .sortedBy { dev.yingzhou.app.music.MusicQuality.rank(it) }
        AlertDialog(
            onDismissRequest = { showQuality = false },
            title = { Text("切换音质") },
            text = {
                Column {
                    Text("当前 ${qualityLabel(state.quality)}，切换后续播不跳歌",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    options.forEach { q ->
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable {
                                    showQuality = false
                                    player.switchQuality(q)
                                    onMessage("已切换到 ${qualityLabel(q)}")
                                }
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = dev.yingzhou.app.music
                                    .MusicQuality.normalize(state.quality) == q,
                                onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Text(qualityLabel(q),
                                style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showQuality = false }) { Text("取消") }
            },
        )
    }
    if (showSleepTimer) {
        // 睡眠定时（Spotify 式）：预设分钟 / 播完本曲 / 关闭，
        // 到期前 30 秒渐弱后暂停，队列进度保留。
        AlertDialog(
            onDismissRequest = { showSleepTimer = false },
            title = { Text("睡眠定时") },
            text = {
                Column {
                    Text(
                        MusicSleepTimerRules.label(state.sleepMode, state.sleepRemainMs)
                            .ifBlank { "到时渐弱音量后暂停" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    SleepRow("关闭", state.sleepMode == MusicSleepMode.OFF) {
                        showSleepTimer = false
                        player.cancelSleepTimer(); onMessage("睡眠定时已关闭")
                    }
                    MusicSleepTimerRules.PRESET_MINUTES.forEach { minutes ->
                        SleepRow("$minutes 分钟",
                            state.sleepMode == MusicSleepMode.MINUTES &&
                                state.sleepMinutes == minutes) {
                            showSleepTimer = false
                            if (player.setSleepTimerMinutes(minutes))
                                onMessage("$minutes 分钟后暂停播放")
                        }
                    }
                    SleepRow("播完本曲",
                        state.sleepMode == MusicSleepMode.END_OF_TRACK) {
                        showSleepTimer = false
                        player.setSleepTimerEndOfTrack()
                        onMessage("播完本曲后暂停")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSleepTimer = false }) { Text("取消") }
            },
        )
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
                dev.yingzhou.app.ui.YzIconButton("arrow",
                    if (showQueue || showLyrics) "回封面" else "返回",
                    onClick = {
                        when {
                            showQueue -> showQueue = false
                            showLyrics -> showLyrics = false
                            else -> onClose()
                        }
                    })
                Column(Modifier.weight(1f)) {
                    Text(
                        when {
                            showQueue -> "播放队列"
                            showLyrics -> "歌词"
                            else -> "歌曲详情"
                        },
                        style = MaterialTheme.typography.titleMedium.copy(
                            letterSpacing = (-.2).sp),
                        fontWeight = FontWeight.Bold,
                    )
                    // 音质只在功能行出现（可点切换），顶栏只留来源不重复。
                    Text(
                        song?.source.orEmpty().ifBlank { "音乐专区" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                // 封面/歌词分段切换：当前面高亮，点另一面真切换
                // （同时关队列，免得切了却被队列盖住看不见）。
                Row(
                    Modifier.clip(MusicBowControl)
                        .background(dev.yingzhou.app.ui.yzQuietBrush(
                            MaterialTheme.colorScheme.surfaceContainerHigh,
                            MaterialTheme.colorScheme.surfaceContainer))
                        .musicGradientBorder(MusicBowControl)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    listOf(false to "封面", true to "歌词").forEach {
                        (lyrics, label) ->
                        val selected = showLyrics == lyrics && !showQueue
                        Text(
                            label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.SemiBold
                                else FontWeight.Normal,
                            color = if (selected)
                                MaterialTheme.colorScheme.onPrimary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.minimumInteractiveComponentSize()
                                .semantics { this.selected = selected }
                                .clip(MusicBowControl)
                                .background(if (selected)
                                    dev.yingzhou.app.ui.yzSelectedBrush(
                                        MaterialTheme.colorScheme.primary)
                                    else Brush.linearGradient(listOf(
                                        Color.Transparent, Color.Transparent)))
                                .clickable(role = Role.Button) {
                                    showQueue = false; showLyrics = lyrics
                                }
                                .heightIn(min = 40.dp)
                                .padding(horizontal = 14.dp, vertical = 9.dp),
                        )
                    }
                }
            }

            if (showLyricSettings) {
                LyricSettingsPanel(
                    settings = lyricSettings,
                    hasTranslation = state.lyricLines.any {
                        it.translation.isNotBlank()
                    },
                    lyricLineCount = state.lyricLines.size,
                    translationLineCount = state.lyricLines.count {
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
                if (showQueue) {
                    // 队列占主体区：底部进度/控制区位置纹丝不动。
                    QueuePage(repository, player,
                        onClear = {
                            player.clearQueueExceptCurrent()
                            onMessage("队列已清空，只留当前歌")
                        },
                        onMessage = onMessage,
                        modifier = Modifier.fillMaxSize())
                } else if (showLyrics) {
                    LyricPage(player, lyricSettings, Modifier.fillMaxSize())
                } else {
                    // 封面模糊垫底（酷我式氛围底），不回调失败、候选链归唱片那份管。
                    MusicCoverImage(
                        candidates = coverCandidates,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize()
                            .blur(48.dp).alpha(0.32f),
                        placeholderIcon = "headphones",
                        placeholderSize = 1.dp,
                        targetPx = 160,
                    )
                    Box(
                        Modifier.fillMaxSize().background(
                            Brush.verticalGradient(listOf(
                                // 封面主色染顶（取不到色退主题底色），
                                // 向下渐入背景保证文字可读。
                                (coverAccent ?: MaterialTheme.colorScheme
                                    .primaryContainer).copy(alpha = 0.42f),
                                MaterialTheme.colorScheme.background
                                    .copy(alpha = 0.88f),
                                MaterialTheme.colorScheme.background
                                    .copy(alpha = 0.96f),
                            ))),
                    )
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                    val discSize = minOf(maxWidth * 0.76f, maxHeight * 0.48f)
                    Column(
                        Modifier.fillMaxSize().padding(horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        // 夜航大字排版：队列编号眉题 + 歌名 30sp 左排，
                        // 唱片仍居中，文字不再居中小字漂浮。
                        Column(Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("NO." + (state.index + 1).toString().padStart(2, '0') +
                                " / " + state.queue.size.toString().padStart(2, '0'),
                                style = MaterialTheme.typography.labelLarge.copy(
                                    letterSpacing = 2.sp),
                                fontWeight = FontWeight.Black,
                                color = MaterialTheme.colorScheme.primary.copy(alpha = .65f),
                                maxLines = 1)
                            Text(song.title,
                                style = MaterialTheme.typography.headlineMedium
                                    .copy(fontSize = 30.sp, lineHeight = 34.sp),
                                fontWeight = FontWeight.Black, maxLines = 2,
                                overflow = TextOverflow.Ellipsis)
                            Text(
                                listOf(song.artist, song.album)
                                    .filter { it.isNotBlank() }.joinToString(" · ")
                                    .ifBlank { "未知歌手" },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.height(18.dp))
                        VinylDisc(
                            candidates = coverCandidates,
                            title = song.title,
                            angle = { discAngle.value },
                            playing = state.wantPlay,
                            onCandidateFailed = player::onCoverFailed,
                            onClick = { showLyrics = true },
                            modifier = Modifier.size(discSize),
                        )
                        val currentLyric = state.lyricLines
                            .getOrNull(state.lyricIndex)
                        val currentLine = currentLyric?.text.orEmpty()
                        val nextLine = state.lyricLines
                            .getOrNull(state.lyricIndex + 1)?.text.orEmpty()
                        val subLine = when {
                            lyricSettings.showTranslation &&
                                !currentLyric?.translation.isNullOrBlank() ->
                                currentLyric!!.translation
                            nextLine.isNotBlank() -> nextLine
                            else -> ""
                        }
                        Spacer(Modifier.height(18.dp))
                        // 歌词两行预览收进胶囊面，点进歌词页。
                        Box(
                            Modifier.fillMaxWidth().musicGlassCard(MusicBow)
                                .clickable { showLyrics = true },
                        ) {
                            Box {
                                MusicWaterLines(Modifier.fillMaxWidth()
                                    .height(40.dp).align(Alignment.BottomEnd),
                                    MaterialTheme.colorScheme.primary)
                            Column(
                                Modifier.padding(horizontal = 20.dp,
                                    vertical = 14.dp),
                                horizontalAlignment =
                                    Alignment.Start,
                                verticalArrangement =
                                    Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    when {
                                        state.isLoading && !state.wantPlay ->
                                            "已暂停取链，点播放继续"
                                        state.isLoading -> "取链中…"
                                        currentLine.isNotBlank() -> currentLine
                                        state.lyricLines.isNotEmpty() ->
                                            "点唱片看歌词"
                                        else -> "暂无歌词 · 点唱片进歌词页"
                                    },
                                    style = MaterialTheme.typography.titleMedium
                                        .copy(fontSize = 19.sp),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Start,
                                )
                                Text(
                                    subLine.ifBlank { " " },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant.copy(alpha = 0.75f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Start,
                                )
                            }
                            }
                        }
                    }
                    }
                }
            }

            // ---- 功能行（酷我式）：只接真功能；音质只显示当前档，
            // 不假装可在此切换（优先音质在音乐专区里设）。 ----
            // 按频率排（左低频→右高频贴拇指）：歌词设置/音质/队列/收藏/歌词。
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PlayerFunction(
                    icon = "settings",
                    label = "歌词设置",
                    active = showLyricSettings,
                    modifier = Modifier.weight(1f),
                ) {
                    // 打开设置同时切到歌词页，字号/行距改动当场可见。
                    showLyricSettings = !showLyricSettings
                    if (showLyricSettings) showLyrics = true
                }

                PlayerFunction(
                    icon = "hd",
                    label = qualityLabel(state.quality),
                    active = state.quality.isNotBlank(),
                    modifier = Modifier.weight(1f),
                ) { showQuality = true }
                PlayerFunction(
                    icon = "list",
                    label = "队列",
                    active = showQueue,
                    modifier = Modifier.weight(1f),
                ) { showQueue = !showQueue }
                PlayerFunction(
                    icon = if (favorite) "heart-filled" else "heart",
                    label = if (favorite) "已收藏" else "收藏",
                    active = favorite,
                    modifier = Modifier.weight(1f),
                ) {
                    favorite = repository.library.toggleFavorite(song)
                    onMessage(if (favorite) "已收藏" else "已取消收藏")
                }
                PlayerFunction(
                    icon = "music-note",
                    label = if (showLyrics) "封面" else "歌词",
                    active = showLyrics,
                    modifier = Modifier.weight(1f),
                ) { showQueue = false; showLyrics = !showLyrics }
            }

            // ---- 均衡器预设 + 倍速 chips（真接线：预设下发系统
            // Equalizer、倍速变速不变调，均持久化；本机不支持均衡器
            // 时如实提示已降级原声，不假装生效） ----
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("均衡", style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(
                        Modifier.weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        EqualizerPresetPolicy.PRESETS.forEach { preset ->
                            YzChip(preset.name,
                                selected = state.equalizerPreset == preset.name,
                                onClick = {
                                    if (player.setEqualizerPreset(preset.name)) {
                                        onMessage(
                                            if (player.state.value.equalizerFailed)
                                                "本机不支持均衡器，已保持原声"
                                            else "均衡器：${preset.name}")
                                    }
                                })
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("倍速", style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(
                        Modifier.weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MusicSpeedRules.SPEEDS.forEach { speed ->
                            YzChip(MusicSpeedRules.label(speed),
                                selected = state.playbackSpeed == speed,
                                onClick = {
                                    player.setPlaybackSpeed(speed)
                                    onMessage("倍速 ${MusicSpeedRules.label(speed)}")
                                })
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
                var scrubbing by remember(song.key) { mutableStateOf(false) }
                LaunchedEffect(state.positionMs, state.durationMs, scrubbing) {
                    if (!scrubbing && state.durationMs > 0) {
                        sliderValue = (state.positionMs.toFloat() / state.durationMs)
                            .coerceIn(0f, 1f)
                    }
                }
                // 时间夹进度条（酷我式）；拖动时左端显示目标时间。
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        formatDuration(
                            if (scrubbing)
                                (sliderValue * state.durationMs).toLong()
                            else state.positionMs),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (scrubbing)
                            MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.width(44.dp),
                    )
                    YzSlider(
                        value = sliderValue,
                        onValueChange = { scrubbing = true; sliderValue = it },
                        onValueChangeFinished = {
                            player.seekTo((sliderValue * state.durationMs).toLong())
                            scrubbing = false
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.primary,
                            activeTrackColor = MaterialTheme.colorScheme.primary,
                            inactiveTrackColor = MaterialTheme.colorScheme
                                .surfaceVariant,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    Text(formatDuration(state.durationMs),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.End,
                        modifier = Modifier.width(44.dp))
                }
                Text(
                    "${state.index + 1} / ${state.queue.size} · " +
                        when (state.repeatMode) {
                            MusicRepeatMode.SEQUENCE -> "顺序播放"
                            MusicRepeatMode.SHUFFLE -> "随机播放"
                            MusicRepeatMode.ONE -> "单曲循环"
                        } + MusicSleepTimerRules.label(
                            state.sleepMode, state.sleepRemainMs)
                            .let { if (it.isBlank()) "" else " · $it" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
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
                    FilledTonalIconButton(onClick = { player.previous() },
                        modifier = Modifier.size(56.dp), shape = CircleShape) {
                        SvgIcon("previous", "上一首", Modifier.size(32.dp))
                    }
                    FilledIconButton(
                        onClick = { player.togglePlay() },
                        modifier = Modifier.size(78.dp)
                            .shadow(14.dp, CircleShape, clip = false,
                                ambientColor = MaterialTheme.colorScheme.primary
                                    .copy(alpha = .50f),
                                spotColor = MaterialTheme.colorScheme.primary
                                    .copy(alpha = .34f)),
                        shape = CircleShape,
                    ) {
                        if (state.isLoading && state.wantPlay) {
                            CircularProgressIndicator(
                                Modifier.size(28.dp),
                                color = MaterialTheme.colorScheme.onPrimary)
                        } else {
                            SvgIcon(
                                if (state.wantPlay) "pause" else "play",
                                if (state.wantPlay) "暂停" else "播放",
                                Modifier.size(36.dp))
                        }
                    }
                    FilledTonalIconButton(onClick = { player.next() },
                        modifier = Modifier.size(56.dp), shape = CircleShape) {
                        SvgIcon("next", "下一首", Modifier.size(32.dp))
                    }
                    // 原此处与功能行重复的队列钮换睡眠定时（队列入口功能行已有）。
                    IconButton(onClick = { showSleepTimer = true },
                        modifier = Modifier.size(48.dp)) {
                        SvgIcon("moon", "睡眠定时", Modifier.size(24.dp),
                            tint = if (state.sleepMode != MusicSleepMode.OFF)
                                MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

/** 睡眠定时对话框单行（单选）。 */
@Composable
private fun SleepRow(label: String, selected: Boolean, onPick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .clickable { onPick() }
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

/** 播放队列页（占主体区）：当前行高亮，点行切歌，非当前行可移出。 */
@Composable
private fun QueuePage(
    repository: MusicRepository,
    player: MusicPlayer,
    onClear: () -> Unit,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by player.state.collectAsStateWithLifecycle()
    Column(modifier.padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                // 标题已在顶栏，这里只留计数不重复。
                Text("共 ${state.queue.size} 首 · 正在播第 ${state.index + 1} 首",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = onClear,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error)) {
                Text("清空队列") }
        }
        Spacer(Modifier.height(8.dp))
        LazyColumn(Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            contentPadding = PaddingValues(bottom = 12.dp)) {
            itemsIndexed(state.queue, key = { _, s -> s.key }) { index, item ->
                SongRow(item, repository, player,
                    isCurrent = index == state.index,
                    onPlay = { player.playAt(index) },
                    onMessage = onMessage,
                    onRemoveLabel = "移出队列",
                    onRemove = if (index == state.index) null
                        else ({ player.removeFromQueue(index)
                            onMessage("已移出队列") }))
            }
        }
    }
}

/** 当前音质只读文案（state.quality 原始档位 -> 酷我式短标）。 */
private fun qualityLabel(quality: String): String =
    when (quality.lowercase().trim()) {
        "" -> "音质"
        "128k" -> "128K"
        "192k" -> "192K"
        "320k" -> "320K"
        "flac" -> "FLAC"
        "flac24bit", "24bit", "flac24", "24-bit" -> "24bit"
        "hires" -> "Hi-Res"
        "atmos", "atmos_plus" -> "全景声"
        "master" -> "母带"
        else -> quality.uppercase()
    }

/** 功能行单项：图标 + 小字标签，选中态主色。 */
@Composable
private fun PlayerFunction(
    icon: String,
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val tint = if (active) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier.clip(MusicBowControl)
            .background(if (active) Brush.linearGradient(listOf(
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = .85f),
                    MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = .55f)))
                else dev.yingzhou.app.ui.yzQuietBrush(
                    MaterialTheme.colorScheme.surfaceContainerHigh,
                    MaterialTheme.colorScheme.surfaceContainer))
            .musicGradientBorder(MusicBowControl)
            .clickable { onClick() }
            .heightIn(min = 58.dp)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        SvgIcon(icon, label, Modifier.size(24.dp), tint = tint)
        Text(label, style = MaterialTheme.typography.labelSmall,
            color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * 唱片：黑胶盘面 + 沟槽圈 + 圆形封面（随播放转动）+ 中心轴孔，
 * 右上唱针播放时落向盘面、暂停抬回。点唱片进歌词页。
 */
@Composable
private fun VinylDisc(
    candidates: List<String>,
    title: String,
    angle: () -> Float,
    playing: Boolean,
    onCandidateFailed: (String) -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val needleDeg by animateFloatAsState(
        targetValue = if (playing) -30f else -8f,
        animationSpec = tween(600),
        label = "needle",
    )
    val armColor = MaterialTheme.colorScheme.onSurfaceVariant
    val pivotColor = MaterialTheme.colorScheme.surfaceVariant
    val accent = MaterialTheme.colorScheme.primary
    Box(modifier.clickable { onClick() }, contentAlignment = Alignment.Center) {
        Box(
            Modifier.fillMaxSize()
                .shadow(28.dp, CircleShape, clip = false,
                    ambientColor = accent.copy(alpha = .45f),
                    spotColor = Color.Black.copy(alpha = .55f))
                .clip(CircleShape)
                .background(Color(0xFF131318))
                .graphicsLayer { rotationZ = angle() % 360f },
            contentAlignment = Alignment.Center,
        ) {
            // 沟槽圈
            listOf(0.96f, 0.88f, 0.80f).forEach { fraction ->
                Box(
                    Modifier.fillMaxSize(fraction).clip(CircleShape)
                        .border(1.dp, Color.White.copy(alpha = 0.07f),
                            CircleShape),
                )
            }
            MusicCoverImage(
                candidates = candidates,
                contentDescription = title,
                modifier = Modifier.fillMaxSize(0.68f).clip(CircleShape)
                    .musicCoverFade(candidates.firstOrNull().orEmpty())
                    .background(Brush.linearGradient(listOf(
                        MaterialTheme.colorScheme.primaryContainer,
                        MaterialTheme.colorScheme.secondaryContainer,
                        MaterialTheme.colorScheme.tertiaryContainer,
                    ))),
                placeholderIcon = "headphones",
                placeholderSize = 72.dp,
                onCandidateFailed = onCandidateFailed,
            )
            // 中心轴孔
            Box(
                Modifier.size(26.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.background)
                    .border(2.dp, Color.White.copy(alpha = 0.25f),
                        CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(7.dp).clip(CircleShape)
                    .background(accent))
            }
        }
        // 唱针：右上枢轴，臂端随播放摆向盘面。
        Canvas(Modifier.fillMaxSize()) {
            val pivot = Offset(size.width * 0.88f, size.height * 0.05f)
            val length = size.width * 0.44f
            val rad = Math.toRadians(needleDeg.toDouble())
            val tip = Offset(
                pivot.x + (length * sin(rad)).toFloat(),
                pivot.y + (length * cos(rad)).toFloat(),
            )
            drawLine(armColor, pivot, tip, strokeWidth = 5.dp.toPx())
            drawCircle(pivotColor, radius = 15.dp.toPx(), center = pivot)
            drawCircle(accent, radius = 5.dp.toPx(), center = pivot)
            drawCircle(armColor, radius = 7.dp.toPx(), center = tip)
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
    lyricLineCount: Int = 0,
    translationLineCount: Int = 0,
    onChange: (LyricSettings) -> Unit,
) {
    Box(
        Modifier.fillMaxWidth()
            .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 4.dp)
            .musicGlassCard(MusicBowCard),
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
            Text(
                when {
                    lyricLineCount == 0 -> "本首暂无歌词行，设置对下一首同样生效"
                    translationLineCount > 0 ->
                        "本首共 $lyricLineCount 行 · 翻译 $translationLineCount 行"
                    else -> "本首共 $lyricLineCount 行 · 无翻译"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("字号", style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.width(64.dp))
                YzSlider(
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
                YzSlider(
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
                YzSwitch(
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
                YzSwitch(
                    checked = settings.showTranslation && hasTranslation,
                    onCheckedChange = {
                        onChange(settings.copy(showTranslation = it))
                    },
                    enabled = hasTranslation,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("歌词同步偏移", style = MaterialTheme.typography.bodyMedium)
                    Text("歌词慢半拍就调正、快了调负，每档 0.5 秒",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(
                    onClick = { onChange(settings.copy(
                        offsetMs = settings.offsetMs -
                            LyricSettings.OFFSET_STEP_MS)) },
                    enabled = settings.offsetMs > -LyricSettings.MAX_OFFSET_MS,
                ) { Text("-0.5s") }
                Text("${settings.offsetMs / 1000.0}s",
                    style = MaterialTheme.typography.bodyMedium)
                TextButton(
                    onClick = { onChange(settings.copy(
                        offsetMs = settings.offsetMs +
                            LyricSettings.OFFSET_STEP_MS)) },
                    enabled = settings.offsetMs < LyricSettings.MAX_OFFSET_MS,
                ) { Text("+0.5s") }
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
                val distance = if (state.lyricIndex < 0) 3
                    else kotlin.math.abs(index - state.lyricIndex)
                val lineAlpha = when {
                    active -> 1f; distance == 1 -> 0.72f
                    distance == 2 -> 0.52f; else -> 0.38f
                }
                if (line.text.isBlank()) {
                    SvgIcon("music-note", "间奏",
                        Modifier.minimumInteractiveComponentSize()
                            .clickable(role = Role.Button, onClickLabel = "跳到间奏") {
                                player.seekTo((line.timeMs - settings.offsetMs).coerceAtLeast(0))
                            },
                        size = 18.dp,
                        tint = if (active) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Column(
                        Modifier.fillMaxWidth().minimumInteractiveComponentSize().alpha(lineAlpha)
                            .clip(MusicBowSmall)
                            .background(if (active) Brush.linearGradient(listOf(
                                    MaterialTheme.colorScheme.primaryContainer
                                        .copy(alpha = 0.55f),
                                    MaterialTheme.colorScheme.tertiaryContainer
                                        .copy(alpha = 0.30f)))
                                else Brush.linearGradient(listOf(
                                    Color.Transparent, Color.Transparent)))
                            .then(if (active) Modifier
                                .musicGradientBorder(MusicBowSmall)
                                else Modifier)
                            .clickable(role = Role.Button, onClickLabel = "跳到这句歌词") {
                                player.seekTo((line.timeMs - settings.offsetMs).coerceAtLeast(0))
                            }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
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
                shape = MusicBowControl,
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

/**
 * 封面取色：按候选链逐条用 Coil 取缩小位图，抽样像素算主色
 * （MusicCoverColor）。全失败返回 null，UI 退主题色，不假装有色。
 * allowHardware(false) 保证能读像素；size(96) 只为取色不占内存。
 */
@Composable
private fun rememberCoverAccent(candidates: List<String>): Color? {
    val context = LocalContext.current
    var accent by remember(candidates) { mutableStateOf<Color?>(null) }
    LaunchedEffect(candidates) {
        accent = null
        for (url in candidates) {
            if (url.isBlank()) continue
            val argb = runCatching {
                val request = ImageRequest.Builder(context)
                    .data(url).size(96).allowHardware(false).build()
                val drawable = context.imageLoader.execute(request).drawable
                val bitmap = (drawable as?
                    android.graphics.drawable.BitmapDrawable)?.bitmap
                    ?: return@runCatching null
                val step = maxOf(1,
                    minOf(bitmap.width, bitmap.height) / 48)
                val pixels = ArrayList<Int>()
                var y = 0
                while (y < bitmap.height) {
                    var x = 0
                    while (x < bitmap.width) {
                        pixels.add(bitmap.getPixel(x, y)); x += step
                    }
                    y += step
                }
                MusicCoverColor.dominant(pixels.toIntArray())
            }.getOrNull()
            if (argb != null) { accent = Color(argb); break }
        }
    }
    return accent
}

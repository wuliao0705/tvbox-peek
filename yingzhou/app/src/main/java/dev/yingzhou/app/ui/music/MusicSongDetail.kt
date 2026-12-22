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
import dev.yingzhou.app.music.MusicRepository
import dev.yingzhou.app.music.MusicSong
import dev.yingzhou.app.music.LyricLine
import dev.yingzhou.app.ui.InlineEmptyState
import dev.yingzhou.app.ui.SvgIcon
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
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

/** 详情页非进度状态（优化17 ticker 隔离延续）：position/duration/
 *  sleepRemain 不进本结构，进度区单独订阅，250ms ticker 不重组整页
 *  （唱片/歌词/功能行旧版每秒被拖重组 4 次）。 */
private data class SongDetailUi(
    val current: MusicSong?,
    val queueSize: Int,
    val index: Int,
    val wantPlay: Boolean,
    val isPlaying: Boolean,
    val isLoading: Boolean,
    val repeatMode: MusicRepeatMode,
    val lyricLines: List<LyricLine>,
    val lyricIndex: Int,
    val coverCandidates: List<String>,
    val coverUrl: String,
    val quality: String,
    val error: String,
    val sleepMode: MusicSleepMode,
    val sleepMinutes: Int,
    val equalizerPreset: String,
    val equalizerFailed: Boolean,
    val playbackSpeed: Float,
)

@Composable
fun MusicSongDetailScreen(
    repository: MusicRepository,
    player: MusicPlayer,
    onClose: () -> Unit,
    onMessage: (String) -> Unit,
) {
    val state by remember(player) {
        player.state.map { st ->
            SongDetailUi(
                current = st.current, queueSize = st.queue.size,
                index = st.index, wantPlay = st.wantPlay,
                isPlaying = st.isPlaying, isLoading = st.isLoading,
                repeatMode = st.repeatMode, lyricLines = st.lyricLines,
                lyricIndex = st.lyricIndex,
                coverCandidates = st.coverCandidates,
                coverUrl = st.coverUrl, quality = st.quality,
                error = st.error, sleepMode = st.sleepMode,
                sleepMinutes = st.sleepMinutes,
                equalizerPreset = st.equalizerPreset,
                equalizerFailed = st.equalizerFailed,
                playbackSpeed = st.playbackSpeed)
        }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        SongDetailUi(null, 0, -1, false, false, false,
            MusicRepeatMode.SEQUENCE, emptyList(), -1, emptyList(), "",
            "", "", MusicSleepMode.OFF, 0, "", false, 1f))
    val song = state.current
    var showLyrics by remember { mutableStateOf(false) }
    var showQueue by remember { mutableStateOf(false) }
    var showLyricSettings by remember { mutableStateOf(false) }
    var showQuality by remember { mutableStateOf(false) }
    var showSleepTimer by remember { mutableStateOf(false) }
    var showAudioFx by remember { mutableStateOf(false) }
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
            showAudioFx -> showAudioFx = false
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
        dev.yingzhou.app.ui.YzConfirmDialog(
            title = "切换音质", body = "",
            confirmLabel = "取消", cancelLabel = "",
            onConfirm = { showQuality = false },
            onDismiss = { showQuality = false },
            extraContent = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("当前 ${musicQualityLabel(state.quality)}，切换后续播不跳歌" +
                        if (song?.qualities.isNullOrEmpty())
                            "；音源未声明可选档位，失败会自动降档" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    options.forEach { q ->
                        dev.yingzhou.app.ui.YzOptionRow(
                            label = musicQualityLabel(q),
                            selected = dev.yingzhou.app.music
                                .MusicQuality.normalize(state.quality) == q,
                            onClick = {
                                showQuality = false
                                player.switchQuality(q)
                                onMessage("已切换到 ${musicQualityLabel(q)}")
                            })
                    }
                }
            })
    }
    if (showSleepTimer) {
        // 睡眠定时（Spotify 式）：预设分钟 / 播完本曲 / 关闭，
        // 到期前 30 秒渐弱后暂停，队列进度保留。
        dev.yingzhou.app.ui.YzConfirmDialog(
            title = "睡眠定时", body = "",
            confirmLabel = "取消", cancelLabel = "",
            onConfirm = { showSleepTimer = false },
            onDismiss = { showSleepTimer = false },
            extraContent = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        when (state.sleepMode) {
                            MusicSleepMode.OFF -> "到时渐弱音量后暂停"
                            MusicSleepMode.END_OF_TRACK -> "已设定：播完本曲后暂停"
                            MusicSleepMode.MINUTES ->
                                "已设定：${state.sleepMinutes} 分钟后暂停（剩余见进度区）"
                        },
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
            })
    }
    if (showAudioFx) {
        // 音效弹层（优化24）：均衡器预设 + 倍速从常驻两行收进一层，
        // 主体区还给唱片/歌词；真接线与持久化口径不变。
        dev.yingzhou.app.ui.YzConfirmDialog(
            title = "音效", body = "",
            confirmLabel = "完成", cancelLabel = "",
            onConfirm = { showAudioFx = false },
            onDismiss = { showAudioFx = false },
            extraContent = {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("均衡器",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f))
                            Text(state.equalizerPreset,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary)
                        }
                        @OptIn(ExperimentalLayoutApi::class)
                        FlowRow(horizontalArrangement =
                                Arrangement.spacedBy(8.dp),
                            verticalArrangement =
                                Arrangement.spacedBy(8.dp)) {
                            EqualizerPresetPolicy.PRESETS.forEach { preset ->
                                MusicChip(preset.name,
                                    selected = state.equalizerPreset ==
                                        preset.name,
                                    onClick = {
                                        if (player.setEqualizerPreset(
                                                preset.name)) {
                                            onMessage(
                                                if (player.state.value
                                                        .equalizerFailed)
                                                    "本机不支持均衡器，已保持原声"
                                                else "均衡器：${preset.name}")
                                        }
                                    })
                            }
                        }
                        if (state.equalizerFailed) {
                            Text("本机不支持系统均衡器，当前为原声播放",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error)
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("倍速",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f))
                            Text(MusicSpeedRules.label(state.playbackSpeed),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary)
                        }
                        @OptIn(ExperimentalLayoutApi::class)
                        FlowRow(horizontalArrangement =
                                Arrangement.spacedBy(8.dp),
                            verticalArrangement =
                                Arrangement.spacedBy(8.dp)) {
                            MusicSpeedRules.SPEEDS.forEach { speed ->
                                MusicChip(MusicSpeedRules.label(speed),
                                    selected = state.playbackSpeed == speed,
                                    onClick = {
                                        player.setPlaybackSpeed(speed)
                                        onMessage("倍速 " +
                                            MusicSpeedRules.label(speed))
                                    })
                            }
                        }
                        Text("变速不变调，设置会记住。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme
                                .onSurfaceVariant)
                    }
                }
            })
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
                            else -> "正在播放"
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
                        Row(
                            Modifier.minimumInteractiveComponentSize()
                                .semantics { this.selected = selected }
                                .clip(MusicBowControl)
                                .background(if (selected)
                                    MaterialTheme.colorScheme.primary
                                        .copy(alpha = .10f)
                                    else Color.Transparent)
                                .then(if (selected) Modifier.border(
                                    1.5.dp,
                                    MaterialTheme.colorScheme.primary,
                                    MusicBowControl) else Modifier)
                                .clickable(role = Role.Button) {
                                    showQueue = false; showLyrics = lyrics
                                }
                                .heightIn(min = 40.dp)
                                .padding(horizontal = 14.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement =
                                Arrangement.spacedBy(6.dp),
                        ) {
                            if (selected) Box(Modifier.size(6.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme
                                    .primary))
                            Text(
                                label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (selected) FontWeight.Bold
                                    else FontWeight.Normal,
                                color = if (selected)
                                    MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            if (showLyricSettings && showLyrics && !showQueue) {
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
                    LyricPage(player, lyricSettings,
                        onToggleSettings = {
                            showLyricSettings = !showLyricSettings },
                        settingsOpen = showLyricSettings,
                        modifier = Modifier.fillMaxSize())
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
                    val discSize = minOf(maxWidth * 0.78f, maxHeight * 0.54f)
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
                                " / " + state.queueSize.toString().padStart(2, '0'),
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
                            // 真数据小标签：来源/当前音质/声明最高档/
                            // 时长，有才显，不编播放量。
                            val metaTags = listOf(
                                song.source,
                                if (state.quality.isNotBlank())
                                    musicQualityLabel(state.quality) else "",
                                musicTopQualityLabel(song.qualities)
                                    .takeIf { it.isNotBlank() &&
                                        it != musicQualityLabel(
                                            state.quality) }
                                    ?.let { "最高 $it" }.orEmpty(),
                                if (song.durationSec > 0)
                                    formatDuration(
                                        song.durationSec * 1000L) else "",
                            ).filter { it.isNotBlank() }.distinct()
                            if (metaTags.isNotEmpty()) {
                                Row(
                                    Modifier.padding(top = 6.dp),
                                    horizontalArrangement =
                                        Arrangement.spacedBy(6.dp),
                                ) {
                                    metaTags.forEach { tag ->
                                        Text(tag,
                                            style = MaterialTheme.typography
                                                .labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme
                                                .onSurfaceVariant,
                                            maxLines = 1,
                                            modifier = Modifier
                                                .clip(MusicBowControl)
                                                .border(1.dp,
                                                    MaterialTheme.colorScheme
                                                        .outlineVariant
                                                        .copy(alpha =
                                                            dev.yingzhou.app
                                                                .ui.YzAlpha
                                                                .hairline),
                                                    MusicBowControl)
                                                .padding(horizontal = 8.dp,
                                                    vertical = 3.dp))
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(16.dp))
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
                        Spacer(Modifier.height(16.dp))
                        // 歌词两行预览收进胶囊面，点进歌词页。
                        Box(
                            Modifier.fillMaxWidth().musicGlassCard(MusicBow)
                                .clickable { showLyrics = true },
                        ) {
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
                                        state.error.isNotBlank() ->
                                            "这首暂时播不了"
                                        state.isLoading && !state.wantPlay ->
                                            "已暂停取链，点播放继续"
                                        state.isLoading -> "取链中…"
                                        currentLine.isNotBlank() -> currentLine
                                        state.lyricLines.isNotEmpty() ->
                                            "点这里看歌词"
                                        else -> "暂无歌词"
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

            // ---- 功能行（优化24 瘦身）：旧五键+均衡行+倍速行三层
            // 挤压主体。删「歌词」键（顶栏分段/点唱片/歌词胶囊已三处
            // 入口）、歌词设置移歌词页内、均衡+倍速收「音效」弹层。
            // 左低频→右高频贴拇指：音效 / 音质 / 队列 / 收藏。
            Row(
                Modifier.fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PlayerFunction(
                    icon = "equalizer",
                    label = "音效",
                    active = state.equalizerPreset !=
                        EqualizerPresetPolicy.DEFAULT_NAME ||
                        state.playbackSpeed != MusicSpeedRules.DEFAULT,
                    modifier = Modifier.weight(1f),
                ) { showAudioFx = true }
                PlayerFunction(
                    icon = "hd",
                    label = musicQualityLabel(state.quality),
                    active = state.quality.isNotBlank(),
                    modifier = Modifier.weight(1f),
                ) { showQuality = true }
                PlayerFunction(
                    icon = "list",
                    label = "队列 ${state.queueSize}",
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
            }

            if (state.error.isNotBlank()) {
                MusicNoticeCard(
                    text = state.error, icon = "source", isError = true,
                    actionLabel = "重试",
                    onAction = { player.playAt(state.index) },
                    modifier = Modifier.padding(
                        horizontal = 16.dp, vertical = 4.dp))
            }

            // ---- 进度 + 控制（独立组合订阅 ticker，见下） ----
            PlayerProgressControls(
                player = player, songKey = song.key,
                index = state.index, queueSize = state.queueSize,
                repeatMode = state.repeatMode,
                sleepMode = state.sleepMode,
                wantPlay = state.wantPlay, isLoading = state.isLoading,
                onSleepClick = { showSleepTimer = true },
            )
        }
    }
}

/**
 * 进度 + 播放控制（优化17/24 ticker 隔离）：只有本组合订阅
 * position/duration/sleepRemain，250ms 发射不重组唱片与歌词。
 * 层级：时间夹进度条 → 队列/模式状态行 → 五键控制
 * （循环/上一首/播放/下一首/睡眠，主键居中最大、拇指热区）。
 */
@Composable
private fun PlayerProgressControls(
    player: MusicPlayer, songKey: String,
    index: Int, queueSize: Int,
    repeatMode: MusicRepeatMode, sleepMode: MusicSleepMode,
    wantPlay: Boolean, isLoading: Boolean,
    onSleepClick: () -> Unit,
) {
    val timing by remember(player) {
        player.state.map {
            Triple(it.positionMs, it.durationMs, it.sleepRemainMs)
        }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(Triple(0L, 0L, 0L))
    val (positionMs, durationMs, sleepRemainMs) = timing
    val c = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp)
            .padding(bottom = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        var sliderValue by remember(songKey) { mutableFloatStateOf(0f) }
        var scrubbing by remember(songKey) { mutableStateOf(false) }
        LaunchedEffect(positionMs, durationMs, scrubbing) {
            if (!scrubbing && durationMs > 0) {
                sliderValue = (positionMs.toFloat() / durationMs)
                    .coerceIn(0f, 1f)
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                formatDuration(
                    if (scrubbing) (sliderValue * durationMs).toLong()
                    else positionMs),
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (scrubbing) FontWeight.Bold
                    else FontWeight.Normal,
                color = if (scrubbing) c.primary
                    else c.onSurfaceVariant,
                modifier = Modifier.width(46.dp),
            )
            YzSlider(
                value = sliderValue,
                onValueChange = { scrubbing = true; sliderValue = it },
                onValueChangeFinished = {
                    if (durationMs > 0) {
                        player.seekTo((sliderValue * durationMs).toLong())
                    }
                    scrubbing = false
                },
                modifier = Modifier.weight(1f),
            )
            Text(if (durationMs > 0) formatDuration(durationMs)
                    else "--:--",
                style = MaterialTheme.typography.bodySmall,
                color = c.onSurfaceVariant,
                textAlign = TextAlign.End,
                modifier = Modifier.width(46.dp))
        }
        Text(
            "${index + 1} / $queueSize · " +
                when (repeatMode) {
                    MusicRepeatMode.SEQUENCE -> "顺序播放"
                    MusicRepeatMode.SHUFFLE -> "随机播放"
                    MusicRepeatMode.ONE -> "单曲循环"
                } + MusicSleepTimerRules.label(sleepMode, sleepRemainMs)
                    .let { if (it.isBlank()) "" else " · $it" },
            style = MaterialTheme.typography.bodySmall,
            color = c.onSurfaceVariant, maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(4.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                IconButton(onClick = { player.cycleRepeatMode() },
                    modifier = Modifier.size(48.dp)) {
                    SvgIcon(
                        when (repeatMode) {
                            MusicRepeatMode.SHUFFLE -> "sort"
                            else -> "repeat"
                        },
                        "循环模式", Modifier.size(23.dp),
                        tint = if (repeatMode ==
                                MusicRepeatMode.SEQUENCE)
                            c.onSurfaceVariant else c.primary,
                    )
                }
                if (repeatMode != MusicRepeatMode.SEQUENCE) {
                    Box(Modifier.size(5.dp).clip(CircleShape)
                        .background(c.primary))
                } else Spacer(Modifier.height(5.dp))
            }
            Box(Modifier.size(56.dp).clip(CircleShape)
                .background(c.surfaceContainerHigh.copy(alpha = .65f))
                .border(1.dp, c.outlineVariant.copy(alpha = .55f),
                    CircleShape)
                .clickable(role = Role.Button, onClickLabel = "上一首") {
                    player.previous() },
                contentAlignment = Alignment.Center) {
                SvgIcon("previous", null, Modifier.size(28.dp),
                    tint = c.onSurface)
            }
            FilledIconButton(
                onClick = { player.togglePlay() },
                modifier = Modifier.size(76.dp)
                    .shadow(14.dp, CircleShape, clip = false,
                        ambientColor = c.primary.copy(alpha = .46f),
                        spotColor = c.primary.copy(alpha = .30f))
                    .border(1.dp, Color.White.copy(alpha = .30f),
                        CircleShape),
                shape = CircleShape,
            ) {
                if (isLoading && wantPlay) {
                    CircularProgressIndicator(
                        Modifier.size(27.dp), color = c.onPrimary,
                        strokeWidth = 2.5.dp)
                } else {
                    SvgIcon(
                        if (wantPlay) "pause" else "play",
                        if (wantPlay) "暂停" else "播放",
                        Modifier.size(34.dp))
                }
            }
            Box(Modifier.size(56.dp).clip(CircleShape)
                .background(c.surfaceContainerHigh.copy(alpha = .65f))
                .border(1.dp, c.outlineVariant.copy(alpha = .55f),
                    CircleShape)
                .clickable(role = Role.Button, onClickLabel = "下一首") {
                    player.next() },
                contentAlignment = Alignment.Center) {
                SvgIcon("next", null, Modifier.size(28.dp),
                    tint = c.onSurface)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                IconButton(onClick = onSleepClick,
                    modifier = Modifier.size(48.dp)) {
                    SvgIcon("moon", "睡眠定时", Modifier.size(23.dp),
                        tint = if (sleepMode != MusicSleepMode.OFF)
                            c.primary else c.onSurfaceVariant)
                }
                if (sleepMode != MusicSleepMode.OFF) {
                    Box(Modifier.size(5.dp).clip(CircleShape)
                        .background(c.primary))
                } else Spacer(Modifier.height(5.dp))
            }
        }
    }
}

/** 睡眠定时对话框单行（单选）。 */
@Composable
private fun SleepRow(label: String, selected: Boolean, onPick: () -> Unit) {
    dev.yingzhou.app.ui.YzOptionRow(label, selected, onPick)
}

/** 播放队列页（占主体区）：当前行高亮，点行切歌，非当前行可移出。
 *  只订队列+下标（ticker 隔离），进度发射不重组队列列表。 */
@Composable
private fun QueuePage(
    repository: MusicRepository,
    player: MusicPlayer,
    onClear: () -> Unit,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val queueState by remember(player) {
        player.state.map { it.queue to it.index }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(emptyList<MusicSong>() to -1)
    val (queue, currentIndex) = queueState
    Column(modifier.padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text("共 ${queue.size} 首",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold)
                Text(if (currentIndex >= 0)
                        "正在播第 ${currentIndex + 1} 首，点任意一首切换"
                    else "点任意一首开始播放",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (queue.size > 1) {
                MusicChip("清空队列", selected = false, onClick = onClear)
            }
        }
        Spacer(Modifier.height(8.dp))
        if (queue.isEmpty()) {
            InlineEmptyState(
                "队列是空的", "在榜单、推荐或搜索里点一首歌，这里就会有队列。",
                icon = dev.yingzhou.app.ui.appGlyph("list"),
                modifier = Modifier.padding(vertical = 16.dp))
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            contentPadding = PaddingValues(bottom = 12.dp)) {
            itemsIndexed(queue, key = { _, s -> s.key }) { index, item ->
                SongRow(item, repository, player,
                    isCurrent = index == currentIndex,
                    onPlay = { player.playAt(index) },
                    onMessage = onMessage,
                    onRemoveLabel = "移出队列",
                    onRemove = if (index == currentIndex) null
                        else ({ player.removeFromQueue(index)
                            onMessage("已移出队列") }))
            }
        }
    }
}

/** 功能行单项：玻璃描边座 + 图标 + 小字；选中只染描边+圆点+微 tint。 */
@Composable
private fun PlayerFunction(
    icon: String,
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val tint = if (active) c.primary else c.onSurfaceVariant
    Column(
        modifier.clip(MusicBowControl)
            .background(if (active) c.primary.copy(alpha = .09f)
                else c.surfaceContainerHigh.copy(alpha = .50f))
            .border(if (active) 1.5.dp else 1.dp,
                if (active) c.primary
                else c.outlineVariant.copy(alpha = .50f),
                MusicBowControl)
            .semantics { this.selected = active }
            .clickable(role = Role.Button, onClickLabel = label) {
                onClick() }
            .heightIn(min = 56.dp)
            .padding(vertical = 7.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        SvgIcon(icon, null, Modifier.size(22.dp), tint = tint)
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (active) Box(Modifier.size(5.dp).clip(CircleShape)
                .background(c.primary))
            Text(label, style = MaterialTheme.typography.labelSmall,
                fontWeight = if (active) FontWeight.Bold
                    else FontWeight.Medium,
                color = tint, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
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
    onToggleSettings: () -> Unit = {},
    settingsOpen: Boolean = false,
    modifier: Modifier = Modifier,
) {
    // 只订歌词行/当前行/加载态（ticker 隔离），进度发射不重组歌词表。
    val lyricState by remember(player) {
        player.state.map {
            Triple(it.lyricLines, it.lyricIndex, it.isLoading)
        }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        Triple(emptyList<LyricLine>(), -1, false))
    val (lyricLines, lyricIndex, isLoading) = lyricState
    Column(modifier) {
        // 歌词页头行：真行数/翻译数 + 歌词设置入口（优化24 从功能行
        // 移入本页，设置只在看歌词时出现，改动当场可见）。
        Row(
            Modifier.fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                when {
                    lyricLines.isEmpty() && isLoading -> "歌词加载中…"
                    lyricLines.isEmpty() -> "本首暂无歌词"
                    else -> {
                        val translated = lyricLines.count {
                            it.translation.isNotBlank() }
                        "共 ${lyricLines.size} 行" +
                            if (translated > 0) " · 翻译 $translated 行"
                            else ""
                    }
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f), maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            MusicChip("歌词设置", selected = settingsOpen,
                onClick = onToggleSettings)
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            LyricList(player, settings, lyricLines, lyricIndex,
                isLoading)
        }
    }
}

@Composable
private fun LyricList(
    player: MusicPlayer,
    settings: LyricSettings,
    lyricLines: List<LyricLine>,
    lyricIndex: Int,
    isLoading: Boolean,
) {
    if (lyricLines.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(24.dp),
            contentAlignment = Alignment.Center) {
            InlineEmptyState(
                if (isLoading) "歌词加载中" else "暂无歌词",
                if (isLoading) "取链完成后歌词会同步滚动。"
                else "这首歌的音源没有返回歌词，播放不受影响；" +
                    "可点上方「歌词设置」预调字号行距。",
                icon = dev.yingzhou.app.ui.appGlyph("music-note"),
            )
        }
        return
    }
    val listState = rememberLazyListState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    LaunchedEffect(lyricIndex, settings.autoScroll) {
        if (settings.autoScroll && lyricIndex >= 0 &&
            !listState.isScrollInProgress) {
            listState.animateScrollToItem(
                (lyricIndex - 3).coerceAtLeast(0))
        }
    }
    val activeSize = settings.fontSizeSp + 4f
    val lineGap = ((settings.lineSpacing - 1f) * 16f).dp
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(lineGap),
            contentPadding = PaddingValues(vertical = 32.dp),
        ) {
            itemsIndexed(
                lyricLines,
                key = { index, line -> index.toString() + "|" + line.timeMs },
            ) { index, line ->
                val active = index == lyricIndex
                val distance = if (lyricIndex < 0) 3
                    else kotlin.math.abs(index - lyricIndex)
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
                            .background(if (active)
                                    MaterialTheme.colorScheme.primary
                                        .copy(alpha = .09f)
                                else Color.Transparent)
                            .then(if (active) Modifier.border(1.dp,
                                MaterialTheme.colorScheme.primary
                                    .copy(alpha = .60f), MusicBowSmall)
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
        if (lyricIndex >= 0) {
            Box(Modifier.align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = 12.dp)) {
                MusicChip("回到当前行", selected = true, onClick = {
                    scope.launch {
                        listState.animateScrollToItem(
                            (lyricIndex - 3).coerceAtLeast(0))
                    }
                })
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

package dev.yingzhou.app.ui.detail

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.recommendation.CastMember
import dev.yingzhou.app.recommendation.EnrichedTitleDetail
import dev.yingzhou.app.recommendation.TitleDetailRepository
import dev.yingzhou.app.recommendation.TitleDetailRules
import dev.yingzhou.app.recommendation.TmdbEpisodeInfo
import dev.yingzhou.app.recommendation.TmdbPersonDetail
import dev.yingzhou.app.ui.appGlyph
import java.util.Locale

/**
 * TMDB 详情子页（详情页「TMDB 详情」功能键进入，视频同款结构）：
 * 横版大图头图渐变 + 标题/原名/标语 + 评分徽章 → 播放键 + 图标行 →
 * 简介 → 第 N 季集卡横滑（剧照/E 编号/集简介）→ 演职人员/主创团队
 * （点头像进人物页）→ 剧照/预告/相似推荐。
 * 未匹配/未配置时同样打开本页说明原因，功能键永远明确存在、不装死。
 */
@Composable
internal fun TmdbDetailOverlay(
    vod: Vod,
    detail: EnrichedTitleDetail,
    tmdbConfigured: Boolean,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onPlay: () -> Unit,
    onSearchTitle: (String) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val repository = remember(context) { TitleDetailRepository(context.applicationContext) }
    var person by remember(detail.tmdbId) { mutableStateOf<CastMember?>(null) }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Box(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
                item(key = "hero") {
                    TmdbHero(vod, detail, onBack)
                }
                item(key = "actions") {
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        Button(
                            onClick = onPlay,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Icon(appGlyph("play"), contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("播放", fontWeight = FontWeight.SemiBold)
                        }
                        Row(
                            Modifier.fillMaxWidth().padding(top = 10.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                        ) {
                            TmdbIconAction(
                                if (isFavorite) "heart-filled" else "heart",
                                if (isFavorite) "已收藏" else "收藏", onToggleFavorite,
                            )
                            TmdbIconAction("search", "搜同名") { onSearchTitle(vod.vodName) }
                            TmdbIconAction("share", "分享") {
                                val text = listOf(vod.vodName, vod.vodRemarks, vod.typeName)
                                    .filter { it.isNotBlank() }.joinToString(" · ")
                                val send = android.content.Intent(android.content.Intent.ACTION_SEND)
                                    .setType("text/plain")
                                    .putExtra(android.content.Intent.EXTRA_SUBJECT, vod.vodName)
                                    .putExtra(android.content.Intent.EXTRA_TEXT, text)
                                runCatching {
                                    context.startActivity(
                                        android.content.Intent.createChooser(send, "分享影片"))
                                }
                            }
                            TmdbIconAction("arrow", "返回详情", onBack)
                        }
                    }
                }
                if (detail.tmdbId <= 0) {
                    item(key = "unmatched") {
                        val state = TitleDetailRules.tmdbEntryState(detail, tmdbConfigured)
                        Column(
                            Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                if (state == TitleDetailRules.TmdbEntryState.NOT_CONFIGURED)
                                    "TMDB 尚未配置" else "TMDB 未匹配到这部作品",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                if (state == TitleDetailRules.TmdbEntryState.NOT_CONFIGURED)
                                    "在「设置 · TMDB」填入 API Read Access Token 并打开 TMDB 集成后，" +
                                        "这里会显示 TMDB 的大图、季集、演职与人物详情。站点与豆瓣资料不受影响。"
                                else "已按片名与年份严格匹配，未找到可信的 TMDB 条目（宁缺毋滥，不拿错片资料充数）。" +
                                    "可点「搜同名」换一条站源条目再试，站点与豆瓣资料不受影响。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    item(key = "overview") {
                        DetailOverviewSection(detail.tmdbOverview.ifBlank { detail.overview })
                    }
                    if (detail.tmdbSeasons.isNotEmpty()) {
                        item(key = "seasons") {
                            TmdbSeasonsSection(repository, detail)
                        }
                    }
                    item(key = "cast") {
                        DetailCastSection(detail.tmdbCast, title = "演职人员") { person = it }
                    }
                    item(key = "crew") {
                        DetailCastSection(detail.tmdbCrew, title = "主创团队") { person = it }
                    }
                    item(key = "stills") { DetailStillsSection(detail.stills) }
                    item(key = "trailers") { DetailTrailersSection(detail.trailers) }
                    item(key = "related") { DetailRelatedSection(detail, onSearchTitle) }
                }
            }
            person?.let { member ->
                TmdbPersonOverlay(repository, member) { person = null }
            }
        }
    }
}

@Composable
private fun TmdbHero(vod: Vod, detail: EnrichedTitleDetail, onBack: () -> Unit) {
    val surface = MaterialTheme.colorScheme.surface
    val tmdbRating = detail.ratings.firstOrNull { it.source == "TMDB" }
    Box(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(320.dp)) {
            when {
                detail.backdrop.isNotBlank() -> AsyncImage(
                    detail.backdrop, "${vod.vodName} TMDB 大图",
                    Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
                )
                detail.poster.isNotBlank() -> AsyncImage(
                    detail.poster, null, Modifier.fillMaxSize().blur(24.dp),
                    contentScale = ContentScale.Crop,
                )
                else -> Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            listOf(MaterialTheme.colorScheme.surfaceVariant, surface))))
            }
            // 头图渐变：顶部压暗保返回键可读，底部融进页面底色（视频同款）。
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = .45f),
                        .3f to Color.Black.copy(alpha = .08f),
                        .62f to Color.Transparent,
                        1f to surface,
                    )))
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.size(48.dp).clip(CircleShape)
                        .background(Color.Black.copy(alpha = .32f)),
                ) {
                    Icon(appGlyph("arrow"), contentDescription = "返回详情", tint = Color.White)
                }
                Spacer(Modifier.weight(1f))
                // TMDB 身份徽章：明确这是 TMDB 资料页，不是站点详情。
                Text(
                    "TMDB", Modifier.clip(RoundedCornerShape(999.dp))
                        .background(Color.Black.copy(alpha = .45f))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    color = Color.White, style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(
                detail.tmdbTitle.ifBlank { vod.vodName },
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            if (detail.tmdbOriginalTitle.isNotBlank() &&
                detail.tmdbOriginalTitle != detail.tmdbTitle) Text(
                detail.tmdbOriginalTitle, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (detail.tmdbTagline.isNotBlank()) Text(
                detail.tmdbTagline, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (tmdbRating != null && tmdbRating.score > 0) {
                    // 评分徽章：胶囊底 + 分数 + 星级 + 人数。
                    Row(
                        Modifier.clip(RoundedCornerShape(999.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            String.format(Locale.ROOT, "%.1f", tmdbRating.score),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        StarRow(tmdbRating.score / 2.0)
                        if (tmdbRating.count > 0) Text(
                            "${tmdbRating.count} 人评",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
                val meta = listOf(
                    detail.year, detail.genres.joinToString(" / "), detail.duration,
                ).filter { it.isNotBlank() }.joinToString(" · ")
                if (meta.isNotBlank()) Text(
                    meta, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun TmdbIconAction(glyph: String, label: String, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(
            onClick = onClick,
            modifier = Modifier.size(48.dp).clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .6f)),
        ) {
            Icon(appGlyph(glyph), contentDescription = label, modifier = Modifier.size(20.dp))
        }
        Text(label, style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 季选择 + 集卡横滑：点季拉该季集列表（剧照/E 编号/标题/简介/日期时长）。 */
@Composable
private fun TmdbSeasonsSection(repository: TitleDetailRepository, detail: EnrichedTitleDetail) {
    val seasons = detail.tmdbSeasons
    var selected by remember(detail.tmdbId) {
        mutableIntStateOf(seasons.firstOrNull { it.seasonNumber > 0 }?.seasonNumber
            ?: seasons.first().seasonNumber)
    }
    var episodes by remember(detail.tmdbId, selected) {
        mutableStateOf<List<TmdbEpisodeInfo>?>(null)
    }
    var failed by remember(detail.tmdbId, selected) { mutableStateOf(false) }
    var retry by remember(detail.tmdbId, selected) { mutableIntStateOf(0) }
    LaunchedEffect(detail.tmdbId, selected, retry) {
        episodes = null; failed = false
        val loaded = repository.tmdbSeasonEpisodes(detail.tmdbMediaType, detail.tmdbId, selected)
        if (loaded.isEmpty()) failed = true else episodes = loaded
    }
    val season = seasons.firstOrNull { it.seasonNumber == selected }
    DetailSectionTitle(season?.let { TitleDetailRules.seasonLabel(it) } ?: "季集", "list")
    if (seasons.size > 1) LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(seasons, key = { it.seasonNumber }) { item ->
            val active = item.seasonNumber == selected
            Box(
                Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(999.dp))
                    .background(if (active) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .55f))
                    .clickable { selected = item.seasonNumber }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "${TitleDetailRules.seasonLabel(item)} · ${item.episodeCount} 集",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (active) MaterialTheme.colorScheme.surface
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    if (season != null && season.overview.isNotBlank()) Text(
        season.overview, Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 3, overflow = TextOverflow.Ellipsis,
    )
    when {
        episodes == null && !failed -> Row(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Text("正在加载本季剧集…", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        failed -> Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("本季剧集加载失败", Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { retry++ }) { Text("重试") }
        }
        else -> LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(episodes.orEmpty(), key = { it.episodeNumber }) { episode ->
                Column(Modifier.width(208.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Box(
                        Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(TitleDetailRules.episodeLabel(episode.episodeNumber),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.SemiBold)
                        if (episode.still.isNotBlank()) AsyncImage(
                            episode.still, episode.name, Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                        )
                        if (episode.voteAverage > 0) Text(
                            String.format(Locale.ROOT, "%.1f", episode.voteAverage),
                            Modifier.align(Alignment.BottomEnd).padding(6.dp)
                                .background(Color.Black.copy(alpha = .55f), RoundedCornerShape(4.dp))
                                .padding(horizontal = 5.dp, vertical = 2.dp),
                            color = Color.White, style = MaterialTheme.typography.labelSmall,
                        )
                    }
                    Text(
                        "${TitleDetailRules.episodeLabel(episode.episodeNumber)} · " +
                            episode.name.ifBlank { "第 ${episode.episodeNumber} 集" },
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium, maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (episode.overview.isNotBlank()) Text(
                        episode.overview, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3, overflow = TextOverflow.Ellipsis,
                    )
                    val foot = listOf(
                        episode.airDate,
                        if (episode.runtime > 0) "${episode.runtime} 分钟" else "",
                    ).filter { it.isNotBlank() }.joinToString(" · ")
                    if (foot.isNotBlank()) Text(
                        foot, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** 人物详情页（视频同款字段表 + 别名 + 简介展开 + 相册）。 */
@Composable
private fun TmdbPersonOverlay(
    repository: TitleDetailRepository, member: CastMember, onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    var person by remember(member.personId) { mutableStateOf<TmdbPersonDetail?>(null) }
    var failed by remember(member.personId) { mutableStateOf(false) }
    var retry by remember(member.personId) { mutableIntStateOf(0) }
    LaunchedEffect(member.personId, retry) {
        person = null; failed = false
        val loaded = repository.tmdbPerson(member.personId)
        if (loaded == null) failed = true else person = loaded
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
            item(key = "person-hero") {
                Box(Modifier.fillMaxWidth()) {
                    Box(Modifier.fillMaxWidth().height(280.dp)) {
                        val photo = person?.profile?.ifBlank { member.photo } ?: member.photo
                        if (photo.isNotBlank()) AsyncImage(
                            photo, member.name, Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                        ) else Box(
                            Modifier.fillMaxSize()
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(member.name.take(1),
                                style = MaterialTheme.typography.displayMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Box(
                            Modifier.fillMaxSize().background(
                                Brush.verticalGradient(
                                    0f to Color.Black.copy(alpha = .4f),
                                    .45f to Color.Transparent,
                                    1f to MaterialTheme.colorScheme.surface,
                                )))
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.statusBarsPadding().padding(8.dp).size(48.dp)
                                .clip(CircleShape).background(Color.Black.copy(alpha = .32f)),
                        ) {
                            Icon(appGlyph("arrow"), contentDescription = "返回",
                                tint = Color.White)
                        }
                    }
                    Column(
                        Modifier.align(Alignment.BottomStart)
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                    ) {
                        Text(member.name, style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold, maxLines = 2,
                            overflow = TextOverflow.Ellipsis)
                        if (member.role.isNotBlank()) Text(
                            member.role, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            when {
                person == null && !failed -> item(key = "person-loading") {
                    Row(
                        Modifier.fillMaxWidth().padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text("正在加载人物资料…", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                failed -> item(key = "person-failed") {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("人物资料加载失败", Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(onClick = { retry++ }) { Text("重试") }
                    }
                }
                else -> {
                    val loaded = person!!
                    item(key = "person-fields") {
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            PersonField("领域", loaded.knownForDepartment)
                            PersonField("性别", loaded.genderLabel)
                            PersonField("出生日期", loaded.birthday)
                            PersonField("逝世日期", loaded.deathday)
                            PersonField("出生地", loaded.placeOfBirth)
                        }
                    }
                    if (loaded.alsoKnownAs.isNotEmpty()) item(key = "person-alias") {
                        DetailSectionTitle("别名", "user")
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(loaded.alsoKnownAs, key = { it }) { alias ->
                                Text(
                                    alias, Modifier.clip(RoundedCornerShape(999.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant
                                            .copy(alpha = .6f))
                                        .padding(horizontal = 12.dp, vertical = 7.dp),
                                    style = MaterialTheme.typography.bodySmall, maxLines = 1,
                                )
                            }
                        }
                    }
                    if (loaded.biography.isNotBlank()) item(key = "person-bio") {
                        var expanded by remember(loaded.id) { mutableStateOf(false) }
                        DetailSectionTitle("简介", "book")
                        Column(Modifier.padding(horizontal = 16.dp)) {
                            Text(
                                loaded.biography, style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = .85f),
                                maxLines = if (expanded) Int.MAX_VALUE else 6,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (loaded.biography.length > 220) TextButton(
                                onClick = { expanded = !expanded }) {
                                Text(if (expanded) "收起" else "展开全部")
                                Icon(appGlyph("expand"), contentDescription = null,
                                    Modifier.size(16.dp))
                            }
                        }
                    }
                    if (loaded.photos.isNotEmpty()) item(key = "person-photos") {
                        DetailSectionTitle("相册", "image")
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(loaded.photos, key = { it }) { photo ->
                                AsyncImage(
                                    photo, loaded.name,
                                    Modifier.width(120.dp).aspectRatio(2f / 3f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant),
                                    contentScale = ContentScale.Crop,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonField(label: String, value: String) {
    if (value.isBlank()) return
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(label, Modifier.width(72.dp), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    }
}

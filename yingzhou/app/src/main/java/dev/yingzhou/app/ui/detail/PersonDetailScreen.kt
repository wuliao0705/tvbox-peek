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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.recommendation.CastMember
import dev.yingzhou.app.recommendation.PersonWork
import dev.yingzhou.app.recommendation.TitleDetailRepository
import dev.yingzhou.app.recommendation.TitleDetailRules
import dev.yingzhou.app.recommendation.TmdbPersonDetail
import dev.yingzhou.app.ui.appGlyph

/**
 * 演员介绍页（播放页/详情页演员表点击进入）：
 * TMDB 人物（personId>0 且已配置）显示领域/生卒/出生地/别名/简介/相册/相关作品；
 * 豆瓣/站点演员（无 TMDB id）不编造简介，诚实说明并给「在站源搜该演员」入口。
 * 相关作品点击转站源搜索找可播条目，不冒充本站可播。
 */
@Composable
internal fun PersonDetailOverlay(
    member: CastMember,
    currentTitle: String = "",
    onSearchTitle: (String) -> Unit = {},
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val repository = remember(context) { TitleDetailRepository(context.applicationContext) }
    var person by remember(member.personId, member.name) { mutableStateOf<TmdbPersonDetail?>(null) }
    var failed by remember(member.personId, member.name) { mutableStateOf(false) }
    var retry by remember(member.personId, member.name) { mutableIntStateOf(0) }
    LaunchedEffect(member.personId, retry) {
        person = null; failed = false
        if (member.personId <= 0) return@LaunchedEffect
        val loaded = repository.tmdbPerson(member.personId)
        if (loaded == null) failed = true else person = loaded
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
            item(key = "person-hero") {
                Box(Modifier.fillMaxWidth()) {
                    Box(Modifier.fillMaxWidth().height(280.dp)) {
                        val photo = person?.profile?.ifBlank { member.photo } ?: member.photo
                        if (photo.isNotBlank()) DetailFallbackImage(
                            TitleDetailRules.imageCandidates(photo, member.photo),
                            member.name, Modifier.fillMaxSize(),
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
                        val sub = listOf(
                            member.role,
                            currentTitle.takeIf { it.isNotBlank() }?.let { "《$it》" }.orEmpty(),
                        ).filter { it.isNotBlank() }.joinToString(" · ")
                        if (sub.isNotBlank()) Text(
                            sub, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            when {
                member.personId > 0 && person == null && !failed -> item(key = "person-loading") {
                    Row(
                        Modifier.fillMaxWidth().padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text("正在加载演员资料…", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                member.personId > 0 && failed -> item(key = "person-failed") {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("演员资料加载失败（未配置 TMDB 或网络问题）",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(onClick = { retry++ }) { Text("重试") }
                            Button(onClick = { onSearchTitle(member.name) }) {
                                Text("在站源搜「${member.name}」")
                            }
                        }
                    }
                }
                person != null -> {
                    val loaded = person!!
                    item(key = "person-fields") {
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            PersonFieldRow("领域", loaded.knownForDepartment)
                            PersonFieldRow("性别", loaded.genderLabel)
                            PersonFieldRow("出生日期", loaded.birthday)
                            PersonFieldRow("逝世日期", loaded.deathday)
                            PersonFieldRow("出生地", loaded.placeOfBirth)
                        }
                    }
                    if (loaded.alsoKnownAs.isNotEmpty()) item(key = "person-alias") {
                        DetailSectionTitle("别名", "user")
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            itemsIndexed(loaded.alsoKnownAs,
                                key = { index, alias -> "$index:$alias" }) { _, alias ->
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
                        DetailSectionTitle("演员介绍", "book")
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
                    if (loaded.works.isNotEmpty()) item(key = "person-works") {
                        DetailSectionTitle("相关作品 · ${loaded.works.size} 部", "film")
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            itemsIndexed(loaded.works,
                                key = { index, work -> "$index:${work.title}|${work.year}" }) { _, work ->
                                PersonWorkCard(work) { onSearchTitle(work.title) }
                            }
                        }
                        Text("点作品在站源里搜同名可播条目",
                            Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (loaded.photos.isNotEmpty()) item(key = "person-photos") {
                        DetailSectionTitle("相册", "image")
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            itemsIndexed(loaded.photos,
                                key = { index, photo -> "$index:$photo" }) { _, photo ->
                                Box(
                                    Modifier.width(120.dp).aspectRatio(2f / 3f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(loaded.name.take(1),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    DetailFallbackImage(
                                        listOf(photo), loaded.name, Modifier.fillMaxSize())
                                }
                            }
                        }
                    }
                    item(key = "person-search") {
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = { onSearchTitle(member.name) },
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        ) { Text("在站源搜「${member.name}」的作品") }
                    }
                }
                else -> item(key = "person-no-tmdb") {
                    // 豆瓣/站点演员无 TMDB id：不编造生平，给真实可用的搜索入口。
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        DetailSectionTitle("演员介绍", "book")
                        Text(
                            "暂无「${member.name}」的详细资料（当前来源只给了姓名" +
                                (if (member.role.isNotBlank()) "与角色「${member.role}」" else "") +
                                "）。配置 TMDB 后，匹配到的人物会显示介绍与相关作品。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(
                            onClick = { onSearchTitle(member.name) },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("在站源搜「${member.name}」的作品") }
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonWorkCard(work: PersonWork, onClick: () -> Unit) {
    Column(
        Modifier.width(100.dp).clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.poster))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Text(work.title.take(2), color = MaterialTheme.colorScheme.onSurfaceVariant)
            DetailFallbackImage(listOf(work.poster), work.title, Modifier.fillMaxSize())
        }
        Text(work.title, style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        val foot = listOf(
            work.year,
            when (work.mediaType) { "tv" -> "剧集"; "movie" -> "电影"; else -> "" },
            if (work.rating > 0) String.format(java.util.Locale.ROOT, "%.1f", work.rating) else "",
        ).filter { it.isNotBlank() }.joinToString(" · ")
        if (foot.isNotBlank()) Text(foot, style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
        if (work.character.isNotBlank()) Text(work.character,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PersonFieldRow(label: String, value: String) {
    if (value.isBlank()) return
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(label, Modifier.width(72.dp), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    }
}

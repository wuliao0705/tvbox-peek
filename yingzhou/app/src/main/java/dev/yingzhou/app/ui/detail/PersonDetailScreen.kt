package dev.yingzhou.app.ui.detail

import dev.yingzhou.app.ui.yzPressable

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yingzhou.app.recommendation.CastMember
import dev.yingzhou.app.recommendation.PersonLookupFailure
import dev.yingzhou.app.recommendation.PersonLookupResult
import dev.yingzhou.app.recommendation.PersonWork
import dev.yingzhou.app.recommendation.TitleDetailRepository
import dev.yingzhou.app.recommendation.TitleDetailRules
import dev.yingzhou.app.recommendation.TmdbPersonDetail
import dev.yingzhou.app.ui.InlineEmptyState
import dev.yingzhou.app.ui.YzAlpha
import dev.yingzhou.app.ui.YzChip
import dev.yingzhou.app.ui.YzGhostButton
import dev.yingzhou.app.ui.YzGlassCard
import dev.yingzhou.app.ui.YzIcon
import dev.yingzhou.app.ui.YzImmersiveBackdrop
import dev.yingzhou.app.ui.YzPrimaryButton
import dev.yingzhou.app.ui.YzRadius
import dev.yingzhou.app.ui.YzRating
import dev.yingzhou.app.ui.YzSectionHeader
import dev.yingzhou.app.ui.YzSegmented
import dev.yingzhou.app.ui.YzSpace
import dev.yingzhou.app.ui.YzTonalButton
import dev.yingzhou.app.ui.appGlyph

/**
 * 演员介绍页（播放页/详情页演员表点击进入，沉浸式）：
 * - TMDB 演职（personId>0）直拉人物；豆瓣/站点演员（personId=0）按姓名
 *   走 TMDB search/person 解析（known_for 与当前作品重合消歧）再拉作品，
 *   旧版直接不加载、点豆瓣演员永远没有作品。
 * - 未配置/已关闭/无匹配/同名难分/网络失败分开诚实说明，不编造简介与作品，
 *   始终保留「在站源搜该演员」真实入口；网络失败可重试。
 * - 作品（电影+剧集）点开转站源搜索找可播条目，不冒充本站可播。
 * 设计沿用全 App 令牌：沉浸氛围底 + 玻璃卡 + YzSectionHeader/YzChip，
 * 不自造一套配色与圆角。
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
    var result by remember(member.personId, member.name, currentTitle) {
        mutableStateOf<PersonLookupResult?>(null)
    }
    var retry by remember(member.personId, member.name, currentTitle) { mutableIntStateOf(0) }
    LaunchedEffect(member.personId, member.name, currentTitle, retry) {
        result = null
        result = repository.personLookup(member.personId, member.name, currentTitle)
    }
    val found = (result as? PersonLookupResult.Found)
    val person = found?.person
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxSize(), color = colors.background, contentColor = colors.onBackground) {
        Box(Modifier.fillMaxSize()) {
            YzImmersiveBackdrop(
                base = colors.background, glow = colors.primary,
                secondaryGlow = colors.tertiary,
                dark = colors.background.luminance() < .5f,
                modifier = Modifier.fillMaxSize(),
            )
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    bottom = 32.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current),
            ) {
                item(key = "person-hero") {
                    PersonHero(
                        member = member, person = person,
                        resolvedByName = found?.resolvedByName == true,
                        currentTitle = currentTitle, onBack = onBack,
                    )
                }
                when {
                    result == null -> item(key = "person-loading") {
                        YzGlassCard(
                            Modifier.fillMaxWidth()
                                .padding(horizontal = YzSpace.page, vertical = YzSpace.cardGap),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(YzSpace.itemGap),
                                modifier = Modifier.semantics {
                                    contentDescription = "正在加载演员资料"
                                },
                            ) {
                                CircularProgressIndicator(
                                    Modifier.size(22.dp), strokeWidth = 2.5.dp,
                                    color = colors.primary)
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        if (member.personId > 0) "正在加载演员资料…"
                                        else "正在按姓名匹配 TMDB 人物…",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold)
                                    Text("匹配到后会显示介绍与相关作品",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    result is PersonLookupResult.Unavailable -> {
                        val reason = (result as PersonLookupResult.Unavailable).reason
                        item(key = "person-unavailable") {
                            val (title, hint) =
                                TitleDetailRules.personLookupHint(reason, member.name)
                            Column(
                                Modifier.padding(
                                    horizontal = YzSpace.page, vertical = YzSpace.cardGap),
                                verticalArrangement = Arrangement.spacedBy(YzSpace.cardGap),
                            ) {
                                InlineEmptyState(
                                    title = title, hint = hint,
                                    icon = appGlyph(
                                        if (reason == PersonLookupFailure.NETWORK) "cloud-off"
                                        else "user"),
                                )
                                if (reason == PersonLookupFailure.NETWORK) {
                                    YzTonalButton("重试", onClick = { retry++ },
                                        modifier = Modifier.fillMaxWidth())
                                }
                                YzPrimaryButton(
                                    "在站源搜「${member.name}」的作品",
                                    onClick = { onSearchTitle(member.name) },
                                    modifier = Modifier.fillMaxWidth(), icon = "search")
                            }
                        }
                    }
                    person != null -> personSections(
                        person = person, member = member,
                        onSearchTitle = onSearchTitle)
                }
            }
        }
    }
}

/** 头图：大头像沉浸铺满 + 渐变收边 + 玻璃信息卡压底（姓名/角色/领域/生卒/作品数）。 */
/** 「映舟·夜航」人物页私有船头形。 */
private val personBowPoster = RoundedCornerShape(
    topStart = 6.dp, topEnd = 30.dp, bottomEnd = 6.dp, bottomStart = 30.dp)
private val personBowChip = RoundedCornerShape(
    topStart = 16.dp, topEnd = 5.dp, bottomEnd = 16.dp, bottomStart = 5.dp)

@Composable
private fun PersonHero(
    member: CastMember, person: TmdbPersonDetail?, resolvedByName: Boolean,
    currentTitle: String, onBack: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val photoCandidates = TitleDetailRules.imageCandidates(
        person?.profile.orEmpty(), member.photo, person?.photos?.firstOrNull().orEmpty())
    Box(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(360.dp)) {
            if (photoCandidates.isNotEmpty()) {
                DetailFallbackImage(photoCandidates, member.name, Modifier.fillMaxSize())
            } else {
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(listOf(
                            colors.primaryContainer, colors.surfaceContainerHigh))),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(member.name.take(1),
                        style = MaterialTheme.typography.displayLarge,
                        color = colors.onPrimaryContainer)
                }
            }
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = .42f),
                        .38f to Color.Transparent,
                        .78f to colors.background.copy(alpha = .55f),
                        1f to colors.background,
                    )))
            // 返回钮：玻璃圆盘 + 48 触摸目标（与 YzIconButton 同形，头图上加深底保可读）。
            Box(
                Modifier.statusBarsPadding().padding(YzSpace.page).size(YzIcon.touch)
                    .clip(personBowChip)
                    .background(Color.Black.copy(alpha = .34f))
                    .border(1.dp, Color.White.copy(alpha = .28f), personBowChip)
                    .yzPressable(onClick = onBack, pressedScale = .92f)
                    .semantics { contentDescription = "返回" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(appGlyph("arrow"), contentDescription = null,
                    tint = Color.White, modifier = Modifier.size(YzIcon.standard))
            }
        }
        Column(
            Modifier.align(Alignment.BottomStart)
                .padding(horizontal = YzSpace.page)
                .padding(bottom = YzSpace.heroGap),
            verticalArrangement = Arrangement.spacedBy(YzSpace.itemGap),
        ) {
            Text("YZ · PERSON", fontFamily = FontFamily.Monospace,
                fontSize = 10.sp, letterSpacing = 2.sp,
                fontWeight = FontWeight.Bold, color = colors.primary)
            Text(
                person?.name?.ifBlank { member.name } ?: member.name,
                fontSize = 30.sp, lineHeight = 36.sp, letterSpacing = (-.4).sp,
                fontWeight = FontWeight.Bold, maxLines = 2,
                overflow = TextOverflow.Ellipsis)
            val sub = listOf(
                member.role.takeIf { it.isNotBlank() }
                    ?.let { TitleDetailRules.jobLabel(it) }.orEmpty(),
                currentTitle.takeIf { it.isNotBlank() }?.let { "《$it》" }.orEmpty(),
            ).filter { it.isNotBlank() }.joinToString(" · ")
            if (sub.isNotBlank()) Text(
                sub, style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant, maxLines = 2,
                overflow = TextOverflow.Ellipsis)
            val chips = buildList {
                person?.let {
                    TitleDetailRules.departmentLabel(it.knownForDepartment)
                        .takeIf { label -> label.isNotBlank() }?.let(::add)
                    it.genderLabel.takeIf { label -> label.isNotBlank() }?.let(::add)
                    TitleDetailRules.lifespanLabel(
                        it.birthday, it.deathday, todayLabel())
                        .takeIf { label -> label.isNotBlank() }?.let(::add)
                    if (it.works.isNotEmpty()) add("${it.works.size} 部作品")
                }
                if (resolvedByName) add("TMDB 按姓名匹配")
            }
            if (chips.isNotEmpty()) LazyRow(
                horizontalArrangement = Arrangement.spacedBy(YzSpace.chipGap)) {
                itemsIndexed(chips, key = { index, chip -> "$index:$chip" }) { _, chip ->
                    YzChip(chip, selected = false)
                }
            }
        }
    }
}

/** 人物正文分区：信息玻璃卡 / 简介 / 作品（页签+网格）/ 相册 / 站源搜入口。 */
private fun androidx.compose.foundation.lazy.LazyListScope.personSections(
    person: TmdbPersonDetail, member: CastMember,
    onSearchTitle: (String) -> Unit,
) {
    val fields = listOf(
        "领域" to TitleDetailRules.departmentLabel(person.knownForDepartment),
        "性别" to person.genderLabel,
        "出生日期" to person.birthday,
        "逝世日期" to person.deathday,
        "出生地" to person.placeOfBirth,
    ).filter { it.second.isNotBlank() }
    if (fields.isNotEmpty() || person.alsoKnownAs.isNotEmpty()) {
        item(key = "person-fields") {
            YzGlassCard(
                Modifier.fillMaxWidth()
                    .padding(horizontal = YzSpace.page, vertical = YzSpace.tight),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(YzSpace.itemGap)) {
                    fields.forEach { (label, value) -> PersonFieldRow(label, value) }
                    if (person.alsoKnownAs.isNotEmpty()) {
                        PersonFieldRow("别名", person.alsoKnownAs.joinToString(" / "))
                    }
                }
            }
        }
    }
    if (person.biography.isNotBlank()) item(key = "person-bio") {
        var expanded by remember(person.id) { mutableStateOf(false) }
        Spacer(Modifier.height(YzSpace.sectionGap - 8.dp))
        YzSectionHeader("演员介绍")
        Spacer(Modifier.height(YzSpace.itemGap))
        YzGlassCard(Modifier.fillMaxWidth().padding(horizontal = YzSpace.page)) {
            Column {
                Text(
                    person.biography, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = .88f),
                    maxLines = if (expanded) Int.MAX_VALUE else 6,
                    overflow = TextOverflow.Ellipsis)
                if (TitleDetailRules.biographyNeedsExpand(person.biography)) {
                    YzGhostButton(
                        if (expanded) "收起" else "展开全部",
                        onClick = { expanded = !expanded })
                }
            }
        }
    }
    item(key = "person-works") {
        var tab by remember(person.id) { mutableIntStateOf(0) }
        val movieCount = person.works.count { it.mediaType == "movie" }
        val tvCount = person.works.count { it.mediaType == "tv" }
        Spacer(Modifier.height(YzSpace.sectionGap - 8.dp))
        YzSectionHeader(
            "相关作品",
            subtitle = if (person.works.isEmpty()) "" else "${person.works.size} 部")
        Spacer(Modifier.height(YzSpace.itemGap))
        if (person.works.isEmpty()) {
            Box(Modifier.padding(horizontal = YzSpace.page)) {
                InlineEmptyState(
                    title = "TMDB 暂无作品记录",
                    hint = "该人物在 TMDB 没有 combined_credits 作品，不展示猜测条目。可在站源里搜该演员。",
                    icon = appGlyph("film"))
            }
        } else {
            Column(
                Modifier.padding(horizontal = YzSpace.page),
                verticalArrangement = Arrangement.spacedBy(YzSpace.cardGap),
            ) {
                YzSegmented(
                    labels = listOf(
                        "全部 ${person.works.size}", "电影 $movieCount", "剧集 $tvCount"),
                    selected = tab, onSelect = { tab = it })
                val shown = TitleDetailRules.worksForTab(person.works, tab)
                if (shown.isEmpty()) {
                    InlineEmptyState(
                        title = if (tab == 1) "暂无电影作品" else "暂无剧集作品",
                        hint = "切换到「全部」查看该人物的其他作品。",
                        icon = appGlyph("film"))
                } else {
                    // 网格：手动分行（嵌 LazyColumn 不用 LazyVerticalGrid 防无限高）。
                    // 22轮21：列数按屏宽选，窄屏两列、宽屏四/五列。
                    val screenW = androidx.compose.ui.platform.LocalConfiguration
                        .current.screenWidthDp
                    val columns = when {
                        screenW < 340 -> 2
                        screenW >= 720 -> 5
                        screenW >= 540 -> 4
                        else -> 3
                    }
                    shown.chunked(columns).forEach { rowWorks ->
                        Row(horizontalArrangement = Arrangement.spacedBy(YzSpace.cardGap)) {
                            rowWorks.forEach { work ->
                                PersonWorkCard(work, Modifier.weight(1f)) {
                                    onSearchTitle(work.title)
                                }
                            }
                            repeat(columns - rowWorks.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
                Text("点作品在站源里搜同名可播条目（作品资料来自 TMDB）",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    if (person.photos.isNotEmpty()) item(key = "person-photos") {
        Spacer(Modifier.height(YzSpace.sectionGap - 8.dp))
        YzSectionHeader("相册", subtitle = "${person.photos.size} 张")
        Spacer(Modifier.height(YzSpace.itemGap))
        LazyRow(
            contentPadding = PaddingValues(horizontal = YzSpace.page),
            horizontalArrangement = Arrangement.spacedBy(YzSpace.itemGap),
        ) {
            itemsIndexed(person.photos,
                key = { index, photo -> "$index:$photo" }) { _, photo ->
                Box(
                    Modifier.width(128.dp).aspectRatio(2f / 3f)
                        .clip(personBowPoster)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(person.name.take(1),
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    DetailFallbackImage(listOf(photo), person.name, Modifier.fillMaxSize())
                }
            }
        }
    }
    item(key = "person-search") {
        Spacer(Modifier.height(YzSpace.sectionGap - 8.dp))
        YzPrimaryButton(
            "在站源搜「${member.name}」的作品",
            onClick = { onSearchTitle(member.name) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = YzSpace.page),
            icon = "search")
    }
}

@Composable
private fun PersonWorkCard(work: PersonWork, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(personBowPoster).yzPressable(onClick = onClick, pressedScale = .97f)
            .semantics { contentDescription = "作品 ${work.title}，点开在站源搜索" },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(2f / 3f)
                .clip(personBowPoster)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .border(1.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = YzAlpha.hairline),
                    personBowPoster),
            contentAlignment = Alignment.Center,
        ) {
            Text(work.title.take(2), color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            DetailFallbackImage(listOf(work.poster), work.title, Modifier.fillMaxSize())
            if (work.rating > 0) {
                Box(
                    Modifier.align(Alignment.BottomStart).padding(6.dp)
                        .clip(RoundedCornerShape(YzRadius.badge))
                        .background(Color.Black.copy(alpha = YzAlpha.scrim))
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                ) {
                    YzRating(
                        String.format(java.util.Locale.ROOT, "%.1f", work.rating),
                        tint = Color.White)
                }
            }
        }
        Text(work.title, style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        val meta = listOf(
            work.year,
            when (work.mediaType) { "tv" -> "剧集"; "movie" -> "电影"; else -> "" },
        ).filter { it.isNotBlank() }.joinToString(" · ")
        if (meta.isNotBlank()) Text(meta, style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
        val role = TitleDetailRules.workRoleLabel(work)
        if (role.isNotBlank()) Text(role,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary, maxLines = 1,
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

/** 当天 yyyy-MM-dd（Calendar 实现，兼容 minSdk 24，无 java.time 依赖）。 */
private fun todayLabel(): String {
    val now = java.util.Calendar.getInstance()
    return String.format(
        java.util.Locale.ROOT, "%04d-%02d-%02d",
        now.get(java.util.Calendar.YEAR),
        now.get(java.util.Calendar.MONTH) + 1,
        now.get(java.util.Calendar.DAY_OF_MONTH))
}

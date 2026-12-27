package dev.yingzhou.app.ui.detail

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import dev.yingzhou.app.ui.YzMarqueeText
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.recommendation.CastMember
import dev.yingzhou.app.recommendation.CommentInfo
import dev.yingzhou.app.recommendation.EnrichedTitleDetail
import dev.yingzhou.app.recommendation.RatingInfo
import dev.yingzhou.app.recommendation.StillImage
import dev.yingzhou.app.recommendation.TitleDetailRepository
import dev.yingzhou.app.recommendation.TitleDetailRules
import dev.yingzhou.app.recommendation.TrailerInfo
import dev.yingzhou.app.ui.appGlyph
import dev.yingzhou.app.ui.yzLiquidGlass
import java.util.Locale

/**
 * 详情页纯逻辑（豆瓣/TMDB 共用，单测覆盖）：
 * 站点字段常带「未知/null/0000」占位、评分可能多来源重复或无效，
 * 展示前统一清洗，避免把占位当资料、把豆瓣分与 TMDB 分混成一个。
 */
internal fun cleanDetailMeta(raw: String): String {
    val value = raw.trim()
    return when {
        value.isBlank() -> ""
        value.equals("null", ignoreCase = true) -> ""
        value.equals("N/A", ignoreCase = true) -> ""
        value in listOf("未知", "暂无", "暂无资料", "-", "--", "无") -> ""
        else -> value
    }
}

private val detailDatePattern =
    Regex("""^((?:18|19|20)\d{2})(?:[-/.]\d{1,2}[-/.]\d{1,2}|年)?$""")

private val detailMinutesPattern =
    Regex("""(?i)^(\d{1,4})\s*(?:分钟|分|min|mins|minute|minutes|m)$""")

internal fun detailYearLabel(raw: String): String {
    val value = cleanDetailMeta(raw)
    if (value == "0" || value == "0000" || value == "0000-00-00") return ""
    return detailDatePattern.matchEntire(value)?.groupValues?.getOrNull(1) ?: value
}

internal fun detailMinutesLabel(minutes: Int): String {
    if (minutes <= 0) return ""
    val hours = minutes / 60
    val remainder = minutes % 60
    return when {
        hours == 0 -> "$minutes 分钟"
        remainder == 0 -> "$hours 小时"
        else -> "$hours 小时 $remainder 分钟"
    }
}

internal fun detailDurationLabel(raw: String): String {
    val value = cleanDetailMeta(raw)
    if (value == "0" || value == "00:00" || value == "00:00:00") return ""
    val minutes = detailMinutesPattern.matchEntire(value)
        ?.groupValues?.getOrNull(1)?.toIntOrNull()
    // 无单位的站源时长可能以秒或分钟保存，保留原始标注不猜。
    return if (minutes != null) detailMinutesLabel(minutes) else value
}

internal fun isValidDetailRating(score: Double): Boolean =
    !score.isNaN() && score > 0.0 && score <= 10.0

/**
 * 双评分徽章数据：只留有效分，同一来源只留一条（优先评分人数多的一条，
 * 人数相同留先到的一条），来源顺序保持首次出现顺序。
 * 豆瓣与 TMDB 各自成徽章、各自标注，绝不合并成一个分数。
 */
internal fun detailRatingBadges(ratings: List<RatingInfo>): List<RatingInfo> {
    val bySource = linkedMapOf<String, RatingInfo>()
    for (rating in ratings) {
        if (!isValidDetailRating(rating.score)) continue
        val source = rating.source.trim().ifBlank { "评分" }
        val normalized = rating.copy(source = source, count = rating.count.coerceAtLeast(0))
        val key = source.lowercase(Locale.ROOT)
        val existing = bySource[key]
        if (existing == null || normalized.count > existing.count) {
            bySource[key] = normalized
        }
    }
    return bySource.values.toList()
}

/** 元信息行：年份只留年、时长归一、类型去重去占位，空段不占位。 */
internal fun detailMetaLine(
    year: String, area: String, genres: List<String>, duration: String, lang: String,
): String {
    val genreText = genres.map { cleanDetailMeta(it) }
        .filter { it.isNotBlank() }.distinct().joinToString(" / ")
    return listOf(
        detailYearLabel(year), cleanDetailMeta(area), genreText,
        detailDurationLabel(duration), cleanDetailMeta(lang),
    ).filter { it.isNotBlank() }.distinct().joinToString(" · ")
}

/**
 * 演职清洗合并：同 TMDB 人物 id 合并角色；无 id 按姓名+角色去重
 * （同名不同角色不误并）。照片优先保留非空的一张。
 * 全员保留（含无 personId 的豆瓣/站点演员），点击入口由调用方统一给。
 */
internal fun cleanDetailCast(raw: List<CastMember>): List<CastMember> =
    raw.map { person ->
        person.copy(
            name = person.name.trim(),
            role = cleanDetailMeta(person.role),
            photo = person.photo.trim(),
        )
    }.filter {
        it.name.isNotBlank() && !it.name.equals("null", ignoreCase = true) &&
            it.name != "未知" && it.name != "暂无"
    }.groupBy {
        if (it.personId > 0) "id:${it.personId}" else "name:${it.name}\u0000${it.role}"
    }.map { (_, entries) ->
        entries.first().copy(
            role = entries.map { it.role }.filter { it.isNotBlank() }
                .distinct().joinToString(" / "),
            photo = entries.firstOrNull { it.photo.isNotBlank() }?.photo.orEmpty(),
            personId = entries.maxOf { it.personId },
        )
    }

/** 导演并入演职横滑（已在演员表中的不重复加），保证导演也可点进人物页。 */
internal fun castWithDirectors(
    cast: List<CastMember>, directors: List<String>,
): List<CastMember> {
    val cleaned = cleanDetailCast(cast)
    val known = cleaned.map { it.name }.toSet()
    val extra = directors.map { it.trim() }
        .filter { it.isNotBlank() && it !in known }
        .distinct()
        .map { CastMember(it, role = "导演") }
    return extra + cleaned
}

internal fun detailRatingText(score: Double): String =
    String.format(Locale.ROOT, "%.1f", score)

internal fun detailRatingCountLabel(count: Int): String = when {
    count >= 10_000 -> String.format(Locale.ROOT, "%.1f万人评", count / 10_000.0)
    count > 0 -> "$count 人评"
    else -> ""
}

/** 相关推荐评分来源标注：provider 机器名转人读名，未知来源不编造。 */
internal fun detailProviderLabel(provider: String): String =
    when (provider.trim().lowercase(Locale.ROOT)) {
        "tmdb" -> "TMDB"
        "douban" -> "豆瓣"
        "bangumi" -> "Bangumi"
        else -> ""
    }

/**
 * 详情形状：统一正常对称圆角（哥哥真机判演职卡圆角怪异，
 * 与预览对齐第一批卡片对称圆角同口径，不再船头不对称）。
 */
private val detailBowPoster = dev.yingzhou.app.ui.YzShape.prowPoster
private val detailBowCard = dev.yingzhou.app.ui.YzShape.prowCard
private val detailBowChip = RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.xs)

/** 水痕斜线：三道错落的斜切短线，压在头图/评分卡角落作夜航水纹。 */
@Composable
private fun DetailWaterlines(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width; val h = size.height
        listOf(.08f to .92f, .30f to .70f, .52f to .48f).forEachIndexed { i, (a, b) ->
            drawLine(color.copy(alpha = .55f - i * .16f),
                Offset(w * a, h), Offset(w * b, 0f),
                strokeWidth = (3.5f - i).coerceAtLeast(1.2f), cap = StrokeCap.Round)
        }
    }
}

/**
 * 豆瓣样式详情信息区：大图头图 + 海报标题 + 评分 + 简介 + 演员/剧照/预告/短评。
 * 先用站点数据即时渲染，外部补齐（豆瓣/TMDB）到达后原地替换；失败静默保持站点数据。
 * 颜色全部走 MaterialTheme，图标走 appGlyph；无数据的分区直接隐藏，不占位造假。
 */
@Composable
internal fun rememberTitleDetail(vod: Vod, key: String): EnrichedTitleDetail {
    val context = LocalContext.current.applicationContext
    val repository = remember(context) { TitleDetailRepository(context) }
    var detail by remember(key) { mutableStateOf(
        TitleDetailRules.merge(vod, null, null).copy(enriching = true)) }
    LaunchedEffect(key) {
        // enrich 内部已吞掉全部网络/解析失败并降级为站点数据，不会打断播放；
        // 外层再兜一层：解析强转等意外只降级站点数据，绝不崩播放页。
        detail = try { repository.enrich(vod) }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) {
            runCatching { dev.yingzhou.app.diagnostics.AppLog.record(
                "播放", "详情补齐失败已降级", "WARN",
                detail = "${e.javaClass.name}: ${e.message.orEmpty()}") }
            TitleDetailRules.merge(vod, null, null)
        }
    }
    return detail
}

/** TMDB 单集信息接线：选集集名/简介/剧照真拉取，空时明说原因不留空。 */
data class TmdbEpisodeInfos(
    val infos: Map<Int, dev.yingzhou.app.ui.selection.AllEpisodeInfo> = emptyMap(),
    val note: String = "",
)

@Composable
internal fun rememberTmdbEpisodeInfos(
    detail: EnrichedTitleDetail, title: String,
): TmdbEpisodeInfos {
    val context = LocalContext.current.applicationContext
    val repository = remember(context) { TitleDetailRepository(context) }
    var state by remember(detail.tmdbId, detail.tmdbMediaType, title) {
        mutableStateOf(
            TmdbEpisodeInfos(note = when {
                detail.tmdbId <= 0 -> "TMDB 尚未匹配到该剧，单集简介与剧照暂缺"
                detail.tmdbMediaType != "tv" -> "TMDB 该条目不是剧集，无单集信息"
                else -> "正在加载 TMDB 单集信息…"
            }))
    }
    LaunchedEffect(detail.tmdbId, detail.tmdbMediaType, title) {
        if (detail.tmdbId <= 0 || detail.tmdbMediaType != "tv") return@LaunchedEffect
        val season = TitleDetailRules.seasonOf(title)
            ?.takeIf { n -> detail.tmdbSeasons.any { it.seasonNumber == n } }
            ?: detail.tmdbSeasons.firstOrNull { it.seasonNumber >= 1 }?.seasonNumber
            ?: 1
        val loaded = try {
            repository.tmdbSeasonEpisodes(detail.tmdbMediaType, detail.tmdbId, season)
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { null }
        state = when {
            loaded == null -> TmdbEpisodeInfos(
                note = "TMDB 单集信息加载失败（未配置/已关闭或网络失败），可到设置检查 TMDB")
            loaded.isEmpty() -> TmdbEpisodeInfos(
                note = "TMDB 第 $season 季暂无单集信息")
            else -> TmdbEpisodeInfos(
                infos = loaded.associate { ep ->
                    (ep.episodeNumber - 1).coerceAtLeast(0) to
                        dev.yingzhou.app.ui.selection.AllEpisodeInfo(
                            title = ep.name, overview = ep.overview,
                            stillUrl = ep.still,
                            runtimeLabel = if (ep.runtime > 0) "${ep.runtime} 分钟" else "",
                            airDateLabel = if (ep.airDate.isNotBlank()) "${ep.airDate} 播出" else "",
                        )
                },
                note = if (loaded.none { it.overview.isNotBlank() || it.still.isNotBlank() })
                    "TMDB 已匹配，但该季暂无单集简介与剧照" else "",
            )
        }
    }
    return state
}

/**
 * 头图顶部是否为亮图（AVBox 平板详情经验）：亮海报/剧照上固定白图标
 * + 黑压暗渐变会发灰发脏，改按头图顶部实际亮度自适应——亮图走浅色
 * 玻璃钮 + 深色图标，暗图/未知保持原白图标 + 黑渐变。overlay 内的
 * HeaderButton 读此值；采样失败一律按暗图（原行为），不闪错色。
 */
internal val LocalDetailHeaderOnLight = compositionLocalOf { false }

internal object DetailHeaderLuminance {
    /** 相对亮度阈值：>0.55 才算亮图（中灰仍走白图标+黑渐变更稳）。 */
    fun isLight(topLuminance: Double): Boolean = topLuminance > 0.55

    /** 顶部 1/4 区域平均相对亮度（sRGB 线性化，图标所在行）。 */
    fun averageTop(pixels: IntArray, width: Int, height: Int): Double {
        if (width <= 0 || height <= 0 || pixels.isEmpty()) return 0.0
        val rows = (height / 4).coerceAtLeast(1)
        var sum = 0.0
        var count = 0
        for (y in 0 until rows) {
            for (x in 0 until width) {
                val p = pixels.getOrNull(y * width + x) ?: continue
                if (((p ushr 24) and 0xFF) < 16) continue
                sum += 0.2126 * linear((p shr 16) and 0xFF) +
                    0.7152 * linear((p shr 8) and 0xFF) +
                    0.0722 * linear(p and 0xFF)
                count++
            }
        }
        return if (count == 0) 0.0 else sum / count
    }

    private fun linear(channel: Int): Double {
        val c = channel / 255.0
        return if (c <= 0.03928) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
    }
}

/** 采样头图（48px 小图，走 Coil 缓存与 CoverUrl 请求口径）判亮暗。 */
@Composable
internal fun rememberDetailHeaderOnLight(url: String): Boolean {
    val context = LocalContext.current.applicationContext
    var onLight by remember(url) { mutableStateOf(false) }
    LaunchedEffect(url) {
        onLight = if (url.isBlank()) false else runCatching {
            val result = coil.Coil.imageLoader(context).execute(
                dev.yingzhou.app.ui.imaging.CoverUrl.request(context, url, targetPx = 48)
                    .newBuilder().allowHardware(false).build())
            val bitmap = (result.drawable as? android.graphics.drawable.BitmapDrawable)
                ?.bitmap ?: return@runCatching false
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            DetailHeaderLuminance.isLight(
                DetailHeaderLuminance.averageTop(pixels, bitmap.width, bitmap.height))
        }.getOrDefault(false)
    }
    return onLight
}

// 夜航头图（TitleDetailHeader）已随沉浸唯一骨架删除：详情与播放
// 下半区共用 ImmersiveDetailHeader/横幅骨架，不再维护第二套头图。
// 评分舱（RatingBlock 等）仍供详情弹层使用，保留在下方。

/**
 * 优化05：评分卡占满行宽——单卡通宽、双卡并排等宽，
 * 不再只占左半右半空置；三卡以上才横滑。
 */
@Composable
private fun RatingBadgesRow(badges: List<RatingInfo>) {
    if (badges.size <= 2) {
        Row(
            Modifier.fillMaxWidth()
                .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            badges.forEach { rating ->
                RatingBlock(rating, Modifier.weight(1f))
            }
        }
    } else {
        LazyRow(
            contentPadding = PaddingValues(horizontal = dev.yingzhou.app.ui.YzSpace.page),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(badges, key = { it.source.lowercase(Locale.ROOT) }) { rating ->
                RatingBlock(rating)
            }
        }
    }
}

/** 35：详情弹层内的评分大舱行（与头图下方同一套 RatingBlock）。 */
@Composable
internal fun DetailRatingBadgesRow(detail: EnrichedTitleDetail) {
    val badges = detailRatingBadges(detail.ratings)
    if (badges.isEmpty()) return
    BlindVeil(BlindSection.RATING,
        identity = detail.tmdbId.toString() + "|" + detail.doubanId + "|" +
            badges.joinToString(",") { it.source }) {
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        RatingBadgesRow(badges)
        if (detail.matchedSources.isNotEmpty()) Text(
            "资料来源：${detail.matchedSources.joinToString(" / ")}",
            Modifier.padding(
                start = dev.yingzhou.app.ui.YzSpace.page,
                end = dev.yingzhou.app.ui.YzSpace.page, top = 8.dp),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    }
}

/** 评分来源品牌色：豆瓣绿、TMDB 蓝，其余金色；两边分数一眼分开不混。 */
internal fun ratingAccent(source: String): Color = when {
    source.contains("豆瓣") -> Color(0xFF00B51D)
    source.contains("TMDB", true) -> Color(0xFF01B4E4)
    else -> Color(0xFFF5A623)
}

@Composable
private fun RatingBlock(rating: RatingInfo, modifier: Modifier = Modifier) {
    // 夜航评分舱：船头形卡 + 等宽大分数压阵，来源/星级/人数分三层，
    // 豆瓣与 TMDB 各占一舱、来源色只作舱口斜线，不再是平常徽章。
    val accent = ratingAccent(rating.source)
    Box(
        // 不设最小宽：双卡并排时 weight 等分（窄屏单卡约 159dp），
        // 最小宽 172 会顶破行宽；横滑时内容固有宽约 174dp 不塌。
        modifier
            .shadow(dev.yingzhou.app.ui.YzElevation.raised, detailBowCard, clip = false)
            .clip(detailBowCard)
            .background(Brush.linearGradient(listOf(
                MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .78f),
                MaterialTheme.colorScheme.surfaceContainer.copy(alpha = .62f))))
            .border(1.dp, Brush.linearGradient(listOf(accent.copy(alpha = .85f), accent.copy(alpha = .18f))), detailBowCard)
            .padding(horizontal = dev.yingzhou.app.ui.YzSpace.cardPadding, vertical = 10.dp),
    ) {
        DetailWaterlines(accent,
            Modifier.align(Alignment.TopEnd).size(width = 62.dp, height = 34.dp))
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            // 优化09：来源名禁省略（TMDB 不许截成「TMDB...」），字距收紧保整名。
            Text(rating.source.uppercase(Locale.ROOT),
                fontFamily = FontFamily.Monospace, fontSize = 10.sp,
                letterSpacing = 1.2.sp, fontWeight = FontWeight.Bold, color = accent,
                maxLines = 1, softWrap = false)
            Row(verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    String.format(Locale.ROOT, "%.1f", rating.score),
                    fontFamily = FontFamily.Monospace, fontSize = DetailStyleRules.RATING_SCORE_SP.sp,
                    lineHeight = 30.sp, fontWeight = FontWeight.Bold, color = accent,
                )
                Column(Modifier.padding(bottom = 5.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    StarRow(rating.score / 2.0)
                    Text(
                        if (rating.count > 0) "${formatCount(rating.count)}人评"
                        else "暂无人数",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** 5 星制星级（分数/2），半星以四舍五入到整星呈现，避免自绘图标。 */
@Composable
internal fun StarRow(stars: Double, modifier: Modifier = Modifier) {
    val filled = kotlin.math.round(stars).toInt().coerceIn(0, 5)
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(1.dp)) {
        repeat(5) { index ->
            Icon(
                appGlyph(if (index < filled) "favorite-filled" else "favorite"),
                contentDescription = null, modifier = Modifier.size(14.dp),
                tint = if (index < filled) Color(0xFFF5A623)
                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .35f),
            )
        }
    }
}

private fun formatCount(count: Int): String = when {
    count >= 10_000 -> String.format(Locale.ROOT, "%.1f万", count / 10_000.0)
    else -> count.toString()
}

@Composable
internal fun DetailSectionTitle(
    title: String, glyph: String? = null, compact: Boolean = false,
    actionLabel: String? = null, onAction: (() -> Unit)? = null,
    // 优化55：详情主页传限宽边距，弹层/播放页内不传保持页面边距。
    sidePadding: Dp? = null,
) {
    // 夜航分区头：大字标题 + 一道向右渐隐的干净横线。
    // 真机截图：旧三道交叉斜水痕在浅色底上像划痕、尾部装饰小图标
    // 点不动还抢眼，全部撤掉；只有带动作时才留真按钮（48dp 触控）。
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(
            start = sidePadding ?: dev.yingzhou.app.ui.YzSpace.page,
            end = sidePadding ?: dev.yingzhou.app.ui.YzSpace.page,
            // 紧凑分区距（电影氛围）：选集→演职→剧照→推荐贴紧成墙，
            // 不再 20+12dp 大留白把详情拉散。
            top = if (compact) 12.dp else
                dev.yingzhou.app.ui.CinemaFeelRules.DETAIL_SECTION_TOP_DP.dp,
            bottom = if (compact) 6.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            title,
            fontSize = if (compact) 17.sp else 19.sp, lineHeight = 24.sp,
            letterSpacing = (-.2).sp, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Box(
            Modifier.weight(1f).height(1.dp).background(
                Brush.horizontalGradient(listOf(
                    c.primary.copy(alpha = .30f),
                    c.primary.copy(alpha = .04f),
                )))
        )
        if (glyph != null && onAction != null) {
            IconButton(onClick = onAction, modifier = Modifier.size(48.dp)) {
                Icon(appGlyph(glyph), contentDescription = actionLabel,
                    modifier = Modifier.size(20.dp), tint = c.primary)
            }
        }
    }
}

/**
 * 图片候选回退：按 imageCandidates 顺序逐个尝试，失败自动切下一候选，
 * 全失败不渲染（调用方占位底/首字兜底）。解决豆瓣图 418/403、TMDB 大图
 * 死链、站点海报失效时整块灰图——任一源活着就显示。
 */
@Composable
internal fun DetailFallbackImage(
    urls: List<String>, contentDescription: String?, modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
) {
    val candidates = remember(urls) { TitleDetailRules.imageCandidates(*urls.toTypedArray()) }
    var index by remember(candidates) { mutableIntStateOf(0) }
    val current = candidates.getOrNull(index) ?: return
    val model = coil.request.ImageRequest.Builder(
        androidx.compose.ui.platform.LocalContext.current)
        .data(current).crossfade(360).build() // 36：图片渐入更顺滑
    if (contentScale == ContentScale.Fit) {
        // Fit 前景完整显示不裁主体/片名；空边同图放大模糊压暗填满，
        // 不摆灰边（与集卡 CardArtworkImage 同口径）。头像等 Crop
        // 调用方走下方单层，不受影响。
        Box(modifier) {
            AsyncImage(
                model = model, contentDescription = null,
                modifier = Modifier.fillMaxSize().blur(18.dp),
                contentScale = ContentScale.Crop, alpha = .5f,
            )
            AsyncImage(
                model = model, contentDescription = contentDescription,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
                onError = { if (index < candidates.lastIndex) index++ },
            )
        }
    } else AsyncImage(
        model = model,
        contentDescription = contentDescription,
        modifier = modifier, contentScale = contentScale,
        onError = { if (index < candidates.lastIndex) index++ },
    )
}

/**
 * 空分区占位（TMDB 页专用）：分区标题 + 一句引导，结构常驻不消失。
 * 普通详情/播放页默认不显示空分区，避免页面被空壳占满。
 */
@Composable
internal fun DetailEmptySection(
    title: String, hint: String, glyph: String? = null, sidePadding: Dp? = null,
) {
    DetailSectionTitle(title, glyph, sidePadding = sidePadding)
    Row(
        Modifier.fillMaxWidth().padding(
            horizontal = sidePadding ?: dev.yingzhou.app.ui.YzSpace.page)
            .clip(detailBowCard)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .5f))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(appGlyph(glyph ?: "info"), contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(hint, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 站点简介常带 HTML 标签/实体，展示前清洗为纯文本（外部简介本就是纯文本）。 */
internal fun plainOverview(raw: String): String = raw
    // 站点简介偶有整页 HTML，清洗正则在主线程 remember 里跑，先封顶防卡帧。
    .take(20_000)
    // 站点简介常带字面量 \n/\r\n/\t（截图哈利波特简介），解码为真换行段落。
    .replace("\\r\\n", "\n").replace("\\n", "\n")
    .replace("\\r", "\n").replace("\\t", " ")
    .replace(Regex("(?i)<br\\s*/?>"), "\n")
    .replace(Regex("(?i)</p\\s*>"), "\n")
    .replace(Regex("<[^>]+>"), "")
    .replace("&nbsp;", " ").replace("&amp;", "&")
    .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
    .replace("&#39;", "'").replace("&apos;", "'").replace("&hellip;", "…")
    .lines().map { it.trim() }.filter { it.isNotBlank() }.joinToString("\n")

@Composable
internal fun DetailOverviewSection(
    rawOverview: String, showEmpty: Boolean = false, emptyHint: String = "",
) {
    val overview = remember(rawOverview) { plainOverview(rawOverview) }
    if (overview.isBlank()) {
        if (showEmpty) DetailEmptySection("简介", emptyHint.ifBlank { "暂无简介。" }, "book")
        return
    }
    var expanded by remember(overview) { mutableStateOf(false) }
    // 折叠态简介左右滚动看完整（哥哥定版）；长简介给展开入口
    // 全文多行静态读，短简介不摆无用展开键。
    val overflowed = overview.trim().length > 60
    DetailSectionTitle("简介", "book")
    BlindVeil(BlindSection.OVERVIEW, identity = overview) {
    Column(Modifier.fillMaxWidth().padding(horizontal = dev.yingzhou.app.ui.YzSpace.page)
        .shadow(8.dp, detailBowCard, clip = false).clip(detailBowCard)
        .background(Brush.linearGradient(listOf(
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .66f),
            MaterialTheme.colorScheme.surfaceContainer.copy(alpha = .40f))))
        .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = .28f), detailBowCard)
        .padding(horizontal = 15.dp, vertical = 13.dp)) {
        if (expanded) Text(
            overview.trim(), style = MaterialTheme.typography.bodyMedium.copy(lineHeight = MaterialTheme.typography.bodyMedium.lineHeight * 1.25f),
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = .82f),
        ) else YzMarqueeText(
            overview.trim(), style = MaterialTheme.typography.bodyMedium.copy(lineHeight = MaterialTheme.typography.bodyMedium.lineHeight * 1.25f),
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = .82f),
            modifier = Modifier.fillMaxWidth(),
        )
        if (expanded || overflowed) TextButton(
            onClick = { expanded = !expanded },
            modifier = Modifier.heightIn(min = 48.dp),
            contentPadding = PaddingValues(horizontal = 4.dp),
        ) {
            Text(if (expanded) "收起" else "展开全部")
            Spacer(Modifier.width(4.dp))
            Icon(
                appGlyph("expand"), contentDescription = null,
                Modifier.size(16.dp).rotate(if (expanded) 180f else 0f),
            )
        }
    }
    }
}

@Composable
internal fun DetailCastSection(
    cast: List<CastMember>, title: String = "演员表",
    showEmpty: Boolean = false, emptyHint: String = "",
    onPerson: ((CastMember) -> Unit)? = null,
    sidePadding: Dp? = null,
) {
    // 清洗合并后再判空：全是占位名时显示空态而不是一排「未知」。
    val people = remember(cast) { cleanDetailCast(cast) }
    if (people.isEmpty()) {
        if (showEmpty) DetailEmptySection(title, emptyHint.ifBlank { "暂无$title。" }, "user")
        return
    }
    DetailSectionTitle(title, "user", sidePadding = sidePadding)
    LazyRow(
        contentPadding = PaddingValues(horizontal = sidePadding ?: dev.yingzhou.app.ui.YzSpace.page),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        itemsIndexed(people, key = { index, it -> "$index|${it.personId}|${it.name}|${it.role}" }) { personIndex, person ->
            Column(
                Modifier.width(96.dp)
                    // 全员可点（含无 personId 的豆瓣/站点演员）：进人物页，
                    // 有 TMDB id 显示介绍+相关作品，无 id 诚实说明并给站源搜作品入口。
                    .then(if (onPerson != null) Modifier.clickable(
                        role = androidx.compose.ui.semantics.Role.Button,
                        onClickLabel = "查看${person.name}的介绍与作品",
                    ) { onPerson(person) } else Modifier)
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Box(
                    Modifier.size(84.dp)
                        .shadow(9.dp, androidx.compose.foundation.shape.CircleShape, clip = false).clip(androidx.compose.foundation.shape.CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .border(1.dp, Brush.linearGradient(listOf(Color.White.copy(alpha = .4f), MaterialTheme.colorScheme.primary.copy(alpha = .5f))),
                            androidx.compose.foundation.shape.CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        person.name.take(1), style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    DetailFallbackImage(listOf(person.photo), person.name, Modifier.fillMaxSize())
                }
                YzMarqueeText(
                    person.name, style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (person.role.isNotBlank()) YzMarqueeText(
                    if (person.role.startsWith("饰演") || person.role.contains("导演") ||
                        person.role.contains("编剧")) person.role else "饰演 ${person.role}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
internal fun DetailStillsSection(
    stills: List<StillImage>, showEmpty: Boolean = false, emptyHint: String = "",
    title: String = "剧照", sidePadding: Dp? = null,
) {
    if (stills.isEmpty()) {
        if (showEmpty) DetailEmptySection(title, emptyHint.ifBlank { "暂无剧照。" }, "image")
        return
    }
    var viewing by remember(stills) { mutableIntStateOf(-1) }
    DetailSectionTitle(title, "image", sidePadding = sidePadding)
    LazyRow(
        contentPadding = PaddingValues(
            horizontal = sidePadding ?: dev.yingzhou.app.ui.YzSpace.page),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        itemsIndexed(stills, key = { index, still -> index.toString() + "|" + still.thumb }) { index, still ->
            Box(
                Modifier.width(248.dp).aspectRatio(16f / 9f)
                    .shadow(11.dp, detailBowPoster, clip = false)
                    .clip(detailBowPoster)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable { viewing = index },
                contentAlignment = Alignment.Center,
            ) {
                Icon(appGlyph("image"), contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .5f))
                // 剧照完整显示：Fit 不裁，只加载一半是 Crop 裁掉的。
                DetailFallbackImage(
                    TitleDetailRules.imageCandidates(still.full, still.thumb),
                    still.caption.ifBlank { "剧照" }, Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit,
                )
            }
        }
    }
    if (viewing in stills.indices) StillViewerDialog(stills, viewing, { viewing = it }) { viewing = -1 }
}

@Composable
private fun StillViewerDialog(
    stills: List<StillImage>, index: Int, onIndex: (Int) -> Unit, onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            val still = stills[index]
            DetailFallbackImage(
                TitleDetailRules.imageCandidates(still.full, still.thumb),
                still.caption.ifBlank { "剧照大图" },
                Modifier.fillMaxSize(), contentScale = ContentScale.Fit,
            )
            Row(
                Modifier.align(Alignment.TopCenter).fillMaxWidth()
                    .background(Color.Black.copy(alpha = .45f)).padding(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(appGlyph("close"), "关闭剧照", tint = Color.White)
                }
                YzMarqueeText(
                    still.caption.ifBlank { "剧照" },
                    style = MaterialTheme.typography.titleSmall,
                    color = Color.White,
                    modifier = Modifier.weight(1f),
                )
                Text("${index + 1} / ${stills.size}", color = Color.White.copy(alpha = .8f),
                    style = MaterialTheme.typography.labelMedium)
            }
            if (index > 0) IconButton(
                onClick = { onIndex(index - 1) },
                modifier = Modifier.align(Alignment.CenterStart).padding(8.dp),
            ) { Icon(appGlyph("left"), "上一张", tint = Color.White) }
            if (index < stills.lastIndex) IconButton(
                onClick = { onIndex(index + 1) },
                modifier = Modifier.align(Alignment.CenterEnd).padding(8.dp),
            ) { Icon(appGlyph("next"), "下一张", tint = Color.White) }
        }
    }
}

@Composable
internal fun DetailTrailersSection(
    trailers: List<TrailerInfo>, showEmpty: Boolean = false, emptyHint: String = "",
    title: String = "预告片", sidePadding: Dp? = null,
) {
    if (trailers.isEmpty()) {
        if (showEmpty) DetailEmptySection(title, emptyHint.ifBlank { "暂无预告片。" }, "play-circle")
        return
    }
    // 预告内联开关真生效（此前只落盘）：开=App 内播（豆瓣 mp4 内置
    // ExoPlayer、YouTube 内嵌页）；关=交给外部应用打开。
    val trailerContext = androidx.compose.ui.platform.LocalContext.current
    val inlineTrailer = remember(trailerContext) {
        dev.yingzhou.app.recommendation.DiscoverPreferences(
            trailerContext.applicationContext).read().inlinePlayer
    }
    var playing by remember(trailers) { mutableStateOf<TrailerInfo?>(null) }
    DetailSectionTitle(title, "play-circle", sidePadding = sidePadding)
    LazyRow(
        contentPadding = PaddingValues(
            horizontal = sidePadding ?: dev.yingzhou.app.ui.YzSpace.page),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        itemsIndexed(trailers, key = { index, it -> "$index:${it.url}" }) { _, trailer ->
            Column(
                Modifier.width(248.dp).clickable {
                    if (inlineTrailer) playing = trailer else runCatching {
                        trailerContext.startActivity(android.content.Intent(
                            android.content.Intent.ACTION_VIEW,
                            android.net.Uri.parse(trailer.url)))
                    }.onFailure { playing = trailer }
                },
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                        .clip(detailBowPoster)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    DetailFallbackImage(listOf(trailer.cover), trailer.title, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    Box(
                        Modifier.fillMaxSize().background(Color.Black.copy(alpha = .18f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            appGlyph("play-circle"), "播放预告片", Modifier.size(34.dp),
                            tint = Color.White,
                        )
                    }
                    if (trailer.runtime.isNotBlank()) Text(
                        trailer.runtime,
                        Modifier.align(Alignment.BottomEnd).padding(8.dp)
                            .background(Color.Black.copy(alpha = .55f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp, vertical = 2.dp),
                        color = Color.White, style = MaterialTheme.typography.labelSmall,
                    )
                }
                YzMarqueeText(
                    trailer.title, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (trailer.source.isNotBlank()) Text(
                    "来源：${trailer.source}", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    playing?.let { trailer -> TrailerPlayerDialog(trailer) { playing = null } }
}

/** YouTube 观看页提取视频 id（TMDB 预告）；非 YouTube 返回 null。 */
internal fun youtubeVideoId(url: String): String? {
    val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return null
    val host = uri.host.orEmpty().lowercase()
    val segments = uri.path.orEmpty().split('/').filter { it.isNotBlank() }
    return when {
        host == "youtu.be" -> segments.firstOrNull()
        host == "youtube.com" || host.endsWith(".youtube.com") ->
            uri.query.orEmpty().split('&').firstNotNullOfOrNull { pair ->
                pair.split('=', limit = 2).takeIf { it.size == 2 && it[0] == "v" }?.get(1)
            } ?: segments.getOrNull(1)?.takeIf { segments.firstOrNull() == "embed" }
        else -> null
    }?.takeIf { it.isNotBlank() }
}

/**
 * 预告片 App 内播放弹窗：豆瓣 mp4/m3u8 直链用内置 ExoPlayer（带豆瓣防盗链头，
 * 无 Referer 时 vt*.doubanio.com 回 418），YouTube 用内嵌播放页。关闭即释放播放器。
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun TrailerPlayerDialog(trailer: TrailerInfo, onDismiss: () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Column(
            Modifier.fillMaxSize().background(Color.Black),
            verticalArrangement = Arrangement.Center,
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(appGlyph("close"), "关闭预告片", tint = Color.White)
                }
                YzMarqueeText(
                    trailer.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = Color.White,
                    modifier = Modifier.weight(1f),
                )
            }
            val youtubeId = remember(trailer.url) { youtubeVideoId(trailer.url) }
            if (youtubeId != null) {
                var webError by remember(trailer.url) { mutableStateOf<String?>(null) }
                var webRetry by remember(trailer.url) { mutableIntStateOf(0) }
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f), contentAlignment = Alignment.Center) {
                    androidx.compose.runtime.key(webRetry) {
                        androidx.compose.ui.viewinterop.AndroidView(
                            factory = { ctx ->
                                android.webkit.WebView(ctx).apply {
                                    settings.javaScriptEnabled = true
                                    settings.domStorageEnabled = true
                                    settings.mediaPlaybackRequiresUserGesture = false
                                    webViewClient = object : android.webkit.WebViewClient() {
                                        override fun onReceivedError(
                                            view: android.webkit.WebView?,
                                            request: android.webkit.WebResourceRequest?,
                                            error: android.webkit.WebResourceError?,
                                        ) {
                                            if (request?.isForMainFrame == true)
                                                webError = "预告片加载失败，请检查网络后重试"
                                        }
                                        override fun onRenderProcessGone(
                                            view: android.webkit.WebView?,
                                            detail: android.webkit.RenderProcessGoneDetail?,
                                        ): Boolean {
                                            // 不处理系统会杀整个进程；显示重试，重试会重建 WebView。
                                            webError = "预告片渲染进程已退出，请重试"
                                            view?.let { runCatching { it.destroy() } }
                                            return true
                                        }
                                    }
                                    // 错误153根因：裸 embed 无 Referer/origin。
                                    // 用 youtube.com 作 baseUrl 的 iframe + origin 参数内联。
                                    val html = "<html><head><meta name=viewport content='width=device-width,initial-scale=1'>" +
                                        "<style>html,body{margin:0;background:#000;height:100%}iframe{border:0;width:100%;height:100%}</style></head>" +
                                        "<body><iframe src='https://www.youtube.com/embed/$youtubeId?autoplay=1&playsinline=1&rel=0&origin=https://www.youtube.com' " +
                                        "referrerpolicy='strict-origin-when-cross-origin' allow='autoplay; encrypted-media; picture-in-picture' allowfullscreen></iframe></body></html>"
                                    loadDataWithBaseURL("https://www.youtube.com", html, "text/html", "utf-8", null)
                                }
                            },
                            onRelease = { it.stopLoading(); it.destroy() },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    webError?.let { message ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(message, color = Color.White, style = MaterialTheme.typography.bodyMedium)
                            TextButton(onClick = { webError = null; webRetry++ }) {
                                Text("重试", color = Color.White)
                            }
                        }
                    }
                }
            } else {
                TrailerExoPlayer(trailer)
            }
            if (youtubeId != null) {
                val ctx = androidx.compose.ui.platform.LocalContext.current
                TextButton(onClick = {
                    runCatching { ctx.startActivity(android.content.Intent(
                        android.content.Intent.ACTION_VIEW, android.net.Uri.parse(trailer.url))) }
                }, modifier = Modifier.padding(horizontal = 8.dp)) {
                    Text("内联播不了？在 YouTube 打开", color = Color.White)
                }
            }
            if (trailer.source.isNotBlank()) Text(
                "来源：${trailer.source}",
                Modifier.padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 10.dp),
                color = Color.White.copy(alpha = .7f),
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun TrailerExoPlayer(trailer: TrailerInfo) {
    val context = LocalContext.current
    var error by remember(trailer.url) { mutableStateOf<String?>(null) }
    var buffering by remember(trailer.url) { mutableStateOf(true) }
    var retry by remember(trailer.url) { mutableIntStateOf(0) }
    val player = remember(trailer.url, retry) {
        val headers = dev.yingzhou.app.recommendation.DoubanMedia.headersFor(trailer.url)
        val dataSource = androidx.media3.datasource.DefaultDataSource.Factory(
            context,
            androidx.media3.datasource.okhttp.OkHttpDataSource.Factory(
                dev.yingzhou.app.net.SharedHttp.builder()
                    .connectTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
                    .readTimeout(20, java.util.concurrent.TimeUnit.SECONDS).build())
                .setUserAgent(headers["User-Agent"] ?: "Yingzhou/0.15 (Android)")
                .setDefaultRequestProperties(headers),
        )
        androidx.media3.exoplayer.ExoPlayer.Builder(context)
            .setMediaSourceFactory(
                androidx.media3.exoplayer.source.DefaultMediaSourceFactory(dataSource)
            )
            .build().apply {
                setMediaItem(androidx.media3.common.MediaItem.fromUri(trailer.url))
                addListener(object : androidx.media3.common.Player.Listener {
                    override fun onPlayerError(e: androidx.media3.common.PlaybackException) {
                        error = "预告片播放失败：${e.errorCodeName}"
                        buffering = false
                    }
                    override fun onPlaybackStateChanged(state: Int) {
                        buffering = state == androidx.media3.common.Player.STATE_BUFFERING
                    }
                })
                prepare()
                playWhenReady = true
            }
    }
    androidx.compose.runtime.DisposableEffect(player) {
        onDispose { player.release() }
    }
    Box(
        Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.ui.viewinterop.AndroidView(
            factory = { ctx ->
                androidx.media3.ui.PlayerView(ctx).apply {
                    this.player = player
                    useController = true
                }
            },
            // 重试会新建 ExoPlayer：必须重绑，否则 PlayerView 还挂着已释放的旧播放器。
            update = { view -> if (view.player !== player) view.player = player },
            modifier = Modifier.fillMaxSize(),
        )
        if (buffering && error == null)
            androidx.compose.material3.CircularProgressIndicator(color = Color.White)
        error?.let { message ->
            Column(
                Modifier.padding(dev.yingzhou.app.ui.YzSpace.page).background(Color.Black.copy(alpha = .65f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(message, color = Color.White, style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { error = null; buffering = true; retry++ }) {
                    Text("重试", color = Color.White)
                }
            }
        }
    }
}

@Composable
internal fun DetailCommentsSection(
    detail: EnrichedTitleDetail, showEmpty: Boolean = false, emptyHint: String = "",
    // 施工59：详情正文标题「豆瓣评论」，播放页/弹层不传保持「短评」。
    heading: String = "",
    // 详情主页传限宽边距与演职/剧照同宽，弹层/播放页不传保持页边距。
    sidePadding: Dp? = null,
) {
    val pagePadding = sidePadding ?: dev.yingzhou.app.ui.YzSpace.page
    val comments = detail.comments
    if (comments.isEmpty() && detail.reviews.isEmpty()) {
        // 评论空态：点开不能白屏，说明来源与下一步（调用方可按四态给文案）。
        if (showEmpty) DetailEmptySection(
            heading.ifBlank { "豆瓣评论" },
            emptyHint.ifBlank {
                DoubanCommentRules.emptyHint(detail.doubanId, detail.enriching)
            },
            "danmaku", sidePadding = sidePadding)
        return
    }
    val context = LocalContext.current
    val today = remember {
        java.text.SimpleDateFormat("yyyy-MM-dd", Locale.ROOT)
            .format(java.util.Date())
    }
    if (comments.isNotEmpty()) {
        val baseLabel = heading.ifBlank { "短评" }
        val totalLabel = if (detail.commentTotal > comments.size)
            "$baseLabel · 共 ${formatCount(detail.commentTotal)} 条"
            else "$baseLabel · ${comments.size} 条"
        DetailSectionTitle(totalLabel, "danmaku", sidePadding = sidePadding)
        // 评分汇总液态玻璃卡：大分 + 星 + 评分人数 + 星级分布。
        // 分布接口真值优先；没有退已抓短评样本并明说「样本」不冒充全量。
        val rating = detail.doubanRating
            ?: detail.ratings.firstOrNull { it.source == "豆瓣" }
        val (percents, isRealDist) = remember(rating, comments) {
            DoubanCommentRules.distributionPercents(rating, comments)
        }
        if (rating != null || percents.isNotEmpty()) {
          // 盲开时汇总大分/分布同样蒙罩，不从评论区漏分。
          BlindVeil(BlindSection.RATING,
              identity = detail.doubanId + "|douban-summary") {
            Row(
                Modifier.fillMaxWidth()
                    .padding(horizontal = pagePadding, vertical = 4.dp)
                    .yzLiquidGlass(MaterialTheme.colorScheme, detailBowCard)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (rating != null) Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        String.format(Locale.ROOT, "%.1f", rating.score),
                        fontSize = 34.sp, lineHeight = 36.sp,
                        fontWeight = FontWeight.Bold, color = Color(0xFF00B51D),
                        maxLines = 1, softWrap = false,
                    )
                    StarRow(rating.score / 2.0)
                    Text(
                        if (rating.count > 0) "豆瓣 · ${formatCount(rating.count)}人评分"
                        else "豆瓣评分",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, softWrap = false,
                    )
                }
                if (percents.isNotEmpty()) Column(
                    Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    val maxPct = percents.max().coerceAtLeast(1.0)
                    percents.forEachIndexed { i, pct ->
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("${5 - i} 星", style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, softWrap = false,
                                modifier = Modifier.widthIn(min = 30.dp))
                            Box(
                                Modifier.weight(1f).height(7.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                            ) {
                                if (pct > 0) Box(
                                    Modifier.fillMaxWidth((pct / maxPct).toFloat())
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(
                                            Brush.horizontalGradient(
                                                listOf(Color(0xFF00B51D), Color(0xFF35D04F))))
                                )
                            }
                            Text("${pct.toInt()}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = androidx.compose.ui.text.style.TextAlign.End,
                                maxLines = 1, softWrap = false,
                                modifier = Modifier.widthIn(min = 34.dp))
                        }
                    }
                    Text(
                        if (isRealDist) "星级分布 · 豆瓣" else "星级分布 · 已抓短评样本",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, softWrap = false,
                    )
                }
            }
          }
        }
        // 热门/最新/高赞排序：液态玻璃胶囊，选中玻璃金。
        var sortMode by androidx.compose.runtime.saveable.rememberSaveable(detail.doubanId) {
            mutableIntStateOf(0) }
        val sortedComments = remember(comments, sortMode) {
            DoubanCommentRules.sortComments(comments, sortMode)
        }
        Row(
            Modifier.fillMaxWidth()
                .padding(horizontal = pagePadding, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf("热门", "最新", "高赞").forEachIndexed { i, label ->
                Box(
                    Modifier.heightIn(min = 44.dp)
                        .yzLiquidGlass(MaterialTheme.colorScheme,
                            RoundedCornerShape(999.dp), selected = sortMode == i)
                        .clickable(role = Role.Button,
                            onClickLabel = "按${label}排序短评") { sortMode = i }
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label, style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (sortMode == i) FontWeight.SemiBold
                        else FontWeight.Normal,
                        color = if (sortMode == i)
                            MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, softWrap = false)
                }
            }
        }
        // 分段展开：先 8 条，每次 +10，避免 40 条一次铺满详情页。
        var shown by androidx.compose.runtime.saveable.rememberSaveable(detail.doubanId) {
            mutableIntStateOf(8)
        }
        Column(
            Modifier.fillMaxWidth().padding(horizontal = pagePadding),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            sortedComments.take(shown).forEach { comment ->
                // key 跟评论走：换排序后展开/有用标记不串到另一条。
                androidx.compose.runtime.key(
                    comment.author, comment.time, comment.text) {
                    CommentRow(comment, today)
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "短评来自豆瓣公开数据",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (shown < comments.size) TextButton(onClick = { shown += 10 }) {
                    Text("展开更多（还剩 ${comments.size - shown} 条）")
                } else if (comments.size > 8) TextButton(onClick = { shown = 8 }) {
                    Text("收起短评")
                }
            }
        }
    }
    if (detail.reviews.isNotEmpty()) {
        DetailSectionTitle("长评 · ${detail.reviews.size} 篇", "book", sidePadding = sidePadding)
        var reviewSort by androidx.compose.runtime.saveable.rememberSaveable(detail.doubanId) {
            mutableIntStateOf(0) }
        val sortedReviews = remember(detail.reviews, reviewSort) {
            DoubanCommentRules.sortReviews(detail.reviews, reviewSort)
        }
        Row(
            Modifier.fillMaxWidth()
                .padding(horizontal = pagePadding, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf("热门", "最新").forEachIndexed { i, label ->
                Box(
                    Modifier.heightIn(min = 44.dp)
                        .yzLiquidGlass(MaterialTheme.colorScheme,
                            RoundedCornerShape(999.dp), selected = reviewSort == i)
                        .clickable(role = Role.Button,
                            onClickLabel = "按${label}排序长评") { reviewSort = i }
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label, style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (reviewSort == i) FontWeight.SemiBold
                        else FontWeight.Normal,
                        color = if (reviewSort == i)
                            MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, softWrap = false)
                }
            }
        }
        var shownReviews by androidx.compose.runtime.saveable.rememberSaveable(detail.doubanId) {
            mutableIntStateOf(3)
        }
        Column(
            Modifier.fillMaxWidth().padding(horizontal = pagePadding),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            sortedReviews.take(shownReviews).forEach { review ->
                var expanded by remember(review.title, review.author) { mutableStateOf(false) }
                Column(
                    Modifier.fillMaxWidth()
                        .yzLiquidGlass(MaterialTheme.colorScheme, detailBowCard)
                        .clickable(role = Role.Button,
                            onClickLabel = if (expanded) "收起长评" else "展开长评") {
                            expanded = !expanded
                        }
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            Modifier.size(36.dp).clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(review.author.take(1),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            DetailFallbackImage(listOf(review.avatar), review.author,
                                Modifier.fillMaxSize())
                        }
                        Column(Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            YzMarqueeText(review.author,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.fillMaxWidth())
                            Row(verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (!rememberBlindRatingEnabled() && review.stars > 0) StarRow(review.stars.toDouble())
                                if (review.time.isNotBlank()) Text(
                                    DoubanCommentRules.relativeTime(review.time, today),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1, softWrap = false)
                            }
                        }
                        if (review.votes > 0) UsefulPill(review.votes)
                    }
                    // 长评标题折叠态单向跑马灯看完整，展开全文静态读。
                    if (expanded) Text(review.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold)
                    else YzMarqueeText(review.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.fillMaxWidth())
                    if (review.summary.isNotBlank()) Text(
                        review.summary,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = .85f),
                        maxLines = if (expanded) Int.MAX_VALUE else 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(if (expanded) "收起" else "展开长评",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary)
                        if (review.url.startsWith("https://")) Text(
                            "豆瓣原文 ›",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.minimumInteractiveComponentSize()
                                .clickable(role = Role.Button,
                                    onClickLabel = "在豆瓣打开长评原文") {
                                    runCatching {
                                        context.startActivity(
                                            android.content.Intent(
                                                android.content.Intent.ACTION_VIEW,
                                                android.net.Uri.parse(review.url)))
                                    }
                                },
                        )
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (shownReviews < detail.reviews.size) TextButton(
                    onClick = { shownReviews += 4 }) {
                    Text("更多长评（还剩 ${detail.reviews.size - shownReviews} 篇）")
                } else if (detail.reviews.size > 3) TextButton(
                    onClick = { shownReviews = 3 }) {
                    Text("收起长评")
                } else Spacer(Modifier.width(1.dp))
            }
        }
    }
}

/** 有用胶囊：本地标记切换（不冒充已同步豆瓣），计数随标记 +1/-1。 */
@Composable
private fun UsefulPill(votes: Int) {
    var marked by remember(votes) { mutableStateOf(false) }
    Row(
        Modifier.height(28.dp)
            .yzLiquidGlass(MaterialTheme.colorScheme, RoundedCornerShape(999.dp),
                selected = marked)
            .clickable(role = Role.Button,
                onClickLabel = if (marked) "取消有用标记" else "标记有用") {
                marked = !marked
            }
            .padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(appGlyph("heart"), contentDescription = null,
            modifier = Modifier.size(13.dp),
            tint = if (marked) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant)
        Text("${formatCount(votes + if (marked) 1 else 0)} 有用",
            style = MaterialTheme.typography.labelSmall,
            color = if (marked) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, softWrap = false)
    }
}

@Composable
private fun CommentRow(comment: CommentInfo, today: String) {
    var expanded by remember(comment.author, comment.text) { mutableStateOf(false) }
    val longText = comment.text.length > 90
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth()
            .yzLiquidGlass(MaterialTheme.colorScheme, detailBowCard)
            .padding(horizontal = 10.dp, vertical = 9.dp)) {
        Box(
            Modifier.size(40.dp).clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Text(comment.author.take(1), style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            DetailFallbackImage(listOf(comment.avatar), comment.author, Modifier.fillMaxSize())
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                YzMarqueeText(
                    comment.author, style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (!rememberBlindRatingEnabled() && comment.stars > 0) StarRow(comment.stars.toDouble())
                if (comment.time.isNotBlank()) Text(
                    DoubanCommentRules.relativeTime(comment.time, today),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, softWrap = false,
                )
            }
            Text(
                comment.text, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = .88f),
                maxLines = if (expanded || !longText) Int.MAX_VALUE else 4,
                overflow = TextOverflow.Ellipsis,
                modifier = if (longText) Modifier.clickable(role = Role.Button,
                    onClickLabel = if (expanded) "收起评论" else "展开评论") {
                    expanded = !expanded
                } else Modifier,
            )
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (comment.votes > 0) UsefulPill(comment.votes)
                if (longText) Text(
                    if (expanded) "收起" else "展开全文",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.minimumInteractiveComponentSize()
                        .clickable(role = Role.Button,
                            onClickLabel = if (expanded) "收起评论" else "展开评论") {
                            expanded = !expanded
                        },
                )
            }
        }
    }
}

/** TMDB 相关推荐（只展示资料，不冒充站点可播条目）；站点推荐仍走播放页「推荐」页签。 */
@Composable
internal fun DetailRelatedSection(
    detail: EnrichedTitleDetail, onSearchTitle: (String) -> Unit = {},
    showEmpty: Boolean = false, emptyHint: String = "",
    title: String = "相关推荐", sidePadding: Dp? = null,
) {
    if (detail.related.isEmpty()) {
        if (showEmpty) DetailEmptySection(title, emptyHint.ifBlank { "暂无相关推荐。" }, "film")
        return
    }
    val blindEnabled = rememberBlindRatingEnabled()
    DetailSectionTitle(title, "film", sidePadding = sidePadding)
    LazyRow(
        contentPadding = PaddingValues(
            horizontal = sidePadding ?: dev.yingzhou.app.ui.YzSpace.page),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        itemsIndexed(detail.related, key = { index, it -> "$index:${it.key}" }) { _, title ->
            Column(Modifier.width(100.dp).clickable { onSearchTitle(title.title) },
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    Modifier.fillMaxWidth().aspectRatio(2f / 3f)
                        .clip(detailBowPoster)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(title.title.take(2), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    // 海报死链回退横版图；Fit 完整显示不裁海报片名，
                    // 空边模糊氛围底（DetailFallbackImage 双层）。
                    DetailFallbackImage(
                        TitleDetailRules.imageCandidates(title.poster, title.backdrop),
                        title.title, Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit)
                }
                YzMarqueeText(
                    title.title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (title.year.isNotBlank()) Text(
                        detailYearLabel(title.year), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false))
                    if (title.rating.isNotBlank() && blindEnabled) {
                        // 盲开时相关推荐分也不露（此处不单独揭示，防顺手瞟见）。
                        Icon(appGlyph("eye-off"), contentDescription = "评分已盲开",
                            modifier = Modifier.size(13.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("盲开", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else if (title.rating.isNotBlank()) {
                        // 评分带来源（相关推荐来自 TMDB），不与豆瓣分混淆。
                        val provider = detailProviderLabel(title.provider)
                        if (provider.isNotBlank()) Text(
                            provider, style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false))
                        dev.yingzhou.app.ui.YzRating(title.rating)
                    }
                }
            }
        }
    }
}

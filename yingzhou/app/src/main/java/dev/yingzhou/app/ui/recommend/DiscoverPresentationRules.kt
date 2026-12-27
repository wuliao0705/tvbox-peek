package dev.yingzhou.app.ui.recommend

import dev.yingzhou.app.data.BadgeSettings
import dev.yingzhou.app.data.BadgeSettingsState
import dev.yingzhou.app.data.MediaBadges
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.recommendation.DiscoverKind
import dev.yingzhou.app.recommendation.DiscoverTitle
import dev.yingzhou.app.ui.player.SearchSource
import java.util.Locale

internal fun discoverQuery(raw: String): String = raw.trim().take(120)

/** 评分展示：只认 0<分≤10 的数字，统一一位小数；无分/0 分/脏数据一律空白（调用方据此隐藏）。 */
internal fun discoverDisplayRating(raw: String): String {
    val value = Regex("""\d+(?:\.\d+)?""").find(raw.trim())?.value?.toDoubleOrNull() ?: return ""
    if (!value.isFinite() || value <= 0.0 || value > 10.0) return ""
    return String.format(Locale.ROOT, "%.1f", value)
}

/** 推荐卡徽章全显：TMDB/豆瓣评分按 provider 真标，片名/extra 明写规格
 * 一并识别；DiscoverTitle 无产地/画质字段，不编造。开关/置顶真生效。 */
internal fun discoverBadges(
    title: DiscoverTitle,
    settings: BadgeSettings = BadgeSettingsState.current,
): List<String> {
    val all = mutableListOf<dev.yingzhou.app.data.MediaBadge>()
    MediaBadges.scoreBadge(title.provider, title.rating, settings)?.let { all += it }
    all += MediaBadges.detect(title.title, title.extra, settings = settings)
    // 多平台徽章与 forVod 同口径：extra 明写几个平台显几个。
    all += MediaBadges.platformBadges(title.title, title.extra, settings = settings)
    MediaBadges.episodeBadge(title.extra, settings)?.let { ep ->
        all.removeAll { it.kind == dev.yingzhou.app.data.BadgeKind.UPDATING }
        all += ep
    }
    return settings.normalized().arrange(all).map { it.label }
}

/** 年份展示：从日期/年份串里只取四位年份，取不到空白。 */
internal fun discoverDisplayYear(raw: String): String =
    Regex("""(?:19|20)\d{2}""").find(raw.trim())?.value.orEmpty()

/** 时长展示：仓里存的是纯分钟数（如 "120"、剧集 "45 / 50"），补单位；已带单位的原样。 */
internal fun discoverDisplayRuntime(raw: String): String {
    val text = raw.trim()
    if (text.isBlank()) return ""
    if (Regex("""^\d+(?:\s*/\s*\d+)*$""").matches(text)) return "$text 分钟"
    return text
}

/** Search every eligible imported source, not just the first twenty. Preserve its captured identity. */
internal fun discoverPlaybackSources(sources: List<SearchSource>): List<SearchSource> = sources.filter {
    it.searchable && it.snapshot.kind in setOf("CMS", "T4", "PYTHON", "JAR") &&
        !Regex("^(阅读|小说|漫画|图集|听书|音频|听歌|Asmr)·", RegexOption.IGNORE_CASE).containsMatchIn(it.name.trim())
}.distinctBy { it.id }

internal fun discoverTitleMatches(title: DiscoverTitle, vod: Vod): Boolean = discoverTitleScore(title, vod) >= 100

/** Ranking is advisory: a user always chooses the real source result before playback. */
internal fun discoverTitleScore(title: DiscoverTitle, vod: Vod): Int {
    fun canon(value: String) = value.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }
    val names = listOf(title.title, title.originalTitle).map(::canon).filter { it.isNotBlank() }
    val candidate = canon(vod.vodName)
    if (candidate.isBlank() || names.isEmpty()) return 0
    val textType = (vod.contentType + " " + vod.typeName).lowercase(Locale.ROOT)
    if (Regex("novel|text|pics|manga|小说|漫画|图集").containsMatchIn(textType)) return 0
    val year = Regex("(?:19|20)\\d{2}").find(title.year)?.value
    val otherYear = Regex("(?:19|20)\\d{2}").find(vod.vodYear)?.value
    if (year != null && otherYear != null && year != otherYear) return 0
    val movie = Regex("电影|movie|film", RegexOption.IGNORE_CASE).containsMatchIn(vod.typeName)
    val tv = Regex("电视剧|连续剧|国产剧|欧美剧|日韩剧|剧集|tv|series", RegexOption.IGNORE_CASE).containsMatchIn(vod.typeName)
    if (title.kind == DiscoverKind.MOVIE && tv || title.kind == DiscoverKind.TV && movie) return 0
    val exact = names.any { it == candidate }
    val partial = names.any { it.length >= 3 && candidate.length >= 3 && (candidate.contains(it) || it.contains(candidate)) }
    val score = if (exact) 100 else if (partial) 70 else 0
    return if (score > 0 && year != null && year == otherYear) score + 8 else score
}

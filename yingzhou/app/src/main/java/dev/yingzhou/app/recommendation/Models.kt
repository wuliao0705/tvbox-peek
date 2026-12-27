package dev.yingzhou.app.recommendation

/** Public catalogue metadata only. providerId is never a playable source vodId. */
enum class DiscoverKind { MOVIE, TV, ANIMATION, VARIETY, UNKNOWN }

data class DiscoverTitle(
    val key: String, val provider: String, val providerId: String, val title: String,
    val originalTitle: String = "", val year: String = "", val poster: String = "",
    val backdrop: String = "", val overview: String = "", val rating: String = "",
    val kind: DiscoverKind = DiscoverKind.UNKNOWN, val genres: List<String> = emptyList(),
    val sourceUrl: String = "", val tmdbId: Int = 0, val mediaType: String = "", val extra: String = "",
    val date: String = "", val calendarDay: Int = 0,
    val actors: List<String> = emptyList(), val directors: List<String> = emptyList(),
)

data class DiscoverShelf(
    val key: String, val title: String, val provider: String, val items: List<DiscoverTitle>,
    val error: String = "", val updatedAt: Long = 0,
    val kind: DiscoverKind = DiscoverKind.UNKNOWN, val calendarDay: Int = 0,
)
data class DiscoverPerson(val name: String, val role: String, val photo: String = "")
data class DiscoverSeason(val number: Int, val name: String,
    val episodes: Int, val airDate: String = "", val poster: String = "",
    val episodeDetails: List<DiscoverEpisode> = emptyList(),
)
data class DiscoverEpisode(val number: Int, val name: String, val airDate: String = "",
    val overview: String = "", val still: String = "", val rating: String = "")

data class DiscoverDetail(
    val title: DiscoverTitle, val cast: List<DiscoverPerson> = emptyList(),
    val crew: List<DiscoverPerson> = emptyList(), val seasons: List<DiscoverSeason> = emptyList(),
    val status: String = "", val runtime: String = "", val countries: String = "",
    val nextAir: String = "", val related: List<DiscoverTitle> = emptyList(),
    /** Metadata failures must not disable searching the imported playback sources. */
    val error: String = "",
)

data class DiscoverConfig(
    /** 影视推荐总开关（豆瓣/Bangumi 等公开榜单也受它控制）。 */
    val enabled: Boolean = true, val token: String = "",
    val apiBase: String = TmdbEndpoints.OFFICIAL_API,
    val imageBase: String = TmdbEndpoints.OFFICIAL_IMAGE, val region: String = "CN",
    /** 内联播放：预告片在详情页内播放；关则交给外部应用打开。 */
    val inlinePlayer: Boolean = true,
    /** 详情页内联播放正片：点播在详情顶部展开；关则进独立播放页。 */
    val detailInlinePlay: Boolean = true,
    /** TMDB 集成开关：关则完全不调 TMDB（榜单/搜索合并/详情补齐/季集都不发请求）。 */
    val tmdbEnabled: Boolean = true,
    /** 推荐货架样式（样式一海报卡 / 样式二横版大图卡）。 */
    val style: TmdbStyle = TmdbStyle.STYLE2,
    /** TMDB 详情形式（优化03：夜航版现版默认 / 沉浸版；与货架样式无关）。 */
    val detailStyle: DetailStyle = DetailStyle.NIGHT_VOYAGE,
    /**
     * 旧「站源匹配」开关的存档字段：推荐已不自动搜索（打开详情只载资料，
     * 点「找源播放」才按所选范围找源），此字段不再驱动任何行为、设置页也不再展示，
     * 仅保留读写兼容旧存档，避免配置迁移丢字段。
     */
    val sourceMatch: Boolean = true,
    /** 代理选择：官方 / Proxy 1（官方备用域名）/ Proxy 2（自填槽）/ 自定义。 */
    val proxy: TmdbProxy = TmdbProxy.OFFICIAL,
    val proxy2ApiBase: String = "", val proxy2ImageBase: String = "",
    val customApiBase: String = "", val customImageBase: String = "",
    /** 评分来源（豆瓣优先/TMDB优先/双评分/仅站点），默认双评分并列。 */
    val ratingSource: RatingSource = RatingSource.BOTH,
    /** 资料语言（标题/简介/演员名），TMDB 请求 language 参数。 */
    val language: TmdbLanguage = TmdbLanguage.ZH_CN,
    /** 详情页增强开关（海报/背景/剧照/预告/演员），关掉整段隐藏。 */
    val enhance: TmdbEnhanceToggles = TmdbEnhanceToggles(),
) {
    /** 真正会发 TMDB 请求的条件：总开关 + 集成开关 + 已填 Token。 */
    val tmdbActive: Boolean get() = enabled && tmdbEnabled && token.isNotBlank()

    /** 按代理选择生效的 API 地址；槽位未填时回落到已保存 apiBase/官方，永不为空。 */
    val effectiveApiBase: String get() = when (proxy) {
        TmdbProxy.OFFICIAL -> apiBase.ifBlank { TmdbEndpoints.OFFICIAL_API }
        TmdbProxy.PROXY1 -> TmdbEndpoints.PROXY1_API
        TmdbProxy.PROXY2 -> proxy2ApiBase.ifBlank { apiBase.ifBlank { TmdbEndpoints.OFFICIAL_API } }
        TmdbProxy.CUSTOM -> customApiBase.ifBlank { apiBase.ifBlank { TmdbEndpoints.OFFICIAL_API } }
    }

    /** 按代理选择生效的海报地址；Proxy 1 只换 API 域名，海报仍走官方图片域名。 */
    val effectiveImageBase: String get() = when (proxy) {
        TmdbProxy.OFFICIAL, TmdbProxy.PROXY1 -> imageBase.ifBlank { TmdbEndpoints.OFFICIAL_IMAGE }
        TmdbProxy.PROXY2 -> proxy2ImageBase.ifBlank { TmdbEndpoints.OFFICIAL_IMAGE }
        TmdbProxy.CUSTOM -> customImageBase.ifBlank { TmdbEndpoints.OFFICIAL_IMAGE }
    }
}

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
    val enabled: Boolean = true, val token: String = "",
    val apiBase: String = "https://api.themoviedb.org",
    val imageBase: String = "https://image.tmdb.org/t/p", val region: String = "CN",
    val inlinePlayer: Boolean = true,
)

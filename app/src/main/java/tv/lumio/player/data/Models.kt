package tv.lumio.player.data

/** Identifiants de connexion saisis par l'utilisateur. */
sealed interface Source {
    val label: String

    data class Xtream(val server: String, val username: String, val password: String) : Source {
        override val label get() = username
        val base: String get() = server.trimEnd('/')
    }

    data class M3u(val url: String, val epgUrl: String?) : Source {
        override val label get() = "Playlist M3U"
    }
}

data class Category(val id: String, val name: String)

data class Channel(
    val id: String,
    val name: String,
    val logo: String?,
    val categoryId: String,
    val url: String,
    val epgId: String?,
    val number: Int,
)

data class Movie(
    val id: String,
    val name: String,
    val poster: String?,
    val categoryId: String,
    val url: String,
    val rating: String?,
    val year: String?,
)

data class Series(
    val id: String,
    val name: String,
    val poster: String?,
    val categoryId: String,
    val plot: String?,
    val rating: String?,
    val year: String?,
)

data class Episode(
    val id: String,
    val title: String,
    val season: Int,
    val number: Int,
    val url: String,
    val plot: String?,
    val image: String?,
    val duration: String?,
)

data class SeriesDetail(
    val series: Series,
    val backdrop: String?,
    val plot: String?,
    val genre: String?,
    val cast: String?,
    val seasons: Map<Int, List<Episode>>,
)

data class MovieDetail(
    val movie: Movie,
    val backdrop: String?,
    val plot: String?,
    val genre: String?,
    val cast: String?,
    val director: String?,
    val duration: String?,
)

data class Programme(val title: String, val description: String?, val start: Long, val end: Long) {
    fun progress(now: Long = System.currentTimeMillis()): Float =
        if (end <= start) 0f else ((now - start).toFloat() / (end - start)).coerceIn(0f, 1f)
}

/** Élément lisible par le lecteur. */
data class Playable(
    val url: String,
    val title: String,
    val subtitle: String? = null,
    val logo: String? = null,
    val isLive: Boolean = false,
    val channelId: String? = null,
    /** Identifiant dans l'historique (voir [Prefs]). */
    val key: String? = null,
)

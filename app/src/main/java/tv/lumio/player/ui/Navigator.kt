package tv.lumio.player.ui

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import tv.lumio.player.data.Channel
import tv.lumio.player.data.Movie
import tv.lumio.player.data.Playable
import tv.lumio.player.data.Profile
import tv.lumio.player.data.Series

sealed interface Route {
    /** Identifie l'état conservé de l'écran (onglet, catégorie, position dans la liste). */
    val stateKey: String
        get() = when (this) {
            is MovieDetail -> "movie:${movie.id}"
            is SeriesDetail -> "series:${series.id}"
            else -> this::class.java.name
        }

    /** Animation de démarrage. */
    data object Intro : Route
    data object Profiles : Route
    data class Loading(val profile: Profile, val refresh: Boolean = false) : Route
    data object Login : Route
    data object Home : Route
    data class MovieDetail(val movie: Movie) : Route
    data class SeriesDetail(val series: Series) : Route
    /** [queue] permet le zapping (chaîne précédente / suivante) ou l'épisode suivant. */
    data class Player(val queue: List<Playable>, val index: Int) : Route
    /** Plusieurs chaînes à la fois ; la liste est conservée pendant un passage en plein écran. */
    class Multi(val channels: SnapshotStateList<Channel>) : Route
}

class Navigator(start: Route) {
    val stack = mutableStateListOf(start)
    val current get() = stack.last()
    /** Change à chaque nouvelle session (profil, actualisation) : l'accueil repart alors de zéro. */
    var session by mutableIntStateOf(0)
        private set

    fun push(route: Route) { stack.add(route) }
    fun replaceTop(route: Route) { stack[stack.lastIndex] = route }
    fun replaceAll(route: Route) { session++; stack.clear(); stack.add(route) }
    fun pop(): Boolean = if (stack.size > 1) { stack.removeAt(stack.lastIndex); true } else false
}

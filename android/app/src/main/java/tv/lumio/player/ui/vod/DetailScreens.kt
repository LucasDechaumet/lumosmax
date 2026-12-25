package tv.lumio.player.ui.vod

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.*
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import tv.lumio.player.LumioApp
import tv.lumio.player.data.*
import tv.lumio.player.ui.Navigator
import tv.lumio.player.ui.Route
import tv.lumio.player.ui.components.*
import tv.lumio.player.ui.theme.Lumio

/** Image large si la source en fournit une ; sinon l'affiche, posée à droite sur son halo. */
@Composable
private fun Artwork(backdrop: String?, poster: String?, content: @Composable BoxScope.() -> Unit) {
    AmbientBackground(poster ?: backdrop) {
        if (!backdrop.isNullOrBlank()) {
            AsyncImage(backdrop, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            BackdropScrim()
        } else if (!poster.isNullOrBlank()) {
            AsyncImage(
                poster, null, contentScale = ContentScale.Crop,
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 88.dp).width(230.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(22.dp)),
            )
        }
        content()
    }
}

@Composable
private fun MetaLine(parts: List<String?>) {
    val text = parts.filterNot { it.isNullOrBlank() }.joinToString("  ·  ")
    if (text.isNotEmpty()) Overline(text)
}

@Composable
fun MovieDetailScreen(movie: Movie, nav: Navigator) {
    val repo = LumioApp.repo
    var detail by remember { mutableStateOf<MovieDetail?>(null) }
    val key = "mv:${movie.id}"
    val marks = rememberMarks()
    val watched = marks.isWatched(key)
    LaunchedEffect(movie.id) { detail = repo.movieDetail(movie) }
    val resume = remember(marks) { repo.prefs.resumePosition(key, movie.url) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestWhenReady() }

    Artwork(detail?.backdrop, movie.poster) {
        Column(Modifier.fillMaxHeight().widthIn(max = 560.dp).padding(start = Lumio.Edge, bottom = 52.dp), verticalArrangement = Arrangement.Bottom) {
            Text(movie.name, style = MaterialTheme.typography.displayLarge, color = Lumio.TextPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(12.dp))
            MetaLine(listOf(movie.year, detail?.duration, detail?.genre, formatRating(movie.rating)))
            Spacer(Modifier.height(16.dp))
            detail?.plot?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = Lumio.TextSecondary, maxLines = 5, overflow = TextOverflow.Ellipsis) }
            detail?.cast?.let {
                Spacer(Modifier.height(10.dp))
                Text("Avec $it", style = MaterialTheme.typography.bodySmall, color = Lumio.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(28.dp))
            Row(Modifier.wrapContentWidth(Alignment.Start, unbounded = true), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val playable = Playable(movie.url, movie.name, logo = movie.poster, key = key)
                Pill(
                    if (resume > 0) "Reprendre" else if (watched) "Revoir" else "Lecture",
                    { nav.push(Route.Player(listOf(playable), 0)) },
                    icon = Icons.Rounded.PlayArrow, prominent = true, modifier = Modifier.focusRequester(focus),
                )
                if (resume > 0) Pill("Depuis le début", {
                    repo.prefs.restart(key, movie.url); nav.push(Route.Player(listOf(playable), 0))
                }, icon = Icons.Rounded.Replay)
                WatchlistPill(key, key in marks.favorites)
                WatchedPill(watched) { repo.prefs.setWatched(listOf(key), !watched) }
            }
            marks.progress(key)?.let { Spacer(Modifier.height(16.dp)); ProgressLine(it, Modifier.width(240.dp)) }
        }
    }
}

@Composable
private fun WatchlistPill(key: String, inList: Boolean) =
    Pill(if (inList) "Dans À voir" else "À voir", { LumioApp.repo.prefs.toggleFavorite(key) }, icon = Binoculars, selected = inList)

@Composable
private fun WatchedPill(watched: Boolean, onToggle: () -> Unit) =
    Pill(if (watched) "Déjà vu" else "Marquer comme vu", onToggle, icon = if (watched) Icons.Rounded.CheckCircle else Icons.Rounded.CheckCircleOutline, selected = watched)

@Composable
fun SeriesDetailScreen(series: Series, nav: Navigator) {
    val repo = LumioApp.repo
    var detail by remember { mutableStateOf<SeriesDetail?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    var season by rememberSaveable { mutableIntStateOf(-1) }
    val focus = remember { FocusRequester() }
    val marks = rememberMarks()
    val row = rememberLazyListState()
    fun key(e: Episode) = "ep:${series.id}:${e.id}"
    /** Épisode à proposer : celui en cours, sinon le premier non vu après le dernier regardé. */
    fun nextEpisode(d: SeriesDetail): Episode? {
        val all = d.seasons.values.flatten()
        val last = all.maxByOrNull { repo.prefs.history.value[key(it)]?.at ?: 0L }?.takeIf { (repo.prefs.history.value[key(it)]?.at ?: 0L) > 0 } ?: return all.firstOrNull()
        val state = repo.prefs.history.value[key(last)]
        if (state != null && (!state.watched || state.position > 0)) return last
        val i = all.indexOf(last)
        return all.drop(i + 1).firstOrNull { !marks.isWatched(key(it)) } ?: all.firstOrNull { !marks.isWatched(key(it)) } ?: all.first()
    }
    var targetId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(series.id) {
        runCatching { repo.seriesDetail(series) }
            .onSuccess {
                detail = it
                repo.prefs.setEpisodeCount(series.id, it.seasons.values.sumOf { s -> s.size })
                val next = nextEpisode(it)
                targetId = next?.id
                season = next?.let { e -> it.seasons.entries.first { (_, list) -> e in list }.key } ?: -1
                row.scrollToItem(it.seasons[season].orEmpty().indexOf(next).coerceAtLeast(0))
                focus.requestWhenReady()
            }
            .onFailure { error = it.message }
    }

    // Sans image large, l'affiche passerait sous les épisodes : seul son halo est affiché.
    Artwork(detail?.backdrop, series.poster?.takeIf { detail?.backdrop != null }) {
        Column(Modifier.fillMaxSize().padding(bottom = 28.dp, top = 40.dp), verticalArrangement = Arrangement.Bottom) {
          Column(Modifier.padding(start = Lumio.Edge).widthIn(max = 600.dp)) {
            MetaLine(listOf(series.year, detail?.genre, formatRating(series.rating), detail?.seasons?.size?.let { "$it saison" + if (it > 1) "s" else "" }))
            Spacer(Modifier.height(6.dp))
            Text(series.name, style = MaterialTheme.typography.displayLarge, color = Lumio.TextPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(10.dp))
            (detail?.plot ?: series.plot)?.let {
                Text(it, style = MaterialTheme.typography.bodyLarge, color = Lumio.TextSecondary, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
          }
            Spacer(Modifier.height(18.dp))
            val d = detail
            when {
                error != null -> Text("Impossible de charger les épisodes : $error", color = Lumio.Live, modifier = Modifier.padding(start = Lumio.Edge))
                d == null -> Text("Chargement…", color = Lumio.TextTertiary, modifier = Modifier.padding(start = Lumio.Edge))
                d.seasons.isEmpty() -> Text("Aucun épisode disponible", color = Lumio.TextTertiary, modifier = Modifier.padding(start = Lumio.Edge))
                else -> {
                    LazyRow(Modifier.keepSideways(), horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = Lumio.Edge, vertical = 4.dp)) {
                        items(d.seasons.keys.toList()) { s ->
                            val done = d.seasons[s].orEmpty().let { e -> e.isNotEmpty() && e.all { marks.isWatched(key(it)) } }
                            Pill("Saison $s", { season = s; scope.launch { row.scrollToItem(0) } }, selected = s == season, icon = if (done) Icons.Rounded.Check else null)
                        }
                        item { WatchlistPill("sr:${series.id}", "sr:${series.id}" in marks.favorites) }
                        item {
                            val keys = d.seasons[season].orEmpty().map(::key)
                            val done = keys.isNotEmpty() && keys.all(marks::isWatched)
                            Pill(if (done) "Saison vue" else "Marquer la saison comme vue", { repo.prefs.setWatched(keys, !done) }, icon = if (done) Icons.Rounded.CheckCircle else Icons.Rounded.CheckCircleOutline, selected = done)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    val episodes = d.seasons[season].orEmpty()
                    LazyRow(Modifier.keepSideways(), state = row, horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(horizontal = Lumio.Edge, vertical = 10.dp)) {
                        itemsIndexed(episodes, key = { _, e -> e.id }) { i, ep ->
                            EpisodeCard(ep, marks.isWatched(key(ep)), marks.progress(key(ep)), if (ep.id == targetId) Modifier.focusRequester(focus) else Modifier) {
                                val queue = episodes.map { Playable(it.url, series.name, subtitle = "S${it.season} · É${it.number} — ${it.shortTitle()}", logo = series.poster, key = key(it)) }
                                nav.push(Route.Player(queue, i))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EpisodeCard(ep: Episode, watched: Boolean, progress: Float?, modifier: Modifier, onClick: () -> Unit) {
    Column(Modifier.width(196.dp)) {
        Tile(onClick, modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
            AsyncImage(ep.image, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.4f to Color.Transparent, 1f to Color(0xB3000000))))
            Text("${ep.number}", style = MaterialTheme.typography.headlineLarge, color = Color.White, modifier = Modifier.align(Alignment.BottomStart).padding(start = 14.dp, bottom = if (progress != null) 14.dp else 8.dp))
            WatchMarks(watched, progress)
        }
        Spacer(Modifier.height(10.dp))
        Text(ep.shortTitle(), style = MaterialTheme.typography.labelLarge, color = Lumio.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        ep.duration?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Lumio.TextTertiary) }
    }
}

private val EPISODE_PREFIX = Regex("""^.*?S\d+\s*E\d+\s*[-–:.]?\s*""", RegexOption.IGNORE_CASE)

/** « Mindhunter - S01E01 - Épisode 1 » → « Épisode 1 ». */
private fun Episode.shortTitle(): String = title.replaceFirst(EPISODE_PREFIX, "").ifBlank { "Épisode $number" }

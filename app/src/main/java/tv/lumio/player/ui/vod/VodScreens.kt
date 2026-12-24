package tv.lumio.player.ui.vod

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tv.lumio.player.LumioApp
import tv.lumio.player.data.Category
import tv.lumio.player.data.Library
import tv.lumio.player.data.Movie
import tv.lumio.player.data.Series
import tv.lumio.player.ui.Navigator
import tv.lumio.player.ui.Route
import tv.lumio.player.ui.components.*
import tv.lumio.player.ui.live.toPlayable
import tv.lumio.player.ui.theme.Lumio

private const val ALL = "__all__"
private const val WATCHLIST = "__watch__"
private const val RECENT = "__recent__"
private const val ROW_SIZE = 24
private val POSTER_WIDTH = 108.dp

/** Accès uniforme aux films et aux séries, sans recopier le catalogue. */
private class Kind<T : Any>(
    /** Préfixe dans l'historique et la liste « À voir ». */
    val prefix: String,
    val id: (T) -> String,
    val name: (T) -> String,
    val poster: (T) -> String?,
    val category: (T) -> String,
    val meta: (T) -> String,
    val open: (T) -> Route,
)

private val MovieKind = Kind<Movie>("mv:", { it.id }, { it.name }, { it.poster }, { it.categoryId }, { meta(it.year, it.rating) }, { Route.MovieDetail(it) })
private val SeriesKind = Kind<Series>("sr:", { it.id }, { it.name }, { it.poster }, { it.categoryId }, { meta(it.year, it.rating) }, { Route.SeriesDetail(it) })

private fun meta(year: String?, rating: String?) =
    listOfNotNull(year?.ifBlank { null }, formatRating(rating)).joinToString("  ·  ")

private class Shelf<T>(val category: Category, val items: List<T>, val total: Int)

/** Garde les rangées déjà calculées : au retour d'une fiche, la position est retrouvée aussitôt. */
private object ShelfCache {
    private val entries = HashMap<Kind<*>, Pair<List<*>, List<Shelf<*>>>>()

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> get(kind: Kind<T>, items: List<T>) = entries[kind]?.takeIf { it.first === items }?.second as List<Shelf<T>>?

    suspend fun <T : Any> build(kind: Kind<T>, items: List<T>, categories: List<Category>): List<Shelf<T>> {
        val shelves = withContext(Dispatchers.Default) {
            val groups = items.groupBy(kind.category)
            categories.mapNotNull { c -> groups[c.id]?.let { Shelf(c, it.take(ROW_SIZE), it.size) } }
        }
        entries[kind] = items to shelves
        return shelves
    }
}

@Composable
fun MoviesScreen(nav: Navigator, autoFocus: Boolean, onArtwork: (String?) -> Unit) {
    val lib by LumioApp.repo.library.collectAsState()
    Catalog(MovieKind, lib.movies, lib.vodCategories, "Aucun film", "Tous les films", nav, autoFocus, onArtwork)
}

@Composable
fun SeriesScreen(nav: Navigator, autoFocus: Boolean, onArtwork: (String?) -> Unit) {
    val lib by LumioApp.repo.library.collectAsState()
    Catalog(SeriesKind, lib.series, lib.seriesCategories, "Aucune série", "Toutes les séries", nav, autoFocus, onArtwork)
}

/** Le titre sélectionné en haut, puis des rangées par catégorie ; une catégorie choisie s'ouvre en grille. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun <T : Any> Catalog(
    kind: Kind<T>, items: List<T>, categories: List<Category>, emptyText: String, allLabel: String,
    nav: Navigator, autoFocus: Boolean, onArtwork: (String?) -> Unit,
) {
    if (items.isEmpty()) { CenterMessage(emptyText); return }
    var categoryId by rememberSaveable { mutableStateOf(ALL) }
    var openedKey by rememberSaveable { mutableStateOf<String?>(null) }
    // Contenu sous le curseur ; vide quand le curseur est sur les onglets ou les catégories.
    val focused = remember { mutableStateOf<T?>(null) }
    val marks = rememberMarks()
    val target = remember { FocusRequester() }
    var focusRequests by remember { mutableIntStateOf(if (autoFocus) 1 else 0) }
    val scope = rememberCoroutineScope()
    val grid = rememberLazyGridState()
    val shelves by produceState(ShelfCache.get(kind, items), items, categories) {
        if (value == null) value = ShelfCache.build(kind, items, categories)
    }
    val bar = remember(categories) { listOf(Category(ALL, allLabel), Category(WATCHLIST, "À voir")) + categories }
    LaunchedEffect(focusRequests) { if (focusRequests > 0) target.requestWhenReady() }

    fun select(id: String) {
        categoryId = id; openedKey = null
        scope.launch { grid.scrollToItem(0) }
    }
    val forget = Modifier.keepSideways().onFocusChanged { if (!it.hasFocus) focused.value = null }

    @Composable
    fun Poster(item: T, modifier: Modifier, key: String) {
        val mark = kind.prefix + kind.id(item)
        PosterCard(
            kind.name(item), kind.poster(item), { openedKey = key; nav.push(kind.open(item)) }, modifier,
            watched = marks.isWatched(mark), progress = marks.progress(mark), toWatch = mark in marks.favorites,
            onLongClick = { LumioApp.repo.prefs.toggleFavorite(mark) }, onFocus = { focused.value = item },
        )
    }

    fun pick(ids: List<String>): List<T> {
        if (ids.isEmpty()) return emptyList()
        val order = ids.withIndex().associate { it.value to it.index }
        return items.filter { kind.id(it) in order }.distinctBy(kind.id).sortedBy { order[kind.id(it)] }
    }
    val recent = remember(items, marks) { pick(marks.recentIds(kind.prefix)) }
    val watchlist = remember(items, marks.favorites) { pick(marks.favorites.filter { it.startsWith(kind.prefix) }.map { it.removePrefix(kind.prefix) }) }
    val rows = remember(shelves, recent, watchlist) {
        shelves?.takeIf { it.isNotEmpty() }?.let { base ->
            listOf(Shelf(Category(RECENT, "Lectures récentes"), recent, recent.size), Shelf(Category(WATCHLIST, "À voir"), watchlist.take(ROW_SIZE), watchlist.size))
                .filter { it.items.isNotEmpty() } + base
        } ?: shelves
    }
    val showRows = categoryId == ALL && (rows == null || rows.isNotEmpty())
    val filtered = remember(items, categoryId, showRows, watchlist) {
        if (showRows) emptyList() else if (categoryId == ALL) items else if (categoryId == WATCHLIST) watchlist else items.filter { kind.category(it) == categoryId }
    }

    Box(Modifier.fillMaxSize()) {
        val count = if (categoryId == ALL) items.size else filtered.size
        Hero(kind, { focused.value }, bar.firstOrNull { it.id == categoryId }?.name ?: allLabel, formatCount(count) + (if (count > 1) " titres" else " titre") + "  ·  Maintenez OK pour ajouter à la liste À voir", onArtwork)
        Column(Modifier.fillMaxSize()) {
            Spacer(Modifier.height(124.dp))
            CategoryBar(bar, categoryId, ::select, icon = { if (it == WATCHLIST) Binoculars else null })
            if (showRows) {
                val rowSpec = LocalBringIntoViewSpec.current
                RowsAlignedToTop({ 47.dp }) { LazyColumn(Modifier.fillMaxSize().then(forget), state = rememberLazyListState(), contentPadding = PaddingValues(top = 10.dp, bottom = 40.dp)) {
                    items(rows.orEmpty(), key = { it.category.id }) { shelf ->
                        SectionTitle(shelf.category.name, Modifier.padding(start = Lumio.Edge))
                        CompositionLocalProvider(LocalBringIntoViewSpec provides rowSpec) { LazyRow(
                            modifier = Modifier.keepSideways(),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            contentPadding = PaddingValues(start = Lumio.Edge, end = Lumio.Edge, top = 12.dp, bottom = 20.dp),
                        ) {
                            itemsIndexed(shelf.items, key = { _, it -> kind.id(it) }) { i, item ->
                                val key = "${shelf.category.id}/${kind.id(item)}"
                                val isTarget = if (openedKey == null) i == 0 && shelf === rows?.first() else key == openedKey
                                Poster(item, Modifier.width(POSTER_WIDTH).then(if (isTarget) Modifier.focusRequester(target) else Modifier), key)
                            }
                            if (shelf.total > shelf.items.size) item {
                                Tile({ select(shelf.category.id); focusRequests++ }, Modifier.width(POSTER_WIDTH).aspectRatio(2f / 3f), radius = 14.dp) {
                                    Text(
                                        "Tout voir\n${shelf.total}", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center,
                                        modifier = Modifier.align(Alignment.Center),
                                    )
                                }
                            }
                        } }
                    }
                } }
            } else if (filtered.isEmpty()) {
                Text(
                    if (categoryId == WATCHLIST) "Votre liste est vide. Sur une affiche, maintenez OK pour l'ajouter ici." else "Cette catégorie est vide.",
                    style = MaterialTheme.typography.bodyLarge, color = Lumio.TextSecondary, modifier = Modifier.padding(horizontal = Lumio.Edge, vertical = 28.dp),
                )
            } else {
                RowsAlignedToTop({ 14.dp }) { LazyVerticalGrid(
                    columns = GridCells.Fixed(7), state = grid, modifier = Modifier.fillMaxSize().then(forget),
                    contentPadding = PaddingValues(start = Lumio.Edge, end = Lumio.Edge, top = 14.dp, bottom = 40.dp),
                    horizontalArrangement = Arrangement.spacedBy(15.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    val opened = openedKey?.takeIf { k -> filtered.any { kind.id(it) == k } }
                    itemsIndexed(filtered, key = { _, it -> kind.id(it) }, contentType = { _, _ -> 0 }) { i, item ->
                        val isTarget = if (opened == null) i == 0 else kind.id(item) == opened
                        Poster(item, if (isTarget) Modifier.focusRequester(target) else Modifier, kind.id(item))
                    }
                } }
            }
        }
    }
}

@Composable
private fun <T : Any> Hero(kind: Kind<T>, current: () -> T?, category: String, detail: String, onArtwork: (String?) -> Unit) {
    val item = current()
    if (item == null) { LaunchedEffect(Unit) { onArtwork(null) }; CategoryHeader(category, detail); return }
    LaunchedEffect(item) { onArtwork(kind.poster(item)) }
    Column(Modifier.height(124.dp).fillMaxWidth(0.9f).padding(start = Lumio.Edge), verticalArrangement = Arrangement.Center) {
        val meta = kind.meta(item)
        if (meta.isNotEmpty()) { Overline(meta); Spacer(Modifier.height(4.dp)) }
        Text(kind.name(item), style = MaterialTheme.typography.displayMedium, color = Lumio.TextPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SearchScreen(nav: Navigator, onArtwork: (String?) -> Unit) {
    val repo = LumioApp.repo
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf(Library()) }
    var searched by remember { mutableStateOf("") }
    val marks = rememberMarks()
    LaunchedEffect(query) { delay(300); results = repo.search(query); searched = query }

    Column(Modifier.fillMaxSize()) {
        SearchField(query) { query = it }
        val rowSpec = LocalBringIntoViewSpec.current
        RowsAlignedToTop({ 47.dp }) { LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 18.dp, bottom = 40.dp)) {
            if (results.channels.isNotEmpty()) item(key = "channels") {
                ResultRow("Chaînes", results.channels, { it.id }, rowSpec) { ch ->
                    ChannelTile(ch.name, ch.logo, {
                        val list = results.channels
                        nav.push(Route.Player(list.map { it.toPlayable() }, list.indexOf(ch)))
                    }, Modifier.width(158.dp), onFocus = { onArtwork(ch.logo) })
                }
            }
            if (results.movies.isNotEmpty()) item(key = "movies") {
                ResultRow("Films", results.movies, { it.id }, rowSpec) { m ->
                    PosterCard(m.name, m.poster, { nav.push(Route.MovieDetail(m)) }, Modifier.width(POSTER_WIDTH), marks.isWatched("mv:${m.id}"), marks.progress("mv:${m.id}"), "mv:${m.id}" in marks.favorites,
                        onLongClick = { repo.prefs.toggleFavorite("mv:${m.id}") }, onFocus = { onArtwork(m.poster) })
                }
            }
            if (results.series.isNotEmpty()) item(key = "series") {
                ResultRow("Séries", results.series, { it.id }, rowSpec) { s ->
                    PosterCard(s.name, s.poster, { nav.push(Route.SeriesDetail(s)) }, Modifier.width(POSTER_WIDTH), marks.isWatched("sr:${s.id}"), marks.progress("sr:${s.id}"), "sr:${s.id}" in marks.favorites,
                        onLongClick = { repo.prefs.toggleFavorite("sr:${s.id}") }, onFocus = { onArtwork(s.poster) })
                }
            }
            if (searched.trim().length >= 2 && results.channels.isEmpty() && results.movies.isEmpty() && results.series.isEmpty()) item {
                Text("Aucun résultat pour « $searched »", style = MaterialTheme.typography.bodyLarge, color = Lumio.TextSecondary, modifier = Modifier.padding(horizontal = Lumio.Edge))
            }
        } }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun <T : Any> ResultRow(title: String, items: List<T>, key: (T) -> String, rowSpec: BringIntoViewSpec, card: @Composable (T) -> Unit) {
    SectionTitle(title, Modifier.padding(start = Lumio.Edge))
    CompositionLocalProvider(LocalBringIntoViewSpec provides rowSpec) { LazyRow(
                            modifier = Modifier.keepSideways(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(start = Lumio.Edge, end = Lumio.Edge, top = 12.dp, bottom = 20.dp),
    ) { items(items, key = key) { card(it) } } }
}

@Composable
private fun SearchField(query: String, onChange: (String) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val content = if (focused) Lumio.OnFocus else Lumio.TextPrimary
    Row(
        Modifier.padding(horizontal = Lumio.Edge, vertical = 12.dp).fillMaxWidth().clip(CircleShape)
            .background(if (focused) Lumio.Focus else Lumio.Glass)
            .border(1.dp, if (focused) Color.Transparent else Lumio.GlassBorder, CircleShape)
            .padding(horizontal = 22.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, null, tint = content.copy(alpha = 0.6f), modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) Text("Chaînes, films, séries…", style = MaterialTheme.typography.titleLarge, color = content.copy(alpha = 0.5f))
            BasicTextField(
                value = query, onValueChange = onChange, singleLine = true,
                textStyle = MaterialTheme.typography.titleLarge.copy(color = content), cursorBrush = SolidColor(content),
                modifier = Modifier.fillMaxWidth().leaveFieldWithArrows().onFocusChanged { focused = it.isFocused },
            )
        }
    }
}

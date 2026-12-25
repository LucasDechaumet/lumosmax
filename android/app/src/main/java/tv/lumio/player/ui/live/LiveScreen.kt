package tv.lumio.player.ui.live

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tv.lumio.player.LumioApp
import tv.lumio.player.data.Category
import tv.lumio.player.data.Channel
import tv.lumio.player.data.Playable
import tv.lumio.player.data.Programme
import tv.lumio.player.ui.Navigator
import tv.lumio.player.ui.Route
import tv.lumio.player.ui.components.*
import tv.lumio.player.ui.theme.Lumio

private const val FAVORITES = "__fav__"
private const val ALL = "__all__"

@Composable
fun LiveScreen(nav: Navigator, autoFocus: Boolean, onArtwork: (String?) -> Unit) {
    val repo = LumioApp.repo
    val lib by repo.library.collectAsState()
    val marks = rememberMarks()
    var categoryId by rememberSaveable { mutableStateOf(ALL) }
    var openedKey by rememberSaveable { mutableStateOf<String?>(null) }
    // Chaîne sous le curseur ; vide quand le curseur est sur les onglets ou les catégories.
    val focused = remember { mutableStateOf<Channel?>(null) }
    /** La chaîne a été ouverte depuis le haut de la liste : au retour, on la montre dans « Vues récemment ». */
    var openedAtTop by rememberSaveable { mutableStateOf(false) }
    var onRecents by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val grid = rememberLazyGridState()
    val target = remember { FocusRequester() }

    if (lib.channels.isEmpty()) { CenterMessage("Aucune chaîne", "La source ne contient pas de chaînes en direct."); return }

    val categories = remember(lib) { listOf(Category(ALL, "Toutes les chaînes"), Category(FAVORITES, "Favoris")) + lib.liveCategories }
    val channels = remember(lib, categoryId, if (categoryId == FAVORITES) marks.favorites else null) {
        when (categoryId) {
            ALL -> lib.channels
            FAVORITES -> lib.channels.filter { "ch:${it.id}" in marks.favorites }
            else -> lib.channels.filter { it.categoryId == categoryId }
        }
    }
    val recents = remember(lib, marks, categoryId) {
        if (categoryId != ALL) return@remember emptyList()
        val order = marks.recentIds("ch:", 15).withIndex().associate { it.value to it.index }
        if (order.isEmpty()) emptyList() else lib.channels.filter { it.id in order }.distinctBy { it.id }.sortedBy { order[it.id] }
    }
    // Au retour du lecteur, on retrouve la tuile ouverte ; sinon la première de l'écran.
    val targetKey = remember(recents, channels, openedKey) {
        val opened = openedKey
        when {
            opened != null && openedAtTop && recents.any { it.id == opened } -> "r/$opened"
            opened != null && channels.any { it.id == opened } -> "c/$opened"
            recents.isNotEmpty() -> "r/${recents.first().id}"
            else -> channels.firstOrNull()?.let { "c/${it.id}" }
        }
    }
    LaunchedEffect(Unit) {
        if (openedAtTop) grid.scrollToItem(0)
        if (autoFocus) target.requestWhenReady()
    }

    fun open(ch: Channel) {
        openedKey = ch.id; openedAtTop = grid.firstVisibleItemIndex == 0
        nav.push(Route.Player(channels.map { it.toPlayable() }, channels.indexOfFirst { it.id == ch.id }.coerceAtLeast(0)))
    }

    @Composable
    fun ChannelItem(ch: Channel, key: String, recent: Boolean, modifier: Modifier = Modifier) = ChannelTile(
        ch.name, ch.logo, onClick = { open(ch) },
        favorite = "ch:${ch.id}" in marks.favorites,
        onLongClick = { repo.prefs.toggleFavorite("ch:${ch.id}") },
        onFocus = { onRecents = recent; focused.value = ch },
        modifier = if (key == targetKey) modifier.focusRequester(target) else modifier,
    )

    Column(Modifier.fillMaxSize()) {
        ChannelShelf(
            { focused.value }, marks.favorites, onArtwork, categories.firstOrNull { it.id == categoryId }?.name ?: "TV",
            formatCount(channels.size) + (if (channels.size > 1) " chaînes" else " chaîne") + "  ·  Maintenez OK sur une chaîne pour l'ajouter aux favoris",
        )
        CategoryBar(
            categories, categoryId,
            onSelect = { id -> categoryId = id; openedKey = null; scope.launch { grid.scrollToItem(0) } },
            icon = { if (it == FAVORITES) Icons.Rounded.Favorite else null },
        )
        if (channels.isEmpty()) {
            Text(
                if (categoryId == FAVORITES) "Aucun favori pour l'instant. Sur une chaîne, maintenez OK pour l'ajouter ici." else "Cette catégorie est vide.",
                style = MaterialTheme.typography.bodyLarge, color = Lumio.TextSecondary, modifier = Modifier.padding(horizontal = Lumio.Edge, vertical = 28.dp),
            )
        } else RowsAlignedToTop({ if (onRecents) 47.dp else 14.dp }) { LazyVerticalGrid(
            columns = GridCells.Fixed(5),
            state = grid,
            modifier = Modifier.fillMaxSize().keepSideways().onFocusChanged { if (!it.hasFocus) focused.value = null },
            contentPadding = PaddingValues(start = Lumio.Edge, end = Lumio.Edge, top = if (recents.isEmpty()) 14.dp else 10.dp, bottom = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (recents.isNotEmpty()) item(key = "recents", span = { GridItemSpan(maxLineSpan) }, contentType = 1) {
                Column {
                    SectionTitle("Vues récemment")
                    Spacer(Modifier.height(12.dp))
                    RecentRow(recents) { ChannelItem(it, "r/${it.id}", true, Modifier.width(156.dp)) }
                    Spacer(Modifier.height(14.dp))
                    SectionTitle("Toutes les chaînes")
                }
            }
            items(channels, key = { "c/${it.id}" }, contentType = { 0 }) { ch -> ChannelItem(ch, "c/${ch.id}", false) }
        } }
    }
}

/** Rangée horizontale qui déborde jusqu'aux bords de l'écran malgré la marge de la grille. */
@Composable
private fun RecentRow(channels: List<Channel>, tile: @Composable (Channel) -> Unit) {
    LazyRow(
        Modifier.keepSideways().layout { measurable, c ->
            val edge = Lumio.Edge.roundToPx()
            val p = measurable.measure(c.copy(minWidth = c.maxWidth + edge * 2, maxWidth = c.maxWidth + edge * 2))
            layout(c.maxWidth, p.height) { p.place(-edge, 0) }
        },
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(horizontal = Lumio.Edge),
    ) { items(channels, key = { it.id }) { tile(it) } }
}

/** Haut d'écran : la chaîne sélectionnée à gauche, son programme et l'avancement à droite. */
@Composable
private fun ChannelShelf(channel: () -> Channel?, favs: Set<String>, onArtwork: (String?) -> Unit, category: String, detail: String) {
    val repo = LumioApp.repo
    val ch = channel()
    var epg by remember(ch?.id) { mutableStateOf<List<Programme>>(emptyList()) }
    LaunchedEffect(ch?.id) {
        onArtwork(ch?.logo)
        if (ch == null) return@LaunchedEffect
        delay(300) // évite de charger pendant un défilement rapide
        epg = repo.epgFor(ch)
    }
    if (ch == null) { CategoryHeader(category, detail); return }
    val now = epg.firstOrNull()
    val next = epg.getOrNull(1)

    Row(Modifier.fillMaxWidth().height(124.dp).padding(horizontal = Lumio.Edge), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LiveBadge()
                if ("ch:${ch.id}" in favs) { Spacer(Modifier.width(14.dp)); Icon(Icons.Rounded.Favorite, null, Modifier.size(12.dp), tint = Lumio.TextTertiary); Spacer(Modifier.width(6.dp)); Overline("Favori") }
            }
            Spacer(Modifier.height(4.dp))
            Text(ch.name, style = MaterialTheme.typography.displayLarge, color = Lumio.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (now != null) {
            Spacer(Modifier.width(40.dp))
            Column(Modifier.width(340.dp)) {
                Text(now.title, style = MaterialTheme.typography.headlineMedium, color = Lumio.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(formatTime(now.start), style = MaterialTheme.typography.bodySmall, color = Lumio.TextSecondary)
                    ProgressLine(now.progress(), Modifier.weight(1f).padding(horizontal = 10.dp))
                    Text(formatTime(now.end), style = MaterialTheme.typography.bodySmall, color = Lumio.TextSecondary)
                }
                if (next != null) {
                    Spacer(Modifier.height(8.dp))
                    Text("Ensuite : ${next.title}", style = MaterialTheme.typography.bodyMedium, color = Lumio.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

fun Channel.toPlayable() = Playable(url = url, title = name, logo = logo, isLive = true, channelId = id, key = "ch:$id", subtitle = "$number")

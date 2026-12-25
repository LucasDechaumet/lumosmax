package tv.lumio.player.ui.components

import kotlinx.coroutines.launch
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.*
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import kotlinx.coroutines.delay
import tv.lumio.player.LumioApp
import tv.lumio.player.data.Category
import tv.lumio.player.data.Marks
import tv.lumio.player.ui.theme.Lumio

/** Demande le focus dès que l'élément est affiché (les listes se composent après quelques images). */
suspend fun FocusRequester.requestWhenReady() {
    repeat(20) {
        if (runCatching { requestFocus() }.isSuccess) return
        delay(50)
    }
}

/** Au bout d'une rangée, Gauche et Droite ne font rien (sinon le curseur saute vers un autre bloc de l'écran). */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.keepSideways(): Modifier = focusProperties {
    exit = { if (it == FocusDirection.Left || it == FocusDirection.Right) FocusRequester.Cancel else FocusRequester.Default }
}.focusGroup()

/** À la télécommande, Haut et Bas quittent le champ de texte au lieu d'y rester bloqués. */
@Composable
fun Modifier.leaveFieldWithArrows(): Modifier {
    val focus = LocalFocusManager.current
    return onPreviewKeyEvent { e ->
        val direction = when (e.key) {
            Key.DirectionDown -> FocusDirection.Down
            Key.DirectionUp -> FocusDirection.Up
            else -> return@onPreviewKeyEvent false
        }
        if (e.type == KeyEventType.KeyDown) focus.moveFocus(direction)
        true
    }
}

/** Cale la rangée sélectionnée à [top] du haut de la liste : aucune rangée n'est coupée au-dessus. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RowsAlignedToTop(top: () -> Dp, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val current by rememberUpdatedState(top)
    val spec = remember(density) {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = offset - with(density) { current().toPx() }
        }
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}

/** Bouton pilule en verre dépoli, blanc quand il a le focus. */
@Composable
fun Pill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    selected: Boolean = false,
    prominent: Boolean = false,
    description: String? = null,
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = ClickableSurfaceDefaults.shape(CircleShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected || prominent) Lumio.GlassStrong else Lumio.Glass,
            contentColor = if (selected || prominent) Lumio.TextPrimary else Lumio.TextSecondary,
            focusedContainerColor = Lumio.Focus,
            focusedContentColor = Lumio.OnFocus,
            pressedContainerColor = Lumio.Focus,
            pressedContentColor = Lumio.OnFocus,
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, if (selected) Color(0x80FFFFFF) else Lumio.GlassBorder), shape = CircleShape),
            focusedBorder = Border.None,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
    ) {
        Row(
            Modifier.align(Alignment.Center).height(38.dp).padding(horizontal = if (text.isEmpty()) 11.dp else 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) Icon(icon, description, Modifier.size(18.dp))
            if (icon != null && text.isNotEmpty()) Spacer(Modifier.width(8.dp))
            if (text.isNotEmpty()) Text(text, style = MaterialTheme.typography.titleSmall, maxLines = 1)
        }
    }
}

/** Tuile : s'agrandit légèrement et prend un reflet de verre cerclé de blanc au focus. */
@Composable
fun Tile(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    radius: Dp = 16.dp,
    focusedScale: Float = 1.07f,
    onLongClick: (() -> Unit)? = null,
    onFocus: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(radius)
    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.onFocusChanged {
            if (it.isFocused && !focused) onFocus?.invoke()
            focused = it.isFocused
        },
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Lumio.Tile, contentColor = Lumio.TextSecondary,
            focusedContainerColor = Lumio.TileFocused, focusedContentColor = Lumio.TextPrimary,
            pressedContainerColor = Lumio.TileFocused, pressedContentColor = Lumio.TextPrimary,
        ),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(BorderStroke(2.dp, Color(0xE6FFFFFF)), shape = shape),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = focusedScale),
    ) {
        content()
        if (focused) Box(Modifier.matchParentSize().background(Lumio.Sheen))
    }
}

/** Ligne de liste (catégories, réglages, pistes…). */
@Composable
fun ListRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    selected: Boolean = false,
    leading: @Composable (() -> Unit)? = null,
    trailing: String? = null,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(14.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) Lumio.Glass else Color.Transparent,
            contentColor = if (selected) Lumio.TextPrimary else Lumio.TextSecondary,
            focusedContainerColor = Lumio.Focus, focusedContentColor = Lumio.OnFocus,
            pressedContainerColor = Lumio.Focus, pressedContentColor = Lumio.OnFocus,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.015f),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (leading != null) { leading(); Spacer(Modifier.width(14.dp)) }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle != null) {
                    Text(
                        subtitle, style = MaterialTheme.typography.bodySmall, maxLines = 2,
                        overflow = TextOverflow.Ellipsis, color = LocalContentColor.current.copy(alpha = 0.6f),
                    )
                }
            }
            if (trailing != null) {
                Spacer(Modifier.width(12.dp))
                Text(trailing, style = MaterialTheme.typography.bodyMedium, color = LocalContentColor.current.copy(alpha = 0.7f))
            }
        }
    }
}

/** Panneau de verre aux coins arrondis. */
fun Modifier.glassPanel(radius: Dp = 26.dp): Modifier {
    val shape = RoundedCornerShape(radius)
    return clip(shape).background(Lumio.Panel).border(1.dp, Lumio.GlassBorder, shape)
}

/** Affiche de film ou de série au format 2:3. Le titre s'affiche en grand en haut de l'écran. */
@Composable
fun PosterCard(
    title: String,
    image: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    watched: Boolean = false,
    progress: Float? = null,
    toWatch: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onFocus: (() -> Unit)? = null,
) {
    Tile(onClick, modifier.aspectRatio(2f / 3f), radius = 14.dp, onFocus = onFocus, onLongClick = onLongClick) {
        var loaded by remember(image) { mutableStateOf(false) }
        if (!loaded) Text(
            title, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center, maxLines = 5,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.align(Alignment.Center).padding(10.dp),
        )
        if (!image.isNullOrBlank()) AsyncImage(
            image, title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
            onState = { loaded = it is AsyncImagePainter.State.Success },
        )
        WatchMarks(watched, progress, toWatch)
    }
}

/** En haut à droite : « à voir » et « déjà vu ». En bas : l'avancement. */
@Composable
fun BoxScope.WatchMarks(watched: Boolean, progress: Float?, toWatch: Boolean = false) {
    if (watched || toWatch) Row(Modifier.align(Alignment.TopEnd).padding(7.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        if (toWatch) Badge(Binoculars, "Dans À voir")
        if (watched) Badge(Icons.Rounded.Check, "Déjà vu")
    }
    if (progress != null) ProgressLine(progress, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(8.dp))
}

/** Pastille commune à « favori », « à voir » et « déjà vu » : même fond, même blanc, même taille. */
@Composable
private fun Badge(icon: ImageVector, description: String, modifier: Modifier = Modifier) {
    Box(modifier.size(24.dp).clip(CircleShape).background(Color(0xC7000000)).border(1.dp, Lumio.GlassBorder, CircleShape), contentAlignment = Alignment.Center) {
        Icon(icon, description, Modifier.size(14.dp), tint = Color.White)
    }
}

/** Tuile de chaîne : logo centré, nom dessous. */
@Composable
fun ChannelTile(
    name: String,
    logo: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    favorite: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onFocus: (() -> Unit)? = null,
) {
    Tile(onClick, modifier.aspectRatio(16f / 10f), onLongClick = onLongClick, onFocus = onFocus) {
        Column(Modifier.fillMaxSize().padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                var failed by remember(logo) { mutableStateOf(logo.isNullOrBlank()) }
                if (failed) Icon(Icons.Rounded.Tv, null, Modifier.size(30.dp), tint = Lumio.TextTertiary)
                else AsyncImage(
                    logo, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 2.dp),
                    onError = { failed = true },
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(name, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (favorite) Badge(Icons.Rounded.Favorite, "Favori", Modifier.align(Alignment.TopEnd).padding(7.dp))
    }
}

@Composable
fun ChannelLogo(url: String?, modifier: Modifier = Modifier, size: Dp = 44.dp) {
    Box(
        modifier.size(width = size * 1.5f, height = size).clip(RoundedCornerShape(size * 0.24f)).background(Lumio.Glass),
        contentAlignment = Alignment.Center,
    ) {
        if (url.isNullOrBlank()) Icon(Icons.Rounded.Tv, null, tint = Lumio.TextTertiary, modifier = Modifier.size(size * 0.5f))
        else AsyncImage(url, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(size * 0.12f))
    }
}

/** Garde l'élément sélectionné à distance des bords de l'écran quand une rangée défile. */
@OptIn(ExperimentalFoundationApi::class)
private class KeepMargin(private val margin: Float) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = when {
        offset < margin -> offset - margin
        offset + size > containerSize - margin -> offset + size - containerSize + margin
        else -> 0f
    }
}

/**
 * Barre de catégories : tout défile ensemble, jusqu'aux bords de l'écran. En descendant depuis les onglets,
 * on arrive sur « Toutes… » ; en remontant du contenu, sur la catégorie active.
 */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalFoundationApi::class)
@Composable
fun CategoryBar(categories: List<Category>, selected: String, onSelect: (String) -> Unit, icon: (String) -> ImageVector? = { null }) {
    var open by remember { mutableStateOf(false) }
    // Position 0 : le bouton ☰, puis les catégories.
    val index = categories.indexOfFirst { it.id == selected }
    val state = rememberLazyListState(if (index > 0) index + 1 else 0)
    val allFocus = remember { FocusRequester() }
    val selectedFocus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val margin = with(LocalDensity.current) { Lumio.Edge.toPx() }
    val spec = remember(margin) { KeepMargin(margin) }
    fun visible(i: Int) = state.layoutInfo.visibleItemsInfo.any { it.index == i }
    // Une catégorie choisie dans la liste complète doit être visible dans la barre.
    LaunchedEffect(selected) { if (index >= 0 && !visible(index + 1)) state.scrollToItem(if (index > 0) index + 1 else 0) }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec) {
        LazyRow(
            Modifier.keepSideways().focusProperties {
                enter = { direction ->
                    if (direction != FocusDirection.Down && index > 0 && visible(index + 1)) selectedFocus
                    else if (visible(1)) allFocus
                    else {
                        // « Toutes… » a défilé hors de l'écran : on y revient, puis on la sélectionne.
                        scope.launch { state.scrollToItem(0); allFocus.requestWhenReady() }
                        FocusRequester.Cancel
                    }
                }
            }.focusGroup(),
            state = state, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
            contentPadding = PaddingValues(horizontal = Lumio.Edge, vertical = 4.dp),
        ) {
            item(key = "☰") { Pill("", { open = true }, icon = Icons.Rounded.Menu, description = "Toutes les catégories") }
            itemsIndexed(categories, key = { _, c -> c.id }) { i, c ->
                Pill(
                    c.name, { onSelect(c.id) }, icon = icon(c.id), selected = c.id == selected,
                    modifier = if (i == 0) Modifier.focusRequester(allFocus) else if (c.id == selected) Modifier.focusRequester(selectedFocus) else Modifier,
                )
            }
        }
    }
    if (open) ChoiceDialog("Catégories", categories.map { it.id to it.name }, selected, left = true, onDismiss = { open = false }) { open = false; onSelect(it) }
}

/** Liste complète dans un panneau de verre à droite : un choix, un appui. */
@Composable
fun ChoiceDialog(title: String, options: List<Pair<String, String>>, selected: String?, details: Map<String, String> = emptyMap(), left: Boolean = false, onDismiss: () -> Unit, onSelect: (String) -> Unit) {
    val focus = remember { FocusRequester() }
    val index = remember { options.indexOfFirst { it.first == selected }.coerceAtLeast(0) }
    LaunchedEffect(Unit) { focus.requestWhenReady() }
    // Ouvert par un appui long, le panneau ignore la fin de cet appui : il faut un nouvel appui pour valider.
    var armed by remember { mutableStateOf(false) }
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().onPreviewKeyEvent { e ->
            if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) armed = true
            !armed && (e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter)
        }.padding(24.dp)) {
            Column(Modifier.align(if (left) Alignment.CenterStart else Alignment.CenterEnd).width(360.dp).fillMaxHeight().glassPanel()) {
                Text(title, style = MaterialTheme.typography.headlineLarge, color = Lumio.TextPrimary, maxLines = 2, modifier = Modifier.padding(start = 28.dp, end = 20.dp, top = 22.dp, bottom = 10.dp))
                LazyColumn(
                    state = rememberLazyListState(initialFirstVisibleItemIndex = (index - 2).coerceAtLeast(0)),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 20.dp),
                ) {
                    itemsIndexed(options, key = { _, o -> o.first }) { i, (id, name) ->
                        ListRow(name, { onSelect(id) }, subtitle = details[id], selected = id == selected, trailing = if (id == selected) "✓" else null, modifier = if (i == index) Modifier.focusRequester(focus) else Modifier)
                    }
                }
            }
        }
    }
}

/** Titre d'écran quand aucun élément n'est sélectionné : la catégorie et son contenu. */
@Composable
fun CategoryHeader(name: String, detail: String) {
    Column(Modifier.fillMaxWidth(0.68f).height(124.dp).padding(start = Lumio.Edge), verticalArrangement = Arrangement.Center) {
        Text(name, style = MaterialTheme.typography.displayMedium, color = Lumio.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(2.dp))
        Text(detail, style = MaterialTheme.typography.titleMedium, color = Lumio.TextTertiary, maxLines = 1)
    }
}

@Composable
fun rememberMarks(): Marks {
    val prefs = LumioApp.repo.prefs
    val favorites by prefs.favorites.collectAsState()
    val history by prefs.history.collectAsState()
    val counts by prefs.episodeCounts.collectAsState()
    return remember(favorites, history, counts) { Marks(favorites, history, counts) }
}

/** « 13457 » → « 13 457 ». */
fun formatCount(n: Int): String = java.text.NumberFormat.getIntegerInstance(java.util.Locale.FRANCE).format(n)

@Composable
fun ProgressLine(progress: Float, modifier: Modifier = Modifier, color: Color = Lumio.TextPrimary) {
    Box(modifier.height(4.dp).clip(CircleShape).background(Color(0x33FFFFFF))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(progress.coerceIn(0f, 1f)).clip(CircleShape).background(color))
    }
}

@Composable
fun LiveBadge(modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(Lumio.Live))
        Spacer(Modifier.width(7.dp))
        Text("EN DIRECT", style = MaterialTheme.typography.labelSmall, color = Lumio.TextPrimary)
    }
}

/** Petit intitulé en capitales espacées, comme la date de l'accueil. */
@Composable
fun Overline(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), style = MaterialTheme.typography.labelSmall, color = Lumio.TextTertiary, maxLines = 1, modifier = modifier)
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.headlineSmall, color = Lumio.TextPrimary, maxLines = 1, modifier = modifier)
}

@Composable
fun CenterMessage(title: String, subtitle: String? = null) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.displaySmall, color = Lumio.TextPrimary)
        if (subtitle != null) {
            Spacer(Modifier.height(8.dp))
            Text(subtitle, style = MaterialTheme.typography.bodyLarge, color = Lumio.TextSecondary, textAlign = TextAlign.Center)
        }
    }
}

/** Assombrit une image de fond pour garder le texte lisible à gauche et en bas. */
@Composable
fun BackdropScrim() {
    Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color.Black, 0.45f to Color(0xC7000000), 1f to Color(0x1F000000))))
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color.Black)))
}

fun formatTime(ms: Long): String = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(ms))

/** « 8.255 » → « ★ 8,3 » ; rien si la note est absente ou nulle. */
fun formatRating(rating: String?): String? =
    rating?.trim()?.replace(',', '.')?.toFloatOrNull()?.takeIf { it > 0f }?.let { "★ " + "%.1f".format(java.util.Locale.getDefault(), it) }

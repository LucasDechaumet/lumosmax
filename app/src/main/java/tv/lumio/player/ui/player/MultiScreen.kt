package tv.lumio.player.ui.player

import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import tv.lumio.player.LumioApp
import tv.lumio.player.R
import tv.lumio.player.data.Category
import tv.lumio.player.data.Channel
import tv.lumio.player.data.SubtitleMode
import tv.lumio.player.data.Variants
import tv.lumio.player.ui.Navigator
import tv.lumio.player.ui.Route
import tv.lumio.player.ui.components.*
import tv.lumio.player.ui.live.toPlayable
import tv.lumio.player.ui.theme.Lumio

/** Le décodeur matériel des TV d'entrée de gamme refuse une quatrième vidéo. */
private const val HARDWARE_TILES = 3

private const val SEPARATOR = "   ·   "

private fun rect(x: Int, y: Int, w: Int) = DpRect(x.dp, y.dp, (x + w).dp, (y + w * 9 / 16).dp)

/** Quatre écrans : une mosaïque égale. */
private val mosaic = listOf(rect(12, 4, 464), rect(484, 4, 464), rect(12, 275, 464), rect(484, 275, 464))

/** Place de l'aide : là où aucune petite fenêtre ne la recouvre. */
private fun hintPlace(windows: List<Corner>): Alignment = when {
    windows.none { it.bottom } -> Alignment.BottomCenter
    windows.all { it.bottom } -> Alignment.TopCenter
    windows.first { it.bottom }.right -> Alignment.BottomStart
    else -> Alignment.BottomEnd
}

private data class Corner(val right: Boolean, val bottom: Boolean) {
    /** Fenêtre de largeur [width] posée dans ce coin, à [margin] des bords. */
    fun place(width: Int, margin: Int) =
        rect(if (right) 960 - width - margin else margin, if (bottom) 540 - width * 9 / 16 - margin else margin, width)
}

/** Place de chaque écran : à deux, le principal remplit tout ; à trois, il occupe 85 % depuis son coin. */
private fun placeOf(slot: Int, count: Int, corners: List<Corner>): DpRect = when {
    count > 3 -> mosaic[slot]
    slot == 0 -> if (count == 3) corners[0].place(816, 0) else rect(0, 0, 960)
    else -> corners[slot].place(if (count == 3) 272 else 300, if (count == 3) 14 else 28)
}

/**
 * Jusqu'à quatre chaînes à la fois ; [channels] suit l'ordre des places, la première est l'écran principal.
 * À deux ou trois, il garde toutes les commandes du lecteur ; la flèche du haut atteint une petite fenêtre,
 * que les flèches déplacent, qu'OK met en grand et qu'OK maintenu permet de changer ou de supprimer.
 * À quatre : une mosaïque, le son suit la sélection.
 */
@Composable
fun MultiScreen(channels: SnapshotStateList<Channel>, nav: Navigator) {
    val repo = LumioApp.repo
    val ui = remember { ControlsState(repo.prefs.subtitleMode).apply { overlay = false } }
    // Coins de l'écran principal (utile à trois), puis des deux petites fenêtres : toujours différents.
    var corners by remember {
        val c = Corner(repo.prefs.pipRight, repo.prefs.pipBottom)
        mutableStateOf(listOf(Corner(!c.right, !c.bottom), c, Corner(c.right, !c.bottom)))
    }
    var active by remember { mutableIntStateOf(0) }
    var picking by remember { mutableIntStateOf(if (channels.size < 2) channels.size else -1) } // place à remplir, -1 si aucune
    var menu by remember { mutableIntStateOf(-1) }
    var selected by remember { mutableIntStateOf(0) } // petite fenêtre sous le curseur, 0 : écran principal
    var foreground by remember { mutableStateOf(true) }
    var hint by remember { mutableIntStateOf(1) } // change quand la disposition change : l'aide s'affiche quelques secondes
    val focus = remember { FocusRequester() }
    val controllers = remember { mutableStateMapOf<String, PlayerController>() }
    val floating = channels.size <= 3
    val main = channels.firstOrNull()
    val busy = picking >= 0 || menu >= 0

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_STOP) foreground = false
            if (e == Lifecycle.Event.ON_START) foreground = true
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(floating, channels.size, busy, selected) { if (!busy && !ui.overlay && ui.panel == Panel.NONE) focus.requestWhenReady() }
    LaunchedEffect(hint, busy) { if (hint > 0 && !busy) { delay(5_000); hint = 0 } }
    // Sans appui, le curseur revient à l'écran principal.
    LaunchedEffect(selected, ui.interaction, busy) { if (selected > 0 && !busy) { delay(12_000); selected = 0 } }
    // Seul l'écran principal cherche et traduit ses sous-titres.
    LaunchedEffect(main?.id, floating, controllers.size) {
        controllers.forEach { (id, c) -> if (!floating || id != main?.id) { c.subtitlesWanted = false; c.subtitles.translationEnabled = false } }
    }

    fun fullScreen(ch: Channel, comeBack: Boolean) {
        controllers.values.forEach { it.stop() } // libère les connexions avant d'ouvrir le lecteur
        val all = repo.library.value.channels
        val route = Route.Player(all.map { it.toPlayable() }, all.indexOfFirst { it.id == ch.id }.coerceAtLeast(0))
        if (comeBack) nav.push(route) else nav.replaceTop(route)
    }
    fun promote(slot: Int) { val old = channels[0]; channels[0] = channels[slot]; channels[slot] = old; selected = 0; hint++ }
    fun close(slot: Int) {
        if (channels.size == 2) { fullScreen(channels[1 - slot], comeBack = false); return }
        // La petite fenêtre restante garde son coin.
        if (channels.size == 3 && slot == 1) {
            corners = listOf(corners[0], corners[2], corners[1])
            repo.prefs.pipRight = corners[1].right; repo.prefs.pipBottom = corners[1].bottom
        }
        channels.removeAt(slot); active = 0; selected = 0; hint++
    }
    /** Pose l'écran déplacé dans un coin ; celui qui l'occupait prend sa place. */
    fun move(to: Corner) {
        val from = corners[selected]
        corners = corners.mapIndexed { i, c -> if (i == selected) to else if (c == to) from else c }
        repo.prefs.pipRight = corners[1].right; repo.prefs.pipBottom = corners[1].bottom
    }
    fun zap(delta: Int) {
        val all = repo.library.value.channels
        if (all.size <= channels.size) return
        var i = all.indexOfFirst { it.id == main?.id }
        do i = (i + delta + all.size) % all.size while (channels.any { it.id == all[i].id })
        channels[0] = all[i]
        ui.overlay = true
    }

    BackHandler(selected > 0 || ui.overlay || ui.panel != Panel.NONE) {
        if (selected > 0) selected = 0 else if (ui.panel != Panel.NONE) ui.panel = Panel.NONE else ui.overlay = false
    }

    var held by remember { mutableStateOf(false) }
    fun onKey(e: KeyEvent): Boolean {
        val down = e.type == KeyEventType.KeyDown
        val first = down && e.nativeKeyEvent.repeatCount == 0
        val ok = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
        if (down) ui.interaction = System.currentTimeMillis()
        if (ui.panel != Panel.NONE) return false
        when (e.key) {
            Key.MediaPlayPause -> { if (first) controllers[main?.id]?.togglePlay(); return true }
            Key.ChannelUp -> { if (first) zap(+1); return true }
            Key.ChannelDown -> { if (first) zap(-1); return true }
        }
        if (selected > 0) {
            // Curseur sur une petite fenêtre
            if (ok) {
                // Le menu s'ouvre dès que l'appui devient long, sans attendre le relâchement.
                if (first) held = false
                else if (down) { if (!held) { held = true; menu = selected } }
                else if (held) held = false
                else promote(selected)
                return true
            }
            val c = corners[selected]
            val to = when (e.key) {
                Key.DirectionLeft -> c.copy(right = false)
                Key.DirectionRight -> c.copy(right = true)
                Key.DirectionUp -> c.copy(bottom = false)
                Key.DirectionDown -> c.copy(bottom = true)
                else -> return false
            }
            // Déjà contre ce bord : à trois écrans, le curseur passe à l'autre petite fenêtre.
            if (first) if (to != c) move(to) else if (channels.size == 3) selected = 3 - selected
            return true
        }
        // Curseur sur l'écran principal
        if (e.key == Key.DirectionUp) {
            if (first && channels.size > 1) { ui.overlay = false; selected = 1 }
            return true
        }
        if (ui.overlay) return false
        if (ok) { if (!down) ui.overlay = true; return true }
        if (e.key == Key.DirectionDown || e.key == Key.DirectionLeft || e.key == Key.DirectionRight || e.key == Key.Menu) {
            if (first) ui.overlay = true
            return true
        }
        return false
    }

    Box(Modifier.fillMaxSize().background(Color.Black).then(if (floating) Modifier.focusRequester(focus).onPreviewKeyEvent(::onKey).focusable() else Modifier)) {
        // Parcours dans un ordre fixe : échanger deux places ne recrée ni ne déplace les lecteurs.
        channels.sortedBy { it.id }.forEach { ch ->
            key(ch.id) {
                val slot = channels.indexOf(ch)
                val small = floating && slot > 0
                val r = placeOf(slot, channels.size, corners)
                // Une petite fenêtre du bas remonte au-dessus des commandes quand elles s'affichent.
                val top = if (small && ui.overlay && corners[slot].bottom) minOf(r.top, 334.dp - r.height) else r.top
                val x by animateDpAsState(r.left, tween(320), label = "x")
                val y by animateDpAsState(top, tween(320), label = "y")
                val w by animateDpAsState(r.width, tween(320), label = "w")
                val shape = RoundedCornerShape(14.dp)
                Box(
                    Modifier.zIndex(if (small) 1f else 0f).offset(x, y).size(w, w * 9 / 16)
                        .then(if (small) Modifier.clip(shape).border(1.dp, Color(0x59FFFFFF), shape) else Modifier),
                ) {
                    StreamTile(
                        ch, light = slot >= HARDWARE_TILES, audible = slot == if (floating) 0 else active, playing = foreground, controllers = controllers,
                        label = !floating || slot == selected && small || (small && (hint > 0 || ui.overlay)),
                        resizeMode = if (floating && slot == 0) ui.resizeMode else AspectRatioFrameLayout.RESIZE_MODE_FIT,
                        subtitles = floating && slot == 0 && ui.subMode != SubtitleMode.OFF,
                        modifier = if (!floating && slot == active.coerceAtMost(channels.lastIndex)) Modifier.focusRequester(focus) else Modifier,
                        onFocus = { active = slot }, onClick = if (floating) null else ({ menu = slot }),
                    )
                    if (small && slot == selected) Box(Modifier.matchParentSize().border(3.dp, Color.White, shape))
                }
            }
        }
        if (floating && main != null) controllers[main.id]?.let { c ->
            val r = placeOf(0, channels.size, corners)
            // Les commandes passent au-dessus des petites fenêtres.
            Box(Modifier.fillMaxSize().zIndex(2f)) {
                key(c) {
                    PlayerControls(
                        ui, c, main.toPlayable(), focus, enabled = !busy && selected == 0,
                        subtitleArea = Modifier.offset(r.left, r.top).size(r.width, r.height),
                        clock = (1 until channels.size).none { corners[it] == Corner(right = true, bottom = false) },
                        onNext = null, onMulti = { ui.overlay = false; picking = channels.size },
                    )
                }
            }
        }
        AnimatedVisibility(
            floating && channels.size > 1 && !busy && !ui.overlay && ui.panel == Panel.NONE && (selected > 0 || hint > 0), enter = fadeIn(), exit = fadeOut(),
            modifier = Modifier.zIndex(3f).align(hintPlace(corners.subList(1, channels.size.coerceIn(1, 3)))).padding(24.dp),
        ) {
            Text(
                if (selected > 0) "Flèches : déplacer" + SEPARATOR + "OK : mettre en grand" + SEPARATOR + "OK maintenu : changer ou supprimer"
                else "OK : commandes" + SEPARATOR + "Flèche du haut : petite fenêtre",
                style = MaterialTheme.typography.labelLarge, color = Color.White, modifier = Modifier.glassPanel(20.dp).padding(horizontal = 20.dp, vertical = 10.dp),
            )
        }
    }

    if (menu >= 0) channels.getOrNull(menu)?.let { ch ->
        ChoiceDialog(
            ch.name, listOfNotNull(("full" to "Plein écran").takeIf { !floating }, "change" to "Changer de chaîne", "remove" to "Supprimer l'écran"), null, left = true,
            onDismiss = { menu = -1 }) { choice ->
            val i = menu
            menu = -1
            when (choice) {
                "full" -> fullScreen(ch, comeBack = true)
                "change" -> picking = i
                "remove" -> close(i)
            }
        }
    }
    if (picking >= 0) ChannelPicker({
        picking = -1
        // Rien choisi : une seule chaîne n'a pas besoin du multi-écran.
        if (channels.isEmpty()) nav.pop() else if (channels.size == 1) fullScreen(channels[0], comeBack = false)
    }) { ch ->
        val i = picking
        if (channels.none { it.id == ch.id }) {
            picking = -1
            if (i < channels.size) channels[i] = ch else channels.add(ch)
            active = i; hint++
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun StreamTile(
    channel: Channel, light: Boolean, audible: Boolean, playing: Boolean, controllers: MutableMap<String, PlayerController>, label: Boolean,
    resizeMode: Int, subtitles: Boolean,
    modifier: Modifier, onFocus: () -> Unit, onClick: (() -> Unit)?,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val controller = remember { PlayerController(
            context, scope, light = true,
            softwareVideo = light, audioLanguage = LumioApp.repo.prefs.audioLanguage, subtitleLanguage = { LumioApp.repo.prefs.targetLanguage },
        )
    }
    val error by controller.error.collectAsState()
    val buffering by controller.buffering.collectAsState()
    val imageCues by controller.imageCues.collectAsState()
    var focused by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        controllers[channel.id] = controller
        onDispose { if (controllers[channel.id] === controller) controllers.remove(channel.id); controller.release() }
    }
    LaunchedEffect(playing) {
        if (!playing) { controller.stop(); return@LaunchedEffect }
        val all = LumioApp.repo.library.value.channels
        // Une vignette n'a pas besoin de la pleine qualité : version légère si elle existe.
        val lighter = withContext(Dispatchers.Default) { Variants.lighter(channel, all) }
        val source = if (light) lighter.lastOrNull() ?: channel else channel
        var rest = if (light) emptyList() else lighter
        controller.onWeakNetwork = { rest.firstOrNull()?.let { rest = rest.drop(1); controller.play(it.toPlayable()) } }
        if (controllers.size > 1) delay(400) // laisse le premier flux s'ouvrir
        controller.play(source.toPlayable())
    }
    LaunchedEffect(audible) { controller.player.volume = if (audible) 1f else 0f }

    Box(
        modifier.fillMaxSize().onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocus() }
            .then(if (onClick != null) Modifier.clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClick) else Modifier)
            .background(Lumio.Elevated),
    ) {
        AndroidView(
            factory = { ctx ->
                (LayoutInflater.from(ctx).inflate(R.layout.tile_player, FrameLayout(ctx), false) as PlayerView).apply {
                    isFocusable = false; descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                    subtitleView?.visibility = android.view.View.GONE
                    keepScreenOn = true
                    player = controller.player
                }
            },
            update = {
                it.resizeMode = resizeMode
                it.subtitleView?.visibility = if (subtitles && imageCues) android.view.View.VISIBLE else android.view.View.GONE
            },
            modifier = Modifier.fillMaxSize(),
        )
        if (error != null) Text(error!!, style = MaterialTheme.typography.bodySmall, color = Lumio.TextSecondary, textAlign = TextAlign.Center, modifier = Modifier.align(Alignment.Center).padding(24.dp))
        else if (buffering) Box(Modifier.align(Alignment.Center)) { Spinner() }
        if (label) Row(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xB3000000)))).padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (audible) { Icon(Icons.AutoMirrored.Rounded.VolumeUp, "Son actif", Modifier.size(16.dp), tint = Color.White); Spacer(Modifier.width(8.dp)) }
            Text(channel.name, style = MaterialTheme.typography.labelLarge, color = if (audible) Color.White else Lumio.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (focused) Box(Modifier.matchParentSize().border(3.dp, Color.White))
    }
}

/** Choix d'une chaîne : catégories à gauche, chaînes à droite. */
@Composable
private fun ChannelPicker(onDismiss: () -> Unit, onPick: (Channel) -> Unit) {
    val lib by LumioApp.repo.library.collectAsState()
    val marks = rememberMarks()
    val categories = remember(lib) {
        listOfNotNull(
            Category("r", "Vues récemment").takeIf { marks.recentIds("ch:").isNotEmpty() },
            Category("f", "Favoris").takeIf { marks.favorites.any { it.startsWith("ch:") } },
        ) + lib.liveCategories
    }
    var selected by remember { mutableStateOf(categories.firstOrNull()?.id ?: "") }
    val list = remember(selected, lib) {
        when (selected) {
            "r" -> marks.recentIds("ch:").mapNotNull { id -> lib.channels.firstOrNull { it.id == id } }
            "f" -> lib.channels.filter { "ch:${it.id}" in marks.favorites }
            else -> lib.channels.filter { it.categoryId == selected }
        }
    }
    val state = rememberLazyListState()
    LaunchedEffect(selected) { state.scrollToItem(0) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestWhenReady() }
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false)) {
        Row(Modifier.fillMaxSize().padding(24.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            LazyColumn(Modifier.width(300.dp).fillMaxHeight().glassPanel(), contentPadding = PaddingValues(12.dp)) {
                items(categories, key = { it.id }) { c ->
                    ListRow(c.name, { selected = c.id }, selected = c.id == selected, modifier = if (c.id == categories.first().id) Modifier.focusRequester(focus) else Modifier)
                }
            }
            LazyColumn(Modifier.width(420.dp).fillMaxHeight().glassPanel(), state = state, contentPadding = PaddingValues(12.dp)) {
                items(list, key = { it.id }) { ch -> ListRow(ch.name, { onPick(ch) }, leading = { ChannelLogo(ch.logo, size = 28.dp) }) }
            }
        }
    }
}

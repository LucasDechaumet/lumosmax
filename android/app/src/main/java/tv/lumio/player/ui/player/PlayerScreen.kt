package tv.lumio.player.ui.player

import android.view.KeyEvent as AKeyEvent
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.activity.compose.BackHandler
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import tv.lumio.player.LumioApp
import tv.lumio.player.data.Channel
import tv.lumio.player.data.NetworkMode
import tv.lumio.player.data.Playable
import tv.lumio.player.data.SubtitleMode
import tv.lumio.player.data.Variants
import tv.lumio.player.ui.components.*
import tv.lumio.player.ui.theme.Lumio

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(queue: List<Playable>, startIndex: Int, onExit: () -> Unit, onMulti: (Channel) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = LumioApp.repo
    val prefs = repo.prefs
    val controller = remember { PlayerController(context, scope, prefs.networkMode, prefs.dolbyPassthrough, audioLanguage = prefs.audioLanguage, subtitleLanguage = { prefs.targetLanguage }) }
    val skip = remember { prefs.skipSeconds * 1000L }

    var index by remember { mutableIntStateOf(startIndex) }
    val item = queue[index]
    val ui = remember { ControlsState(prefs.subtitleMode) }
    var overlay by ui::overlay
    var panel by ui::panel
    var interaction by ui::interaction
    var subMode by ui::subMode
    var digits by remember { mutableStateOf("") }

    val error by controller.error.collectAsState()
    val buffering by controller.buffering.collectAsState()
    val subStatus by controller.subtitles.status.collectAsState()
    val imageCues by controller.imageCues.collectAsState()
    val forcedOnly by controller.forcedOnly.collectAsState()

    val rootFocus = remember { FocusRequester() }

    var notice by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(notice) { if (notice != null) { delay(5_000); notice = null } }

    /** Mémorise l'avancement ; l'épisode ou le film est marqué « vu » une fois au générique. */
    fun save(ended: Boolean = false) {
        val now = queue[index]
        val key = now.key ?: return
        if (now.isLive) return
        val duration = controller.player.duration
        prefs.record(key, if (ended) duration else controller.player.currentPosition, duration)
    }
    fun exit() { save(); controller.stop(); onExit() }

    // Lance la lecture à chaque changement de chaîne / épisode
    LaunchedEffect(index) {
        overlay = true; interaction = System.currentTimeMillis()
        val mode = prefs.networkMode
        if (!item.isLive) {
            controller.onWeakNetwork = { notice = "Connexion lente : la vidéo prend de l'avance avant de continuer" }
            controller.play(item, prefs.resumePosition(item.key, item.url))
            while (true) { delay(15_000); if (controller.player.isPlaying) save() }
        }
        val channels = repo.library.value.channels
        val channel = channels.firstOrNull { it.id == item.channelId }
        // Versions plus légères de la même chaîne, utilisées si le débit ne suit pas.
        var lighter = if (channel == null || mode == NetworkMode.MAX) emptyList() else withContext(Dispatchers.Default) { Variants.lighter(channel, channels) }
        fun switchTo(v: Channel) { controller.play(item.copy(url = v.url)); notice = "Qualité allégée : ${Variants.label(v)}" }
        controller.onWeakNetwork = {
            val next = lighter.firstOrNull()
            if (next != null) { lighter = lighter.drop(1); switchTo(next) } else notice = "Connexion lente"
        }
        if (mode == NetworkMode.ECO && lighter.isNotEmpty()) { val v = lighter.last(); lighter = emptyList(); switchTo(v) } else controller.play(item)
        delay(8_000) // un simple passage en zappant ne compte pas comme une lecture
        item.key?.let { prefs.record(it, 0, 0) }
    }
    controller.onEnded = { save(ended = true); if (index < queue.lastIndex && prefs.autoNext) index++ else { controller.stop(); onExit() } }

    // Application en arrière-plan : on coupe le flux et le son, puis on reprend au retour.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        var stopped = false
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) { save(); controller.stop(); stopped = true }
            if (event == Lifecycle.Event.ON_START && stopped) { stopped = false; controller.resumeAfterStop() }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    // Saisie d'un numéro de chaîne avec les touches 0-9
    LaunchedEffect(digits) {
        if (digits.isEmpty()) return@LaunchedEffect
        delay(1_500)
        val n = digits.toIntOrNull()
        val target = queue.indexOfFirst { it.subtitle == "$n" }
        if (target >= 0) index = target
        digits = ""
    }

    DisposableEffect(Unit) { onDispose { controller.release() } }

    BackHandler {
        when {
            panel != Panel.NONE -> panel = Panel.NONE
            overlay -> overlay = false
            else -> exit()
        }
    }

    fun zap(delta: Int) {
        if (queue.size < 2) return
        save()
        index = (index + delta + queue.size) % queue.size
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocus)
            .focusable()
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                interaction = System.currentTimeMillis()
                val code = e.nativeKeyEvent.keyCode
                // Touches valables partout
                when (code) {
                    AKeyEvent.KEYCODE_CHANNEL_UP -> { zap(+1); return@onPreviewKeyEvent true }
                    AKeyEvent.KEYCODE_CHANNEL_DOWN -> { zap(-1); return@onPreviewKeyEvent true }
                    AKeyEvent.KEYCODE_CAPTIONS -> { subMode = SubtitleMode.entries[(subMode.ordinal + 1) % 4]; return@onPreviewKeyEvent true }
                    AKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { controller.togglePlay(); return@onPreviewKeyEvent true }
                }
                if (code in AKeyEvent.KEYCODE_0..AKeyEvent.KEYCODE_9 && item.isLive) {
                    digits += (code - AKeyEvent.KEYCODE_0).toString(); return@onPreviewKeyEvent true
                }
                // Haut / Bas changent de chaîne, que les commandes soient affichées ou non.
                if (item.isLive && panel == Panel.NONE && error == null && (e.key == Key.DirectionUp || e.key == Key.DirectionDown)) {
                    if (e.nativeKeyEvent.repeatCount == 0) zap(if (e.key == Key.DirectionUp) +1 else -1)
                    return@onPreviewKeyEvent true
                }
                if (overlay || panel != Panel.NONE) return@onPreviewKeyEvent false
                // Contrôles masqués : raccourcis
                when (e.key) {
                    Key.DirectionUp -> { overlay = true; true }
                    Key.DirectionDown -> { overlay = true; true }
                    Key.DirectionLeft -> { if (item.isLive) overlay = true else controller.seekBy(-skip); true }
                    Key.DirectionRight -> { if (item.isLive) overlay = true else controller.seekBy(skip); true }
                    Key.DirectionCenter, Key.Enter, Key.Menu, Key.Info -> { overlay = true; true }
                    else -> false
                }
            },
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    useController = false
                    isFocusable = false
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    subtitleView?.visibility = android.view.View.GONE // on dessine nos propres sous-titres
                    player = controller.player
                    setKeepContentOnPlayerReset(true)
                    keepScreenOn = true
                }
            },
            update = {
                it.resizeMode = ui.resizeMode
                // Les sous-titres en images sont dessinés par le lecteur ; le texte, par nous.
                it.subtitleView?.visibility = if (imageCues && (subMode != SubtitleMode.OFF || forcedOnly)) android.view.View.VISIBLE else android.view.View.GONE
            },
            modifier = Modifier.fillMaxSize(),
        )

        if (buffering && error == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Spinner() }
        }

        (subStatus ?: notice)?.let {
            Text(
                it, style = MaterialTheme.typography.bodySmall, color = Lumio.TextSecondary,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 28.dp).glassPanel(20.dp).padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }

        if (digits.isNotEmpty()) {
            Text(
                digits, style = MaterialTheme.typography.displayMedium, color = Color.White,
                modifier = Modifier.align(Alignment.TopEnd).padding(48.dp).glassPanel(20.dp).padding(horizontal = 24.dp, vertical = 10.dp),
            )
        }

        error?.let { msg ->
            Column(
                Modifier.align(Alignment.Center).glassPanel().padding(36.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("Lecture impossible", style = MaterialTheme.typography.headlineMedium, color = Lumio.TextPrimary)
                Spacer(Modifier.height(10.dp))
                Text(msg, style = MaterialTheme.typography.bodyLarge, color = Lumio.TextSecondary, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 520.dp))
                Spacer(Modifier.height(22.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Pill("Réessayer", { controller.retry() }, icon = Icons.Rounded.Refresh, prominent = true)
                    if (queue.size > 1) Pill("Suivant", { zap(+1) }, selected = true)
                }
            }
        }

        PlayerControls(
            ui, controller, item, rootFocus,
            onNext = if (queue.size > 1 && !item.isLive && index < queue.lastIndex) ({ zap(+1) }) else null,
            onMulti = repo.library.value.channels.firstOrNull { it.id == item.channelId }?.let { ch -> { controller.stop(); onMulti(ch) } },
        )
    }
}

@Composable
internal fun Spinner() {
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "spin")
    val angle by t.animateFloat(0f, 360f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(900, easing = androidx.compose.animation.core.LinearEasing)), label = "a")
    androidx.compose.foundation.Canvas(Modifier.size(44.dp)) {
        drawArc(Color.White, angle, 280f, false, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 4.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round))
    }
}

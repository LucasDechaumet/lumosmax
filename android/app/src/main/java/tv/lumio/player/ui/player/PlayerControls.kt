package tv.lumio.player.ui.player

import android.view.KeyEvent as AKeyEvent
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import tv.lumio.player.LumioApp
import tv.lumio.player.data.Playable
import tv.lumio.player.data.Programme
import tv.lumio.player.data.SubtitleMode
import tv.lumio.player.subtitles.Languages
import tv.lumio.player.ui.components.*
import tv.lumio.player.ui.theme.Lumio
import tv.lumio.player.ui.theme.Outfit

enum class Panel { NONE, SUBTITLES, AUDIO }

/** Ce que montrent les commandes du lecteur. */
class ControlsState(subtitles: SubtitleMode) {
    var overlay by mutableStateOf(true)
    var panel by mutableStateOf(Panel.NONE)
    /** Heure du dernier appui : les commandes s'effacent quelques secondes après. */
    var interaction by mutableLongStateOf(0L)
    var subMode by mutableStateOf(subtitles)
    var resizeMode by mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT)
}

/**
 * Commandes d'une lecture (pause, sous-titres, audio, format…), en plein écran comme pour l'écran principal
 * du multi-écran. [root] reçoit la télécommande quand elles sont masquées ; [enabled] : faux si un autre panneau est ouvert.
 */
@OptIn(UnstableApi::class)
@Composable
fun BoxScope.PlayerControls(
    ui: ControlsState, controller: PlayerController, item: Playable, root: FocusRequester, enabled: Boolean = true,
    subtitleArea: Modifier = Modifier.fillMaxSize(), clock: Boolean = true, onNext: (() -> Unit)?, onMulti: (() -> Unit)?,
) {
    val prefs = LumioApp.repo.prefs
    val skip = remember { prefs.skipSeconds * 1000L }
    var overlay by ui::overlay
    var panel by ui::panel
    var interaction by ui::interaction
    var subMode by ui::subMode
    var resizeMode by ui::resizeMode
    val overlayFocus = remember { FocusRequester() }
    val line by controller.subtitles.line.collectAsState()
    val forcedOnly by controller.forcedOnly.collectAsState()
    val textTracks by controller.textTracks.collectAsState()
    val audioTracks by controller.audioTracks.collectAsState()

    LaunchedEffect(subMode, controller) {
        prefs.subtitleMode = subMode
        controller.subtitlesWanted = subMode != SubtitleMode.OFF
        controller.subtitles.translationEnabled = subMode == SubtitleMode.TRANSLATED || subMode == SubtitleMode.BOTH
        controller.subtitles.targetLanguage = prefs.targetLanguage
    }
    LaunchedEffect(overlay, interaction, panel, controller) {
        if (overlay && panel == Panel.NONE) {
            // En pause, les commandes restent affichées.
            do delay(5_000) while (!controller.player.playWhenReady)
            overlay = false
        }
    }
    LaunchedEffect(overlay, panel, enabled) {
        if (!enabled) return@LaunchedEffect
        delay(80) // laisse le temps à l'interface d'apparaître
        val ok = runCatching { if (overlay || panel != Panel.NONE) overlayFocus.requestFocus() else root.requestFocus() }.isSuccess
        if (!ok) runCatching { root.requestFocus() }
    }

    Box(subtitleArea) {
        SubtitleOverlay(if (forcedOnly) SubtitleMode.ORIGINAL else subMode, line?.original, line?.translated, prefs.subtitleSize, prefs.subtitleBackground, raised = overlay, modifier = Modifier.align(Alignment.BottomCenter))
    }

    AnimatedVisibility(overlay && panel == Panel.NONE, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
        InfoOverlay(
            item = item,
            controller = controller,
            skip = skip,
            focus = overlayFocus,
            subMode = subMode,
            resizeMode = resizeMode,
            onSubtitles = { panel = Panel.SUBTITLES },
            onAudio = { panel = Panel.AUDIO },
            onResize = {
                resizeMode = when (resizeMode) {
                    AspectRatioFrameLayout.RESIZE_MODE_FIT -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                    else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                }
            },
            clock = clock,
            onNext = onNext,
            onMulti = onMulti,
            onInteract = { interaction = System.currentTimeMillis() },
        )
    }

    AnimatedVisibility(
        panel != Panel.NONE,
        enter = slideInHorizontally { it } + fadeIn(), exit = slideOutHorizontally { it } + fadeOut(),
        modifier = Modifier.align(Alignment.CenterEnd),
    ) {
        SidePanel(Modifier) {
            when (panel) {
                Panel.SUBTITLES -> {
                    PanelHeader("Sous-titres")
                    SubtitleMode.entries.forEachIndexed { i, m ->
                        ListRow(m.label, { subMode = m }, selected = subMode == m, trailing = if (subMode == m) "✓" else null,
                            modifier = if (i == 0) Modifier.focusRequester(overlayFocus) else Modifier)
                    }
                    PanelHeader("Piste")
                    if (textTracks.isEmpty()) {
                        Text(
                            if (item.isLive) "Cette chaîne ne diffuse pas de sous-titres." else "Cette vidéo ne contient pas de sous-titres complets.",
                            style = MaterialTheme.typography.bodySmall, color = Lumio.TextTertiary, modifier = Modifier.padding(16.dp),
                        )
                    } else textTracks.forEach { t ->
                        ListRow(t.label, { controller.selectText(t); if (subMode == SubtitleMode.OFF) subMode = SubtitleMode.ORIGINAL },
                            selected = t.selected, trailing = if (t.selected) "✓" else null)
                    }
                    PanelHeader("Traduire vers")
                    var target by remember { mutableStateOf(prefs.targetLanguage) }
                    Languages.targets.forEach { (code, name) ->
                        ListRow(name, { target = code; prefs.targetLanguage = code; controller.subtitles.targetLanguage = code },
                            selected = code == target, trailing = if (code == target) "✓" else null)
                    }
                }
                Panel.AUDIO -> {
                    PanelHeader("Audio")
                    if (audioTracks.isEmpty()) Text("Une seule piste audio", color = Lumio.TextTertiary, modifier = Modifier.padding(16.dp))
                    audioTracks.forEachIndexed { i, t ->
                        ListRow(t.label, { controller.selectAudio(t) }, selected = t.selected, trailing = if (t.selected) "✓" else null,
                            modifier = if (i == 0) Modifier.focusRequester(overlayFocus) else Modifier)
                    }
                }
                Panel.NONE -> Unit
            }
        }
    }
}

/** Style des sous-titres, partagé avec l'aperçu des Réglages. */
fun subtitleStyle(size: Int): TextStyle {
    val base = when (size) { 0 -> 22.sp; 2 -> 34.sp; else -> 28.sp }
    return TextStyle(fontFamily = Outfit, fontSize = base, fontWeight = FontWeight.Medium, color = Color.White, textAlign = TextAlign.Center, shadow = Shadow(Color.Black, blurRadius = 8f), lineHeight = base * 1.25f)
}

@Composable
private fun SubtitleOverlay(mode: SubtitleMode, original: String?, translated: String?, size: Int, background: Boolean, raised: Boolean, modifier: Modifier) {
    if (mode == SubtitleMode.OFF || original.isNullOrBlank()) return
    val primary = subtitleStyle(size)
    val base = primary.fontSize
    val secondary = primary.copy(fontSize = base * 0.82f, color = Color(0xFFFFE27A), fontWeight = FontWeight.Normal)

    Column(
        modifier.padding(bottom = if (raised) 190.dp else 56.dp, start = 120.dp, end = 120.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val lines = when (mode) {
            SubtitleMode.ORIGINAL -> listOf(original to primary)
            SubtitleMode.TRANSLATED -> listOf((translated ?: original) to primary)
            SubtitleMode.BOTH -> listOfNotNull(translated?.let { it to primary }, original to (if (translated != null) secondary else primary))
            SubtitleMode.OFF -> emptyList()
        }
        lines.forEach { (text, style) ->
            Text(
                text, style = style,
                modifier = Modifier.padding(vertical = 2.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = if (background) 0.45f else 0f)).padding(horizontal = 14.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun InfoOverlay(
    item: Playable,
    controller: PlayerController,
    skip: Long,
    focus: FocusRequester,
    subMode: SubtitleMode,
    resizeMode: Int,
    onSubtitles: () -> Unit,
    onAudio: () -> Unit,
    onResize: () -> Unit,
    clock: Boolean,
    onNext: (() -> Unit)?,
    onMulti: (() -> Unit)?,
    onInteract: () -> Unit,
) {
    val repo = LumioApp.repo
    var epg by remember(item.channelId) { mutableStateOf<List<Programme>>(emptyList()) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(true) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(item.channelId) {
        val ch = repo.library.value.channels.firstOrNull { it.id == item.channelId }
        if (ch != null) epg = repo.epgFor(ch)
    }
    LaunchedEffect(Unit) {
        while (true) {
            position = controller.player.currentPosition
            duration = controller.player.duration.coerceAtLeast(0)
            playing = controller.player.isPlaying
            now = System.currentTimeMillis()
            delay(500)
        }
    }

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.55f), 0.25f to Color.Transparent, 0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.9f)))) {
        if (clock) Text(formatTime(now), style = MaterialTheme.typography.displaySmall, color = Color.White, modifier = Modifier.align(Alignment.TopEnd).padding(horizontal = Lumio.Edge, vertical = 28.dp))

        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = Lumio.Edge, vertical = 32.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (item.isLive) { ChannelLogo(item.logo, size = 52.dp); Spacer(Modifier.width(20.dp)) }
                Column(Modifier.weight(1f)) {
                    if (item.isLive) Row(verticalAlignment = Alignment.CenterVertically) {
                        LiveBadge()
                    }
                    Text(item.title, style = MaterialTheme.typography.displayMedium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val sub = item.subtitle.takeIf { !item.isLive }
                    if (!sub.isNullOrBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(sub, style = MaterialTheme.typography.titleMedium, color = Lumio.TextSecondary, maxLines = 1)
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            if (item.isLive) {
                epg.firstOrNull { it.end > now }?.let { p ->
                    Text(p.title, style = MaterialTheme.typography.titleLarge, color = Lumio.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(formatTime(p.start), style = MaterialTheme.typography.bodySmall, color = Lumio.TextSecondary)
                        ProgressLine(p.progress(now), Modifier.weight(1f).padding(horizontal = 14.dp))
                        Text(formatTime(p.end), style = MaterialTheme.typography.bodySmall, color = Lumio.TextSecondary)
                    }
                    epg.getOrNull(epg.indexOf(p) + 1)?.let {
                        Spacer(Modifier.height(8.dp))
                        Text("Ensuite : ${it.title}", style = MaterialTheme.typography.bodyMedium, color = Lumio.TextTertiary, maxLines = 1)
                    }
                }
            } else if (duration > 0) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(clock(position), style = MaterialTheme.typography.bodySmall, color = Lumio.TextSecondary)
                    ProgressLine(position.toFloat() / duration, Modifier.weight(1f).padding(horizontal = 14.dp))
                    Text("-" + clock(duration - position), style = MaterialTheme.typography.bodySmall, color = Lumio.TextSecondary)
                }
            }
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (item.isLive) Pill("", { controller.togglePlay(); onInteract() }, icon = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, modifier = Modifier.focusRequester(focus))
                else {
                    Pill("", { controller.seekBy(-skip); onInteract() }, icon = if (skip == 30_000L) Icons.Rounded.Replay30 else Icons.Rounded.Replay10)
                    Pill("", { controller.togglePlay(); onInteract() },
                        icon = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, modifier = Modifier.focusRequester(focus))
                    Pill("", { controller.seekBy(skip); onInteract() }, icon = if (skip == 30_000L) Icons.Rounded.Forward30 else Icons.Rounded.Forward10)
                }
                Pill(
                    if (subMode == SubtitleMode.OFF) "Sous-titres" else subMode.label, onSubtitles,
                    icon = Icons.Rounded.ClosedCaption, selected = subMode != SubtitleMode.OFF,
                )
                Pill("Audio", onAudio, icon = Icons.Rounded.GraphicEq)
                Pill(
                    when (resizeMode) { AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> "Zoom"; AspectRatioFrameLayout.RESIZE_MODE_FILL -> "Étirer"; else -> "Adapter" },
                    onResize, icon = Icons.Rounded.AspectRatio,
                )
                if (onMulti != null) Pill("Multi-écran", onMulti, icon = Icons.Rounded.GridView)
                if (onNext != null) Pill("Épisode suivant", onNext, icon = Icons.Rounded.SkipNext)
            }
        }
    }
}

@Composable
private fun SidePanel(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    LazyColumn(
        modifier.padding(24.dp).fillMaxHeight().width(360.dp).glassPanel(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 18.dp),
    ) {
        item { Column { content() } }
    }
}

@Composable
private fun PanelHeader(text: String) {
    Overline(text, Modifier.padding(start = 16.dp, top = 22.dp, bottom = 8.dp))
}

private fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

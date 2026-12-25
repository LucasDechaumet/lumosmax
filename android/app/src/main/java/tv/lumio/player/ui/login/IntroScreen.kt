package tv.lumio.player.ui.login

import android.media.MediaPlayer
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import tv.lumio.player.LumioApp
import tv.lumio.player.R
import tv.lumio.player.data.LoadState
import tv.lumio.player.data.Profile
import tv.lumio.player.ui.Navigator
import tv.lumio.player.ui.Route
import tv.lumio.player.ui.components.*
import tv.lumio.player.ui.theme.Lumio
import kotlin.math.cos
import kotlin.math.sin

private const val SOUND_AT = 1_000 // le temps que la barre de son s'éveille
private const val HIT = SOUND_AT + 950f // l'éclat du sort dans intro.m4a (outils/son.py)
private const val INTRO_MS = HIT.toInt() + 1_900
private const val DONE = 100_000f
private val Light = Color(0xFFE9EBFF)

/** La baguette sort de l'ombre, un geste, « Lumos Maxima » : la pointe s'embrase et révèle le nom. */
@Composable
fun IntroScreen(nav: Navigator) {
    val context = LocalContext.current
    val repo = LumioApp.repo
    val time = remember { Animatable(0f) }
    val flood = remember { Animatable(0f) }
    val skip = remember { CompletableDeferred<Unit>() }
    val focus = remember { FocusRequester() }
    val sound = remember { if (repo.prefs.introSound) runCatching { MediaPlayer.create(context, R.raw.intro) }.getOrNull() else null }

    DisposableEffect(Unit) { onDispose { runCatching { sound?.release() } } }
    LaunchedEffect(Unit) {
        // Le dernier compte utilisé se charge déjà pendant l'animation.
        repo.prefs.activeProfile?.let { repo.preload(it) }
        focus.requestWhenReady()
        val animation = launch {
            time.animateTo(SOUND_AT.toFloat(), tween(SOUND_AT, easing = LinearEasing))
            runCatching { sound?.start() }
            // L'image attend le vrai départ du son pour rester calée dessus.
            if (sound != null) withTimeoutOrNull(500) { while (runCatching { sound.currentPosition }.getOrDefault(1) <= 0) delay(10) }
            time.animateTo(INTRO_MS.toFloat(), tween(INTRO_MS - SOUND_AT, easing = LinearEasing))
        }
        val watcher = launch { skip.await(); animation.cancel() }
        animation.join(); watcher.cancel()
        // La lumière de la baguette envahit l'écran ; la suite apparaît derrière elle (voir MainActivity).
        flood.animateTo(1f, tween(if (skip.isCompleted) 350 else 850, easing = LinearEasing))
        nav.replaceAll(if (repo.prefs.profiles.value.isEmpty()) Route.Login else Route.Profiles)
        // Passée d'un appui, l'animation s'efface avec son son au lieu de le couper net.
        if (skip.isCompleted) for (i in 9 downTo 0) { runCatching { sound?.setVolume(i / 10f, i / 10f) }; delay(50) }
    }
    Box(
        Modifier.fillMaxSize().background(Color.Black).focusRequester(focus).focusable()
            .onPreviewKeyEvent { if (it.type == KeyEventType.KeyDown) skip.complete(Unit); true },
    ) { LumosScene({ flood.value }) { time.value } }
}

/** Ouverture d'un profil, avec les solutions utiles si le serveur ne répond pas. */
@Composable
fun LoadingScreen(profile: Profile, refresh: Boolean, nav: Navigator) {
    val repo = LumioApp.repo
    val state by repo.state.collectAsState()
    var attempt by remember { mutableIntStateOf(0) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(attempt) { if (repo.open(profile, refresh).isSuccess) nav.replaceAll(Route.Home) }
    val error = (state as? LoadState.Error)?.message
    LaunchedEffect(error) { if (error != null) focus.requestWhenReady() }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        LumosScene { DONE }
        if (error == null) LoadingStep()
        else Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 36.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(error, style = MaterialTheme.typography.bodyLarge, color = Lumio.TextSecondary)
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Pill("Réessayer", { repo.clearError(); attempt++ }, prominent = true, modifier = Modifier.focusRequester(focus))
                Pill("Changer de profil", { repo.clearError(); nav.replaceAll(Route.Profiles) })
                Pill("Ajouter un compte", { repo.clearError(); nav.push(Route.Login) })
            }
        }
    }
}

@Composable
private fun BoxScope.LoadingStep() {
    val state by LumioApp.repo.state.collectAsState()
    val pulse = rememberInfiniteTransition(label = "pulse")
    val a by pulse.animateFloat(0.4f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "a")
    Text(
        (state as? LoadState.Loading)?.step ?: "", style = MaterialTheme.typography.bodyMedium, color = Lumio.TextSecondary,
        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 30.dp).alpha(a),
    )
}

private val wandShape = "M-2,0H2L6.5,272H-6.5Z M-10,276Q-10,273 -7,273H7Q10,273 10,276V278Q10,281 7,281H-7Q-10,281 -10,278Z " +
    "M-9,284H9Q15,288 15,300Q14,310 11,318L13,398Q16,404 16,412Q16,427 0,427Q-16,427 -16,412Q-16,404 -13,398L-11,318Q-14,310 -15,300Q-15,288 -9,284Z"

/** Toute l'animation est dessinée à partir du temps écoulé : rien n'est recomposé d'une image à l'autre. */
@Composable
private fun LumosScene(flood: () -> Float = { 0f }, time: () -> Float) {
    val wand = remember { PathParser().parsePathString(wandShape).toPath() }
    val rays = remember { starPath(150f, 84f, 9f) }
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.displayLarge.copy(color = Color.White)
    val name = remember { measurer.measure("Lumos Max", style) }
    Canvas(Modifier.fillMaxSize()) {
        val t = time()
        val k = 0.56.dp.toPx() // taille d'une unité du dessin
        // L'étoile (rayons compris), la baguette et le nom forment un bloc, centré dans l'écran
        val orb = 13.dp.toPx(); val gap = 16.dp.toPx()
        val star = 150 * k
        val block = star + 427 * k + gap + name.firstBaseline
        val foot = Offset(center.x, (size.height - block) / 2 + star + 427 * k)
        val lit = ramp(t, HIT - 40f, HIT + 140f)
        val gather = ramp(t, SOUND_AT - 250f, HIT)

        // Le geste : la baguette part en arrière, puis fouette vers l'avant au moment du sort
        val back = FastOutSlowInEasing.transform(ramp(t, 200f, HIT - 330f))
        val swing = FastOutSlowInEasing.transform(ramp(t, HIT - 330f, HIT + 20f))
        val settle = FastOutSlowInEasing.transform(ramp(t, HIT + 20f, HIT + 900f))
        val angle = -6f - 14f * back + 27f * swing - 7f * settle
        val rad = Math.toRadians(angle.toDouble())
        val tip = foot + Offset((sin(rad) * 427 * k).toFloat(), (-cos(rad) * 427 * k).toFloat())

        // La lumière envahit la pièce, puis se pose
        if (lit > 0f) {
            val wide = FastOutSlowInEasing.transform(ramp(t, HIT, HIT + 700f))
            val calm = 1f - 0.55f * ramp(t, HIT + 200f, HIT + 1_500f)
            glow(Color(0xFF6D74B8), tip, size.width * (0.15f + 0.5f * wide), 0.75f * calm * lit)
        }

        // Étincelles attirées par la pointe pendant l'incantation
        if (gather > 0f && t < HIT + 60f) repeat(16) { i ->
            val phase = (t / 700f + i / 16f) % 1f
            val a = i * 2.4f + t / 900f
            val r = (1 - phase) * 90.dp.toPx()
            drawCircle(Lumio.Magic, 1.2.dp.toPx(), tip + Offset(cos(a) * r, sin(a) * r), alpha = phase * gather * 0.9f)
        }

        // La baguette, éclairée par sa propre pointe
        val seen = ramp(t, 100f, 900f)
        val near = 0.22f + 0.4f * gather * gather + 0.78f * lit
        val far = 0.12f + 0.10f * gather + 0.80f * lit
        withTransform({ translate(foot.x, foot.y); rotate(angle, Offset.Zero); scale(k, k, Offset.Zero); translate(0f, -427f) }) {
            drawPath(wand, Brush.verticalGradient(listOf(grey(near), grey(far)), 0f, 427f), alpha = seen)
        }

        // La pointe : une lueur hésitante, puis l'éclat
        if (gather > 0f && lit < 1f) {
            val flicker = 0.75f + 0.25f * sin(t / 31f)
            glow(Lumio.Magic, tip, (6 + 46 * gather * gather).dp.toPx(), gather * flicker)
            glow(Color.White, tip, (2 + 9 * gather * gather).dp.toPx(), gather * flicker)
        }
        if (lit > 0f) {
            val pop = 1f + 0.9f * lit * (1f - FastOutSlowInEasing.transform(ramp(t, HIT + 60f, HIT + 750f)))
            val breath = 1f + 0.04f * sin((t - HIT) / 260f)
            glow(Lumio.Magic, tip, 88.dp.toPx() * pop * breath, 0.75f * lit)
            withTransform({ translate(tip.x, tip.y); rotate((t - HIT).coerceIn(0f, 4_000f) / 240f, Offset.Zero); scale(k * pop * breath, k * pop * breath, Offset.Zero) }) {
                drawPath(rays, Brush.radialGradient(listOf(Color.White, Color(0x66FFFFFF), Color.Transparent), Offset.Zero, 150f), alpha = lit * 0.9f)
            }
            glow(Color.White, tip, 34.dp.toPx() * pop * breath, lit)
            drawCircle(Color.White, orb * pop, tip, lit)
        }

        // Poussière de lumière projetée par l'éclat
        val burst = ramp(t, HIT, HIT + 1_900f)
        if (burst > 0f && burst < 1f) repeat(30) { i ->
            val a = i * 2.399f
            val reach = (110 + (i * 53) % 190).dp.toPx() * (1f - (1f - burst) * (1f - burst) * (1f - burst))
            val p = tip + Offset(cos(a) * reach, sin(a) * reach + 46.dp.toPx() * burst * burst)
            val twinkle = 0.6f + 0.4f * sin(t / 60f + i)
            drawCircle(Color.White, (0.8f + (i % 3) * 0.6f).dp.toPx(), p, alpha = (1f - burst) * twinkle)
        }

        // Le nom, révélé par la lumière depuis le centre
        val reveal = FastOutSlowInEasing.transform(ramp(t, HIT + 250f, HIT + 1_350f))
        if (reveal > 0f) drawText(
            name, topLeft = Offset(center.x - name.size.width / 2f, foot.y + gap),
            brush = if (reveal >= 1f) SolidColor(Color.White)
            else Brush.radialGradient(0f to Color.White, 0.6f to Color.White, 1f to Color.Transparent, center = Offset(name.size.width / 2f, 0f), radius = name.size.width * 0.95f * reveal),
        )

        // Final : la lumière grandit depuis la pointe jusqu'à remplir tout l'écran
        val f = flood()
        if (f > 0f) {
            val grow = f * f * (3 - 2 * f)
            val reach = 13.dp.toPx() + size.width * 1.6f * grow * grow
            drawCircle(Brush.radialGradient(0f to Light, (0.35f + 0.65f * grow).coerceAtMost(0.999f) to Light, 1f to Light.copy(alpha = 0f), center = tip, radius = reach), reach, tip)
            drawRect(Light, alpha = ramp(f, 0.75f, 1f))
        }

        // Un voile clair, le temps de l'éclat
        val flash = if (t < HIT) ramp(t, HIT - 70f, HIT) else 1f - ramp(t, HIT, HIT + 600f)
        if (flash > 0f) drawRect(Brush.radialGradient(listOf(Color(0xFFF1F2FF), Color(0xFF8B90D8), Color(0xFF23264A)), tip, size.width * 0.75f), alpha = 0.6f * flash * flash)
    }
}

private fun grey(v: Float) = v.coerceIn(0f, 1f).let { Color(it, it, (it * 1.06f).coerceAtMost(1f)) }

private fun ramp(t: Float, from: Float, to: Float) = ((t - from) / (to - from)).coerceIn(0f, 1f)

private fun DrawScope.glow(color: Color, center: Offset, radius: Float, alpha: Float) {
    if (radius <= 0f || alpha <= 0f) return
    drawCircle(Brush.radialGradient(listOf(color, color.copy(alpha = 0.35f), Color.Transparent), center, radius), radius, center, alpha.coerceIn(0f, 1f))
}

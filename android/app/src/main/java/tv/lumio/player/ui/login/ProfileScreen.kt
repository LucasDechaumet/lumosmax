package tv.lumio.player.ui.login

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.*
import kotlinx.coroutines.delay
import tv.lumio.player.LumioApp
import tv.lumio.player.data.Prefs
import tv.lumio.player.data.Profile
import tv.lumio.player.ui.Navigator
import tv.lumio.player.ui.Route
import tv.lumio.player.ui.components.*
import tv.lumio.player.ui.theme.Lumio

private val palettes = listOf(
    Color(0xFFFFC766) to Color(0xFFE0683C), Color(0xFF7AA8FF) to Color(0xFF3D4FD1), Color(0xFF6FE0C0) to Color(0xFF1C8C8A),
    Color(0xFFFF8FB1) to Color(0xFFB9317C), Color(0xFFC59BFF) to Color(0xFF6A3BC4), Color(0xFFB8E06A) to Color(0xFF4C8F2F),
)

@Composable
fun Avatar(name: String, color: Int, size: Dp, modifier: Modifier = Modifier) {
    val (a, b) = palettes[color.mod(palettes.size)]
    Box(modifier.size(size).clip(CircleShape).background(Brush.linearGradient(listOf(a, b))), contentAlignment = Alignment.Center) {
        val style = MaterialTheme.typography.displayLarge
        Text(name.trim().take(1).uppercase(), style = style.copy(fontSize = style.fontSize * (size.value / 104f), lineHeight = style.lineHeight * (size.value / 104f)), color = Color.White)
    }
}

/** « Qui regarde ? » : affiché à chaque démarrage. On y change, ajoute, modifie ou supprime un profil. */
@Composable
fun ProfileScreen(nav: Navigator) {
    val repo = LumioApp.repo
    val prefs = repo.prefs
    val profiles by prefs.profiles.collectAsState()
    val focus = remember { FocusRequester() }
    var locked by remember { mutableStateOf<Profile?>(null) }
    var managing by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Profile?>(null) }
    LaunchedEffect(Unit) { prefs.activeProfile?.let { repo.preload(it) }; focus.requestWhenReady() }

    fun open(p: Profile) { if (managing) editing = p else nav.replaceAll(Route.Loading(p)) }

    AmbientBackground(null) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(if (managing) "Gérer les profils" else "Qui regarde ?", style = MaterialTheme.typography.displayLarge, color = Lumio.TextPrimary)
            Spacer(Modifier.height(44.dp))
            val target = profiles.indexOfFirst { it.id == prefs.activeId }.coerceAtLeast(0)
            // Au-delà de cinq profils, les pastilles rétrécissent pour rester sur une ligne.
            val size = if (profiles.size <= 5) 120.dp else (680 / (profiles.size + 1)).dp
            Row(horizontalArrangement = Arrangement.spacedBy(if (profiles.size <= 5) 32.dp else 16.dp)) {
                profiles.forEachIndexed { i, p ->
                    ProfileBubble(p.name, size, p.pin != null, { if (p.pin == null) open(p) else locked = p }, if (i == target) Modifier.focusRequester(focus) else Modifier) {
                        Avatar(p.name, p.color, size)
                        if (managing) Box(Modifier.matchParentSize().background(Color(0xCC000000)), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Edit, "Modifier", Modifier.size(size * 0.28f), tint = Color.White) }
                    }
                }
                ProfileBubble("Ajouter", size, false, { nav.push(Route.Login) }, Modifier) {
                    Box(Modifier.size(size).background(Lumio.Glass), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Add, null, Modifier.size(size * 0.35f)) }
                }
            }
            Spacer(Modifier.height(44.dp))
            Pill(if (managing) "Terminé" else "Gérer les profils", { managing = !managing }, icon = if (managing) Icons.Rounded.Check else Icons.Rounded.Edit, selected = managing)
        }
    }
    locked?.let { p -> PinDialog("Code de ${p.name}", { locked = null }) { code -> (code == p.pin).also { if (it) { locked = null; open(p) } } } }
    editing?.let { p ->
        ProfileEditor(p, onDelete = {
            editing = null
            if (p.id == prefs.activeId) repo.reset()
            prefs.removeProfile(p.id)
            if (prefs.profiles.value.isEmpty()) nav.replaceAll(Route.Login) else managing = false
        }) { editing = null }
    }
}

@Composable
private fun ProfileBubble(name: String, size: Dp, locked: Boolean, onClick: () -> Unit, modifier: Modifier, content: @Composable BoxScope.() -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Column(Modifier.width(size), horizontalAlignment = Alignment.CenterHorizontally) {
        Tile(onClick, modifier.size(size).onFocusChanged { focused = it.hasFocus }, radius = size / 2, focusedScale = 1.1f, content = content)
        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (locked) { Icon(Icons.Rounded.Lock, "Protégé par un code", Modifier.size(13.dp), tint = Lumio.TextTertiary); Spacer(Modifier.width(5.dp)) }
            Text(name, style = MaterialTheme.typography.titleMedium, color = if (focused) Lumio.TextPrimary else Lumio.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Pavé à quatre chiffres. [onCode] renvoie faux si le code est refusé. */
@Composable
fun PinDialog(title: String, onDismiss: () -> Unit, onCode: (String) -> Boolean) {
    var code by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestWhenReady() }
    LaunchedEffect(code) { if (code.length == 4) { delay(150); if (!onCode(code)) wrong = true; code = "" } }
    fun type(d: String) { if (code.length < 4) { wrong = false; code += d } }

    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.glassPanel().padding(horizontal = 40.dp, vertical = 28.dp).onPreviewKeyEvent { e ->
                val n = e.nativeKeyEvent
                if (n.keyCode !in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9) return@onPreviewKeyEvent false
                if (n.action == KeyEvent.ACTION_DOWN && n.repeatCount == 0) type("${n.keyCode - KeyEvent.KEYCODE_0}")
                true
            },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(title, style = MaterialTheme.typography.headlineMedium, color = Lumio.TextPrimary)
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                repeat(4) { i -> Box(Modifier.size(14.dp).clip(CircleShape).background(if (i < code.length) Color.White else Color.Transparent).border(1.dp, Lumio.TextSecondary, CircleShape)) }
            }
            Spacer(Modifier.height(8.dp))
            Text(if (wrong) "Code incorrect" else "", style = MaterialTheme.typography.bodySmall, color = Lumio.Live)
            Spacer(Modifier.height(8.dp))
            listOf("123", "456", "789", " 0<").forEach { row ->
                Row(Modifier.padding(vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { k ->
                        when (k) {
                            ' ' -> Spacer(Modifier.size(54.dp))
                            '<' -> Tile({ code = code.dropLast(1) }, Modifier.size(54.dp), radius = 27.dp) { Icon(Icons.AutoMirrored.Rounded.Backspace, "Effacer", Modifier.align(Alignment.Center).size(20.dp)) }
                            else -> Tile({ type("$k") }, Modifier.size(54.dp).then(if (k == '5') Modifier.focusRequester(focus) else Modifier), radius = 27.dp) {
                                Text("$k", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.align(Alignment.Center))
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Nom, couleur et code du profil. */
@Composable
fun ProfileEditor(profile: Profile, onDelete: (() -> Unit)? = null, onDismiss: () -> Unit) {
    val prefs = LumioApp.repo.prefs
    var name by remember { mutableStateOf(profile.name) }
    var color by remember { mutableIntStateOf(profile.color) }
    var pin by remember { mutableStateOf(profile.pin) }
    var askPin by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestWhenReady() }

    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.width(480.dp).glassPanel().padding(32.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(name, color, 64.dp)
                Spacer(Modifier.width(20.dp))
                Box(Modifier.weight(1f)) { Field("Nom du profil", name, { name = it.take(18) }) }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                repeat(Prefs.PROFILE_COLORS) { c ->
                    Tile({ color = c }, Modifier.size(44.dp), radius = 22.dp) { Avatar(if (c == color) "✓" else " ", c, 44.dp) }
                }
            }
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Pill(if (pin == null) "Protéger par un code" else "Retirer le code", { if (pin == null) askPin = true else pin = null }, icon = Icons.Rounded.Lock)
                if (onDelete != null) Pill("Supprimer", { confirm = true }, icon = Icons.Rounded.Delete)
            }
            Spacer(Modifier.height(20.dp))
            Pill("Enregistrer", {
                prefs.updateProfile(profile.copy(name = name.trim().ifBlank { profile.name }, color = color, pin = pin)); onDismiss()
            }, prominent = true, modifier = Modifier.fillMaxWidth().focusRequester(focus))
        }
    }
    if (askPin) PinDialog("Choisissez un code", { askPin = false }) { pin = it; askPin = false; true }
    if (confirm) ChoiceDialog("Supprimer ${profile.name} ?", listOf("no" to "Annuler", "yes" to "Supprimer"), "no", mapOf("yes" to "Efface aussi ses favoris et son historique"), onDismiss = { confirm = false }) {
        confirm = false
        if (it == "yes") onDelete?.invoke()
    }
}

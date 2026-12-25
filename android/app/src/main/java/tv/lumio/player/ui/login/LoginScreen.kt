package tv.lumio.player.ui.login

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.tv.material3.*
import kotlinx.coroutines.launch
import tv.lumio.player.LumioApp
import tv.lumio.player.data.LoadState
import tv.lumio.player.data.Source
import tv.lumio.player.ui.components.*
import tv.lumio.player.ui.theme.Lumio

@Composable
fun LoginScreen(onConnected: () -> Unit) {
    val repo = LumioApp.repo
    val scope = rememberCoroutineScope()
    val state by repo.state.collectAsState()

    val firstAccount = remember { repo.prefs.profiles.value.isEmpty() }
    var name by remember { mutableStateOf("") }
    var mode by remember { mutableIntStateOf(0) } // 0 = Xtream, 1 = M3U
    var server by remember { mutableStateOf("http://") }
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var m3u by remember { mutableStateOf("http://") }
    var epg by remember { mutableStateOf("") }

    val loading = state is LoadState.Loading
    val error = (state as? LoadState.Error)?.message

    LaunchedEffect(Unit) { repo.clearError() }

    fun submit() {
        val src = if (mode == 0) Source.Xtream(server.trim(), user.trim(), pass.trim())
        else Source.M3u(m3u.trim(), epg.trim().ifBlank { null })
        scope.launch { if (repo.add(name, src).isSuccess) onConnected() }
    }

    AmbientBackground(null) {
        Row(Modifier.fillMaxSize().padding(horizontal = 72.dp, vertical = 32.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Logo()
                Spacer(Modifier.height(28.dp))
                Text(if (firstAccount) "Votre télévision,\nen pleine lumière." else "Ajouter\nun compte", style = MaterialTheme.typography.displayLarge, color = Lumio.TextPrimary)
                Spacer(Modifier.height(18.dp))
                Text(
                    "Connectez votre abonnement IPTV avec vos identifiants Xtream Codes ou une playlist M3U.",
                    style = MaterialTheme.typography.bodyLarge, color = Lumio.TextSecondary, modifier = Modifier.widthIn(max = 440.dp),
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    "Lumos Max est un lecteur : aucun contenu n'est fourni avec l'application.",
                    style = MaterialTheme.typography.bodySmall, color = Lumio.TextTertiary,
                )
            }
            Spacer(Modifier.width(48.dp))
            Column(
                Modifier.width(400.dp).glassPanel(28.dp).padding(horizontal = 28.dp, vertical = 24.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("Xtream Codes", { mode = 0 }, selected = mode == 0)
                    Pill("Playlist M3U", { mode = 1 }, selected = mode == 1)
                }
                Spacer(Modifier.height(18.dp))
                Field("Nom du profil", name, { name = it.take(18) })
                if (mode == 0) {
                    Field("Adresse du serveur", server, { server = it }, KeyboardType.Uri)
                    Field("Nom d'utilisateur", user, { user = it })
                    Field("Mot de passe", pass, { pass = it }, KeyboardType.Password, secret = true)
                } else {
                    Field("URL de la playlist", m3u, { m3u = it }, KeyboardType.Uri)
                    Field("URL du guide TV (EPG, facultatif)", epg, { epg = it }, KeyboardType.Uri)
                }
                Spacer(Modifier.height(10.dp))
                if (error != null) {
                    Text(error, color = Lumio.Live, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(10.dp))
                }
                Pill(
                    text = if (loading) (state as LoadState.Loading).step else "Se connecter",
                    onClick = { if (!loading) submit() },
                    prominent = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    type: KeyboardType = KeyboardType.Text,
    secret: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    Column(Modifier.padding(bottom = 11.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = Lumio.TextSecondary)
        Spacer(Modifier.height(6.dp))
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = type),
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            textStyle = MaterialTheme.typography.titleMedium.copy(color = if (focused) Color.Black else Lumio.TextPrimary),
            cursorBrush = SolidColor(if (focused) Color.Black else Color.White),
            modifier = Modifier
                .fillMaxWidth()
                .leaveFieldWithArrows()
                .onFocusChanged { focused = it.isFocused }
                .clip(RoundedCornerShape(14.dp))
                .background(if (focused) Lumio.Focus else Lumio.Glass)
                .padding(horizontal = 16.dp, vertical = 11.dp),
        )
    }
}

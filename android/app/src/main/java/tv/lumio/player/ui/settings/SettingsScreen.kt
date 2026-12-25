package tv.lumio.player.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tv.lumio.player.BuildConfig
import tv.lumio.player.LumioApp
import tv.lumio.player.data.NetworkMode
import tv.lumio.player.data.Prefs
import tv.lumio.player.data.Source
import tv.lumio.player.data.SubtitleMode
import tv.lumio.player.subtitles.Languages
import tv.lumio.player.ui.Navigator
import tv.lumio.player.ui.Route
import tv.lumio.player.ui.components.*
import tv.lumio.player.ui.login.Avatar
import tv.lumio.player.ui.login.ProfileEditor
import tv.lumio.player.ui.player.subtitleStyle
import tv.lumio.player.ui.theme.Lumio
import java.text.DateFormat
import java.util.Date

private enum class Section(val label: String, val icon: ImageVector) {
    PROFILE("Profil", Icons.Rounded.Person),
    ACCOUNT("Abonnement", Icons.Rounded.CreditCard),
    PLAYBACK("Lecture", Icons.Rounded.PlayCircle),
    AUDIO("Son", Icons.Rounded.GraphicEq),
    SUBTITLES("Sous-titres", Icons.Rounded.ClosedCaption),
    APP("Application", Icons.Rounded.Tune),
}

/** Un réglage : ce qu'il propose, ce que chaque choix change, et où il est rangé. Tous s'ouvrent en liste à droite. */
private class Setting(
    val title: String,
    val options: List<Pair<String, String>>,
    val details: Map<String, String> = emptyMap(),
    val get: (Prefs) -> String,
    val set: (Prefs, String) -> Unit,
)

private val yesNo = listOf("true" to "Activé", "false" to "Désactivé")

private val settings: Map<Section, List<Setting>> = mapOf(
    Section.PLAYBACK to listOf(
        Setting("Épisode suivant", listOf("true" to "Lancer automatiquement", "false" to "Revenir à la série"), get = { "${it.autoNext}" }, set = { p, v -> p.autoNext = v.toBoolean() }),
        Setting("Saut avant et arrière", listOf("10" to "10 secondes", "30" to "30 secondes"), get = { "${it.skipSeconds}" }, set = { p, v -> p.skipSeconds = v.toInt() }),
        Setting("Qualité et connexion", NetworkMode.entries.map { it.name to it.label }, NetworkMode.entries.associate { it.name to it.detail }, { it.networkMode.name }, { p, v -> p.networkMode = NetworkMode.valueOf(v) }),
        Setting(
            "Format des chaînes", listOf("ts" to "MPEG-TS", "m3u8" to "HLS"),
            mapOf("ts" to "Démarre plus vite", "m3u8" to "À essayer si une chaîne ne se lance pas, puis actualisez le catalogue"), { it.liveFormat }, { p, v -> p.liveFormat = v },
        ),
    ),
    Section.AUDIO to listOf(
        Setting(
            "Langue préférée", listOf("" to "Celle du film") + Languages.targets.toList(),
            mapOf("" to "La piste principale du fichier"), { it.audioLanguage }, { p, v -> p.audioLanguage = v },
        ),
        Setting(
            "Sortie audio", listOf("false" to "Stéréo", "true" to "Dolby d'origine"),
            mapOf("false" to "Le son repart en même temps que l'image", "true" to "Surround intact, mais environ 1 s de silence possible au départ et après une pause"),
            { "${it.dolbyPassthrough}" }, { p, v -> p.dolbyPassthrough = v.toBoolean() },
        ),
    ),
    Section.SUBTITLES to listOf(
        Setting("Affichage par défaut", SubtitleMode.entries.map { it.name to it.label }, get = { it.subtitleMode.name }, set = { p, v -> p.subtitleMode = SubtitleMode.valueOf(v) }),
        Setting("Ma langue", Languages.targets.toList(), get = { it.targetLanguage }, set = { p, v -> p.targetLanguage = v }),
        Setting("Taille", listOf("0" to "Petite", "1" to "Moyenne", "2" to "Grande"), get = { "${it.subtitleSize}" }, set = { p, v -> p.subtitleSize = v.toInt() }),
        Setting("Fond", listOf("true" to "Bandeau sombre", "false" to "Ombre seule"), get = { "${it.subtitleBackground}" }, set = { p, v -> p.subtitleBackground = v.toBoolean() }),
    ),
    Section.APP to listOf(
        Setting("Animation de démarrage", yesNo, get = { "${it.intro}" }, set = { p, v -> p.intro = v.toBoolean() }),
        Setting("Son de l'animation", yesNo, get = { "${it.introSound}" }, set = { p, v -> p.introSound = v.toBoolean() }),
    ),
)

/** Réglages : les rubriques à gauche, leur contenu à droite dès qu'on les survole. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SettingsScreen(nav: Navigator) {
    val repo = LumioApp.repo
    val prefs = repo.prefs
    val profiles by prefs.profiles.collectAsState()
    val profile = profiles.firstOrNull { it.id == prefs.activeId }
    var section by rememberSaveable { mutableStateOf(Section.PROFILE) }
    var open by remember { mutableStateOf<Setting?>(null) }
    var dialog by remember { mutableStateOf<String?>(null) }
    var version by remember { mutableIntStateOf(0) } // relit les réglages après un changement
    val menu = remember { FocusRequester() }
    val first = remember { FocusRequester() }

    Row(
        Modifier.fillMaxSize().padding(start = Lumio.Edge - 16.dp, end = Lumio.Edge, top = 14.dp, bottom = 28.dp)
            .focusProperties { enter = { menu } }.focusGroup(),
    ) {
        Column(Modifier.width(250.dp).focusProperties { enter = { menu } }.focusGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Section.entries.forEach { s ->
                ListRow(
                    s.label, { section = s; runCatching { first.requestFocus() } }, selected = section == s,
                    leading = { Icon(s.icon, null, Modifier.size(20.dp)) },
                    modifier = Modifier.onFocusChanged { if (it.isFocused) section = s }.then(if (section == s) Modifier.focusRequester(menu) else Modifier),
                )
            }
        }
        Spacer(Modifier.width(28.dp))
        key(section) {
            Column(
                Modifier.weight(1f).fillMaxHeight().glassPanel()
                    .focusProperties { enter = { first }; exit = { if (it == FocusDirection.Left) menu else FocusRequester.Default } }.focusGroup()
                    .verticalScroll(rememberScrollState()).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                val top = Modifier.focusRequester(first)
                when (section) {
                    Section.PROFILE -> {
                        Row(Modifier.padding(start = 16.dp, top = 14.dp, bottom = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                            Avatar(profile?.name ?: "", profile?.color ?: 0, 64.dp)
                            Spacer(Modifier.width(18.dp))
                            Column {
                                Text(profile?.name ?: "—", style = MaterialTheme.typography.headlineLarge, color = Lumio.TextPrimary, maxLines = 1)
                                Text(if (profile?.pin != null) "Protégé par un code" else "Sans code", style = MaterialTheme.typography.bodyMedium, color = Lumio.TextTertiary)
                            }
                        }
                        ListRow("Changer de profil", { nav.replaceAll(Route.Profiles) }, top, trailing = if (profiles.size > 1) "${profiles.size} profils" else null)
                        ListRow("Modifier ce profil", { dialog = "edit" })
                        ListRow("Ajouter un profil", { nav.push(Route.Login) })
                        ListRow("Supprimer ce profil", { dialog = "delete" })
                    }
                    Section.ACCOUNT -> {
                        val source = remember { prefs.source }
                        val account = repo.account
                        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Info("Source", when (source) { is Source.Xtream -> source.base.substringAfter("://"); is Source.M3u -> "Playlist M3U"; null -> "—" })
                            account?.let { a ->
                                Info("Valable jusqu'au", a.expiry?.let { DateFormat.getDateInstance(DateFormat.LONG).format(Date(it)) } ?: "Sans date de fin")
                                repo.maxStreams?.let { Info("Connexions", "$it") }
                            }
                            val lib = repo.library.value
                            Info("Catalogue", "${formatCount(lib.channels.size)} chaînes · ${formatCount(lib.movies.size)} films · ${formatCount(lib.series.size)} séries")
                        }
                        ListRow("Actualiser le catalogue", { profile?.let { nav.replaceAll(Route.Loading(it, refresh = true)) } }, top)
                    }
                    else -> {
                        if (section == Section.SUBTITLES) SubtitlePreview(version)
                        settings[section].orEmpty().forEachIndexed { i, s ->
                            val value = remember(version) { s.get(prefs) }
                            ListRow(s.title, { open = s }, if (i == 0) top else Modifier, trailing = s.options.firstOrNull { it.first == value }?.second ?: value)
                        }
                        if (section == Section.APP) {
                            ListRow("Effacer l'historique", { dialog = "history" })
                            Text("Lumos Max ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall, color = Lumio.TextTertiary, modifier = Modifier.padding(16.dp))
                        }
                    }
                }
            }
        }
    }

    val close = { dialog = null }
    open?.let { s ->
        ChoiceDialog(s.title, s.options, s.get(prefs), s.details, onDismiss = { open = null }) { s.set(prefs, it); version++; open = null }
    }
    when (dialog) {
        "edit" -> profile?.let { ProfileEditor(it, onDismiss = close) }
        "delete" -> ChoiceDialog("Supprimer ${profile?.name} ?", listOf("no" to "Annuler", "yes" to "Supprimer"), "no", mapOf("yes" to "Efface aussi ses favoris et son historique"), onDismiss = close) {
            close()
            if (it == "yes") {
                profile?.let { p -> prefs.removeProfile(p.id) }
                repo.reset()
                nav.replaceAll(if (prefs.profiles.value.isEmpty()) Route.Login else Route.Profiles)
            }
        }
        "history" -> ChoiceDialog(
            "Effacer l'historique ?", listOf("no" to "Annuler", "yes" to "Effacer"), "no",
            mapOf("yes" to "Lectures récentes, reprises et « déjà vu » de ce profil. Les favoris et la liste À voir restent."), onDismiss = close,
        ) { close(); if (it == "yes") prefs.clearHistory() }
    }
}

@Composable
private fun Info(label: String, value: String) {
    Row {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = Lumio.TextTertiary, modifier = Modifier.width(210.dp))
        Text(value, style = MaterialTheme.typography.bodyLarge, color = Lumio.TextPrimary, maxLines = 1)
    }
}

/** Aperçu immédiat de la taille et du fond choisis. */
@Composable
private fun SubtitlePreview(version: Int) {
    val prefs = LumioApp.repo.prefs
    val size = remember(version) { prefs.subtitleSize }
    val back = remember(version) { prefs.subtitleBackground }
    Box(
        Modifier.fillMaxWidth().height(104.dp).clip(RoundedCornerShape(14.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF2B3358), Color(0xFF7A5C6E), Color(0xFFD9A273)))),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Text(
            "Voici vos sous-titres", style = subtitleStyle(size),
            modifier = Modifier.padding(bottom = 14.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = if (back) 0.45f else 0f)).padding(horizontal = 14.dp, vertical = 4.dp),
        )
    }
    Spacer(Modifier.height(8.dp))
}

package tv.lumio.player.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import tv.lumio.player.ui.Navigator
import tv.lumio.player.ui.components.AmbientBackground
import tv.lumio.player.ui.components.Pill
import tv.lumio.player.ui.components.formatTime
import tv.lumio.player.ui.live.LiveScreen
import tv.lumio.player.ui.settings.SettingsScreen
import tv.lumio.player.ui.theme.Lumio
import tv.lumio.player.ui.vod.MoviesScreen
import tv.lumio.player.ui.vod.SearchScreen
import tv.lumio.player.ui.vod.SeriesScreen
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class Tab(val label: String) { LIVE("TV"), MOVIES("Films"), SERIES("Séries"), SEARCH("Recherche"), SETTINGS("Réglages") }

@Composable
fun HomeScreen(nav: Navigator) {
    var tab by rememberSaveable { mutableStateOf(Tab.LIVE) }
    // À l'arrivée sur l'écran, le contenu prend le focus ; en changeant d'onglet, il reste sur la barre.
    var autoFocus by remember { mutableStateOf(true) }
    var artwork by remember { mutableStateOf<String?>(null) }

    AmbientBackground(artwork) {
        Column(Modifier.fillMaxSize()) {
            TopBar(tab) { if (it != tab) { autoFocus = false; artwork = null; tab = it } }
            Box(Modifier.fillMaxSize()) {
                when (tab) {
                    Tab.LIVE -> LiveScreen(nav, autoFocus) { artwork = it }
                    Tab.MOVIES -> MoviesScreen(nav, autoFocus) { artwork = it }
                    Tab.SERIES -> SeriesScreen(nav, autoFocus) { artwork = it }
                    Tab.SEARCH -> SearchScreen(nav) { artwork = it }
                    Tab.SETTINGS -> SettingsScreen(nav)
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun TopBar(tab: Tab, onSelect: (Tab) -> Unit) {
    val current = remember { FocusRequester() }
    Row(
        Modifier.fillMaxWidth().padding(start = Lumio.Edge, end = Lumio.Edge, top = 26.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Clock()
        Spacer(Modifier.weight(1f))
        Row(
            // En remontant du contenu, on arrive toujours sur l'onglet actif.
            Modifier.focusProperties { enter = { current } }.focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Tab.entries.forEach { t ->
                Pill(
                    text = if (t == Tab.SEARCH || t == Tab.SETTINGS) "" else t.label,
                    onClick = { onSelect(t) },
                    icon = when (t) { Tab.SEARCH -> Icons.Rounded.Search; Tab.SETTINGS -> Icons.Rounded.Settings; else -> null },
                    description = t.label,
                    selected = tab == t,
                    modifier = if (tab == t) Modifier.focusRequester(current) else Modifier,
                )
            }
        }
    }
}

@Composable
private fun Clock() {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(10_000); now = System.currentTimeMillis() } }
    val date = remember(now / 60_000) { SimpleDateFormat("EEEE d MMMM", Locale.getDefault()).format(Date(now)) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(formatTime(now), style = MaterialTheme.typography.displayMedium, color = Lumio.TextPrimary)
        Box(Modifier.padding(horizontal = 16.dp).size(1.dp, 24.dp).background(Lumio.GlassBorder))
        Text(date.uppercase(), style = MaterialTheme.typography.labelSmall, color = Lumio.TextSecondary)
    }
}

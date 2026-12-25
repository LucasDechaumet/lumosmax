package tv.lumio.player

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import tv.lumio.player.ui.Navigator
import tv.lumio.player.ui.Route
import tv.lumio.player.ui.home.HomeScreen
import tv.lumio.player.ui.login.LoginScreen
import tv.lumio.player.ui.login.IntroScreen
import tv.lumio.player.ui.login.LoadingScreen
import tv.lumio.player.ui.login.ProfileScreen
import tv.lumio.player.ui.player.MultiScreen
import tv.lumio.player.ui.player.PlayerScreen
import tv.lumio.player.ui.player.SilentKeepAlive
import tv.lumio.player.ui.theme.Lumio
import tv.lumio.player.ui.theme.LumioTheme
import tv.lumio.player.ui.vod.MovieDetailScreen
import tv.lumio.player.ui.vod.SeriesDetailScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        setContent {
            LumioTheme {
                val nav = remember { Navigator(when {
                    LumioApp.repo.prefs.intro -> Route.Intro
                    LumioApp.repo.prefs.profiles.value.isEmpty() -> Route.Login
                    else -> Route.Profiles
                }) }
                val screens = rememberSaveableStateHolder()
                // Sur un écran principal, Retour ferme l'application ; ailleurs il revient d'un cran.
                BackHandler { if (!nav.pop()) finish() }

                AnimatedContent(
                    targetState = nav.current,
                    transitionSpec = {
                        // L'intro finit dans la lumière : elle se dissipe par-dessus l'écran suivant, déjà en place.
                        if (initialState == Route.Intro) (fadeIn(tween(1)) togetherWith fadeOut(tween(1_000))).apply { targetContentZIndex = -1f }
                        else if (initialState is Route.Loading) fadeIn(tween(900, delayMillis = 200)) togetherWith fadeOut(tween(900)) + scaleOut(tween(1_100), targetScale = 1.12f)
                        else fadeIn() togetherWith fadeOut()
                    },
                    modifier = Modifier.fillMaxSize().background(Lumio.Background),
                    label = "nav",
                ) { route ->
                  screens.SaveableStateProvider("${nav.session}/${route.stateKey}") {
                    when (route) {
                        Route.Intro -> IntroScreen(nav)
                        Route.Profiles -> ProfileScreen(nav)
                        is Route.Loading -> LoadingScreen(route.profile, route.refresh, nav)
                        Route.Login -> LoginScreen(onConnected = { nav.replaceAll(Route.Home) })
                        Route.Home -> HomeScreen(nav)
                        is Route.MovieDetail -> MovieDetailScreen(route.movie, nav)
                        is Route.SeriesDetail -> SeriesDetailScreen(route.series, nav)
                        is Route.Player -> PlayerScreen(
                            route.queue, route.index, onExit = { nav.pop() },
                            // Depuis le multi-écran, on y retourne ; sinon il remplace le lecteur.
                            onMulti = { ch -> if (nav.stack.any { it is Route.Multi }) nav.pop() else nav.replaceTop(Route.Multi(mutableStateListOf(ch))) },
                        )
                        is Route.Multi -> MultiScreen(route.channels, nav)
                    }
                  }
                }
            }
        }
    }

    override fun onStart() { super.onStart(); SilentKeepAlive.on() }
    override fun onStop() { SilentKeepAlive.off(); super.onStop() }

    private var backPressed = false

    /** Retour agit toujours dès le premier appui : Compose le garderait sinon pour quitter l'élément sélectionné. */
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_DOWN) { if (event.repeatCount == 0) backPressed = true }
        else if (backPressed) { backPressed = false; if (!event.isCanceled) onBackPressedDispatcher.onBackPressed() }
        return true
    }
}

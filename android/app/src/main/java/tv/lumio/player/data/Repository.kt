package tv.lumio.player.data

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow


/** Contenu chargé depuis la source active, gardé en mémoire pendant la session. */
data class Library(
    val liveCategories: List<Category> = emptyList(),
    val channels: List<Channel> = emptyList(),
    val vodCategories: List<Category> = emptyList(),
    val movies: List<Movie> = emptyList(),
    val seriesCategories: List<Category> = emptyList(),
    val series: List<Series> = emptyList(),
)

sealed interface LoadState {
    data object Idle : LoadState
    data class Loading(val step: String) : LoadState
    data object Ready : LoadState
    data class Error(val message: String) : LoadState
}

class Repository(val prefs: Prefs) {

    private val _library = MutableStateFlow(Library())
    val library: StateFlow<Library> = _library

    private val _state = MutableStateFlow<LoadState>(LoadState.Idle)
    val state: StateFlow<LoadState> = _state

    var account: AccountInfo? = null
        private set

    private var xtream: XtreamClient? = null
    private var xmltv: Map<String, List<Programme>> = emptyMap()
    private val epgCache = HashMap<String, Pair<Long, List<Programme>>>()

    val isXtream get() = xtream != null

    private var loadedProfile: String? = null
    private var loadedAt = 0L

    /** Lectures simultanées permises par l'abonnement (null si le serveur ne le dit pas). */
    val maxStreams: Int? get() = account?.maxConnections?.toIntOrNull()?.takeIf { it > 0 }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var opening: Pair<String, Deferred<Result<Unit>>>? = null

    /** Commence à charger un profil sans attendre qu'il soit choisi à l'écran. */
    fun preload(profile: Profile) {
        if (opening?.second?.isActive != true) opening = profile.id to scope.async { load(profile, false) }
    }

    /** Ouvre un profil, en profitant d'un chargement déjà lancé. */
    suspend fun open(profile: Profile, refresh: Boolean = false): Result<Unit> {
        val running = opening?.takeIf { it.second.isActive }
        if (running != null && running.first == profile.id && !refresh) return running.second.await()
        running?.second?.cancelAndJoin()
        val job = scope.async { load(profile, refresh) }
        opening = profile.id to job
        return job.await()
    }

    /** Le catalogue déjà en mémoire est réutilisé pendant quelques heures. */
    private suspend fun load(profile: Profile, refresh: Boolean): Result<Unit> {
        if (prefs.activeId != profile.id) prefs.activate(profile.id)
        val fresh = loadedProfile == profile.id && System.currentTimeMillis() - loadedAt < 6 * 3600_000L
        if (fresh && !refresh) return Result.success(Unit)
        val source = prefs.source ?: return Result.failure(IllegalStateException("Compte sans identifiants"))
        return connect(source).onSuccess { loadedProfile = profile.id; loadedAt = System.currentTimeMillis() }
    }

    /** Ajoute un compte après avoir vérifié qu'il fonctionne. */
    suspend fun add(name: String, source: Source): Result<Unit> {
        opening?.second?.cancelAndJoin()
        loadedProfile = null
        return connect(source).onSuccess {
            loadedProfile = prefs.addProfile(name.trim(), source).id; loadedAt = System.currentTimeMillis()
        }
    }

    /** Teste la connexion puis charge tout le catalogue. */
    private suspend fun connect(source: Source): Result<Unit> = runCatching {
        _state.value = LoadState.Loading("Connexion…")
        epgCache.clear(); xmltv = emptyMap()
        when (source) {
            is Source.Xtream -> loadXtream(source)
            is Source.M3u -> loadM3u(source)
        }
        _state.value = LoadState.Ready
    }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; _state.value = LoadState.Error(friendly(it)) }

    private suspend fun loadXtream(src: Source.Xtream) {
        val client = XtreamClient(src, prefs.liveFormat)
        account = client.authenticate()
        xtream = client
        _state.value = LoadState.Loading("Chaînes…")
        val liveCats = client.liveCategories()
        val channels = client.liveStreams()
        _library.value = Library(liveCategories = liveCats, channels = channels)
        _state.value = LoadState.Loading("Films et séries…")
        val vodCats = runCatching { client.vodCategories() }.getOrDefault(emptyList())
        val movies = runCatching { client.vodStreams() }.getOrDefault(emptyList())
        val serCats = runCatching { client.seriesCategories() }.getOrDefault(emptyList())
        val series = runCatching { client.series() }.getOrDefault(emptyList())
        _library.value = Library(liveCats, channels, vodCats, movies, serCats, series)
    }

    private suspend fun loadM3u(src: Source.M3u) {
        xtream = null; account = null
        _state.value = LoadState.Loading("Lecture de la playlist…")
        val result = Http.withStream(src.url) { M3uParser.parse(it) }
        if (result.channels.isEmpty() && result.movies.isEmpty()) error("Playlist vide ou invalide")
        _library.value = Library(
            liveCategories = result.categories, channels = result.channels,
            vodCategories = result.movieCategories, movies = result.movies,
        )
        val epg = src.epgUrl ?: result.epgUrl
        if (epg != null) {
            _state.value = LoadState.Loading("Guide TV…")
            val ids = result.channels.mapNotNull { it.epgId }.toSet()
            xmltv = runCatching { Http.withStream(epg) { XmltvParser.parse(it, ids) } }.getOrDefault(emptyMap())
        }
    }

    suspend fun epgFor(channel: Channel): List<Programme> {
        val now = System.currentTimeMillis()
        xtream?.let { client ->
            epgCache[channel.id]?.let { (t, list) -> if (now - t < 10 * 60_000) return list.filter { it.end > now } }
            val list = runCatching { client.shortEpg(channel.id) }.getOrDefault(emptyList())
            epgCache[channel.id] = now to list
            return list
        }
        val id = channel.epgId ?: return emptyList()
        return xmltv[id]?.filter { it.end > now }.orEmpty()
    }

    suspend fun movieDetail(movie: Movie): MovieDetail =
        xtream?.let { runCatching { it.movieInfo(movie) }.getOrNull() }
            ?: MovieDetail(movie, null, null, null, null, null, null)

    suspend fun seriesDetail(series: Series): SeriesDetail =
        xtream?.seriesInfo(series) ?: SeriesDetail(series, null, series.plot, null, null, emptyMap())

    suspend fun search(query: String): Library = withContext(Dispatchers.Default) {
        val q = query.trim().lowercase()
        val lib = _library.value
        if (q.length < 2) return@withContext Library()
        Library(
            channels = lib.channels.filter { it.name.lowercase().contains(q) }.take(60),
            movies = lib.movies.filter { it.name.lowercase().contains(q) }.take(60),
            series = lib.series.filter { it.name.lowercase().contains(q) }.take(60),
        )
    }

    /** Oublie le catalogue en mémoire (profil supprimé ou message d'erreur à effacer). */
    fun reset() {
        opening?.second?.cancel()
        loadedProfile = null
        xtream = null; account = null; xmltv = emptyMap(); epgCache.clear()
        _library.value = Library()
        _state.value = LoadState.Idle
    }

    fun clearError() { if (_state.value is LoadState.Error) _state.value = LoadState.Idle }

    private fun friendly(t: Throwable): String = when {
        t is java.net.UnknownHostException -> "Serveur introuvable. Vérifiez l'adresse."
        t is java.net.SocketTimeoutException -> "Le serveur ne répond pas."
        t is org.json.JSONException -> "Réponse inattendue du serveur."
        else -> t.message ?: "Erreur inconnue"
    }
}

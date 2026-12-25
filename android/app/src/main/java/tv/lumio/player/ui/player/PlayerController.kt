package tv.lumio.player.ui.player

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.*
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import tv.lumio.player.data.Http
import tv.lumio.player.data.NetworkMode
import tv.lumio.player.data.Playable
import tv.lumio.player.subtitles.Languages
import tv.lumio.player.subtitles.SubtitleEngine

data class TrackOption(val group: Tracks.Group, val index: Int, val label: String, val language: String?, val selected: Boolean, val impaired: Boolean = false)

/** Enveloppe ExoPlayer : lecture, pistes audio / sous-titres, reconnexion automatique du direct. */
@OptIn(UnstableApi::class)
class PlayerController(
    context: Context,
    private val scope: CoroutineScope,
    network: NetworkMode = NetworkMode.AUTO,
    private val dolbyPassthrough: Boolean = false,
    /** Vignette du mode multi-écran : moins de mémoire, pas de sous-titres. */
    private val light: Boolean = false,
    /** Décode l'image par le processeur : le décodeur matériel de la TV est déjà pris par les autres vignettes. */
    softwareVideo: Boolean = false,
    /** Langue audio préférée ; vide : piste principale du fichier. */
    audioLanguage: String = "",
    /** Langue de sous-titres préférée quand plusieurs pistes existent. */
    private val subtitleLanguage: () -> String = { "fr" },
) {

    var softwareVideo = softwareVideo
        private set
    val subtitles = SubtitleEngine(scope)

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error
    private val _buffering = MutableStateFlow(true)
    val buffering: StateFlow<Boolean> = _buffering
    private val _audioTracks = MutableStateFlow<List<TrackOption>>(emptyList())
    val audioTracks: StateFlow<List<TrackOption>> = _audioTracks
    private val _textTracks = MutableStateFlow<List<TrackOption>>(emptyList())
    val textTracks: StateFlow<List<TrackOption>> = _textTracks

    /** Les sous-titres affichés sont des images (Blu-ray, DVB) : le lecteur les dessine, ils ne se traduisent pas. */
    private val _imageCues = MutableStateFlow(false)
    val imageCues: StateFlow<Boolean> = _imageCues
    /** Piste « forced » active : elle ne traduit que les passages en langue étrangère, sans qu'on l'ait demandé. */
    private val _forcedOnly = MutableStateFlow(false)
    val forcedOnly: StateFlow<Boolean> = _forcedOnly
    private val probe = SubtitleProbe()

    /** Vrai si l'utilisateur veut voir des sous-titres (originaux, traduits ou les deux). */
    var subtitlesWanted = false
        set(value) { field = value; applyTextSelection() }

    var onEnded: (() -> Unit)? = null
    /** Appelé quand le débit ne suit pas (coupures répétées). */
    var onWeakNetwork: (() -> Unit)? = null
    private var current: Playable? = null
    private var retries = 0
    private var recovery: Job? = null
    private var stallWatch: Job? = null
    private val stalls = ArrayDeque<Long>()
    private var started = false
    private var startedFrom = 0L
    /** Départ en attente : l'image et le son partent ensemble, une fois la sortie audio prête. */
    private var starting = false
    private var startJob: Job? = null
    private var trackWatch: Job? = null

    val player: ExoPlayer

    init {
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(Http.USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(20_000)
        // Détecte les sous-titres CEA-608 intégrés dans la vidéo (fréquents sur les chaînes US / UK).
        val extractors = DefaultExtractorsFactory()
            .setTsExtractorFlags(DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES)
        val renderers = (if (dolbyPassthrough) DefaultRenderersFactory(context) else DecodedAudioRenderers(context))
            .setEnableDecoderFallback(true)
            .setMediaCodecSelector { mime, secure, tunneling ->
                val all = MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling)
                if (this.softwareVideo && MimeTypes.isVideo(mime)) all.filter { it.softwareOnly }.ifEmpty { all } else all
            }
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
        // Plus d'avance = moins de coupures. Bornée en mémoire, car le parc de TV a peu de RAM.
        val heap = (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).largeMemoryClass
        val bytes = if (light) 12 else (heap / 4).coerceIn(24, 80)
        val eco = network == NetworkMode.ECO
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(if (light) 15_000 else 50_000, if (light) 30_000 else 180_000, if (eco) 5_000 else 1_500, if (eco) 10_000 else 5_000)
            .setTargetBufferBytes(bytes * 1024 * 1024)
            .build()

        player = ExoPlayer.Builder(context, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(http, probe.wrap(extractors)).setLoadErrorHandlingPolicy(PatientRetries()))
            .setLoadControl(loadControl)
            .build()
        if (light) player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setMaxVideoSize(if (softwareVideo) 960 else 1280, if (softwareVideo) 540 else 720).build()
        if (audioLanguage.isNotEmpty()) player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setPreferredAudioLanguage(audioLanguage).build()
        // Une piste vide ne se reconnaît qu'au fil de la lecture : la liste est revue régulièrement.
        trackWatch = scope.launch { while (true) { delay(3_000); refreshTracks(player.currentTracks); applyTextSelection() } }
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                _buffering.value = state == Player.STATE_BUFFERING || state == Player.STATE_IDLE || starting
                stallWatch?.cancel()
                if (state == Player.STATE_READY && starting) begin()
                if (state == Player.STATE_READY) { retries = 0; started = true; _error.value = null }
                if (state == Player.STATE_BUFFERING && started && player.playWhenReady) onStall()
                if (state == Player.STATE_ENDED) {
                    if (current?.isLive == true) reconnect() else onEnded?.invoke()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (light && !this@PlayerController.softwareVideo && error.errorCode in 4000..4999) {
                    this@PlayerController.softwareVideo = true
                    reconnect()
                    return
                }
                val network = error.errorCode in 2000..2999 && error.errorCode != PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS
                if (retries < 8 && (current?.isLive == true || network)) { reconnect(); return }
                _error.value = when (error.errorCode) {
                    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "Le serveur a refusé le flux (connexions simultanées dépassées ou abonnement expiré)."
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "Connexion au flux impossible."
                    PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
                    PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED -> "Format non pris en charge. Essayez l'autre format dans Réglages."
                    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED -> "Cette TV ne sait pas décoder ce flux."
                    else -> "Lecture impossible (${error.errorCodeName})."
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                refreshTracks(tracks)
                applyTextSelection()
            }

            override fun onCues(cueGroup: CueGroup) {
                _imageCues.value = cueGroup.cues.any { it.bitmap != null }
                subtitles.onCueText(cueGroup.cues.mapNotNull { it.text?.toString() }.joinToString("\n"))
            }
        })
    }

    /** Première image prête : on laisse la barre de son s'accrocher, puis tout part en même temps. */
    private fun begin() {
        if (startJob?.isActive == true) return
        startJob = scope.launch {
            delay(maxOf(SilentKeepAlive.warmUpLeft(), if (current?.isLive == true) 0L else 1_000L))
            starting = false
            _buffering.value = player.playbackState != Player.STATE_READY
            player.play()
        }
    }

    private fun onStall() {
        val now = System.currentTimeMillis()
        stalls.addLast(now)
        while (stalls.isNotEmpty() && now - stalls.first() > 120_000) stalls.removeFirst()
        if (stalls.size >= 3) { stalls.clear(); onWeakNetwork?.invoke(); return }
        stallWatch = scope.launch { delay(12_000); stalls.clear(); onWeakNetwork?.invoke() }
    }

    fun play(item: Playable, startPositionMs: Long = 0) {
        recovery?.cancel(); stallWatch?.cancel(); startJob?.cancel()
        if (item.url != current?.url) { stalls.clear(); probe.reset(); userTextChoice = null }
        starting = !light
        startedFrom = startPositionMs
        started = false
        current = item
        retries = 0
        _error.value = null
        subtitles.clear()
        val builder = MediaItem.Builder().setUri(Uri.parse(item.url)).setMediaMetadata(
            MediaMetadata.Builder().setTitle(item.title).build(),
        )
        val path = item.url.substringBefore('?').lowercase()
        when {
            path.endsWith(".m3u8") || path.contains("/hls/") -> builder.setMimeType(MimeTypes.APPLICATION_M3U8)
            path.endsWith(".mpd") -> builder.setMimeType(MimeTypes.APPLICATION_MPD)
        }
        if (item.isLive) builder.setLiveConfiguration(MediaItem.LiveConfiguration.Builder().setTargetOffsetMs(12_000).build())
        player.playWhenReady = !starting
        player.setMediaItem(builder.build(), startPositionMs)
        player.prepare()
    }

    /** Relance après une coupure, en laissant de plus en plus de temps à la connexion pour revenir. */
    private fun reconnect() {
        val item = current ?: return
        val attempt = retries + 1
        val position = if (item.isLive) 0 else player.currentPosition
        _buffering.value = true
        recovery?.cancel()
        recovery = scope.launch {
            delay(minOf(500L * attempt * attempt, 6_000L))
            play(item, position)
            retries = attempt
        }
    }

    fun seekBy(deltaMs: Long) {
        started = false // la mise en mémoire qui suit n'est pas une coupure
        player.seekTo((player.currentPosition + deltaMs).coerceIn(0, player.duration.takeIf { it > 0 } ?: Long.MAX_VALUE))
    }

    /** Pause / lecture. En Dolby brut, on reprend juste avant : la barre de son manque sinon le début. */
    fun togglePlay() {
        if (starting) return
        if (!player.playWhenReady && dolbyPassthrough && current?.isLive == false) seekBy(-1_200)
        player.playWhenReady = !player.playWhenReady
    }

    /** Ferme la connexion au serveur (beaucoup d'abonnements limitent les lectures simultanées). */
    fun stop() { recovery?.cancel(); stallWatch?.cancel(); startJob?.cancel(); player.stop() }

    fun resumeAfterStop() { current?.let { play(it, if (it.isLive) 0 else player.currentPosition) } }

    fun retry() { current?.let { play(it, if (it.isLive) 0 else player.currentPosition) } }

    private fun refreshTracks(tracks: Tracks) {
        fun options(type: Int): List<TrackOption> {
            val found = tracks.groups.filter { it.type == type }.flatMap { g ->
                (0 until g.length).filter { g.isTrackSupported(it) }.map { i ->
                    val f = g.getTrackFormat(i)
                    f to TrackOption(g, i, describe(f, type), f.language, g.isTrackSelected(i), isImpaired(f))
                }
            }.filter { (f, _) -> type != C.TRACK_TYPE_TEXT || hasSubtitles(f) }
            // Deux pistes au même nom : on ajoute l'intitulé du fichier pour les distinguer.
            val twins = found.groupingBy { it.second.label }.eachCount()
            return found.map { (f, o) -> if (twins[o.label]!! > 1 && f.label != null && f.label != o.label) o.copy(label = "${o.label} · ${f.label}") else o }
        }
        _audioTracks.value = options(C.TRACK_TYPE_AUDIO)
        _textTracks.value = options(C.TRACK_TYPE_TEXT)
        subtitles.trackLanguage = _textTracks.value.firstOrNull { it.selected }?.language
    }

    private fun isForced(f: Format) = f.selectionFlags and C.SELECTION_FLAG_FORCED != 0 || f.label?.contains(Regex("forced|forc[ée]|foreign", RegexOption.IGNORE_CASE)) == true
    private fun isImpaired(f: Format) = f.roleFlags and (C.ROLE_FLAG_CAPTION or C.ROLE_FLAG_DESCRIBES_MUSIC_AND_SOUND) != 0 ||
        f.label?.contains(Regex("hearing|\\bsdh\\b|\\bcc\\b|malentendant|sourd", RegexOption.IGNORE_CASE)) == true

    /** Une piste proposée doit contenir de vrais sous-titres : ni « forced », ni vide. */
    private fun hasSubtitles(f: Format): Boolean {
        if (isForced(f)) return false
        val count = probe.count(f.id)
        val captions = f.sampleMimeType == MimeTypes.APPLICATION_CEA608 || f.sampleMimeType == MimeTypes.APPLICATION_CEA708
        if (captions) return if (count != null) count > 0 else f.language != null
        if (count == null || count > 0) return true
        // Rien pour l'instant : la piste est vide si une autre en a déjà beaucoup, ou après cinq minutes chargées.
        val busiest = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }.maxOfOrNull { probe.count(it.getTrackFormat(0).id) ?: 0 } ?: 0
        return busiest < 8 && player.totalBufferedDuration + player.currentPosition - startedFrom < 5 * 60_000
    }

    private fun describe(f: Format, type: Int): String {
        val lang = f.language?.takeIf { it != "und" }?.let { java.util.Locale.forLanguageTag(it).displayLanguage.replaceFirstChar { c -> c.uppercase() } }
        val base = lang ?: f.label ?: "Piste"
        val notes = buildList {
            if (type == C.TRACK_TYPE_AUDIO) {
                if (f.label?.contains(Regex("descri", RegexOption.IGNORE_CASE)) == true || f.roleFlags and C.ROLE_FLAG_DESCRIBES_VIDEO != 0) add("audiodescription")
                if (f.label?.contains(Regex("comment", RegexOption.IGNORE_CASE)) == true) add("commentaires")
                if (f.channelCount >= 6) add("5.1")
            } else if (isImpaired(f)) add("malentendants")
        }
        return (listOf(base) + notes).joinToString(" · ")
    }

    private var userTextChoice: TrackOption? = null

    fun selectAudio(option: TrackOption) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(option.group.mediaTrackGroup, option.index))
            .build()
    }

    fun selectText(option: TrackOption) {
        userTextChoice = option
        subtitlesWanted = true
    }

    /** Choisit la piste : celle de l'utilisateur, sinon sa langue, sinon la première complète. */
    private fun applyTextSelection() {
        val tracks = _textTracks.value
        val wanted = if (!subtitlesWanted) null else userTextChoice?.let { c -> tracks.firstOrNull { it.group.mediaTrackGroup == c.group.mediaTrackGroup && it.index == c.index } }
            ?: tracks.minByOrNull { (if (Languages.normalize(it.language) == subtitleLanguage()) 0 else 2) + (if (it.impaired) 1 else 0) }
        val forced = if (wanted == null && !light) forcedTrack() else null
        _forcedOnly.value = forced != null
        val params = player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, wanted == null && forced == null)
        if (wanted != null) params.setOverrideForType(TrackSelectionOverride(wanted.group.mediaTrackGroup, wanted.index))
        else if (forced != null) params.setOverrideForType(forced)
        val newParams = params.build()
        if (newParams != player.trackSelectionParameters) player.trackSelectionParameters = newParams
    }

    /** Piste « forced » dans la langue écoutée : les rares passages en langue étrangère sont alors traduits. */
    private fun forcedTrack(): TrackSelectionOverride? {
        val heard = Languages.normalize(_audioTracks.value.firstOrNull { it.selected }?.language) ?: return null
        player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }.forEach { g ->
            for (i in 0 until g.length) { val f = g.getTrackFormat(i); if (g.isTrackSupported(i) && isForced(f) && Languages.normalize(f.language) == heard) return TrackSelectionOverride(g.mediaTrackGroup, i) }
        }
        return null
    }

    fun release() {
        recovery?.cancel(); stallWatch?.cancel(); startJob?.cancel(); trackWatch?.cancel()
        subtitles.release()
        player.release()
    }
}

/** Réessaie longtemps les coupures réseau, mais abandonne tout de suite si le serveur refuse le flux. */
@OptIn(UnstableApi::class)
private class PatientRetries : DefaultLoadErrorHandlingPolicy(10) {
    override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val code = (info.exception as? HttpDataSource.InvalidResponseCodeException)?.responseCode
        return if (code != null && code in 400..499) C.TIME_UNSET else super.getRetryDelayMsFor(info)
    }
}

/**
 * La TV décode elle-même le Dolby et le DTS. Envoyés bruts en HDMI, ils obligent la barre de son
 * à se recaler après chaque pause, avec environ une seconde de silence.
 */
@OptIn(UnstableApi::class)
private class DecodedAudioRenderers(context: Context) : DefaultRenderersFactory(context) {
    @Suppress("DEPRECATION") // la version avec contexte ignore les capacités demandées
    override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
        DefaultAudioSink.Builder().setAudioCapabilities(AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
            .setAudioProcessors(arrayOf(stereoMix())).build()

    /** Le multicanal utiliserait une sortie HDMI à part, coupée à chaque pause : on le mélange en stéréo. */
    private fun stereoMix() = ChannelMixingAudioProcessor().apply {
        val c = 0.45f; val s = 0.3f; val low = 0.12f
        fun mix(vararg gains: Pair<Float, Float>) = putChannelMixingMatrix(
            ChannelMixingMatrix(gains.size, 2, FloatArray(gains.size * 2) { if (it % 2 == 0) gains[it / 2].first else gains[it / 2].second }),
        )
        val left = 0.6f to 0f; val right = 0f to 0.6f; val center = c to c; val bass = low to low
        val backLeft = s to 0f; val backRight = 0f to s
        mix(1f to 1f)
        mix(1f to 0f, 0f to 1f)
        mix(left, right, center)
        mix(left, right, backLeft, backRight)
        mix(left, right, center, backLeft, backRight)
        mix(left, right, center, bass, backLeft, backRight)
        mix(left, right, center, bass, s to s, backLeft, backRight)
        mix(left, right, center, bass, backLeft, backRight, backLeft, backRight)
    }
}

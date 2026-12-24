package tv.lumio.player.ui.player

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.SystemClock
import kotlin.concurrent.thread
import kotlin.random.Random

/**
 * Garde la sortie audio de la TV éveillée. Après une pause, beaucoup de téléviseurs coupent leur ampli
 * et mettent environ une seconde à le rallumer : l'image repart alors sans le son. Un bruit inaudible
 * (2/32768 du volume) joué en continu évite cette mise en veille.
 *
 * Le mode « économie » n'est pas là pour l'énergie : il place ce bruit sur la sortie à grand tampon,
 * celle des films. Il tourne tant que l'application est à l'écran : lancé avec le film, il s'éveillerait
 * en même temps que lui, et les premières secondes seraient muettes. Un son en boucle statique irait sur une autre sortie, et celle du film s'endormirait.
 */
class SilentKeepAlive private constructor() {
    @Volatile private var playing = false
    @Volatile private var released = false

    private val track: AudioTrack? = runCatching {
        val format = AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build()
        AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
            .setAudioFormat(format)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(RATE * 4) // une seconde
            .apply { if (Build.VERSION.SDK_INT >= 26) setPerformanceMode(AudioTrack.PERFORMANCE_MODE_POWER_SAVING) }
            .build()
    }.getOrNull()

    init {
        track?.let { t ->
            thread(isDaemon = true, name = "SilentKeepAlive") {
                val noise = ShortArray(RATE / 2) { Random.nextInt(-2, 3).toShort() } // un quart de seconde
                while (!released) {
                    val written = if (playing) runCatching { t.write(noise, 0, noise.size) }.getOrDefault(-1) else 0
                    if (written <= 0) runCatching { Thread.sleep(100) }
                }
                runCatching { t.release() }
            }
        }
    }

    private fun start() { if (!released) { runCatching { track?.play() }; playing = true } }
    private fun pause() { playing = false; runCatching { track?.pause() } }
    private fun release() { pause(); released = true }

    companion object {
        private const val RATE = 48_000
        private var current: SilentKeepAlive? = null
        private var since = 0L

        fun on() { if (current == null) { current = SilentKeepAlive().apply { start() }; since = SystemClock.elapsedRealtime() } }
        fun off() { current?.release(); current = null }

        /** Temps restant avant que la barre de son soit sûrement prête. */
        fun warmUpLeft(): Long = if (current == null) 0 else (WARM_UP - (SystemClock.elapsedRealtime() - since)).coerceAtLeast(0)
        private const val WARM_UP = 2_500L
    }
}

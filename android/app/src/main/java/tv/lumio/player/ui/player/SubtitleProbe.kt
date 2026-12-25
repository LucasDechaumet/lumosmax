package tv.lumio.player.ui.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.TrackOutput
import java.util.concurrent.ConcurrentHashMap

/**
 * Compte les sous-titres réellement présents dans chaque piste au fil du téléchargement. Beaucoup de fichiers
 * et de chaînes annoncent des pistes vides : on ne propose que celles qui contiennent du texte.
 */
@OptIn(UnstableApi::class)
class SubtitleProbe {
    /** Identifiant de piste → nombre de sous-titres rencontrés. */
    private val counts = ConcurrentHashMap<String, Int>()

    fun reset() = counts.clear()

    /** Nombre de sous-titres vus jusqu'ici, ou null si la piste ne passe pas par ici (flux HLS). */
    fun count(id: String?): Int? = id?.let { counts[it] }

    fun wrap(factory: ExtractorsFactory) = ExtractorsFactory { factory.createExtractors().map { Probe(it) }.toTypedArray() }

    private inner class Probe(private val inner: Extractor) : Extractor by inner {
        override fun init(output: ExtractorOutput) = inner.init(object : ExtractorOutput by output {
            private val texts = HashMap<Int, TrackOutput>()
            override fun track(id: Int, type: Int): TrackOutput {
                val track = output.track(id, type)
                return if (type == C.TRACK_TYPE_TEXT) texts.getOrPut(id) { Counter(track) } else track
            }
        })
        override fun getUnderlyingImplementation(): Extractor = inner.underlyingImplementation
        override fun getSniffFailureDetails() = inner.sniffFailureDetails
    }

    private inner class Counter(private val inner: TrackOutput) : TrackOutput by inner {
        private var id: String? = null
        private var captions = false
        private var hasText = true

        override fun format(format: Format) {
            id = format.id
            captions = format.sampleMimeType == MimeTypes.APPLICATION_CEA608 || format.sampleMimeType == MimeTypes.APPLICATION_CEA708
            hasText = !captions
            format.id?.let { counts.putIfAbsent(it, 0) }
            inner.format(format)
        }

        override fun sampleData(data: ParsableByteArray, length: Int, part: Int) {
            // Le direct transporte souvent des sous-titres « vides » : des paquets de remplissage, sans caractères.
            if (captions && !hasText) {
                val end = data.position + length - 2
                for (i in data.position until end step 3) {
                    val header = data.data[i].toInt()
                    if (header and 4 != 0 && header and 3 <= 1 && (data.data[i + 1].toInt() and 0x7F != 0 || data.data[i + 2].toInt() and 0x7F != 0)) { hasText = true; break }
                }
            }
            inner.sampleData(data, length, part)
        }

        override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {
            if (hasText) id?.let { counts[it] = (counts[it] ?: 0) + 1 }
            if (captions) hasText = false
            inner.sampleMetadata(timeUs, flags, size, offset, cryptoData)
        }
    }
}

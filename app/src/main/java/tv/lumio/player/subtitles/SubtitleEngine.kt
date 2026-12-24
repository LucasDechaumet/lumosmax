package tv.lumio.player.subtitles

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.tasks.await

object Languages {
    val targets = linkedMapOf(
        "fr" to "Français", "en" to "Anglais", "es" to "Espagnol", "de" to "Allemand",
        "it" to "Italien", "pt" to "Portugais", "nl" to "Néerlandais", "ar" to "Arabe", "tr" to "Turc",
    )

    fun name(code: String?): String = code?.let { targets[normalize(it)] ?: it.uppercase() } ?: "Inconnue"

    /** "eng", "en-US", "fre" → code ML Kit à 2 lettres. */
    fun normalize(code: String?): String? {
        val c = code?.lowercase()?.substringBefore('-')?.substringBefore('_') ?: return null
        return when (c) {
            "eng" -> "en"; "fre", "fra" -> "fr"; "spa" -> "es"; "ger", "deu" -> "de"; "ita" -> "it"
            "por" -> "pt"; "dut", "nld" -> "nl"; "ara" -> "ar"; "tur" -> "tr"; "und", "" -> null
            else -> c.takeIf { TranslateLanguage.fromLanguageTag(it) != null }
        }
    }
}

data class SubtitleLine(val original: String, val translated: String?)

/**
 * Reçoit le texte des sous-titres du flux, détecte la langue et le traduit sur l'appareil
 * (Google ML Kit, hors ligne une fois le modèle téléchargé, environ 30 Mo par langue).
 */
class SubtitleEngine(private val scope: CoroutineScope) {

    private val _line = MutableStateFlow<SubtitleLine?>(null)
    val line: StateFlow<SubtitleLine?> = _line

    private val _status = MutableStateFlow<String?>(null)
    val status: StateFlow<String?> = _status

    var targetLanguage: String = "fr"
        set(value) { if (field != value) { field = value; resetTranslator() } }

    /** Langue de la piste (si le flux la déclare) ; sinon détection automatique. */
    var trackLanguage: String? = null
        set(value) { val n = Languages.normalize(value); if (field != n) { field = n; detected = null; resetTranslator() } }

    var translationEnabled = false

    private var detected: String? = null
    private var translator: Translator? = null
    private var translatorPair: Pair<String, String>? = null
    private val cache = object : LinkedHashMap<String, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 200
    }
    private var pending: Job? = null
    private val languageId = LanguageIdentification.getClient()

    fun onCueText(raw: String?) {
        val text = raw?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
        if (text.isEmpty()) { pending?.cancel(); _line.value = null; return }
        val cached = cache[text]
        _line.value = SubtitleLine(text, cached ?: _line.value?.takeIf { text.startsWith(it.original.take(12)) }?.translated)
        if (!translationEnabled || cached != null) return

        pending?.cancel()
        pending = scope.launch {
            // Les sous-titres « roll-up » du direct arrivent mot à mot : on attend que la phrase se stabilise.
            val endOfSentence = text.endsWith('.') || text.endsWith('?') || text.endsWith('!')
            delay(if (endOfSentence) 80 else 450)
            val result = translate(text) ?: return@launch
            cache[text] = result
            if (_line.value?.original == text) _line.value = SubtitleLine(text, result)
        }
    }

    private suspend fun translate(text: String): String? {
        val source = trackLanguage ?: detected ?: detect(text) ?: return null
        val target = targetLanguage
        if (source == target) return text
        val t = translatorFor(source, target) ?: return null
        return runCatching { t.translate(text).await() }.getOrNull()
    }

    private suspend fun detect(text: String): String? {
        if (text.length < 12) return null
        val tag = runCatching { languageId.identifyLanguage(text).await() }.getOrNull()
        return Languages.normalize(tag)?.also { detected = it }
    }

    private suspend fun translatorFor(source: String, target: String): Translator? {
        if (translatorPair == source to target) return translator
        val src = TranslateLanguage.fromLanguageTag(source) ?: return null.also { _status.value = "Langue ${source.uppercase()} non prise en charge" }
        val dst = TranslateLanguage.fromLanguageTag(target) ?: return null
        val t = Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(src).setTargetLanguage(dst).build())
        _status.value = "Préparation de la traduction ${Languages.name(source)} → ${Languages.name(target)}…"
        return try {
            t.downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
            _status.value = null
            translator?.close()
            translator = t; translatorPair = source to target
            t
        } catch (e: CancellationException) {
            t.close(); throw e
        } catch (e: Exception) {
            t.close(); _status.value = "Traduction indisponible : vérifiez la connexion"; null
        }
    }

    private fun resetTranslator() {
        translator?.close(); translator = null; translatorPair = null; cache.clear()
    }

    fun clear() { pending?.cancel(); _line.value = null }

    fun release() {
        pending?.cancel(); translator?.close(); languageId.close()
    }
}

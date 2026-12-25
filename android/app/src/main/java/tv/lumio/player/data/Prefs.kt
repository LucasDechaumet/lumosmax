package tv.lumio.player.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/** Un compte enregistré : ses identifiants, favoris, historique et réglages sont rangés à part. */
data class Profile(val id: String, val name: String, val color: Int, val pin: String? = null)

/** Avancement d'un contenu. [at] = dernière lecture (0 : jamais lu ici, seulement marqué comme vu). */
data class Progress(val position: Long, val duration: Long, val at: Long, val watched: Boolean) {
    val fraction get() = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
}

/**
 * Stockage local. Les réglages et l'historique dépendent du profil actif.
 * Clés de contenu : « ch:id » chaîne, « mv:id » film, « sr:id » série, « ep:idSérie:idÉpisode » épisode.
 */
class Prefs(private val context: Context) {
    private val app = context.getSharedPreferences("app", Context.MODE_PRIVATE)
    private lateinit var sp: SharedPreferences

    private val _profiles = MutableStateFlow<List<Profile>>(emptyList())
    val profiles: StateFlow<List<Profile>> = _profiles
    var activeId: String? = null
        private set
    val activeProfile get() = _profiles.value.firstOrNull { it.id == activeId }

    private val _favorites = MutableStateFlow<Set<String>>(emptySet())
    private val _history = MutableStateFlow<Map<String, Progress>>(emptyMap())
    private val _episodeCounts = MutableStateFlow<Map<String, Int>>(emptyMap())
    /** Chaînes favorites et contenus « à voir ». */
    val favorites: StateFlow<Set<String>> = _favorites
    val history: StateFlow<Map<String, Progress>> = _history
    /** Nombre total d'épisodes des séries déjà ouvertes, pour savoir si une série est entièrement vue. */
    val episodeCounts: StateFlow<Map<String, Int>> = _episodeCounts

    init {
        _profiles.value = runCatching {
            JSONArray(app.getString("profiles", "[]")).objects().map {
                Profile(it.getString("id"), it.getString("name"), it.optInt("color"), it.optString("pin").ifBlank { null })
            }
        }.getOrDefault(emptyList())
        if (_profiles.value.isEmpty()) migrateSingleAccount()
        activate(_profiles.value.firstOrNull { it.id == app.getString("active", null) }?.id ?: _profiles.value.firstOrNull()?.id)
    }

    /** Les versions précédentes ne géraient qu'un compte : il devient le premier profil. */
    private fun migrateSingleAccount() {
        val old = context.getSharedPreferences("lumio", Context.MODE_PRIVATE)
        if (old.getString("source", null) == null) return
        val profile = Profile("p1", "Profil 1", 0)
        val e = file(profile.id).edit()
        old.all.forEach { (k, v) ->
            @Suppress("UNCHECKED_CAST")
            when (v) {
                is String -> e.putString(k, v); is Int -> e.putInt(k, v); is Long -> e.putLong(k, v)
                is Boolean -> e.putBoolean(k, v); is Float -> e.putFloat(k, v); is Set<*> -> e.putStringSet(k, v as Set<String>)
            }
        }
        if (e.commit()) { saveProfiles(listOf(profile)); old.edit().clear().apply() }
    }

    private fun file(id: String?) = context.getSharedPreferences("profile_${id ?: "none"}", Context.MODE_PRIVATE)

    private fun saveProfiles(list: List<Profile>) {
        _profiles.value = list
        app.edit().putString("profiles", JSONArray(list.map {
            JSONObject().put("id", it.id).put("name", it.name).put("color", it.color).put("pin", it.pin ?: "")
        }).toString()).commit()
    }

    fun activate(id: String?) {
        activeId = id
        sp = file(id)
        app.edit().putString("active", id).apply()
        _favorites.value = sp.getStringSet("favs", emptySet())!!.toSet()
        val history = HashMap<String, Progress>()
        val counts = HashMap<String, Int>()
        sp.all.forEach { (k, v) ->
            if (k.startsWith("h:") && v is String) decode(v)?.let { history[k.drop(2)] = it }
            if (k.startsWith("n:") && v is Int) counts[k.drop(2)] = v
        }
        _history.value = history
        _episodeCounts.value = counts
    }

    fun addProfile(name: String, source: Source): Profile {
        val used = _profiles.value.map { it.color }.toSet()
        val color = (0 until PROFILE_COLORS).firstOrNull { it !in used } ?: (_profiles.value.size % PROFILE_COLORS)
        val profile = Profile("p" + System.currentTimeMillis(), name.ifBlank { "Profil ${_profiles.value.size + 1}" }, color)
        saveProfiles(_profiles.value + profile)
        activate(profile.id)
        this.source = source
        return profile
    }

    fun updateProfile(profile: Profile) = saveProfiles(_profiles.value.map { if (it.id == profile.id) profile else it })

    fun removeProfile(id: String) {
        file(id).edit().clear().commit()
        saveProfiles(_profiles.value.filterNot { it.id == id })
        if (activeId == id) activate(_profiles.value.firstOrNull()?.id)
    }

    var source: Source?
        get() {
            val raw = sp.getString("source", null) ?: return null
            val o = JSONObject(raw)
            return when (o.optString("type")) {
                "xtream" -> Source.Xtream(o.getString("server"), o.getString("user"), o.getString("pass"))
                "m3u" -> Source.M3u(o.getString("url"), o.optString("epg").ifBlank { null })
                else -> null
            }
        }
        set(value) {
            val o = when (value) {
                is Source.Xtream -> JSONObject().put("type", "xtream").put("server", value.server)
                    .put("user", value.username).put("pass", value.password)
                is Source.M3u -> JSONObject().put("type", "m3u").put("url", value.url).put("epg", value.epgUrl ?: "")
                null -> null
            }
            sp.edit().putString("source", o?.toString()).apply()
        }

    var liveFormat: String
        get() = sp.getString("liveFormat", "ts")!!
        set(v) = sp.edit().putString("liveFormat", v).apply()

    var networkMode: NetworkMode
        get() = runCatching { NetworkMode.valueOf(app.getString("network", NetworkMode.AUTO.name)!!) }.getOrDefault(NetworkMode.AUTO)
        set(v) = app.edit().putString("network", v.name).apply()

    /** Vrai : le Dolby part tel quel vers la barre de son (surround, mais environ 1 s de silence après une pause). */
    var dolbyPassthrough: Boolean
        get() = app.getBoolean("dolby", false)
        set(v) = app.edit().putBoolean("dolby", v).apply()

    /** Coin de la petite fenêtre du multi-écran. */
    var pipRight: Boolean
        get() = app.getBoolean("pipRight", true)
        set(v) = app.edit().putBoolean("pipRight", v).apply()
    var pipBottom: Boolean
        get() = app.getBoolean("pipBottom", true)
        set(v) = app.edit().putBoolean("pipBottom", v).apply()

    /** Animation de démarrage (sinon l'app s'ouvre directement sur les profils). */
    var intro: Boolean
        get() = app.getBoolean("intro", true)
        set(v) = app.edit().putBoolean("intro", v).apply()

    /** Langue audio choisie d'office (« fr », « en »…) ; vide : la piste principale du fichier. */
    var audioLanguage: String
        get() = sp.getString("audioLang", "")!!
        set(v) = sp.edit().putString("audioLang", v).apply()

    var autoNext: Boolean
        get() = sp.getBoolean("autoNext", true)
        set(v) = sp.edit().putBoolean("autoNext", v).apply()

    /** Saut avant / arrière, en secondes (10 ou 30). */
    var skipSeconds: Int
        get() = sp.getInt("skip", 10)
        set(v) = sp.edit().putInt("skip", v).apply()

    var subtitleBackground: Boolean
        get() = sp.getBoolean("subBack", true)
        set(v) = sp.edit().putBoolean("subBack", v).apply()

    var introSound: Boolean
        get() = app.getBoolean("introSound", true)
        set(v) = app.edit().putBoolean("introSound", v).apply()

    var subtitleMode: SubtitleMode
        get() = runCatching { SubtitleMode.valueOf(sp.getString("subMode", SubtitleMode.OFF.name)!!) }.getOrDefault(SubtitleMode.OFF)
        set(v) = sp.edit().putString("subMode", v.name).apply()

    var subtitleSize: Int
        get() = sp.getInt("subSize", 1)
        set(v) = sp.edit().putInt("subSize", v).apply()

    var targetLanguage: String
        get() = sp.getString("targetLang", "fr")!!
        set(v) = sp.edit().putString("targetLang", v).apply()

    fun toggleFavorite(key: String) {
        val set = _favorites.value.toMutableSet().apply { if (!add(key)) remove(key) }
        _favorites.value = set
        sp.edit().putStringSet("favs", set).apply()
    }

    /** Position de reprise (ms). [url] sert à retrouver les positions des anciennes versions. */
    fun resumePosition(key: String?, url: String): Long =
        _history.value[key]?.position ?: sp.getLong("pos:" + url.hashCode(), 0L)

    /** Enregistre l'avancement ; au-delà du seuil (générique de fin), le contenu est « vu ». */
    fun record(key: String, position: Long, duration: Long) {
        val before = _history.value[key]
        if (key.startsWith("ch:")) { put(key, Progress(0, 0, System.currentTimeMillis(), false)); return }
        if (duration <= 0 || (position < 30_000 && before == null)) return
        val done = position >= duration * (if (key.startsWith("ep:")) 0.95 else 0.92)
        put(key, Progress(if (done || position < 30_000) 0 else position, duration, System.currentTimeMillis(), done || before?.watched == true))
    }

    fun setWatched(keys: List<String>, watched: Boolean) {
        val map = _history.value.toMutableMap()
        val e = sp.edit()
        keys.forEach { k ->
            val p = Progress(0, map[k]?.duration ?: 0, map[k]?.at ?: 0, watched)
            map[k] = p; e.putString("h:$k", encode(p))
        }
        _history.value = map
        e.apply()
    }

    /** Efface lectures récentes, reprises et « déjà vu ». Les favoris et la liste À voir restent. */
    fun clearHistory() {
        val e = sp.edit()
        sp.all.keys.filter { it.startsWith("h:") || it.startsWith("pos:") }.forEach { e.remove(it) }
        e.apply()
        _history.value = emptyMap()
    }

    fun restart(key: String?, url: String) {
        _history.value[key]?.let { put(key!!, it.copy(position = 0)) }
        sp.edit().remove("pos:" + url.hashCode()).apply()
    }

    private fun put(key: String, p: Progress) {
        _history.value = _history.value + (key to p)
        sp.edit().putString("h:$key", encode(p)).apply()
    }

    fun setEpisodeCount(seriesId: String, count: Int) {
        if (_episodeCounts.value[seriesId] == count) return
        _episodeCounts.value = _episodeCounts.value + (seriesId to count)
        sp.edit().putInt("n:$seriesId", count).apply()
    }

    private fun encode(p: Progress) = "${p.position}|${p.duration}|${p.at}|${if (p.watched) 1 else 0}"
    private fun decode(s: String): Progress? = s.split('|').takeIf { it.size == 4 }?.let {
        Progress(it[0].toLongOrNull() ?: 0, it[1].toLongOrNull() ?: 0, it[2].toLongOrNull() ?: 0, it[3] == "1")
    }

    companion object { const val PROFILE_COLORS = 6 }
}

/** Vue d'ensemble prête à afficher : quoi est vu, commencé, à voir, et dans quel ordre on l'a regardé. */
class Marks(val favorites: Set<String>, history: Map<String, Progress>, episodeCounts: Map<String, Int>) {
    private val watched = HashSet<String>()
    private val started = HashMap<String, Float>()
    /** Clés « ch: », « mv: » et « sr: », de la lecture la plus récente à la plus ancienne. */
    val recent: List<String>

    init {
        val last = HashMap<String, Long>()
        val seen = HashMap<String, Int>()
        history.forEach { (k, p) ->
            val series = if (k.startsWith("ep:")) k.substring(3).substringBeforeLast(':') else null
            if (p.watched) { watched += k; if (series != null) seen[series] = (seen[series] ?: 0) + 1 }
            if (p.position > 0) started[k] = p.fraction
            if (p.at > 0) { val key = series?.let { "sr:$it" } ?: k; last[key] = maxOf(last[key] ?: 0, p.at) }
        }
        seen.forEach { (id, n) -> episodeCounts[id]?.let { if (it > 0 && n >= it) watched += "sr:$id" } }
        recent = last.entries.sortedByDescending { it.value }.map { it.key }
    }

    fun isWatched(key: String) = key in watched
    fun progress(key: String): Float? = started[key]
    fun recentIds(prefix: String, max: Int = 20) = recent.asSequence().filter { it.startsWith(prefix) }.take(max).map { it.substring(prefix.length) }.toList()
}

enum class NetworkMode(val label: String, val detail: String) {
    AUTO("Automatique", "Passe seule en qualité plus légère si l'image se coupe"),
    ECO("Économe", "Choisit la version la plus légère et garde plus d'avance"),
    MAX("Qualité maximale", "Ne change jamais la chaîne choisie"),
}

enum class SubtitleMode(val label: String) {
    OFF("Désactivés"),
    ORIGINAL("Langue d'origine"),
    TRANSLATED("Traduits"),
    BOTH("Les deux"),
}

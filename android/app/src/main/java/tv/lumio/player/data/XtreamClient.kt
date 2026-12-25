package tv.lumio.player.data

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder

/** Client de l'API Xtream Codes (player_api.php). */
class XtreamClient(private val src: Source.Xtream, private val liveExt: String = "ts") {

    private fun api(action: String? = null, vararg params: Pair<String, String>): String {
        val sb = StringBuilder("${src.base}/player_api.php?username=")
            .append(enc(src.username)).append("&password=").append(enc(src.password))
        if (action != null) sb.append("&action=").append(action)
        params.forEach { (k, v) -> sb.append('&').append(k).append('=').append(enc(v)) }
        return sb.toString()
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    suspend fun authenticate(): AccountInfo {
        val json = JSONObject(Http.getText(api()))
        val user = json.optJSONObject("user_info") ?: throw IOException("Réponse du serveur invalide")
        if (user.optInt("auth", 1) == 0) throw IOException("Identifiants refusés")
        val status = user.optString("status")
        if (status.isNotEmpty() && !status.equals("Active", true)) throw IOException("Compte $status")
        return AccountInfo(
            status = status.ifEmpty { "Active" },
            expiry = user.optString("exp_date").toLongOrNull()?.times(1000),
            maxConnections = user.optString("max_connections"),
        )
    }

    suspend fun liveCategories() = categories("get_live_categories")
    suspend fun vodCategories() = categories("get_vod_categories")
    suspend fun seriesCategories() = categories("get_series_categories")

    private suspend fun categories(action: String): List<Category> =
        array(api(action)).objects().map { Category(it.s("category_id"), it.s("category_name")) }

    suspend fun liveStreams(): List<Channel> = array(api("get_live_streams")).objects().mapIndexed { i, o ->
        val id = o.s("stream_id")
        Channel(
            id = id,
            name = o.s("name"),
            logo = o.sOrNull("stream_icon"),
            categoryId = o.s("category_id"),
            url = "${src.base}/live/${src.username}/${src.password}/$id.$liveExt",
            epgId = o.sOrNull("epg_channel_id"),
            number = o.s("num").toIntOrNull() ?: (i + 1),
        )
    }

    suspend fun vodStreams(): List<Movie> = array(api("get_vod_streams")).objects().map { o ->
        val id = o.s("stream_id")
        val ext = o.sOrNull("container_extension") ?: "mp4"
        Movie(
            id = id,
            name = o.s("name"),
            poster = o.sOrNull("stream_icon"),
            categoryId = o.s("category_id"),
            url = "${src.base}/movie/${src.username}/${src.password}/$id.$ext",
            rating = o.sOrNull("rating")?.takeIf { it != "0" },
            year = o.sOrNull("year") ?: o.sOrNull("releaseDate")?.take(4),
        )
    }

    suspend fun series(): List<Series> = array(api("get_series")).objects().map { o ->
        Series(
            id = o.s("series_id"),
            name = o.s("name"),
            poster = o.sOrNull("cover"),
            categoryId = o.s("category_id"),
            plot = o.sOrNull("plot"),
            rating = o.sOrNull("rating")?.takeIf { it != "0" },
            year = o.sOrNull("year") ?: o.sOrNull("releaseDate")?.take(4),
        )
    }

    suspend fun movieInfo(movie: Movie): MovieDetail {
        val info = runCatching { JSONObject(Http.getText(api("get_vod_info", "vod_id" to movie.id))).optJSONObject("info") }
            .getOrNull() ?: JSONObject()
        return MovieDetail(
            movie = movie,
            backdrop = info.optJSONArray("backdrop_path")?.optString(0)?.takeIf { it.isNotBlank() },
            plot = info.sOrNull("plot") ?: info.sOrNull("description"),
            genre = info.sOrNull("genre"),
            cast = info.sOrNull("cast") ?: info.sOrNull("actors"),
            director = info.sOrNull("director"),
            duration = info.sOrNull("duration"),
        )
    }

    suspend fun seriesInfo(series: Series): SeriesDetail {
        val json = JSONObject(Http.getText(api("get_series_info", "series_id" to series.id)))
        val info = json.optJSONObject("info") ?: JSONObject()
        val seasons = sortedMapOf<Int, List<Episode>>()
        val eps = json.opt("episodes")
        val seasonArrays: List<Pair<Int, JSONArray>> = when (eps) {
            is JSONObject -> eps.keys().asSequence().mapNotNull { k -> eps.optJSONArray(k)?.let { (k.toIntOrNull() ?: 0) to it } }.toList()
            is JSONArray -> (0 until eps.length()).mapNotNull { i -> eps.optJSONArray(i)?.let { (i + 1) to it } }
            else -> emptyList()
        }
        for ((seasonNum, arr) in seasonArrays) {
            seasons[seasonNum] = arr.objects().map { e ->
                val id = e.s("id")
                val ext = e.sOrNull("container_extension") ?: "mp4"
                val einfo = e.optJSONObject("info")
                Episode(
                    id = id,
                    title = e.s("title"),
                    season = e.s("season").toIntOrNull() ?: seasonNum,
                    number = e.s("episode_num").toIntOrNull() ?: 0,
                    url = "${src.base}/series/${src.username}/${src.password}/$id.$ext",
                    plot = einfo?.sOrNull("plot"),
                    image = einfo?.sOrNull("movie_image"),
                    duration = einfo?.sOrNull("duration"),
                )
            }.sortedBy { it.number }
        }
        return SeriesDetail(
            series = series,
            backdrop = info.optJSONArray("backdrop_path")?.optString(0)?.takeIf { it.isNotBlank() },
            plot = info.sOrNull("plot") ?: series.plot,
            genre = info.sOrNull("genre"),
            cast = info.sOrNull("cast"),
            seasons = seasons,
        )
    }

    /** Programme en cours et suivant (titres encodés en base64 par l'API). */
    suspend fun shortEpg(streamId: String, limit: Int = 4): List<Programme> {
        val json = JSONObject(Http.getText(api("get_short_epg", "stream_id" to streamId, "limit" to "$limit")))
        val list = json.optJSONArray("epg_listings") ?: return emptyList()
        return list.objects().mapNotNull { o ->
            val start = o.optString("start_timestamp").toLongOrNull() ?: return@mapNotNull null
            val end = o.optString("stop_timestamp").toLongOrNull() ?: return@mapNotNull null
            Programme(b64(o.optString("title")), b64(o.optString("description")).ifBlank { null }, start * 1000, end * 1000)
        }.filter { it.end > System.currentTimeMillis() }
    }

    private fun b64(s: String): String =
        runCatching { String(Base64.decode(s, Base64.DEFAULT), Charsets.UTF_8) }.getOrDefault(s).trim()

    private suspend fun array(url: String): JSONArray {
        val text = Http.getText(url).trim()
        return if (text.startsWith("[")) JSONArray(text) else JSONArray()
    }
}

data class AccountInfo(val status: String, val expiry: Long?, val maxConnections: String)

internal fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }
internal fun JSONObject.s(key: String): String = if (isNull(key)) "" else optString(key, "")
internal fun JSONObject.sOrNull(key: String): String? = s(key).takeIf { it.isNotBlank() && it != "null" }

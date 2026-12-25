package tv.lumio.player.data

import java.io.InputStream

/** Analyse une playlist M3U / M3U8 étendue. */
object M3uParser {

    data class Result(
        val epgUrl: String?,
        val channels: List<Channel>,
        val categories: List<Category>,
        val movies: List<Movie>,
        val movieCategories: List<Category>,
    )

    private val attr = Regex("""([\w-]+)="([^"]*)"""")

    fun parse(input: InputStream): Result {
        var epgUrl: String? = null
        val channels = ArrayList<Channel>()
        val movies = ArrayList<Movie>()
        val liveGroups = LinkedHashMap<String, Category>()
        val movieGroups = LinkedHashMap<String, Category>()

        var pendingAttrs: Map<String, String>? = null
        var pendingName: String? = null
        var pendingGroup: String? = null

        input.bufferedReader(Charsets.UTF_8).useLines { lines ->
            for (rawLine in lines) {
                val line = rawLine.trim()
                when {
                    line.isEmpty() -> Unit
                    line.startsWith("#EXTM3U") -> {
                        val a = attributes(line)
                        epgUrl = a["url-tvg"] ?: a["x-tvg-url"]
                    }
                    line.startsWith("#EXTINF") -> {
                        pendingAttrs = attributes(line)
                        pendingName = line.substringAfterLast("\",", "").ifEmpty { line.substringAfterLast(',') }.trim()
                    }
                    line.startsWith("#EXTGRP:") -> pendingGroup = line.removePrefix("#EXTGRP:").trim()
                    line.startsWith("#") -> Unit
                    else -> {
                        val a = pendingAttrs ?: emptyMap()
                        val name = pendingName?.takeIf { it.isNotBlank() } ?: a["tvg-name"] ?: line.substringAfterLast('/')
                        val group = a["group-title"]?.takeIf { it.isNotBlank() } ?: pendingGroup ?: "Sans catégorie"
                        val isVod = line.contains("/movie/") || line.contains("/series/") ||
                            Regex("""\.(mp4|mkv|avi|mov)(\?.*)?$""", RegexOption.IGNORE_CASE).containsMatchIn(line)
                        if (isVod) {
                            val cat = movieGroups.getOrPut(group) { Category("m${movieGroups.size}", group) }
                            movies += Movie(
                                id = "m${movies.size}", name = name, poster = a["tvg-logo"],
                                categoryId = cat.id, url = line, rating = null, year = null,
                            )
                        } else {
                            val cat = liveGroups.getOrPut(group) { Category("c${liveGroups.size}", group) }
                            channels += Channel(
                                id = "l${channels.size}", name = name, logo = a["tvg-logo"]?.takeIf { it.isNotBlank() },
                                categoryId = cat.id, url = line,
                                epgId = a["tvg-id"]?.takeIf { it.isNotBlank() } ?: a["tvg-name"],
                                number = a["tvg-chno"]?.toIntOrNull() ?: (channels.size + 1),
                            )
                        }
                        pendingAttrs = null; pendingName = null; pendingGroup = null
                    }
                }
            }
        }
        return Result(epgUrl, channels, liveGroups.values.toList(), movies, movieGroups.values.toList())
    }

    private fun attributes(line: String): Map<String, String> =
        attr.findAll(line).associate { it.groupValues[1].lowercase() to it.groupValues[2] }
}

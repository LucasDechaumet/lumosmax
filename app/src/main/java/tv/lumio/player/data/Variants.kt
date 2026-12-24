package tv.lumio.player.data

/** Une même chaîne existe souvent en plusieurs qualités (« TF1 FHD », « TF1 HD », « TF1 SD », « TF1 H265 »). */
object Variants {
    private val quality = Regex("""(?i)\b(UHD|4K|8K|FHD|HD|SD|LQ|H\.?265|HEVC|H\.?264|RAW|\d{2}\s?FPS|(1080|720|576|480)P?)\b""")
    private val clean = Regex("""[^\p{L}\p{N}+]+""")
    private var source: List<Channel>? = null
    private var groups: Map<String, List<Channel>> = emptyMap()

    private fun base(name: String) = name.replace(quality, " ").replace(clean, " ").trim().lowercase()

    /** Débit relatif estimé d'après le nom. */
    private fun weight(name: String): Int {
        val n = name.uppercase()
        fun has(vararg t: String) = t.any { Regex("\\b${Regex.escape(it)}\\b").containsMatchIn(n) }
        return when {
            has("LQ", "480P") -> 0
            has("SD", "576P") -> 1
            has("H265", "H.265", "HEVC") -> if (has("4K", "UHD")) 5 else 2
            has("4K", "UHD", "8K") -> 6
            has("FHD", "1080P", "1080", "RAW") -> 4
            else -> 3
        }
    }

    fun label(channel: Channel) = when (weight(channel.name)) { 0, 1 -> "SD"; 2 -> "H265"; 3 -> "HD"; 4 -> "Full HD"; else -> "4K" }

    /** Versions plus légères de la chaîne, de la plus proche en qualité à la plus légère. À appeler hors du fil principal. */
    @Synchronized
    fun lighter(channel: Channel, all: List<Channel>): List<Channel> {
        if (source !== all) { groups = all.groupBy { base(it.name) }; source = all }
        val key = base(channel.name)
        if (key.length < 2) return emptyList()
        val w = weight(channel.name)
        return groups[key].orEmpty().filter { weight(it.name) < w }.sortedByDescending { weight(it.name) }
    }
}

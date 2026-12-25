package tv.lumio.player.data

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Lecture en flux d'un guide XMLTV. On ne garde que les programmes de la fenêtre
 * [now - 3h, now + 24h] pour les chaînes connues, afin de rester léger en mémoire.
 */
object XmltvParser {

    fun parse(input: InputStream, wantedIds: Set<String>): Map<String, List<Programme>> {
        val now = System.currentTimeMillis()
        val from = now - 3 * 3600_000L
        val to = now + 24 * 3600_000L
        val fmt = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US)
        val fmtNoTz = SimpleDateFormat("yyyyMMddHHmmss", Locale.US)
        fun time(s: String?): Long? = s?.trim()?.let {
            runCatching { fmt.parse(it)?.time }.getOrNull() ?: runCatching { fmtNoTz.parse(it.take(14))?.time }.getOrNull()
        }

        val wantedLower = wantedIds.associateBy { it.lowercase() }
        val out = HashMap<String, MutableList<Programme>>()
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(input, null)

        var channel: String? = null
        var start = 0L; var stop = 0L
        var title: String? = null; var desc: String? = null
        var inProgramme = false

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "programme" -> {
                        val ch = parser.getAttributeValue(null, "channel")
                        val key = ch?.let { wantedLower[it.lowercase()] }
                        val s = time(parser.getAttributeValue(null, "start"))
                        val e = time(parser.getAttributeValue(null, "stop"))
                        if (key != null && s != null && e != null && e >= from && s <= to) {
                            inProgramme = true; channel = key; start = s; stop = e; title = null; desc = null
                        } else inProgramme = false
                    }
                    "title" -> if (inProgramme && title == null) title = parser.nextText()
                    "desc" -> if (inProgramme && desc == null) desc = parser.nextText()
                }
                XmlPullParser.END_TAG -> if (parser.name == "programme" && inProgramme) {
                    out.getOrPut(channel!!) { ArrayList() } += Programme(title ?: "", desc, start, stop)
                    inProgramme = false
                }
            }
            event = parser.next()
        }
        out.values.forEach { it.sortBy { p -> p.start } }
        return out
    }
}

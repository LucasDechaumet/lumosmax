package tv.lumio.player.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

object Http {
    const val USER_AGENT = "Lumio/0.1 (Android TV)"

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    suspend fun getText(url: String): String = withContext(Dispatchers.IO) {
        client.newCall(request(url)).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            resp.body?.string() ?: throw IOException("Réponse vide")
        }
    }

    /** Ouvre un flux, décompressé si l'URL ou le contenu est en gzip. */
    suspend fun <T> withStream(url: String, block: (InputStream) -> T): T = withContext(Dispatchers.IO) {
        client.newCall(request(url)).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            val raw = resp.body?.byteStream() ?: throw IOException("Réponse vide")
            val buffered = raw.buffered()
            buffered.mark(2)
            val b1 = buffered.read(); val b2 = buffered.read()
            buffered.reset()
            val stream = if (b1 == 0x1f && b2 == 0x8b) GZIPInputStream(buffered) else buffered
            block(stream)
        }
    }

    private fun request(url: String) = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
}

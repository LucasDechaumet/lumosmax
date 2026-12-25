package tv.lumio.player.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import tv.lumio.player.ui.theme.Lumio

/** Fond noir avec un halo discret, teinté par l'image de l'élément sélectionné. */
@Composable
fun AmbientBackground(artwork: String?, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val glow = animateColorAsState(rememberArtColor(artwork), tween(700), label = "glow")
    Box(
        modifier.fillMaxSize().drawBehind {
            drawRect(Color.Black)
            // La couleur est lue ici : l'animation redessine sans recomposer l'écran.
            drawRect(
                Brush.radialGradient(
                    listOf(glow.value.copy(alpha = 0.62f), glow.value.copy(alpha = 0.2f), Color.Transparent),
                    center = Offset(size.width * 0.3f, size.height * 0.34f), radius = size.width * 0.62f,
                ),
            )
        },
        content = content,
    )
}

@Composable
private fun rememberArtColor(url: String?): Color {
    val context = LocalContext.current
    var color by remember { mutableStateOf(Lumio.Glow) }
    LaunchedEffect(url) {
        delay(220) // rien à calculer pendant un défilement rapide
        color = if (url.isNullOrBlank()) Lumio.Glow else ArtColors.of(context, url)
    }
    return color
}

private object ArtColors {
    private val cache = LruCache<String, Color>(300)

    suspend fun of(context: Context, url: String): Color {
        cache.get(url)?.let { return it }
        val request = ImageRequest.Builder(context).data(url).size(48).allowHardware(false).build()
        val bitmap = (context.imageLoader.execute(request).drawable as? BitmapDrawable)?.bitmap ?: return Lumio.Glow
        return withContext(Dispatchers.Default) { dominant(bitmap) }.also { cache.put(url, it) }
    }

    /** Moyenne pondérée par la saturation, ramenée à une teinte sombre lisible derrière du texte blanc. */
    private fun dominant(bitmap: Bitmap): Color {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val hsv = FloatArray(3)
        var r = 0f; var g = 0f; var b = 0f; var total = 0f
        for (p in pixels) {
            if (p ushr 24 < 128) continue
            android.graphics.Color.colorToHSV(p, hsv)
            val weight = hsv[1] * hsv[2]
            if (weight < 0.12f) continue
            r += (p shr 16 and 0xFF) * weight; g += (p shr 8 and 0xFF) * weight; b += (p and 0xFF) * weight
            total += weight
        }
        if (total < pixels.size * 0.01f) return Lumio.Glow
        android.graphics.Color.RGBToHSV((r / total).toInt(), (g / total).toInt(), (b / total).toInt(), hsv)
        hsv[1] = hsv[1].coerceAtMost(0.7f); hsv[2] = 0.42f
        return Color(android.graphics.Color.HSVToColor(hsv))
    }
}

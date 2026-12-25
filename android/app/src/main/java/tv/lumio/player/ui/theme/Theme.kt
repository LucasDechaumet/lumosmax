package tv.lumio.player.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Typography
import androidx.tv.material3.darkColorScheme
import tv.lumio.player.R

/** Même langage visuel que l'accueil de la TV : noir, halo coloré, verre dépoli, focus lumineux. */
object Lumio {
    val Background = Color(0xFF000000)
    val Elevated = Color(0xFF161618)
    val Tile = Color(0xFF1C1C1E)
    val TileFocused = Color(0xFF3A3A3F)
    val Panel = Color(0xFA1A1A1D)
    val Hairline = Color(0x26FFFFFF)
    val GlassBorder = Color(0x38FFFFFF)
    val Glass = Color(0x1FFFFFFF)
    val GlassStrong = Color(0x3DFFFFFF)
    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xB3FFFFFF)
    val TextTertiary = Color(0x73FFFFFF)
    val Focus = Color(0xFFF5F5F7)
    val OnFocus = Color(0xFF111111)
    val Live = Color(0xFFFF453A)
    /** Lumière de la baguette. */
    val Magic = Color(0xFFC3C9FF)
    val Glow = Color(0xFF3A3D4A)

    /** Reflet posé sur la tuile sélectionnée. */
    val Sheen = Brush.verticalGradient(listOf(Color(0x47FFFFFF), Color(0x0AFFFFFF)))

    /** Marge latérale commune à tous les écrans. */
    val Edge = 56.dp
}

@OptIn(ExperimentalTextApi::class)
private fun outfit(weight: FontWeight) =
    Font(R.font.outfit, weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))

val Outfit = FontFamily(
    outfit(FontWeight.Light), outfit(FontWeight.Normal), outfit(FontWeight.Medium), outfit(FontWeight.SemiBold),
)

private fun style(size: Int, weight: FontWeight, line: Int = (size * 1.3f).toInt(), spacing: Float = 0f) =
    TextStyle(fontFamily = Outfit, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp, letterSpacing = spacing.sp)

private val typography = Typography(
    displayLarge = style(46, FontWeight.Light, 54, -0.5f),
    displayMedium = style(38, FontWeight.Light, 44, -0.3f),
    displaySmall = style(32, FontWeight.Light, 38),
    headlineLarge = style(28, FontWeight.Light, 34),
    headlineMedium = style(22, FontWeight.Normal, 28),
    headlineSmall = style(19, FontWeight.Normal, 25),
    titleLarge = style(18, FontWeight.Normal, 24),
    titleMedium = style(16, FontWeight.Normal, 21),
    titleSmall = style(14, FontWeight.Medium, 18),
    bodyLarge = style(16, FontWeight.Normal, 23),
    bodyMedium = style(14, FontWeight.Normal, 20),
    bodySmall = style(12, FontWeight.Normal, 17),
    labelLarge = style(14, FontWeight.Medium, 18),
    labelMedium = style(12, FontWeight.Medium, 16),
    labelSmall = style(11, FontWeight.Medium, 14, 1.6f),
)

@Composable
fun LumioTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Lumio.Focus,
            onPrimary = Lumio.OnFocus,
            background = Lumio.Background,
            onBackground = Lumio.TextPrimary,
            surface = Lumio.Tile,
            onSurface = Lumio.TextPrimary,
            surfaceVariant = Lumio.TileFocused,
            onSurfaceVariant = Lumio.TextSecondary,
            border = Lumio.Hairline,
        ),
        typography = typography,
        content = content,
    )
}

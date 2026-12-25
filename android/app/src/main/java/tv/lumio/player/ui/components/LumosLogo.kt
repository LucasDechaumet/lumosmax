package tv.lumio.player.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.materialIcon
import androidx.compose.material.icons.materialPath
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tv.lumio.player.ui.theme.Lumio
import kotlin.math.cos
import kotlin.math.sin

/** Le logo : une baguette dont la pointe s'illumine. Même dessin que outils/logo.py. */
class LumosLogo {
    private val wand = PathParser().parsePathString(
        "M-1.3,0H1.3L2.8,45H-2.8Z M-4.2,46.2H4.2V49.6H-4.2Z M-3.6,51H3.6Q5.6,53 5.6,56Q5.2,58 4.4,60L5,70Q6,72 6,74Q6,78.5 0,78.5" +
            "Q-6,78.5 -6,74Q-6,72 -5,70L-4.4,60Q-5.2,58 -5.6,56Q-5.6,53 -3.6,51Z",
    ).toPath()
    private val star = starPath(29f, 18f, 5.5f)
    private val halo = Brush.radialGradient(listOf(Lumio.Magic.copy(alpha = 0.8f), Color.Transparent), Offset.Zero, 32f)

    fun draw(scope: DrawScope, topLeft: Offset, size: Float) = with(scope) {
        withTransform({ translate(topLeft.x, topLeft.y); scale(size / 100f, size / 100f, Offset.Zero); translate(67f, 32f) }) {
            drawCircle(halo, 32f, Offset.Zero)
            drawPath(star, Color.White)
            drawCircle(Color.White, 9f, Offset.Zero)
            withTransform({ rotate(40f, Offset.Zero) }) { drawPath(wand, Color.White) }
        }
    }
}

/** Étoile à huit branches centrée sur l'origine : quatre longues, quatre courtes. */
fun starPath(long: Float, short: Float, inner: Float) = Path().apply {
    repeat(16) { i ->
        val r = if (i % 2 == 1) inner else if (i % 4 == 0) long else short
        val a = Math.toRadians(i * 22.5 - 90)
        val x = (r * cos(a)).toFloat(); val y = (r * sin(a)).toFloat()
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

@Composable
fun Logo(size: Dp = 64.dp) {
    val logo = remember { LumosLogo() }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(size)) { logo.draw(this, Offset.Zero, this.size.width) }
        Spacer(Modifier.width(size * 0.2f))
        Text("Lumos Max", style = MaterialTheme.typography.displayMedium, color = Lumio.TextPrimary)
    }
}

/** Jumelles : la liste « À voir ». */
val Binoculars: ImageVector by lazy {
    materialIcon("Binoculars") {
        materialPath {
            // Corps gauche et droit, reliés par le pont central
            moveTo(6f, 4f); horizontalLineTo(9f); curveTo(9.6f, 4f, 10f, 4.4f, 10f, 5f); verticalLineTo(8f); horizontalLineTo(14f)
            verticalLineTo(5f); curveTo(14f, 4.4f, 14.4f, 4f, 15f, 4f); horizontalLineTo(18f); curveTo(18.6f, 4f, 19f, 4.4f, 19f, 5f)
            verticalLineTo(7f); lineTo(21.8f, 14.4f); curveTo(22f, 14.9f, 22f, 15.3f, 22f, 15.8f); verticalLineTo(18f)
            curveTo(22f, 19.1f, 21.1f, 20f, 20f, 20f); horizontalLineTo(16f); curveTo(14.9f, 20f, 14f, 19.1f, 14f, 18f); verticalLineTo(13f)
            horizontalLineTo(10f); verticalLineTo(18f); curveTo(10f, 19.1f, 9.1f, 20f, 8f, 20f); horizontalLineTo(4f)
            curveTo(2.9f, 20f, 2f, 19.1f, 2f, 18f); verticalLineTo(15.8f); curveTo(2f, 15.3f, 2f, 14.9f, 2.2f, 14.4f)
            lineTo(5f, 7f); verticalLineTo(5f); curveTo(5f, 4.4f, 5.4f, 4f, 6f, 4f); close()
        }
    }
}

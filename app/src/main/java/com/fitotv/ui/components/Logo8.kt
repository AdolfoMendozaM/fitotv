package com.fitotv.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import com.fitotv.ui.theme.T

/** Los tres colores del logo: rosa, turquesa y morado. */
val ColoresLogo = listOf(Color(0xFFFF4FA3), Color(0xFF2EE6D6), Color(0xFF7C5CFF))

/**
 * Estado de cada uno de los tres plays del logo, para animarlos por separado:
 * [dx] corrimiento a la derecha (en unidades del logo, 110 = ancho completo), [escala] y [alfa].
 */
data class PlayLogo(val dx: Float = 0f, val escala: Float = 1f, val alfa: Float = 1f)

private val quietos = listOf(PlayLogo(), PlayLogo(), PlayLogo())

/**
 * El logo de FitoTV: tres plays encimados (rosa, turquesa y morado) que se mezclan como luz,
 * por eso el centro queda casi blanco. Se dibuja en una capa aparte para que la mezcla sea
 * solo entre los tres y no con lo que está detrás.
 */
@Composable
fun LogoMarca(size: Dp, modifier: Modifier = Modifier, plays: List<PlayLogo> = quietos) {
    Canvas(
        modifier
            .size(size)
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    ) {
        val u = this.size.width / 110f
        val trazo = Stroke(width = 8f * u, join = StrokeJoin.Round)
        for (i in 0 until 3) {
            val p = plays.getOrElse(i) { PlayLogo() }
            if (p.alfa <= 0f) continue
            val x0 = (24f + 12f * i) * u
            val path = Path().apply {
                moveTo(x0, 22f * u)
                lineTo(x0, 88f * u)
                lineTo(x0 + 50f * u, 55f * u)
                close()
            }
            val color = ColoresLogo[i].copy(alpha = p.alfa.coerceIn(0f, 1f))
            withTransform({
                translate(left = p.dx * u)
                scale(p.escala, p.escala, pivot = Offset(x0 + 18f * u, 55f * u))
            }) {
                drawPath(path, color, blendMode = BlendMode.Screen)
                drawPath(path, color, style = trazo, blendMode = BlendMode.Screen)
            }
        }
    }
}

/** Logo con el nombre: los tres plays y «FitoTV» a la derecha. [height] es el alto de los plays. */
@Composable
fun LogoCompleto(height: Dp, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(height * 0.12f)) {
        LogoMarca(height)
        T("FitoTV", size = (height.value * 0.56f).sp, display = true, letterSpacing = (-0.5).sp)
    }
}

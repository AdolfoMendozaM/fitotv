package com.fitotv.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Size
import coil.transform.Transformation
import com.fitotv.ui.theme.T

/**
 * El logo del canal en blanco (como en la guía de TV): se le quita el fondo si trae uno de color
 * parejo y lo demás se pinta blanco. Mientras carga, o si el canal no trae logo, se ve su nombre.
 */
@Composable
fun LogoBlancoCanal(name: String, logo: String, modifier: Modifier = Modifier, fontSize: Float = 15f) {
    val context = LocalContext.current
    var listo by remember(logo) { mutableStateOf(false) }
    Box(modifier, contentAlignment = Alignment.Center) {
        if (!listo) T(name, size = fontSize.sp, weight = FontWeight.Bold, maxLines = 2, lineHeight = (fontSize + 2).sp, align = TextAlign.Center)
        if (logo.isNotBlank()) {
            AsyncImage(
                model = remember(logo) { ImageRequest.Builder(context).data(logo).transformations(Blanco).build() },
                contentDescription = null,
                contentScale = ContentScale.Fit,
                onSuccess = { listo = true },
                onError = { listo = false },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** Quita el fondo parejo (si lo hay) y pinta el logo de blanco, conservando sus orillas suaves. */
private object Blanco : Transformation {
    override val cacheKey = "logo-blanco-1"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val w = input.width
        val h = input.height
        if (w <= 2 || h <= 2) return input
        val px = IntArray(w * h)
        input.getPixels(px, 0, w, 0, 0, w, h)
        // ¿Trae fondo? Las cuatro esquinas opacas y del mismo color.
        val esquinas = intArrayOf(px[0], px[w - 1], px[(h - 1) * w], px[h * w - 1])
        val opacas = esquinas.filter { (it ushr 24) > 230 }
        val fondo = if (opacas.size >= 3 && opacas.all { distancia(it, opacas[0]) < 40f }) opacas[0] else null
        var visibles = 0L
        for (i in px.indices) {
            val p = px[i]
            var a = (p ushr 24) / 255f
            if (fondo != null) {
                val d = distancia(p, fondo)
                a *= ((d - 28f) / 60f).coerceIn(0f, 1f)
            }
            val alfa = (a * 255f).toInt().coerceIn(0, 255)
            if (alfa > 40) visibles++
            px[i] = (alfa shl 24) or 0xFFFFFF
        }
        // Casi nada quedó visible (logo del mismo color que su fondo): mejor el original.
        if (visibles < w.toLong() * h / 50) return input
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(px, 0, w, 0, 0, w, h)
        return out
    }

    private fun distancia(a: Int, b: Int): Float {
        val dr = ((a shr 16) and 0xFF) - ((b shr 16) and 0xFF)
        val dg = ((a shr 8) and 0xFF) - ((b shr 8) and 0xFF)
        val db = (a and 0xFF) - (b and 0xFF)
        return kotlin.math.sqrt((dr * dr + dg * dg + db * db).toFloat())
    }
}

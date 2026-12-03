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

/**
 * El logo en blanco:
 *  - si trae un fondo parejo (las cuatro esquinas del mismo color), se le quita;
 *  - si lo que queda es texto o trazos, se pinta todo de blanco;
 *  - si es una insignia (un círculo, un globo, un cuadro con algo adentro), la insignia queda blanca y
 *    lo de adentro se recorta como hueco, como los logos de una sola tinta;
 *  - si no se puede (insignia lisa o de muchos colores), se deja el logo como viene.
 */
private object Blanco : Transformation {
    override val cacheKey = "logo-blanco-2"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val w = input.width
        val h = input.height
        if (w <= 4 || h <= 4) return input
        val px = IntArray(w * h)
        input.getPixels(px, 0, w, 0, 0, w, h)
        val alfa = FloatArray(px.size) { (px[it] ushr 24) / 255f }
        // ¿Trae fondo? Las cuatro esquinas opacas y del mismo color.
        val esquinas = intArrayOf(px[0], px[w - 1], px[(h - 1) * w], px[h * w - 1])
        val opacas = esquinas.filter { (it ushr 24) > 230 }
        if (opacas.size >= 3 && opacas.all { distancia(it, opacas[0]) < 40f }) {
            val fondo = opacas[0]
            for (i in px.indices) alfa[i] *= ((distancia(px[i], fondo) - 28f) / 60f).coerceIn(0f, 1f)
        }
        // Qué tanto llena lo visible su recuadro: texto y trazos llenan poco; una insignia, mucho.
        var visibles = 0
        var x0 = w; var x1 = -1; var y0 = h; var y1 = -1
        for (y in 0 until h) for (x in 0 until w) {
            if (alfa[y * w + x] > 0.5f) {
                visibles++
                if (x < x0) x0 = x
                if (x > x1) x1 = x
                if (y < y0) y0 = y
                if (y > y1) y1 = y
            }
        }
        if (visibles < w * h / 50) return input
        val cobertura = visibles.toFloat() / ((x1 - x0 + 1) * (y1 - y0 + 1))
        if (cobertura <= 0.55f) return pintar(w, h, alfa)

        // Insignia: sus colores son los de su orilla (lo de adentro casi nunca la toca).
        val cuenta = IntArray(512)
        val sumaR = LongArray(512); val sumaG = LongArray(512); val sumaB = LongArray(512)
        var orilla = 0
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            if (alfa[i] <= 0.5f) continue
            var borde = false
            loop@ for (dy in -2..2 step 2) for (dx in -2..2 step 2) {
                val yy = y + dy; val xx = x + dx
                if (yy < 0 || yy >= h || xx < 0 || xx >= w || alfa[yy * w + xx] <= 0.5f) { borde = true; break@loop }
            }
            if (!borde) continue
            val p = px[i]
            val r = (p shr 16) and 0xFF; val g = (p shr 8) and 0xFF; val b = p and 0xFF
            val k = (r / 32) * 64 + (g / 32) * 8 + (b / 32)
            cuenta[k]++; sumaR[k] += r.toLong(); sumaG[k] += g.toLong(); sumaB[k] += b.toLong()
            orilla++
        }
        if (orilla == 0) return input
        val orden = (0 until 512).sortedByDescending { cuenta[it] }
        val centros = ArrayList<Int>(2)
        var acum = 0
        for (k in orden.take(2)) {
            if (cuenta[k] == 0) break
            centros += (0xFF shl 24) or ((sumaR[k] / cuenta[k]).toInt() shl 16) or ((sumaG[k] / cuenta[k]).toInt() shl 8) or (sumaB[k] / cuenta[k]).toInt()
            acum += cuenta[k]
            if (acum >= orilla * 0.8f) break
        }
        // Insignia de muchos colores (un degradado): mejor como viene.
        if (acum < orilla * 0.8f) return input
        val nueva = FloatArray(px.size)
        var huecos = 0
        for (i in px.indices) {
            if (alfa[i] <= 0f) continue
            var d = Float.MAX_VALUE
            for (c in centros) d = minOf(d, distancia(px[i], c))
            nueva[i] = alfa[i] * (1f - (d - 45f) / 50f).coerceIn(0f, 1f)
            if (alfa[i] > 0.5f && nueva[i] < 0.5f) huecos++
        }
        // Insignia lisa (nada adentro): como viene.
        if (huecos < visibles * 0.03f) return input
        return pintar(w, h, nueva)
    }

    private fun pintar(w: Int, h: Int, alfa: FloatArray): Bitmap {
        val out = IntArray(alfa.size) { (((alfa[it] * 255f).toInt().coerceIn(0, 255)) shl 24) or 0xFFFFFF }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.setPixels(out, 0, w, 0, 0, w, h)
        return bmp
    }

    private fun distancia(a: Int, b: Int): Float {
        val dr = ((a shr 16) and 0xFF) - ((b shr 16) and 0xFF)
        val dg = ((a shr 8) and 0xFF) - ((b shr 8) and 0xFF)
        val db = (a and 0xFF) - (b and 0xFF)
        return kotlin.math.sqrt((dr * dr + dg * dg + db * db).toFloat())
    }
}

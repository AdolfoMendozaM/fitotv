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
    // Si no trae logo (o el suyo no abre), el logo en blanco de GitHub: ese ya viene en blanco.
    val (src, fallo) = logoConRespaldo(name, logo)
    var listo by remember(src) { mutableStateOf(false) }
    Box(modifier, contentAlignment = Alignment.Center) {
        if (!listo) T(name, size = fontSize.sp, weight = FontWeight.Bold, maxLines = 2, lineHeight = (fontSize + 2).sp, align = TextAlign.Center)
        if (src.isNotBlank()) {
            AsyncImage(
                model = remember(src) {
                    if (src == logo) ImageRequest.Builder(context).data(src).transformations(Blanco).build()
                    else ImageRequest.Builder(context).data(src).build()
                },
                contentDescription = null,
                contentScale = ContentScale.Fit,
                onSuccess = { listo = true },
                onError = { listo = false; fallo() },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/**
 * El logo en blanco, siempre (opción del lienzo «Logos de los canales, todos en blanco»):
 *  - si trae un fondo parejo (las cuatro esquinas del mismo color), se le quita;
 *  - si trae un fondo que no es parejo (un degradado o una foto) a todo lo ancho, queda lo que resalta
 *    sobre él (casi siempre las letras);
 *  - si lo que queda es texto o trazos, se pinta todo de blanco;
 *  - si es una insignia (un círculo, un escudo), queda su orilla y lo de adentro en blanco; si es un
 *    cuadro con letras, solo las letras; el relleno de color se quita (nunca un bloque blanco liso);
 *  - si la insignia no tiene nada adentro, queda su silueta en blanco.
 */
private object Blanco : Transformation {
    override val cacheKey = "logo-blanco-3"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val w = input.width
        val h = input.height
        if (w <= 4 || h <= 4) return input
        val px = IntArray(w * h)
        input.getPixels(px, 0, w, 0, 0, w, h)
        val out = LogoEnBlanco.convertir(px, w, h)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.setPixels(out, 0, w, 0, 0, w, h)
        return bmp
    }
}

/** Cómo se pinta de blanco un logo, con sus pixeles (ARGB): aparte para poder probarlo sin la tele. */
object LogoEnBlanco {
    fun convertir(px: IntArray, w: Int, h: Int): IntArray {
        val n = w * h
        val alfa = FloatArray(n) { (px[it] ushr 24) / 255f }
        // ¿Trae fondo? Las esquinas opacas.
        val esquinas = intArrayOf(px[0], px[w - 1], px[(h - 1) * w], px[n - 1])
        val opacas = esquinas.filter { (it ushr 24) > 230 }
        if (opacas.size >= 3 && opacas.all { distancia(it, opacas[0]) < 40f }) {
            val fondo = opacas[0]
            for (i in 0 until n) alfa[i] *= ((distancia(px[i], fondo) - 28f) / 60f).coerceIn(0f, 1f)
        } else if (opacas.size == 4) {
            // Fondo de colores (degradado o foto) a todo lo ancho: el logo es lo que resalta.
            return pintar(porLuz(px, alfa, null))
        }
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
        if (visibles == 0) return pintar(alfa)
        val cobertura = visibles.toFloat() / ((x1 - x0 + 1) * (y1 - y0 + 1))
        // Texto o trazos: todo blanco.
        if (cobertura <= 0.55f) return pintar(alfa)

        // Insignia: su orilla (lo visible junto a lo transparente) y lo de adentro, que no es del color de la orilla.
        val grosor = (minOf(x1 - x0, y1 - y0) * 0.045f).toInt().coerceIn(2, 6)
        val orilla = BooleanArray(n)
        val cuenta = IntArray(512)
        val sumaR = LongArray(512); val sumaG = LongArray(512); val sumaB = LongArray(512)
        var enOrilla = 0
        val dirs = arrayOf(intArrayOf(1, 0), intArrayOf(-1, 0), intArrayOf(0, 1), intArrayOf(0, -1), intArrayOf(1, 1), intArrayOf(-1, -1), intArrayOf(1, -1), intArrayOf(-1, 1))
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            if (alfa[i] <= 0.5f) continue
            var borde = false
            loop@ for (d in dirs) for (k in 1..grosor) {
                val xx = x + d[0] * k; val yy = y + d[1] * k
                if (xx < 0 || yy < 0 || xx >= w || yy >= h || alfa[yy * w + xx] <= 0.5f) { borde = true; break@loop }
            }
            if (!borde) continue
            orilla[i] = true
            enOrilla++
            val p = px[i]
            val r = (p shr 16) and 0xFF; val g = (p shr 8) and 0xFF; val b = p and 0xFF
            val c = (r / 32) * 64 + (g / 32) * 8 + (b / 32)
            cuenta[c]++; sumaR[c] += r.toLong(); sumaG[c] += g.toLong(); sumaB[c] += b.toLong()
        }
        if (enOrilla == 0) return pintar(alfa)
        // Los colores de la orilla (hasta 3, que cubran casi toda la orilla).
        val centros = ArrayList<Int>(3)
        var acum = 0
        for (c in (0 until 512).sortedByDescending { cuenta[it] }.take(3)) {
            if (cuenta[c] == 0) break
            centros += (0xFF shl 24) or ((sumaR[c] / cuenta[c]).toInt() shl 16) or ((sumaG[c] / cuenta[c]).toInt() shl 8) or (sumaB[c] / cuenta[c]).toInt()
            acum += cuenta[c]
            if (acum >= enOrilla * 0.8f) break
        }
        val adentro = if (acum >= enOrilla * 0.8f) {
            FloatArray(n) { i ->
                if (alfa[i] <= 0f || orilla[i]) 0f
                else {
                    var d = Float.MAX_VALUE
                    for (c in centros) d = minOf(d, distancia(px[i], c))
                    alfa[i] * ((d - 45f) / 50f).coerceIn(0f, 1f)
                }
            }
        } else {
            // Orilla de muchos colores (un degradado): adentro, lo que resalta por su luz.
            porLuz(px, alfa, orilla)
        }
        var huecos = 0
        for (i in 0 until n) if (adentro[i] > 0.5f) huecos++
        // Sin nada adentro: la silueta.
        if (huecos < visibles * 0.03f) return pintar(alfa)
        // Un cuadro (llena casi todo su recuadro): solo lo de adentro. Un círculo o un escudo: con su orilla.
        if (cobertura > 0.9f) return pintar(adentro)
        return pintar(FloatArray(n) { i -> if (orilla[i]) alfa[i] else adentro[i] })
    }

    /**
     * Lo que resalta por su luz (lo claro sobre oscuro o al revés, lo que ocupa menos): el corte se busca
     * solo (método de Otsu). [fuera]: pixeles que no cuentan (la orilla de una insignia).
     */
    private fun porLuz(px: IntArray, alfa: FloatArray, fuera: BooleanArray?): FloatArray {
        val n = px.size
        val luz = IntArray(n)
        val hist = IntArray(256)
        var total = 0
        for (i in 0 until n) {
            val p = px[i]
            luz[i] = (((p shr 16) and 0xFF) * 299 + ((p shr 8) and 0xFF) * 587 + (p and 0xFF) * 114) / 1000
            if (alfa[i] > 0.5f && fuera?.get(i) != true) { hist[luz[i]]++; total++ }
        }
        if (total == 0) return FloatArray(n)
        var sumaTodo = 0.0
        for (t in 0 until 256) sumaTodo += t * hist[t].toDouble()
        var sumaB = 0.0; var pesoB = 0; var mejor = -1.0; var corte = 127
        for (t in 0 until 256) {
            pesoB += hist[t]
            if (pesoB == 0) continue
            val pesoF = total - pesoB
            if (pesoF == 0) break
            sumaB += t * hist[t].toDouble()
            val mB = sumaB / pesoB
            val mF = (sumaTodo - sumaB) / pesoF
            val entre = pesoB.toDouble() * pesoF * (mB - mF) * (mB - mF)
            if (entre > mejor) { mejor = entre; corte = t }
        }
        var claros = 0
        for (t in corte + 1 until 256) claros += hist[t]
        val logoClaro = claros <= total - claros
        return FloatArray(n) { i ->
            if (alfa[i] <= 0f || fuera?.get(i) == true) 0f
            else {
                val d = if (logoClaro) luz[i] - corte else corte - luz[i]
                alfa[i] * ((d + 12f) / 24f).coerceIn(0f, 1f)
            }
        }
    }

    private fun pintar(alfa: FloatArray): IntArray = IntArray(alfa.size) { (((alfa[it] * 255f).toInt().coerceIn(0, 255)) shl 24) or 0xFFFFFF }

    private fun distancia(a: Int, b: Int): Float {
        val dr = ((a shr 16) and 0xFF) - ((b shr 16) and 0xFF)
        val dg = ((a shr 8) and 0xFF) - ((b shr 8) and 0xFF)
        val db = (a and 0xFF) - (b and 0xFF)
        return kotlin.math.sqrt((dr * dr + dg * dg + db * db).toFloat())
    }
}

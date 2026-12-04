package com.fitotv.ui.components

import android.graphics.Bitmap
import android.graphics.PointF
import android.media.FaceDetector
import coil.size.Dimension
import coil.size.Size
import coil.transform.Transformation
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Una foto horizontal sin letras recortada en vertical para una portada (los títulos que no tienen póster
 * sin letras en TMDB): el recorte se pone donde están las caras y, si no encuentra caras, donde hay más
 * detalle, un poco cargado al centro. Así la portada lleva el logo y la etiqueta como las demás.
 */
object RecorteVertical : Transformation {
    override val cacheKey = "recorte-vertical-2"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val w = input.width
        val h = input.height
        val pw = (size.width as? Dimension.Pixels)?.px
        val ph = (size.height as? Dimension.Pixels)?.px
        val proporcion = if (pw != null && ph != null && ph > 0) pw.toFloat() / ph else 2f / 3f
        val cw = min(w, (h * proporcion).roundToInt())
        if (cw >= w - 2) return input
        val centro = runCatching { centroDeCaras(input) }.getOrNull() ?: centroDeDetalle(input, cw)
        val x = (centro - cw / 2f).roundToInt().coerceIn(0, w - cw)
        return Bitmap.createBitmap(input, x, 0, cw, h)
    }

    /** El centro (en x) de las caras de frente que encuentra Android, pesadas por su tamaño; null si no hay. */
    private fun centroDeCaras(input: Bitmap): Float? {
        // Chica (240 px): las caras de una foto de cartel se encuentran igual y cuesta 4 veces menos en la tele.
        val ancho = min(240, input.width) and 1.inv()           // el detector pide ancho par
        if (ancho < 64) return null
        val escala = ancho.toFloat() / input.width
        val alto = max(2, (input.height * escala).roundToInt())
        val chica = Bitmap.createScaledBitmap(input, ancho, alto, true).copy(Bitmap.Config.RGB_565, false)
        val caras = arrayOfNulls<FaceDetector.Face>(4)
        val n = FaceDetector(ancho, alto, caras.size).findFaces(chica, caras)
        chica.recycle()
        if (n <= 0) return null
        var suma = 0f
        var peso = 0f
        val p = PointF()
        for (i in 0 until n) {
            val c = caras[i] ?: continue
            if (c.confidence() < 0.4f) continue
            c.getMidPoint(p)
            val d = c.eyesDistance()
            suma += p.x * d
            peso += d
        }
        return if (peso > 0f) suma / peso / escala else null
    }

    /** El centro (en x) de la franja de ancho [cw] con más detalle (bordes), con un poco de preferencia al centro. */
    private fun centroDeDetalle(input: Bitmap, cw: Int): Float {
        val ancho = min(96, input.width)
        val escala = ancho.toFloat() / input.width
        val alto = max(2, (input.height * escala).roundToInt())
        val chica = Bitmap.createScaledBitmap(input, ancho, alto, true)
        val px = IntArray(ancho * alto)
        chica.getPixels(px, 0, ancho, 0, 0, ancho, alto)
        if (chica !== input) chica.recycle()
        fun luz(c: Int) = ((c shr 16 and 0xFF) * 3 + (c shr 8 and 0xFF) * 6 + (c and 0xFF)) / 10
        val columna = FloatArray(ancho)
        for (y in 1 until alto) for (x in 1 until ancho) {
            val i = y * ancho + x
            val l = luz(px[i])
            columna[x] += (abs(l - luz(px[i - 1])) + abs(l - luz(px[i - ancho]))).toFloat()
        }
        val ventana = max(1, (cw * escala).roundToInt()).coerceAtMost(ancho)
        var mejor = (ancho - ventana) / 2
        var mejorNota = -1f
        var suma = 0f
        for (x in 0 until ventana) suma += columna[x]
        for (x0 in 0..(ancho - ventana)) {
            if (x0 > 0) suma += columna[x0 + ventana - 1] - columna[x0 - 1]
            val alCentro = 1f - 0.35f * abs((x0 + ventana / 2f) / ancho - 0.5f) * 2f
            val nota = suma * alCentro
            if (nota > mejorNota) { mejorNota = nota; mejor = x0 }
        }
        return (mejor + ventana / 2f) / escala
    }
}

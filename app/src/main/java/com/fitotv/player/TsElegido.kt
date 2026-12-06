package com.fitotv.player

import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder

/**
 * Cómo se cortan los cuadros de una señal .ts, decidido por señal (no por proveedor) al empezar:
 *
 * - Si la señal trae separadores de cuadro (AUD, como casi todas las de España y muchas de México), se corta por
 *   ahí, igual que lo hace Media3 de fábrica.
 * - Si no los trae, se detectan los cuadros (FLAG_DETECT_ACCESS_UNITS), como hasta ahora.
 *
 * Antes se detectaba siempre, y con las señales que sí traen AUD el decodificador recibía cada cuadro en tres
 * pedazos (dos de ellos sin imagen): en la onn se veía con micro tirones, cuadros tirados y «el sonido se
 * quedó sin datos» (6 dic 2026: recibidos 16 860 · mostrados 5 488 en M+ LaLiga).
 *
 * Para decidir se miran los primeros datos (hasta 192 KB, se para en cuanto ve 3 separadores): no se pide nada
 * extra al proveedor, son los mismos datos que se van a reproducir.
 */
@UnstableApi
internal class TsElegido(
    private val detectando: () -> Extractor,
    private val porAud: () -> Extractor,
    private val alElegir: (Boolean) -> Unit,
) : Extractor {
    private var real: Extractor? = null
    private var salida: ExtractorOutput? = null

    private fun elegir(input: ExtractorInput): Extractor {
        val aud = traeAud(input)
        input.resetPeekPosition()
        Log.i("FitoVideo", if (aud) "la señal trae separadores de cuadro (AUD): se corta por ahí" else "la señal no trae AUD: se detectan los cuadros")
        alElegir(aud)
        return (if (aud) porAud() else detectando()).also { real = it }
    }

    override fun sniff(input: ExtractorInput): Boolean = elegir(input).sniff(input)

    override fun init(output: ExtractorOutput) {
        // Con un solo lector posible, Media3 no llama a sniff: se elige en la primera lectura.
        real?.init(output) ?: run { salida = output }
    }

    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int {
        val r = real ?: elegir(input).also { e -> salida?.let { e.init(it) } }
        return r.read(input, seekPosition)
    }

    override fun seek(position: Long, timeUs: Long) {
        real?.seek(position, timeUs)
    }

    override fun release() {
        real?.release()
    }

    companion object {
        /** ¿Hay al menos 3 separadores de cuadro de H.264 (00 00 01 09 y luego xxx10000) en los primeros datos? */
        internal fun traeAud(input: ExtractorInput, limite: Int = 196_608): Boolean {
            val buf = ByteArray(limite)
            var n = 0
            var i = 0
            var vistos = 0
            while (n < buf.size) {
                val r = input.peek(buf, n, minOf(16_384, buf.size - n))
                if (r == C.RESULT_END_OF_INPUT) break
                n += r
                while (i + 4 < n) {
                    if (esAud(buf, i) && ++vistos >= 3) return true
                    i++
                }
            }
            return false
        }

        internal fun esAud(b: ByteArray, i: Int): Boolean =
            b[i] == 0.toByte() && b[i + 1] == 0.toByte() && b[i + 2] == 1.toByte() && b[i + 3] == 9.toByte() &&
                (b[i + 4].toInt() and 0x1F) == 0x10
    }
}

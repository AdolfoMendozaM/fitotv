package com.fitotv.player

/**
 * Correr la hora de una señal .ts sobre la marcha (Fito, 18 dic 2026).
 *
 * Cuando el proveedor, al volver a pedir el canal, manda la señal minutos atrasada (un servidor que va detrás), la onn
 * puede seguir con ella sin «cargando», pero sus horas van minutos antes que lo ya visto: el reproductor se confundiría
 * (creería que ya tiene minutos guardados y dejaría de leer). Por eso, desde ahí, a cada paquete se le suma la
 * diferencia en sus horas (PTS y DTS de cada pedazo, y el PCR del reloj del programa): para el reproductor la señal
 * sigue derechita, aunque en la imagen se repitan esos minutos.
 */
internal object ReRelojTs {
    const val TAM = 188
    private const val VUELTA = 0x1FFFFFFFFL

    /** Suma [desfase] (reloj de 90 kHz) a las horas del paquete de b[p, p+188). */
    fun correr(b: ByteArray, p: Int, desfase: Long) {
        if (desfase == 0L || b[p] != 0x47.toByte()) return
        val afc = (b[p + 3].toInt() shr 4) and 3
        var s = p + 4
        if (afc and 2 != 0) {
            val largo = b[p + 4].toInt() and 0xFF
            val finAf = p + 5 + largo
            if (largo > 0 && finAf <= p + TAM) {
                val banderas = b[p + 5].toInt() and 0xFF
                var i = p + 6
                if (banderas and 0x10 != 0 && i + 6 <= finAf) {
                    pcr(b, i, desfase)
                    i += 6
                }
                if (banderas and 0x08 != 0 && i + 6 <= finAf) pcr(b, i, desfase)
            }
            s = finAf
        }
        if (afc and 1 == 0 || b[p + 1].toInt() and 0x40 == 0) return
        if (s + 9 > p + TAM) return
        if (b[s].toInt() != 0 || b[s + 1].toInt() != 0 || b[s + 2].toInt() != 1) return
        val id = b[s + 3].toInt() and 0xFF
        // (los PES sin encabezado opcional: mapa de programa, relleno, privado 2, ECM/EMM, DSM-CC, H.222.1 tipo E, directorio)
        if (id == 0xBC || id == 0xBE || id == 0xBF || id == 0xF0 || id == 0xF1 || id == 0xF2 || id == 0xF8 || id == 0xFF) return
        if ((b[s + 6].toInt() and 0xC0) != 0x80) return
        val horas = (b[s + 7].toInt() shr 6) and 3
        if (horas and 2 != 0 && s + 14 <= p + TAM) hora(b, s + 9, desfase)
        if (horas == 3 && s + 19 <= p + TAM) hora(b, s + 14, desfase)
    }

    fun leerHora(b: ByteArray, i: Int): Long {
        fun u(k: Int) = b[i + k].toLong() and 0xFF
        return (((u(0) shr 1) and 7) shl 30) or (u(1) shl 22) or ((u(2) shr 1) shl 15) or (u(3) shl 7) or (u(4) shr 1)
    }

    private fun hora(b: ByteArray, i: Int, d: Long) {
        val n = (leerHora(b, i) + d) and VUELTA
        b[i] = ((b[i].toInt() and 0xF0) or (((n shr 30) and 7).toInt() shl 1) or 1).toByte()
        b[i + 1] = (n shr 22).toByte()
        b[i + 2] = ((((n shr 15) and 0x7F).toInt() shl 1) or 1).toByte()
        b[i + 3] = (n shr 7).toByte()
        b[i + 4] = (((n and 0x7F).toInt() shl 1) or 1).toByte()
    }

    fun leerPcr(b: ByteArray, i: Int): Long {
        fun u(k: Int) = b[i + k].toLong() and 0xFF
        return (u(0) shl 25) or (u(1) shl 17) or (u(2) shl 9) or (u(3) shl 1) or (u(4) shr 7)
    }

    // (el PCR: 33 bits de base en el reloj de 90 kHz, 6 reservados y 9 de extensión, que no se tocan)
    private fun pcr(b: ByteArray, i: Int, d: Long) {
        val n = (leerPcr(b, i) + d) and VUELTA
        b[i] = (n shr 25).toByte()
        b[i + 1] = (n shr 17).toByte()
        b[i + 2] = (n shr 9).toByte()
        b[i + 3] = (n shr 1).toByte()
        b[i + 4] = ((((n and 1).toInt()) shl 7) or (b[i + 4].toInt() and 0x7F)).toByte()
    }
}

/**
 * Pasa la señal corriéndole la hora: entrega solo paquetes completos (el que llega a medias se guarda para el siguiente
 * pedazo). Con [desfase] en 0 no se usa.
 */
internal class Reescritor {
    var desfase = 0L
    private val resto = ByteArray(ReRelojTs.TAM)
    private var nResto = 0

    /** Lo que quedó de un paquete a medias se olvida (lo que sigue empieza en un paquete nuevo). */
    fun olvidar() {
        nResto = 0
    }

    /** Corre la hora de b[off, off+n) y deja los paquetes completos en [sal] desde 0. Regresa cuántos bytes dejó. */
    fun pasar(b: ByteArray, off: Int, n: Int, sal: ByteArray): Int {
        var escrito = 0
        var i = off
        val fin = off + n
        if (nResto > 0) {
            val falta = ReRelojTs.TAM - nResto
            if (n < falta) {
                System.arraycopy(b, off, resto, nResto, n)
                nResto += n
                return 0
            }
            System.arraycopy(b, off, resto, nResto, falta)
            System.arraycopy(resto, 0, sal, 0, ReRelojTs.TAM)
            ReRelojTs.correr(sal, 0, desfase)
            escrito = ReRelojTs.TAM
            nResto = 0
            i += falta
        }
        while (i < fin) {
            // (fuera de lugar no debería pasar: se busca el siguiente inicio de paquete)
            if (b[i] != 0x47.toByte()) {
                i++
                continue
            }
            if (fin - i < ReRelojTs.TAM) {
                System.arraycopy(b, i, resto, 0, fin - i)
                nResto = fin - i
                break
            }
            System.arraycopy(b, i, sal, escrito, ReRelojTs.TAM)
            ReRelojTs.correr(sal, escrito, desfase)
            escrito += ReRelojTs.TAM
            i += ReRelojTs.TAM
        }
        return escrito
    }
}

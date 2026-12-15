package com.fitotv.player

/**
 * Lo mínimo de una señal .ts para empalmar por el reloj del video (Fito, 14 dic 2026).
 *
 * De cada paquete de 188 bytes solo se mira si ahí empieza un cuadro de video y con qué reloj (el DTS, o el PTS si
 * no trae DTS; 90 000 por segundo) y si el muxer lo marcó como cuadro clave. No se decodifica nada.
 *
 * Sirve para cuando el proveedor cuelga y, al volver a pedir el canal, lo que manda no trae exactamente los mismos
 * bytes que antes (algunos servidores rearman los paquetes en cada conexión): entonces se sigue desde el primer
 * cuadro clave que viene después del último cuadro que ya se vio, en vez de volver a abrir el canal con «cargando».
 */
internal object PaquetesTs {
    const val TAM = 188

    /** El reloj del cuadro de video que empieza en el paquete de [p], o -1 si ahí no empieza uno. */
    fun relojDeCuadro(b: ByteArray, p: Int): Long {
        if (b[p] != 0x47.toByte()) return -1
        if ((b[p + 1].toInt() and 0x40) == 0) return -1
        val afc = (b[p + 3].toInt() shr 4) and 3
        if ((afc and 1) == 0) return -1
        var s = p + 4
        if (afc == 3) s += 1 + (b[p + 4].toInt() and 0xFF)
        if (s + 19 > p + TAM) return -1
        if (b[s] != 0.toByte() || b[s + 1] != 0.toByte() || b[s + 2] != 1.toByte()) return -1
        val id = b[s + 3].toInt() and 0xFF
        if (id < 0xE0 || id > 0xEF) return -1
        return when ((b[s + 7].toInt() and 0xFF) shr 6) {
            3 -> reloj(b, s + 14)
            2 -> reloj(b, s + 9)
            else -> -1
        }
    }

    /** El muxer marcó el paquete de [p] como el inicio de un cuadro clave (random_access_indicator). */
    fun esClave(b: ByteArray, p: Int): Boolean {
        val afc = (b[p + 3].toInt() shr 4) and 3
        if ((afc and 2) == 0) return false
        val largo = b[p + 4].toInt() and 0xFF
        return largo > 0 && (b[p + 5].toInt() and 0x40) != 0
    }

    /**
     * Si el muxer no puso la marca: ¿en el primer paquete del cuadro viene un SPS o un cuadro IDR (H.264), o un
     * VPS/SPS o un cuadro IRAP (H.265)? Se distingue H.265 porque su segundo byte trae la capa 0 y una capa
     * temporal de 1 a 7 (en H.264, después del encabezado de un cuadro nunca viene un byte así).
     */
    fun traeClave(b: ByteArray, p: Int): Boolean {
        val afc = (b[p + 3].toInt() shr 4) and 3
        var s = p + 4
        if (afc == 3) s += 1 + (b[p + 4].toInt() and 0xFF)
        val fin = p + TAM
        if (s + 9 > fin) return false
        var i = s + 9 + (b[s + 8].toInt() and 0xFF)
        while (i + 4 < fin) {
            if (b[i] == 0.toByte() && b[i + 1] == 0.toByte() && b[i + 2] == 1.toByte()) {
                val h = b[i + 3].toInt() and 0xFF
                val h2 = b[i + 4].toInt() and 0xFF
                if ((h and 0x80) == 0) {
                    if (h2 in 1..7) {
                        val t = (h shr 1) and 0x3F
                        if (t in 16..21 || t == 32 || t == 33) return true
                    } else {
                        val t = h and 0x1F
                        if (t == 5 || t == 7) return true
                    }
                }
                i += 3
            } else i++
        }
        return false
    }

    private fun reloj(b: ByteArray, i: Int): Long {
        val b0 = b[i].toLong() and 0xFF
        val b1 = b[i + 1].toLong() and 0xFF
        val b2 = b[i + 2].toLong() and 0xFF
        val b3 = b[i + 3].toLong() and 0xFF
        val b4 = b[i + 4].toLong() and 0xFF
        return (((b0 shr 1) and 7L) shl 30) or (b1 shl 22) or ((b2 shr 1) shl 15) or (b3 shl 7) or (b4 shr 1)
    }

    /** [a] va después de [b] en el reloj (de 33 bits: da la vuelta cada ~26 horas). */
    fun despues(a: Long, b: Long): Boolean {
        val d = (a - b) and 0x1FFFFFFFFL
        return d != 0L && d < 0x100000000L
    }
}

/**
 * Lee paquetes .ts que llegan en pedazos de cualquier tamaño: guarda el paquete que quedó a medias para terminarlo
 * con el siguiente pedazo. Si [alPaquete] contesta true, se detiene ahí y dice desde dónde seguir.
 */
internal class LectorTs(private val alPaquete: (b: ByteArray, p: Int) -> Boolean) {
    private val resto = ByteArray(PaquetesTs.TAM)
    private var nResto = 0

    /** Dónde empieza el paquete encontrado: [previo] (lo que llegó en el pedazo anterior) y luego desde [desde]. */
    class Hallazgo(val previo: ByteArray?, val desde: Int)

    fun reiniciar() {
        nResto = 0
    }

    fun ver(b: ByteArray, off: Int, n: Int): Hallazgo? {
        var i = off
        val fin = off + n
        if (nResto > 0) {
            val falta = PaquetesTs.TAM - nResto
            if (n < falta) {
                System.arraycopy(b, off, resto, nResto, n)
                nResto += n
                return null
            }
            System.arraycopy(b, off, resto, nResto, falta)
            val k = nResto
            nResto = 0
            if (resto[0] == 0x47.toByte() && alPaquete(resto, 0)) return Hallazgo(resto.copyOf(k), off)
            i = off + falta
        }
        while (i < fin) {
            // Fuera de lugar (no debería pasar): se busca el siguiente inicio de paquete.
            if (b[i] != 0x47.toByte()) {
                i++
                continue
            }
            if (fin - i < PaquetesTs.TAM) {
                System.arraycopy(b, i, resto, 0, fin - i)
                nResto = fin - i
                return null
            }
            if (alPaquete(b, i)) return Hallazgo(null, i)
            i += PaquetesTs.TAM
        }
        return null
    }
}

/** El reloj del último cuadro de video que ya se le entregó al reproductor. */
internal class RelojTs {
    @Volatile
    var ultimo: Long = -1
        private set

    private val lector = LectorTs { b, p ->
        val r = PaquetesTs.relojDeCuadro(b, p)
        if (r >= 0) ultimo = r
        false
    }

    fun reiniciar() {
        ultimo = -1
        lector.reiniciar()
    }

    /** Lo que sigue empieza en un paquete nuevo (se olvida el paquete que quedó a medias de la conexión anterior). */
    fun nuevoComienzo() {
        lector.reiniciar()
    }

    fun ver(b: ByteArray, off: Int, n: Int) {
        lector.ver(b, off, n)
    }
}

/** Busca en lo que manda la conexión nueva el primer cuadro clave que viene después de [despuesDe]. */
internal class BuscaClave(private val despuesDe: Long) {
    private val lector = LectorTs { b, p ->
        val r = PaquetesTs.relojDeCuadro(b, p)
        r >= 0 && PaquetesTs.despues(r, despuesDe) && (PaquetesTs.esClave(b, p) || PaquetesTs.traeClave(b, p))
    }

    fun ver(b: ByteArray, off: Int, n: Int): LectorTs.Hallazgo? = lector.ver(b, off, n)
}

package com.fitotv.player

import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Canal en vivo por .ts sin trabas ni repeticiones cuando el proveedor corta (Fito, 5 dic 2026).
 *
 * Los proveedores cortan la conexión de vez en cuando (o se cae un momento). Antes FitoTV se enteraba
 * hasta que se le acababa lo guardado: se trababa, volvía a abrir el canal y, como el servidor siempre
 * arranca mandando sus últimos segundos, se veían otra vez unos segundos que ya habían pasado.
 *
 * Aquí, en cuanto la conexión se corta, se vuelve a pedir el mismo canal por dentro (el video sigue con
 * lo guardado mientras tanto) y, de lo que manda el servidor, se busca el pedazo exacto donde se quedó la
 * conexión anterior y se sigue justo después: el reproductor recibe una sola señal continua.
 *
 * Si no se encuentra dónde seguir (el corte fue más largo que lo que guarda el servidor, o el servidor
 * no repite lo mismo), se hace lo de antes: se avisa fin de señal y el reproductor vuelve a abrir el canal.
 * Sigue siendo una sola conexión a la vez, con la misma pausa de antes entre cerrar y volver a pedir.
 *
 * 14 dic 2026 (la onn del papá de Fito se quedaba «cargando» cuando el canal colgaba): el proveedor de verdad, al
 * volver a pedir el canal, manda de golpe sus últimos 40 a 55 segundos (20 a 30 MB), y lo que ya se tenía queda casi
 * al final de esa ráfaga; antes se buscaba solo en los primeros 24 MB o 3 segundos y casi nunca se encontraba. Ahora
 * se busca en toda la ráfaga. Y si los bytes no coinciden (servidores que rearman los paquetes en cada conexión), se
 * sigue por el reloj del video desde el siguiente cuadro clave (RelojTs) en vez de volver a abrir el canal.
 *
 * 18 dic 2026 (en la onn de Fito el proveedor cortó y tardó 3 y 21 s en dejar volver a entrar): si al volver a pedir
 * el canal el proveedor no deja entrar, se reintenta con pausas (1, 2, 3, 4, 5 s…) mientras alcance lo guardado, en
 * vez de rendirse al primer intento. Siempre una sola conexión a la vez. Y cada corte queda en «Datos del video».
 */
@OptIn(UnstableApi::class)
internal class VivoSinCortes(
    private val normal: DataSource,
    private val paraVivo: DataSource,
    private val esVivo: (Uri) -> Boolean,
    /** Cuánto video tiene guardado el reproductor ahora (ms): hasta ahí se puede esperar a que deje volver a entrar. */
    private val reserva: () -> Long,
    private val alCortar: (CorteVivo) -> Unit,
) : DataSource {

    private var upstream: DataSource = normal
    private var spec: DataSpec? = null
    private var vivo = false
    private var host = ""

    // Los últimos bytes que ya se entregaron (para buscarlos en lo que mande el servidor al reconectar).
    private val cola = ByteArray(MUESTRA)
    private var colaLlena = 0
    private var colaPos = 0

    // Lo que ya llegó de la conexión nueva después del empalme y falta entregar.
    private var pendiente: ByteArray? = null
    private var pendIni = 0
    private var pendFin = 0

    private val cortes = ArrayDeque<Long>()

    // El reloj del último cuadro de video entregado (para seguir por el reloj si los bytes no coinciden).
    private val reloj = RelojTs()

    override fun addTransferListener(transferListener: TransferListener) {
        normal.addTransferListener(transferListener)
        paraVivo.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        spec = dataSpec
        pendiente = null
        colaLlena = 0
        colaPos = 0
        reloj.reiniciar()
        host = dataSpec.uri.host.orEmpty()
        val quiereVivo = dataSpec.position == 0L && dataSpec.length == C.LENGTH_UNSET.toLong() && esVivo(dataSpec.uri)
        upstream = if (quiereVivo) paraVivo else normal
        val n = upstream.open(dataSpec)
        // Una señal en vivo no dice cuánto mide; si lo dice, es un archivo y se lee como siempre.
        vivo = quiereVivo && n == C.LENGTH_UNSET.toLong() && (fallos[host] ?: 0) < MAX_FALLOS
        return n
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        pendiente?.let { p ->
            val n = minOf(length, pendFin - pendIni)
            System.arraycopy(p, pendIni, buffer, offset, n)
            pendIni += n
            if (pendIni >= pendFin) pendiente = null
            guardar(buffer, offset, n)
            return n
        }
        val r = try {
            upstream.read(buffer, offset, length)
        } catch (e: IOException) {
            if (!vivo || e is InterruptedIOException || !reconectar("se cayó la conexión (${e.javaClass.simpleName})")) throw e
            return read(buffer, offset, length)
        }
        if (r == C.RESULT_END_OF_INPUT) {
            if (!vivo || !reconectar("el proveedor cortó la conexión")) return r
            return read(buffer, offset, length)
        }
        if (vivo) guardar(buffer, offset, r)
        return r
    }

    private fun guardar(b: ByteArray, off: Int, n: Int) {
        if (!vivo || n <= 0) return
        reloj.ver(b, off, n)
        var i = 0
        // Solo hacen falta los últimos MUESTRA bytes.
        if (n > MUESTRA) i = n - MUESTRA
        while (i < n) {
            val c = minOf(n - i, MUESTRA - colaPos)
            System.arraycopy(b, off + i, cola, colaPos, c)
            colaPos = (colaPos + c) % MUESTRA
            i += c
        }
        colaLlena = minOf(MUESTRA, colaLlena + n)
    }

    private fun muestra(): ByteArray = ByteArray(MUESTRA) { cola[(colaPos + it) % MUESTRA] }

    /**
     * Vuelve a pedir el canal y busca dónde seguir. true si ya se puede seguir leyendo (lo que sigue queda
     * en [pendiente] o se lee directo); false si hay que hacer lo de antes (la conexión nueva queda cerrada).
     */
    private fun reconectar(motivo: String): Boolean {
        val s = spec ?: return false
        val ahora = SystemClock.elapsedRealtime()
        while (cortes.isNotEmpty() && ahora - cortes.first() > 60_000L) cortes.removeFirst()
        // Si corta a cada rato (5 veces en un minuto), mejor que el reproductor lo maneje y avise.
        val ultimoCuadro = reloj.ultimo
        if (cortes.size >= 5 || (colaLlena < MUESTRA && ultimoCuadro < 0)) {
            val porque = if (cortes.size >= 5) "corta muy seguido" else "apenas empezaba"
            Log.i(TAG, "empalme: $motivo; se vuelve a abrir como antes ($porque)")
            anotar(ahora, 0, false, "volvió a abrir el canal ($porque)")
            return false
        }
        cortes.addLast(ahora)
        val busco = muestra()
        // Si lo último que llegó es casi puro relleno (bytes 0xFF de los canales que mandan parejo), esos mismos bytes
        // están en muchos lugares: no sirven para encontrar dónde iba y se sigue por el reloj del video.
        val relleno = busco.count { it == 0xFF.toByte() } > busco.size * 7 / 10
        val porBytes = colaLlena >= MUESTRA && !(relleno && ultimoCuadro >= 0)
        val porReloj = if (ultimoCuadro >= 0) BuscaClave(ultimoCuadro) else null
        runCatching { upstream.close() }
        // La misma pausa de siempre entre cerrar y volver a pedir (hay proveedores que rechazan si es al instante) y, si
        // no deja entrar, otra vez con pausas más largas mientras alcance lo guardado (el video sigue con eso).
        val limite = (reserva() - 2_000L).coerceIn(8_000L, 45_000L)
        var intentos = 0
        var pausa = 400L
        while (true) {
            try {
                Thread.sleep(pausa)
            } catch (e: InterruptedException) {
                throw InterruptedIOException()
            }
            intentos++
            try {
                upstream.open(s)
                break
            } catch (e: IOException) {
                runCatching { upstream.close() }
                if (Thread.currentThread().isInterrupted || (e is InterruptedIOException && e !is java.net.SocketTimeoutException)) throw e
                val codigo = codigo(e)
                val pasado = SystemClock.elapsedRealtime() - ahora
                if (codigo == 404 || codigo == 410) {
                    Log.i(TAG, "empalme: $motivo; el proveedor dice que el canal ya no está ($codigo); se vuelve a abrir como antes")
                    anotar(ahora, intentos, false, "volvió a abrir el canal (el proveedor dice que ya no está)")
                    return false
                }
                val sig = esperarPedido(e) ?: PAUSAS[minOf(intentos - 1, PAUSAS.size - 1)]
                if (pasado + sig > limite) {
                    Log.i(TAG, "empalme: $motivo; el proveedor no dejó volver a entrar en ${pasado / 1000} s ($intentos intentos); se vuelve a abrir como antes")
                    anotar(ahora, intentos, false, "el proveedor no dejó volver a entrar; volvió a abrir el canal")
                    return false
                }
                Log.i(TAG, "empalme: $motivo; el proveedor no dejó entrar (${codigo ?: e.javaClass.simpleName}); otra vez en ${sig / 1000} s")
                pausa = sig
            }
        }
        val falla = kmpFalla(busco)
        val buf = ByteArray(64 * 1024)
        var estado = 0
        var leidos = 0L
        // El reloj de lo que va llegando por la conexión nueva: los mismos bytes en otro lugar (relleno, paquetes vacíos)
        // no cuentan; en el lugar bueno, el último cuadro que pasó es el mismo último cuadro que ya se vio.
        val relojNuevo = RelojTs()
        var falsos = 0
        val t0 = SystemClock.elapsedRealtime()
        // Se busca mientras alcance lo guardado (antes, 20 s fijos): si el proveedor manda la señal más atrasada que
        // antes, lo que sigue tarda en llegar. Y se anota de qué hora a qué hora llegó, para «Datos del video».
        val buscarMs = (reserva() - 3_000L).coerceIn(BUSCAR_MAX_MS, 45_000L)
        val rango = RangoReloj()
        while (true) {
            if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
            val r = upstream.read(buf, 0, buf.size)
            if (r == C.RESULT_END_OF_INPUT) break
            rango.ver(buf, 0, r)
            var alimentado = 0
            if (porBytes) for (i in 0 until r) {
                val b = buf[i]
                while (estado > 0 && busco[estado] != b) estado = falla[estado - 1]
                if (busco[estado] == b) estado++
                if (estado == busco.size) {
                    relojNuevo.ver(buf, alimentado, i + 1 - alimentado)
                    alimentado = i + 1
                    if (ultimoCuadro >= 0 && relojNuevo.ultimo != ultimoCuadro) {
                        // Mismos bytes pero en otro momento del video: se sigue buscando.
                        falsos++
                        estado = falla[estado - 1]
                        continue
                    }
                    val resto = r - (i + 1)
                    if (resto > 0) {
                        pendiente = buf.copyOfRange(i + 1, r)
                        pendIni = 0
                        pendFin = resto
                    }
                    val repetidos = leidos + i + 1
                    fallos.remove(host)
                    anotar(ahora, intentos, true, "siguió justo donde iba")
                    Log.i(
                        TAG,
                        "empalme: $motivo; se volvió a pedir y sigue justo donde iba (se brincaron ${repetidos / 1024} KB repetidos, " +
                            "${SystemClock.elapsedRealtime() - ahora} ms sin datos${if (falsos > 0) ", $falsos parecidos descartados" else ""})",
                    )
                    return true
                }
            }
            if (porBytes) relojNuevo.ver(buf, alimentado, r - alimentado)
            // Los bytes no aparecieron en este pedazo: ¿ya viene un cuadro clave después del último cuadro que se vio?
            // (si el servidor repite los mismos bytes, lo de arriba los encuentra antes de llegar a ese cuadro)
            porReloj?.ver(buf, 0, r)?.let { h ->
                val previo = h.previo ?: ByteArray(0)
                val junto = ByteArray(previo.size + (r - h.desde))
                System.arraycopy(previo, 0, junto, 0, previo.size)
                System.arraycopy(buf, h.desde, junto, previo.size, r - h.desde)
                pendiente = junto
                pendIni = 0
                pendFin = junto.size
                reloj.nuevoComienzo()
                fallos.remove(host)
                anotar(ahora, intentos, true, "siguió por la hora del video")
                Log.i(
                    TAG,
                    "empalme: $motivo; se volvió a pedir y sigue por el reloj del video desde el siguiente cuadro clave " +
                        "(${(leidos + h.desde) / 1024} KB revisados, ${SystemClock.elapsedRealtime() - ahora} ms sin datos)",
                )
                return true
            }
            leidos += r
            if (leidos > BUSCAR_MAX_BYTES || SystemClock.elapsedRealtime() - t0 > buscarMs) break
        }
        // No apareció: el corte fue más largo de lo que guarda el servidor o el servidor no repite lo mismo.
        // Después de MAX_FALLOS veces seguidas con ese servidor ya no se intenta en esta sesión.
        fallos[host] = (fallos[host] ?: 0) + 1
        val segs = (SystemClock.elapsedRealtime() - t0 + 500) / 1000
        val que = rango.comparado(ultimoCuadro)
        Log.i(TAG, "empalme: $motivo; no se encontró dónde seguir (${leidos / 1024} KB revisados en $segs s; $que); se vuelve a abrir como antes")
        anotar(ahora, intentos, false, "volvió a abrir el canal (no encontró dónde seguir: $que, en $segs s)")
        runCatching { upstream.close() }
        return false
    }

    private fun anotar(desde: Long, intentos: Int, empatado: Boolean, como: String) {
        alCortar(CorteVivo(System.currentTimeMillis(), SystemClock.elapsedRealtime() - desde, intentos, empatado, como))
    }

    override fun getUri(): Uri? = upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun close() {
        pendiente = null
        upstream.close()
    }

    companion object {
        /** Mismo nombre que el registro del video (para verlo junto en el registro). */
        private const val TAG = "FitoVideo"

        /** Las pausas entre un intento y otro cuando el proveedor no deja volver a entrar. */
        private val PAUSAS = longArrayOf(1_000, 2_000, 3_000, 4_000, 5_000)

        private fun respuesta(e: Throwable): HttpDataSource.InvalidResponseCodeException? {
            var c: Throwable? = e
            repeat(6) {
                (c as? HttpDataSource.InvalidResponseCodeException)?.let { return it }
                c = c?.cause?.takeIf { it !== c }
            }
            return null
        }

        private fun codigo(e: IOException): Int? = respuesta(e)?.responseCode

        /** Lo que pide esperar el proveedor con «demasiados pedidos» (429), entre 1 y 30 s. */
        private fun esperarPedido(e: IOException): Long? {
            val r = respuesta(e) ?: return null
            if (r.responseCode != 429) return null
            val v = r.headerFields.entries.firstOrNull { it.key.equals("Retry-After", true) }?.value?.firstOrNull()?.trim()?.toLongOrNull()
            return ((v ?: 5L) * 1000L).coerceIn(1_000L, 30_000L)
        }

        /** Cuánto de lo último que llegó se busca al reconectar: 64 paquetes de TS (se repite muy difícil). */
        const val MUESTRA = 188 * 64

        /** Servidores en los que no se pudo empalmar (por nombre, seguidos): después de [MAX_FALLOS], ya no se intenta. */
        private val fallos = ConcurrentHashMap<String, Int>()

        /** Antes eran 2 y la onn dejaba de intentarlo enseguida: desde ahí cada corte del proveedor era «cargando». */
        private const val MAX_FALLOS = 6

        /**
         * Hasta dónde se busca en lo que manda la conexión nueva: el proveedor manda de golpe sus últimos 40 a 55 s
         * (a 8 Mb/s, unos 55 MB) y lo que ya se tenía queda casi al final. Mientras se busca, el video sigue con lo guardado.
         */
        private const val BUSCAR_MAX_BYTES = 96L * 1024 * 1024
        private const val BUSCAR_MAX_MS = 20_000L

        private fun kmpFalla(p: ByteArray): IntArray {
            val f = IntArray(p.size)
            var k = 0
            for (i in 1 until p.size) {
                while (k > 0 && p[i] != p[k]) k = f[k - 1]
                if (p[i] == p[k]) k++
                f[i] = k
            }
            return f
        }
    }
}

/** Un corte del proveedor y qué se hizo (para «Datos del video»). */
internal class CorteVivo(
    val cuando: Long,
    val esperaMs: Long,
    val intentos: Int,
    val empatado: Boolean,
    val como: String,
)

/**
 * De qué hora a qué hora del video llegó lo que mandó el proveedor al reconectar, comparado con el último cuadro que
 * ya se había visto (para saber por qué no se pudo seguir).
 */
internal class RangoReloj {
    private var primero = -1L
    private var ultimo = -1L
    private val lector = LectorTs { b, p ->
        val r = PaquetesTs.relojDeCuadro(b, p)
        if (r >= 0) {
            if (primero < 0) primero = r
            ultimo = r
        }
        false
    }

    fun ver(b: ByteArray, off: Int, n: Int) {
        lector.ver(b, off, n)
    }

    /** «llegó de 52 s antes a 3 s antes de donde iba» (o por qué no se sabe). */
    fun comparado(donde: Long): String {
        if (primero < 0) return "no llegó video que se pudiera leer"
        if (donde < 0) return "no se sabía dónde iba"
        fun seg(r: Long): Long {
            var d = (r - donde) and 0x1FFFFFFFFL
            if (d >= 0x100000000L) d -= 0x200000000L
            return d / 90_000
        }
        val a = seg(primero)
        val b = seg(ultimo)
        if (kotlin.math.abs(a) > 3_600 || kotlin.math.abs(b) > 3_600) return "llegó con otro reloj"
        fun txt(s: Long) = when {
            s < 0 -> "${-s} s antes"
            s > 0 -> "$s s después"
            else -> "justo"
        }
        return "llegó de ${txt(a)} a ${txt(b)} de donde iba"
    }
}

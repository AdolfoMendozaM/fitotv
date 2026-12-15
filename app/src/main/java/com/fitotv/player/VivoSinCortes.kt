package com.fitotv.player

import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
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
 */
@OptIn(UnstableApi::class)
internal class VivoSinCortes(
    private val normal: DataSource,
    private val paraVivo: DataSource,
    private val esVivo: (Uri) -> Boolean,
    private val alEmpalmar: () -> Unit,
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
            Log.i(TAG, "empalme: $motivo; se vuelve a abrir como antes (${if (cortes.size >= 5) "corta muy seguido" else "apenas empezaba"})")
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
        // La misma pausa de siempre entre cerrar y volver a pedir (hay proveedores que rechazan si es al instante).
        try {
            Thread.sleep(400)
        } catch (e: InterruptedException) {
            throw InterruptedIOException()
        }
        try {
            upstream.open(s)
        } catch (e: IOException) {
            Log.i(TAG, "empalme: $motivo; al volver a pedir el canal falló (${e.javaClass.simpleName}); se vuelve a abrir como antes")
            runCatching { upstream.close() }
            return false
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
        while (true) {
            if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
            val r = upstream.read(buf, 0, buf.size)
            if (r == C.RESULT_END_OF_INPUT) break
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
                    alEmpalmar()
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
                alEmpalmar()
                Log.i(
                    TAG,
                    "empalme: $motivo; se volvió a pedir y sigue por el reloj del video desde el siguiente cuadro clave " +
                        "(${(leidos + h.desde) / 1024} KB revisados, ${SystemClock.elapsedRealtime() - ahora} ms sin datos)",
                )
                return true
            }
            leidos += r
            if (leidos > BUSCAR_MAX_BYTES || SystemClock.elapsedRealtime() - t0 > BUSCAR_MAX_MS) break
        }
        // No apareció: el corte fue más largo de lo que guarda el servidor o el servidor no repite lo mismo.
        // Después de MAX_FALLOS veces seguidas con ese servidor ya no se intenta en esta sesión.
        fallos[host] = (fallos[host] ?: 0) + 1
        Log.i(TAG, "empalme: $motivo; no se encontró dónde seguir (${leidos / 1024} KB revisados); se vuelve a abrir como antes")
        runCatching { upstream.close() }
        return false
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

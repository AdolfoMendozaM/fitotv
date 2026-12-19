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
        rr.desfase = 0L
        rr.olvidar()
        corIni = 0
        corFin = 0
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

    // Si el proveedor mandó la señal atrasada y se siguió con ella, desde ahí se le corre la hora (ReRelojTs).
    private val rr = Reescritor()
    private val crudo = ByteArray(64 * 1024)
    private val corrido = ByteArray(64 * 1024 + ReRelojTs.TAM)
    private var corIni = 0
    private var corFin = 0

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
        if (vivo && rr.desfase != 0L) {
            // (con la hora corrida: se lee del proveedor, se corre la hora y se entregan paquetes completos)
            while (corFin <= corIni) {
                val r = leerUpstream(crudo, 0, crudo.size) ?: return read(buffer, offset, length)
                if (r == C.RESULT_END_OF_INPUT) return r
                corIni = 0
                corFin = rr.pasar(crudo, 0, r, corrido)
            }
            val n = minOf(length, corFin - corIni)
            System.arraycopy(corrido, corIni, buffer, offset, n)
            corIni += n
            guardar(buffer, offset, n)
            return n
        }
        val r = leerUpstream(buffer, offset, length) ?: return read(buffer, offset, length)
        if (r == C.RESULT_END_OF_INPUT) return r
        if (vivo) guardar(buffer, offset, r)
        return r
    }

    /** Lee de la conexión; si se cortó y se pudo volver a conectar, null (hay que volver a leer). */
    private fun leerUpstream(b: ByteArray, o: Int, n: Int): Int? {
        val r = try {
            upstream.read(b, o, n)
        } catch (e: IOException) {
            if (!vivo || e is InterruptedIOException || !reconectar("se cayó la conexión (${e.javaClass.simpleName})")) throw e
            return null
        }
        if (r == C.RESULT_END_OF_INPUT) {
            if (!vivo || !reconectar("el proveedor cortó la conexión")) return r
            return null
        }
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

    /** Lo que sigue (desde un paquete nuevo) para el reproductor; con la hora corrida si hace falta. */
    private fun ponerPendiente(datos: ByteArray, desde: Int, n: Int) {
        corIni = 0
        corFin = 0
        if (rr.desfase == 0L) {
            pendiente = if (desde == 0 && n == datos.size) datos else datos.copyOfRange(desde, desde + n)
            pendIni = 0
            pendFin = n
            return
        }
        rr.olvidar()
        val sal = ByteArray(n + ReRelojTs.TAM)
        val w = rr.pasar(datos, desde, n, sal)
        pendiente = if (w > 0) sal else null
        pendIni = 0
        pendFin = w
    }

    private fun esperar(ms: Long) {
        try {
            Thread.sleep(ms)
        } catch (e: InterruptedException) {
            throw InterruptedIOException()
        }
    }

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
        // Dónde iba, en la hora del proveedor (si se le estaba corriendo la hora, se le quita).
        val dondeIba = if (ultimoCuadro >= 0) (ultimoCuadro - rr.desfase) and VUELTA else -1L
        val busco = muestra()
        // Si lo último que llegó es casi puro relleno (bytes 0xFF de los canales que mandan parejo), esos mismos bytes
        // están en muchos lugares: no sirven para encontrar dónde iba y se sigue por el reloj del video. Y con la hora
        // corrida, los bytes ya no son los del proveedor: también solo por el reloj.
        val relleno = busco.count { it == 0xFF.toByte() } > busco.size * 7 / 10
        val porBytes = rr.desfase == 0L && colaLlena >= MUESTRA && !(relleno && ultimoCuadro >= 0)
        val falla = if (porBytes) kmpFalla(busco) else null
        runCatching { upstream.close() }
        // Hasta cuándo se puede esperar: lo que alcance lo guardado (el video sigue con eso), al menos 20 s.
        val hasta = ahora + (reserva() - 3_000L).coerceIn(BUSCAR_MAX_MS, 45_000L)
        val buf = ByteArray(64 * 1024)
        var intentos = 0
        var atrasadas = 0
        pedir@ while (true) {
            // La misma pausa de siempre entre cerrar y volver a pedir (hay proveedores que rechazan si es al instante) y,
            // si no deja entrar, otra vez con pausas más largas mientras alcance lo guardado.
            var pausa = if (atrasadas == 0) 400L else 1_000L
            var rechazos = 0
            while (true) {
                esperar(pausa)
                intentos++
                try {
                    upstream.open(s)
                    break
                } catch (e: IOException) {
                    runCatching { upstream.close() }
                    if (Thread.currentThread().isInterrupted || (e is InterruptedIOException && e !is java.net.SocketTimeoutException)) throw e
                    rechazos++
                    val codigo = codigo(e)
                    val pasado = SystemClock.elapsedRealtime() - ahora
                    if (codigo == 404 || codigo == 410) {
                        Log.i(TAG, "empalme: $motivo; el proveedor dice que el canal ya no está ($codigo); se vuelve a abrir como antes")
                        anotar(ahora, intentos, false, "volvió a abrir el canal (el proveedor dice que ya no está)")
                        return false
                    }
                    val sig = esperarPedido(e) ?: PAUSAS[minOf(rechazos - 1, PAUSAS.size - 1)]
                    if (SystemClock.elapsedRealtime() + sig > hasta) {
                        Log.i(TAG, "empalme: $motivo; el proveedor no dejó volver a entrar en ${pasado / 1000} s ($intentos intentos); se vuelve a abrir como antes")
                        anotar(ahora, intentos, false, "el proveedor no dejó volver a entrar; volvió a abrir el canal")
                        return false
                    }
                    Log.i(TAG, "empalme: $motivo; el proveedor no dejó entrar (${codigo ?: e.javaClass.simpleName}); otra vez en ${sig / 1000} s")
                    pausa = sig
                }
            }
            var estado = 0
            var leidos = 0L
            // El reloj de lo que va llegando por la conexión nueva: los mismos bytes en otro lugar (relleno, paquetes vacíos)
            // no cuentan; en el lugar bueno, el último cuadro que pasó es el mismo último cuadro que ya se vio.
            val relojNuevo = RelojTs()
            var falsos = 0
            val t0 = SystemClock.elapsedRealtime()
            // De qué hora a qué hora va llegando (para saber si viene atrasada, y para «Datos del video»).
            val rango = RangoReloj()
            val porReloj = if (dondeIba >= 0) BuscaClave(dondeIba) else null
            // (ya se decidió seguir con la señal atrasada: desde el siguiente cuadro clave que llegue)
            var cualquierClave: LectorTs? = null
            var horaClave = -1L
            // Lo que va llegando por esta conexión (la ráfaga del servidor): si hay que seguir con la señal atrasada,
            // se sigue desde un cuadro clave de unos 45 s antes de lo más nuevo, para quedarse con esa reserva.
            val captura = Captura(CAPTURA_MAX)
            while (true) {
                if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
                val r = upstream.read(buf, 0, buf.size)
                if (r == C.RESULT_END_OF_INPUT) break
                rango.ver(buf, 0, r, SystemClock.elapsedRealtime())
                if (dondeIba >= 0) captura.poner(buf, 0, r)
                var alimentado = 0
                if (porBytes && falla != null) for (i in 0 until r) {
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
                        corIni = 0
                        corFin = 0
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
                val cc = cualquierClave
                val hallado = if (cc != null) cc.ver(buf, 0, r) else porReloj?.ver(buf, 0, r)
                hallado?.let { h ->
                    val previo = h.previo ?: ByteArray(0)
                    val junto = ByteArray(previo.size + (r - h.desde))
                    System.arraycopy(previo, 0, junto, 0, previo.size)
                    System.arraycopy(buf, h.desde, junto, previo.size, r - h.desde)
                    val como: String
                    if (cualquierClave != null) {
                        // Todas atrasadas: se sigue con esta. Para el reproductor la hora sigue derecha (se corre), y en la
                        // imagen se repite lo que le faltaba para llegar a donde iba.
                        val repite = Ts90.dif(dondeIba, horaClave) / 90_000
                        rr.desfase = (ultimoCuadro + CUADRO - horaClave) and VUELTA
                        como = "siguió con la señal atrasada (se repiten ${duracion(repite)})"
                    } else {
                        como = "siguió por la hora del video"
                    }
                    ponerPendiente(junto, 0, junto.size)
                    reloj.nuevoComienzo()
                    fallos.remove(host)
                    anotar(ahora, intentos, true, como, repetido = cualquierClave != null)
                    Log.i(
                        TAG,
                        "empalme: $motivo; se volvió a pedir y ${if (cualquierClave != null) "$como, desde un cuadro clave" else "sigue por el reloj del video desde el siguiente cuadro clave"} " +
                            "(${(leidos + h.desde) / 1024} KB revisados, ${SystemClock.elapsedRealtime() - ahora} ms sin datos)",
                    )
                    return true
                }
                leidos += r
                // ¿Viene tan atrasada que lo que sigue de donde iba no alcanza a llegar mientras dure lo guardado? Entonces
                // se vuelve a pedir el canal (hasta 2 veces, por si toca un servidor que vaya al día) y, si todas vienen
                // atrasadas, se sigue con la última desde el siguiente cuadro clave.
                val ya = SystemClock.elapsedRealtime()
                if (cualquierClave == null && dondeIba >= 0 && ya - t0 >= 4_000L) {
                    val atraso = rango.atraso(dondeIba)
                    val velocidad = rango.velocidad()
                    if (atraso != null && velocidad != null && atraso > 0.0 && atraso / maxOf(velocidad, 0.8) * 1000 > hasta - ya) {
                        val que = rango.comparado(dondeIba)
                        // (si ya casi no queda guardado, no se vuelve a pedir: se sigue con esta)
                        if (atrasadas < 2 && hasta - ya > 10_000L) {
                            atrasadas++
                            Log.i(TAG, "empalme: $motivo; llegó atrasada ($que); se vuelve a pedir ($atrasadas)")
                            runCatching { upstream.close() }
                            continue@pedir
                        }
                        // Desde un cuadro clave de ~45 s antes de lo más nuevo que llegó: así queda reserva y no se
                        // para a cargar en cuanto la red tiembla (Fito, 19 dic: 7 paradas después de seguir con la atrasada).
                        val atras = ClaveAtras.buscar(captura.datos, captura.n, RESERVA_ATRASADA_S)
                        if (atras != null) {
                            horaClave = atras.hora
                            val repite = Ts90.dif(dondeIba, horaClave) / 90_000
                            rr.desfase = (ultimoCuadro + CUADRO - horaClave) and VUELTA
                            val como = "siguió con la señal atrasada (se repiten ${duracion(repite)})"
                            ponerPendiente(captura.datos, atras.donde, captura.n - atras.donde)
                            reloj.nuevoComienzo()
                            fallos.remove(host)
                            anotar(ahora, intentos, true, como, repetido = true)
                            Log.i(
                                TAG,
                                "empalme: $motivo; llegó atrasada otra vez ($que); $como, desde un cuadro clave " +
                                    "${atras.reserva} s antes de lo más nuevo (${(captura.n - atras.donde) / 1024} KB de reserva, " +
                                    "${SystemClock.elapsedRealtime() - ahora} ms sin datos)",
                            )
                            return true
                        }
                        Log.i(TAG, "empalme: $motivo; llegó atrasada otra vez ($que); se sigue con ella desde el siguiente cuadro clave")
                        cualquierClave = LectorTs { b, p ->
                            val c = PaquetesTs.relojDeCuadro(b, p)
                            if (c >= 0 && (PaquetesTs.esClave(b, p) || PaquetesTs.traeClave(b, p))) {
                                horaClave = c
                                true
                            } else {
                                false
                            }
                        }
                    }
                }
                // (ya decidido seguir con la atrasada, se espera un poco más su cuadro clave: volver a abrir el canal
                // también tardaría y daría la misma señal atrasada)
                if (leidos > BUSCAR_MAX_BYTES || ya > hasta + (if (cualquierClave != null) 6_000L else 0L)) break
            }
            // No apareció: el corte fue más largo de lo que guarda el servidor o el servidor no repite lo mismo.
            // Después de MAX_FALLOS veces seguidas con ese servidor ya no se intenta en esta sesión.
            fallos[host] = (fallos[host] ?: 0) + 1
            val segs = (SystemClock.elapsedRealtime() - t0 + 500) / 1000
            val que = rango.comparado(dondeIba)
            Log.i(TAG, "empalme: $motivo; no se encontró dónde seguir (${leidos / 1024} KB revisados en $segs s; $que); se vuelve a abrir como antes")
            anotar(ahora, intentos, false, "volvió a abrir el canal (no encontró dónde seguir: $que, en $segs s)")
            runCatching { upstream.close() }
            return false
        }
    }

    private fun duracion(segundos: Long): String {
        val s = kotlin.math.abs(segundos)
        if (s < 90) return "$s s"
        val m = (s + 30) / 60
        return if (m < 60) "$m min" else "${m / 60} h ${m % 60} min"
    }

    private fun anotar(desde: Long, intentos: Int, empatado: Boolean, como: String, repetido: Boolean = false) {
        alCortar(CorteVivo(System.currentTimeMillis(), SystemClock.elapsedRealtime() - desde, intentos, empatado && !repetido, como, repetido))
    }

    override fun getUri(): Uri? = upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun close() {
        pendiente = null
        corIni = 0
        corFin = 0
        upstream.close()
    }

    companion object {
        /** Mismo nombre que el registro del video (para verlo junto en el registro). */
        private const val TAG = "FitoVideo"

        /** El reloj de 33 bits (90 kHz) da la vuelta cada ~26 horas. */
        private const val VUELTA = 0x1FFFFFFFFL

        /** Un cuadro (a 29.97 por segundo), para que lo nuevo empiece justo después del último que se vio. */
        private const val CUADRO = 3_003L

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
        /** Hasta cuánto se guarda de lo que llega al volver a pedir el canal (para seguir ~45 s atrás). */
        private const val CAPTURA_MAX = 24 * 1024 * 1024
        /**
         * Con la señal atrasada se sigue desde ~45 s antes de lo más nuevo (casi toda la ráfaga, como al abrir el canal):
         * esa reserva queda guardada para los siguientes cortes. Sin ella se trababa en cada corte (Fito, 19 dic).
         */
        private const val RESERVA_ATRASADA_S = 45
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
    /** Siguió sin «cargando» y sin repetir. */
    val empatado: Boolean,
    val como: String,
    /** Siguió sin «cargando» con la señal atrasada (se repitió un rato). */
    val repetido: Boolean = false,
)

/** Horas del reloj de 90 kHz. */
/** Lo que llegó por una conexión, hasta [max] bytes (si se llena se tiran los más viejos, por paquetes enteros). */
internal class Captura(private val max: Int) {
    var datos = ByteArray(0)
        private set
    var n = 0
        private set

    fun poner(b: ByteArray, off: Int, cuantos: Int) {
        if (cuantos <= 0) return
        if (n + cuantos > datos.size && datos.size < max) {
            var t = maxOf(1 shl 20, datos.size)
            while (t < n + cuantos && t < max) t *= 2
            datos = datos.copyOf(minOf(t, max))
        }
        if (n + cuantos > datos.size) {
            // (se tira la mitad más vieja, en múltiplos de un paquete, para no perder dónde empieza cada uno)
            val tirar = minOf(n, maxOf(n / 2, n + cuantos - datos.size)) / PaquetesTs.TAM * PaquetesTs.TAM
            System.arraycopy(datos, tirar, datos, 0, n - tirar)
            n -= tirar
            if (n + cuantos > datos.size) {
                n = 0
                if (cuantos > datos.size) return
            }
        }
        System.arraycopy(b, off, datos, n, cuantos)
        n += cuantos
    }
}

/**
 * El cuadro clave desde el que seguir para quedarse con unos [segs] de reserva: el primero que no sea de más de
 * [segs] antes del último cuadro que llegó (o el más viejo que haya, si llegó menos). null: no llegó ninguno.
 */
internal object ClaveAtras {
    class Punto(val donde: Int, val hora: Long, val reserva: Long)

    fun buscar(datos: ByteArray, n: Int, segs: Int): Punto? {
        val donde = ArrayList<Int>()
        val horas = ArrayList<Long>()
        var ultimo = -1L
        LectorTs { b, p ->
            if (b === datos) {
                val c = PaquetesTs.relojDeCuadro(b, p)
                if (c >= 0) {
                    if (ultimo < 0 || Ts90.dif(c, ultimo) > 0) ultimo = c
                    if (PaquetesTs.esClave(b, p) || PaquetesTs.traeClave(b, p)) {
                        donde += p
                        horas += c
                    }
                }
            }
            false
        }.ver(datos, 0, n)
        if (donde.isEmpty() || ultimo < 0) return null
        val meta = (ultimo - segs * 90_000L) and 0x1FFFFFFFFL
        var i = horas.indexOfFirst { Ts90.dif(it, meta) >= 0 }
        if (i < 0) i = horas.size - 1
        return Punto(donde[i], horas[i], Ts90.dif(ultimo, horas[i]) / 90_000)
    }
}

internal object Ts90 {
    /** b − a en el reloj de 33 bits, con signo. */
    fun dif(b: Long, a: Long): Long {
        var d = (b - a) and 0x1FFFFFFFFL
        if (d >= 0x100000000L) d -= 0x200000000L
        return d
    }
}

/**
 * De qué hora a qué hora del video llegó lo que mandó el proveedor al reconectar, comparado con el último cuadro que
 * ya se había visto (para saber por qué no se pudo seguir).
 */
internal class RangoReloj {
    private var primero = -1L
    private var ultimo = -1L

    // (cuándo llegó cada hora, para saber qué tan rápido va llegando ahora: los últimos ~3 s, para que lo que llegó de
    // golpe al principio no cuente cuando ya va al paso)
    private val muestras = ArrayDeque<LongArray>()
    private val lector = LectorTs { b, p ->
        val r = PaquetesTs.relojDeCuadro(b, p)
        if (r >= 0) {
            if (primero < 0) primero = r
            ultimo = r
        }
        false
    }

    fun ver(b: ByteArray, off: Int, n: Int, ahora: Long) {
        lector.ver(b, off, n)
        if (ultimo >= 0) {
            muestras.addLast(longArrayOf(ahora, ultimo))
            while (muestras.size > 2 && ahora - muestras.first()[0] > 3_500L) muestras.removeFirst()
        }
    }

    /** Cuántos segundos detrás de [donde] va lo último que llegó (negativo si ya pasó); null si no se sabe. */
    fun atraso(donde: Long): Double? {
        if (ultimo < 0 || donde < 0) return null
        val d = Ts90.dif(donde, ultimo) / 90_000.0
        return if (kotlin.math.abs(d) > 3_600) null else d
    }

    /** Segundos de video que llegan por segundo (en los últimos segundos); null si todavía no se sabe. */
    fun velocidad(): Double? {
        if (muestras.size < 2) return null
        val a = muestras.first()
        val b = muestras.last()
        val t = (b[0] - a[0]) / 1000.0
        if (t < 2.0) return null
        return Ts90.dif(b[1], a[1]) / 90_000.0 / t
    }

    /** «llegó de 52 s antes a 3 s antes de donde iba» (o por qué no se sabe). */
    fun comparado(donde: Long): String {
        if (primero < 0) return "no llegó video que se pudiera leer"
        if (donde < 0) return "no se sabía dónde iba"
        fun seg(r: Long): Long = Ts90.dif(r, donde) / 90_000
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

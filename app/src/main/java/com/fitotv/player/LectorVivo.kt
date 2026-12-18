package com.fitotv.player

import java.io.IOException
import java.io.InterruptedIOException

/*
 * Canal en vivo por .ts cuando el proveedor corta (Fito, 18 dic 2026). Sin nada de Android, para poder
 * probarlo aparte con una señal que corta a propósito.
 *
 * Antes (VivoSinCortes, 5 dic): al cortarse se volvía a pedir el canal UNA vez y se buscaban los mismos
 * bytes para seguir justo donde iba; si el proveedor no dejaba entrar a la primera o mandaba lo mismo pero
 * empaquetado distinto, la onn se esperaba a que se acabara lo guardado, se trababa y volvía a abrir el
 * canal desde lo que va en vivo (se brincaba lo que tenía guardado). Y tras dos fallas con un servidor ya
 * no lo intentaba.
 *
 * Ahora:
 *  - si el proveedor no deja volver a entrar, se reintenta con pausas (1, 2, 3, 4, 5 s…) mientras alcance
 *    lo guardado (siempre una sola conexión a la vez);
 *  - si no aparecen los mismos bytes, se sigue por la hora del video: de cada pista (video, sonido) se
 *    entrega lo que viene después de lo último que ya se entregó, y lo repetido se brinca;
 *  - se intenta en cada corte (sin rendirse tras dos fallas).
 */

/** Lo que el lector necesita de la conexión de la señal (en la app, el DataSource; en la prueba, una de mentiras). */
internal interface ConexionVivo {
    /** Vuelve a pedir la misma señal. Lanza IOException si el proveedor no deja. */
    fun abrir()

    /** Como InputStream.read: -1 cuando el proveedor cierra. */
    fun leer(b: ByteArray, o: Int, n: Int): Int

    fun cerrar()
}

/** Un corte del proveedor y qué se hizo (para «Datos del video»). */
internal class CorteVivo(
    val cuando: Long,
    val esperaMs: Long,
    val intentos: Int,
    val empatado: Boolean,
    val como: String,
)

/** Lo justo de MPEG-TS: paquetes de 188 bytes y la hora de cada PES. */
internal object Ts {
    const val PAQUETE = 188
    const val SINC = 0x47
    private const val VUELTA = 1L shl 33

    fun pid(p: ByteArray, o: Int): Int = ((p[o + 1].toInt() and 0x1F) shl 8) or (p[o + 2].toInt() and 0xFF)

    /** Dónde empieza el PES si el paquete lo inicia (o -1); [fin]: hasta dónde hay bytes del paquete. */
    private fun inicioPes(p: ByteArray, o: Int, fin: Int = o + PAQUETE): Int {
        if (fin - o < 5) return -1
        if (p[o + 1].toInt() and 0x40 == 0) return -1
        val afc = (p[o + 3].toInt() shr 4) and 3
        if (afc and 1 == 0) return -1
        var i = o + 4
        if (afc and 2 != 0) i += 1 + (p[o + 4].toInt() and 0xFF)
        if (i + 9 > fin) return -1
        if (p[i].toInt() != 0 || p[i + 1].toInt() != 0 || p[i + 2].toInt() != 1) return -1
        return i
    }

    /** El tipo de PES (0xE0–0xEF video, 0xC0–0xDF sonido, 0xBD…) si el paquete lo inicia; si no, -1. */
    fun tipoPes(p: ByteArray, o: Int): Int {
        val i = inicioPes(p, o)
        return if (i < 0) -1 else p[i + 3].toInt() and 0xFF
    }

    fun esVideo(tipo: Int) = tipo in 0xE0..0xEF

    private fun conHora(tipo: Int) = tipo == 0xBD || tipo in 0xC0..0xEF || tipo == 0xFD

    /**
     * La hora de decodificación del PES que inicia el paquete (DTS, o PTS si no trae), en el reloj de
     * 90 kHz; -1 si el paquete no inicia un PES con hora. La DTS siempre avanza, aunque haya cuadros B.
     */
    fun hora(p: ByteArray, o: Int, fin: Int = o + PAQUETE): Long {
        val i = inicioPes(p, o, fin)
        if (i < 0 || !conHora(p[i + 3].toInt() and 0xFF)) return -1
        val banderas = (p[i + 7].toInt() shr 6) and 3
        if (banderas and 2 == 0) return -1
        val donde = if (banderas == 3) i + 14 else i + 9
        if (donde + 5 > fin) return -1
        fun b(k: Int) = (p[donde + k].toLong() and 0xFF)
        return ((b(0) and 0x0E) shl 29) or (b(1) shl 22) or ((b(2) and 0xFE) shl 14) or (b(3) shl 7) or ((b(4) and 0xFE) shr 1)
    }

    /**
     * ¿El paquete empieza un cuadro desde el que se puede arrancar (cuadro clave)? Por la marca del paquete o,
     * en H.264, porque trae SPS o un cuadro IDR al principio. (En H.265 solo por la marca.)
     */
    fun esClave(p: ByteArray, o: Int): Boolean {
        val afc = (p[o + 3].toInt() shr 4) and 3
        if (afc and 2 != 0 && p[o + 4].toInt() and 0xFF > 0 && p[o + 5].toInt() and 0x40 != 0) return true
        val i = inicioPes(p, o)
        if (i < 0) return false
        var k = i + 9 + (p[i + 8].toInt() and 0xFF)
        val fin = o + PAQUETE
        while (k + 3 < fin) {
            if (p[k].toInt() == 0 && p[k + 1].toInt() == 0 && p[k + 2].toInt() == 1) {
                val tipo = p[k + 3].toInt() and 0x1F
                if (tipo == 5 || tipo == 7) return true
                k += 3
            } else {
                k++
            }
        }
        return false
    }

    /**
     * Si un paquete que inicia un cuadro de video llegó a medias ([fin]), ¿alcanzó a traer el principio del
     * cuadro (cabecera y el primer NAL)? Con eso el reproductor ya dio por terminado el cuadro anterior.
     */
    fun trajoInicioDeCuadro(p: ByteArray, o: Int, fin: Int): Boolean {
        val i = inicioPes(p, o, fin)
        if (i < 0) return false
        var k = i + 9 + (p[i + 8].toInt() and 0xFF)
        while (k + 3 < fin) {
            if (p[k].toInt() == 0 && p[k + 1].toInt() == 0 && p[k + 2].toInt() == 1) return true
            k++
        }
        return false
    }

    /** b − a en el reloj de 33 bits (da la vuelta cada ~26 h), con signo. */
    fun dif(b: Long, a: Long): Long {
        var d = (b - a) % VUELTA
        if (d < 0) d += VUELTA
        if (d >= VUELTA / 2) d -= VUELTA
        return d
    }
}

/** Arma paquetes de 188 bytes completos de lo que va llegando en pedazos (y se resincroniza si hace falta). */
internal class Paquetes(private val alPaquete: (ByteArray, Int) -> Unit) {
    private val pk = ByteArray(Ts.PAQUETE)
    private var n = 0

    fun meter(b: ByteArray, o: Int, len: Int) {
        var i = o
        val fin = o + len
        while (i < fin) {
            if (n == 0) {
                if (b[i].toInt() and 0xFF != Ts.SINC) {
                    i++
                    continue
                }
                if (fin - i >= Ts.PAQUETE) {
                    // (si alcanza a verse el siguiente y no empieza bien, este 0x47 no era inicio)
                    if (fin - i >= 2 * Ts.PAQUETE && b[i + Ts.PAQUETE].toInt() and 0xFF != Ts.SINC) {
                        i++
                        continue
                    }
                    alPaquete(b, i)
                    i += Ts.PAQUETE
                    continue
                }
            }
            val c = minOf(Ts.PAQUETE - n, fin - i)
            System.arraycopy(b, i, pk, n, c)
            n += c
            i += c
            if (n == Ts.PAQUETE) {
                n = 0
                alPaquete(pk, 0)
            }
        }
    }

    /** Cuántos bytes lleva del paquete a medias. */
    val medio get() = n

    /** El paquete a medias (sin olvidarlo). */
    fun verMedio(): ByteArray = pk.copyOf(n)

    /** Lo que quedó de un paquete a medias (y se olvida). */
    fun sacarMedio(): ByteArray {
        val r = pk.copyOf(n)
        n = 0
        return r
    }
}

/**
 * Las compuertas de cada pista después de reconectar: cada pista (PID) se abre en el primer PES con hora
 * posterior a lo último que ya se entregó de ella; antes de eso, lo que llega es repetido y se brinca.
 */
internal class Compuertas(
    ultimo: Map<Int, Long>,
    video: Int,
    private val dur: Map<Int, Long> = emptyMap(),
    /** Pistas cuyo último pedazo quedó a medias: se vuelve a mandar completo. */
    private val repetir: Set<Int> = emptySet(),
) {
    private val conocidas = HashMap(ultimo)
    private val espera = HashMap(ultimo)
    // (si hubo hueco y el video no viene en cuadro clave, desde qué hora se está esperando uno)
    private var esperandoClave = -1L
    val principal: Int = if (video >= 0 && ultimo.containsKey(video)) video else ultimo.keys.first()
    var abiertaPrincipal = false
        private set
    var saltoMs = 0L
        private set
    var error: String? = null
        private set
    val todasAbiertas get() = espera.isEmpty()

    /** true si el paquete se entrega. */
    fun paquete(p: ByteArray, o: Int): Boolean {
        val pid = Ts.pid(p, o)
        if (pid == 0x1FFF) return false
        val ultima = espera[pid]
        if (ultima == null) {
            // Video en una pista que antes no había: la señal nueva viene armada distinto.
            if (!conocidas.containsKey(pid) && !abiertaPrincipal && Ts.esVideo(Ts.tipoPes(p, o))) error = "la señal nueva viene armada distinto"
            return true
        }
        val h = Ts.hora(p, o)
        if (h < 0) return false
        val d = Ts.dif(h, ultima)
        // Cada pedazo (PES) dura lo mismo que el anterior: lo que empiece antes de que termine el último que
        // se entregó ya está entregado (así, si el proveedor empaqueta distinto, el sonido no se repite).
        val dp = dur[pid] ?: 0L
        val abre = if (pid in repetir) d >= 0 else d > 0 && d >= dp - minOf(dp / 8, 900L)
        if (abre) {
            if (d > MAX_ADELANTE) {
                if (pid == principal) error = "la hora del video no coincide"
                return false
            }
            // Con hueco (se perdió algo), el video arranca en un cuadro clave para que no se vea con cuadros
            // grises; si en 3 s no llega uno (o no se sabe reconocer), se arranca de todos modos.
            if (pid == principal && dp > 0 && d > 2 * dp && !Ts.esClave(p, o)) {
                if (esperandoClave < 0) esperandoClave = h
                if (Ts.dif(h, esperandoClave) < 3L * 90_000) return false
            }
            espera.remove(pid)
            if (pid == principal) {
                abiertaPrincipal = true
                saltoMs = d / 90
            }
            return true
        }
        if (-d > MAX_ATRAS && pid == principal) error = "la hora del video no coincide"
        return false
    }

    companion object {
        /** Si lo nuevo empieza más de 60 s después, o viene de más de 3 min antes, no es la misma señal. */
        const val MAX_ADELANTE = 60L * 90_000
        const val MAX_ATRAS = 180L * 90_000
    }
}

/** Buffer que crece (para lo que ya se decidió entregar). */
internal class Cola(inicial: Int = 256 * 1024) {
    var datos = ByteArray(inicial)
        private set
    var ini = 0
        private set
    var fin = 0
        private set
    val vacia get() = fin <= ini
    val tam get() = fin - ini

    fun poner(b: ByteArray, o: Int, n: Int) {
        if (n <= 0) return
        if (fin + n > datos.size) {
            System.arraycopy(datos, ini, datos, 0, fin - ini)
            fin -= ini
            ini = 0
            if (fin + n > datos.size) datos = datos.copyOf(maxOf(datos.size * 2, fin + n))
        }
        System.arraycopy(b, o, datos, fin, n)
        fin += n
    }

    fun sacar(b: ByteArray, o: Int, n: Int): Int {
        val c = minOf(n, fin - ini)
        System.arraycopy(datos, ini, b, o, c)
        ini += c
        if (ini >= fin) {
            ini = 0
            fin = 0
        }
        return c
    }
}

internal class LectorVivo(
    private val con: ConexionVivo,
    /** Cuánto video tiene guardado el reproductor ahora (ms). */
    private val reserva: () -> Long,
    /** El código HTTP de un error al volver a pedir (o null). */
    private val codigoHttp: (IOException) -> Int? = { null },
    /** Cuánto pide esperar el proveedor (Retry-After de un 429), o null. */
    private val pideEsperar: (IOException) -> Long? = { null },
    private val alCortar: (CorteVivo) -> Unit = {},
    private val reloj: () -> Long = { System.nanoTime() / 1_000_000 },
    private val dormir: (Long) -> Unit = { Thread.sleep(it) },
    private val log: (String) -> Unit = {},
) {
    // Lo último que ya se entregó: los últimos bytes (para buscarlos igualitos) y la hora de cada pista.
    private val cola = ByteArray(MUESTRA)
    private var colaLlena = 0
    private var colaPos = 0
    private val ultimo = HashMap<Int, Long>()
    private val dur = HashMap<Int, Long>()
    private var video = -1

    // Cuántos paquetes completos van entregados del pedazo (PES) actual de cada pista, y el último contador.
    private val paqPes = HashMap<Int, Int>()
    private val ccUlt = HashMap<Int, Int>()
    private val rastro = Paquetes { p, o ->
        val pid0 = Ts.pid(p, o)
        paqPes[pid0] = if (p[o + 1].toInt() and 0x40 != 0) 1 else (paqPes[pid0] ?: 0) + 1
        if (p[o + 3].toInt() and 0x10 != 0) ccUlt[pid0] = p[o + 3].toInt() and 0xF
        val h = Ts.hora(p, o)
        if (h >= 0) {
            val pid = Ts.pid(p, o)
            ultimo[pid]?.let { antes ->
                val d = Ts.dif(h, antes)
                if (d in 1..90_000) dur[pid] = d
            }
            ultimo[pid] = h
            if (Ts.esVideo(Ts.tipoPes(p, o))) video = pid
        }
    }

    // Lo que ya se decidió entregar y falta.
    private val sal = Cola()

    // Después de empatar por la hora: las compuertas siguen filtrando un rato lo que llega.
    private var filtro: Compuertas? = null
    private var entrada: Paquetes? = null
    private var filtrados = 0L
    private val tmp = ByteArray(64 * 1024)

    private val cortes = ArrayDeque<Long>()
    private var ultimoError: IOException? = null

    fun leer(b: ByteArray, o: Int, n: Int): Int {
        if (n == 0) return 0
        while (true) {
            if (!sal.vacia) return sal.sacar(b, o, n)
            if (filtro == null) {
                val r = leerOCortar(b, o, n) ?: continue
                if (r > 0) entregado(b, o, r)
                return r
            }
            val r = leerOCortar(tmp, 0, tmp.size) ?: continue
            if (r < 0) return r
            filtrar(tmp, 0, r)
        }
    }

    /** null si se cortó y ya se reconectó (hay que volver a leer). */
    private fun leerOCortar(b: ByteArray, o: Int, n: Int): Int? {
        val r = try {
            con.leer(b, o, n)
        } catch (e: IOException) {
            if (cancelado(e)) throw e
            if (!reconectar("se cayó la conexión (${e.javaClass.simpleName})")) throw (ultimoError ?: e)
            return null
        }
        if (r < 0) {
            if (!reconectar("el proveedor cortó la conexión")) return -1
            return null
        }
        return r
    }

    /** Lo que ya va seguro al reproductor (directo o a [sal]): de aquí salen la muestra y las horas. */
    private fun entregado(b: ByteArray, o: Int, n: Int) {
        rastro.meter(b, o, n)
        var i = if (n > MUESTRA) n - MUESTRA else 0
        while (i < n) {
            val c = minOf(n - i, MUESTRA - colaPos)
            System.arraycopy(b, o + i, cola, colaPos, c)
            colaPos = (colaPos + c) % MUESTRA
            i += c
        }
        colaLlena = minOf(MUESTRA, colaLlena + n)
    }

    private fun aSal(b: ByteArray, o: Int, n: Int) {
        if (n <= 0) return
        sal.poner(b, o, n)
        entregado(b, o, n)
    }

    private fun filtrar(b: ByteArray, o: Int, n: Int) {
        val f = filtro ?: return aSal(b, o, n)
        entrada!!.meter(b, o, n)
        filtrados += n
        // Ya se abrieron todas las pistas (o ya pasó bastante): se deja de filtrar.
        if (f.todasAbiertas || filtrados > FILTRO_MAX) {
            val medio = entrada!!.sacarMedio()
            aSal(medio, 0, medio.size)
            filtro = null
            entrada = null
        }
    }

    private fun cancelado(e: Throwable): Boolean {
        if (Thread.currentThread().isInterrupted) return true
        var c: Throwable? = e
        repeat(6) {
            if (c is InterruptedIOException && c !is java.net.SocketTimeoutException) return true
            c = c?.cause?.takeIf { it !== c }
        }
        return false
    }

    private fun esperar(ms: Long) {
        if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
        try {
            dormir(ms)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw InterruptedIOException()
        }
    }

    private fun anotar(t0: Long, intentos: Int, empatado: Boolean, como: String) {
        alCortar(CorteVivo(System.currentTimeMillis(), reloj() - t0, intentos, empatado, como))
    }

    /** Vuelve a pedir el canal y busca dónde seguir. false: que el reproductor haga lo de antes. */
    private fun reconectar(motivo: String): Boolean {
        val t0 = reloj()
        ultimoError = null
        while (cortes.isNotEmpty() && t0 - cortes.first() > 60_000L) cortes.removeFirst()
        // (si corta a cada rato, o apenas empezaba, mejor que el reproductor lo maneje)
        if (cortes.size >= 5 || (colaLlena < MUESTRA && ultimo.isEmpty())) {
            val porque = if (cortes.size >= 5) "corta muy seguido" else "apenas empezaba"
            log("corte: $motivo; se vuelve a abrir como antes ($porque)")
            anotar(t0, 0, false, "volvió a abrir el canal ($porque)")
            return false
        }
        cortes.addLast(t0)
        // Si estaba filtrando por otro corte, lo que ya se entregó manda: se empieza de nuevo desde ahí.
        filtro = null
        entrada = null
        val limite = (reserva() - 2_000L).coerceIn(8_000L, 45_000L)
        runCatching { con.cerrar() }
        var intentos = 0
        var pausa = 400L
        while (true) {
            esperar(pausa)
            intentos++
            try {
                con.abrir()
                break
            } catch (e: IOException) {
                if (cancelado(e)) throw e
                ultimoError = e
                runCatching { con.cerrar() }
                val codigo = codigoHttp(e)
                if (codigo == 404 || codigo == 410) {
                    log("corte: $motivo; el canal ya no está ($codigo)")
                    anotar(t0, intentos, false, "volvió a abrir el canal (el proveedor dice que ya no está)")
                    return false
                }
                val sig = pideEsperar(e) ?: PAUSAS[minOf(intentos - 1, PAUSAS.size - 1)]
                if (reloj() - t0 + sig > limite) {
                    log("corte: $motivo; el proveedor no dejó volver a entrar en ${(reloj() - t0) / 1000} s ($intentos intentos)")
                    anotar(t0, intentos, false, "el proveedor no dejó volver a entrar; volvió a abrir el canal")
                    return false
                }
                log("corte: $motivo; el proveedor no dejó entrar (${codigo ?: e.javaClass.simpleName}); otra vez en ${sig / 1000} s")
                pausa = sig
            }
        }
        ultimoError = null
        val (listo, como) = try {
            buscar()
        } catch (e: IOException) {
            if (cancelado(e)) throw e
            false to "se volvió a cortar al empezar"
        }
        if (listo) {
            log("corte: $motivo; $como (${reloj() - t0} ms sin datos, $intentos intentos)")
            anotar(t0, intentos, true, como)
            return true
        }
        runCatching { con.cerrar() }
        log("corte: $motivo; $como; se vuelve a abrir como antes")
        anotar(t0, intentos, false, "volvió a abrir el canal ($como)")
        return false
    }

    /**
     * Ya conectado otra vez: busca dónde seguir. (true, cómo) si ya quedó (lo que sigue está en [sal] o se
     * lee directo); (false, por qué) si no se pudo.
     */
    private fun buscar(): Pair<Boolean, String> {
        val porBytes = colaLlena >= MUESTRA
        val busco = if (porBytes) ByteArray(MUESTRA) { cola[(colaPos + it) % MUESTRA] } else null
        val falla = busco?.let { kmpFalla(it) }
        val foto = HashMap(ultimo)
        val fotoDur = HashMap(dur)
        val fotoPaq = HashMap(paqPes)
        // Si lo último que llegó a medias es el principio de un cuadro de video y alcanzó a traer su cabecera, el
        // reproductor ya dio por bueno el cuadro anterior: se repite desde este.
        val medio = rastro.verMedio()
        if (medio.size >= 4 && Ts.pid(medio, 0) == video && Ts.trajoInicioDeCuadro(medio, 0, medio.size)) {
            val h = Ts.hora(medio, 0, medio.size)
            if (h >= 0) foto[video] = h
        }
        val sonda = if (foto.isEmpty()) null else Compuertas(foto, video, fotoDur)
        val sondaPaquetes = sonda?.let { s -> Paquetes { p, o -> s.paquete(p, o) } }
        val llegado = Cola(1024 * 1024)
        val buf = ByteArray(64 * 1024)
        var estado = 0
        val t0 = reloj()
        while (true) {
            if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
            val r = con.leer(buf, 0, buf.size)
            if (r < 0) return false to "el proveedor volvió a cortar"
            val base = llegado.tam
            llegado.poner(buf, 0, r)
            if (busco != null && falla != null) {
                for (i in 0 until r) {
                    val x = buf[i]
                    while (estado > 0 && busco[estado] != x) estado = falla[estado - 1]
                    if (busco[estado] == x) estado++
                    if (estado == busco.size) {
                        // Los mismos bytes: se sigue justo después.
                        val desde = llegado.ini + base + i + 1
                        aSal(llegado.datos, desde, llegado.fin - desde)
                        return true to "siguió justo donde iba"
                    }
                }
            }
            if (sonda != null && sondaPaquetes != null) {
                sondaPaquetes.meter(buf, 0, r)
                sonda.error?.let { return false to it }
                if (sonda.abiertaPrincipal) {
                    // Por la hora: lo que llegó pasa por las compuertas (y las que falten siguen un rato).
                    // (si el último paquete que se entregó quedó a medias, se completa con relleno para que lo
                    // nuevo empiece en su lugar; ese pedazo es del cuadro que se cortó, que de todos modos se tira)
                    val falta = if (medio.isNotEmpty()) Ts.PAQUETE - medio.size else 0
                    if (falta > 0) aSal(ByteArray(falta), 0, falta)
                    // Y en cada pista un paquete de relleno con el contador brincado: así el reproductor tira
                    // seguro el pedazo que iba a medias (si el contador nuevo de casualidad seguía, lo tomaba
                    // como completo y se veía mal un cuadro) y arranca limpio con lo nuevo.
                    for (pid in foto.keys) {
                        val r = brinco(pid, ((ccUlt[pid] ?: 0) + 8) and 0xF)
                        aSal(r, 0, r.size)
                    }
                    val f = Compuertas(foto, video, fotoDur, aMedias(llegado, foto, fotoDur, fotoPaq))
                    filtro = f
                    entrada = Paquetes { p, o -> if (f.paquete(p, o)) aSal(p, o, Ts.PAQUETE) }
                    filtrados = 0
                    filtrar(llegado.datos, llegado.ini, llegado.tam)
                    val brinco = if (sonda.saltoMs >= 1_500) " (se brincó ${(sonda.saltoMs + 500) / 1000} s)" else ""
                    return true to "siguió por la hora del video$brinco"
                }
            }
            if (llegado.tam > 16 * 1024 * 1024 || reloj() - t0 > 4_000L) return false to "no se encontró dónde seguir"
        }
    }

    /**
     * Las pistas cuyo último pedazo se vuelve a mandar completo: el video siempre que lo nuevo lo traiga entero, y
     * el sonido si quedó a medias y sus pedazos son cortos (de hasta 50 ms; si son largos, se repetiría sonido).
     */
    private fun aMedias(llegado: Cola, foto: Map<Int, Long>, fotoDur: Map<Int, Long>, fotoPaq: Map<Int, Int>): Set<Int> {
        val cuenta = HashMap<Int, Int>()
        val contando = HashSet<Int>()
        val listos = HashSet<Int>()
        val cuenta0 = Paquetes { p, o ->
            val pid = Ts.pid(p, o)
            val ult = foto[pid] ?: return@Paquetes
            if (pid in listos) return@Paquetes
            val inicia = p[o + 1].toInt() and 0x40 != 0
            if (inicia) {
                if (pid in contando) {
                    contando.remove(pid)
                    listos.add(pid)
                } else if (Ts.hora(p, o) == ult) {
                    contando.add(pid)
                    cuenta[pid] = 1
                }
            } else if (pid in contando) {
                cuenta[pid] = (cuenta[pid] ?: 0) + 1
            }
        }
        cuenta0.meter(llegado.datos, llegado.ini, llegado.tam)
        val r = HashSet<Int>()
        for ((pid, n) in cuenta) {
            if (pid !in listos) continue
            // (el video siempre: el reproductor lo tira al brincar el contador, aunque hubiera llegado entero)
            if (pid == video) r.add(pid)
            else if ((fotoDur[pid] ?: Long.MAX_VALUE) <= 4_500L && n > (fotoPaq[pid] ?: 0)) r.add(pid)
        }
        return r
    }

    companion object {
        /** Un paquete de relleno de esa pista con ese contador (sin inicio de pedazo: el reproductor lo ignora). */
        private fun brinco(pid: Int, cc: Int): ByteArray {
            val p = ByteArray(Ts.PAQUETE) { 0xFF.toByte() }
            p[0] = Ts.SINC.toByte()
            p[1] = ((pid shr 8) and 0x1F).toByte()
            p[2] = (pid and 0xFF).toByte()
            p[3] = (0x10 or cc).toByte()
            return p
        }

        /** Cuánto de lo último que llegó se busca igualito al reconectar: 64 paquetes de TS. */
        const val MUESTRA = Ts.PAQUETE * 64
        private val PAUSAS = longArrayOf(1_000, 2_000, 3_000, 4_000, 5_000)

        /** Después de empatar por la hora, se filtra hasta que abren todas las pistas o hasta 8 MB. */
        private const val FILTRO_MAX = 8L * 1024 * 1024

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

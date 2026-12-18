package com.fitotv.player

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.random.Random

/**
 * El canal en vivo cuando el proveedor corta (LectorVivo): con una señal de mentiras (25 cuadros por segundo,
 * cuadro clave cada 2 s, sonido aparte) que el «proveedor» corta y vuelve a mandar.
 */
class LectorVivoTest {

    private val cuadro = 3_600L // 25 por segundo, en el reloj de 90 kHz
    private val base = 900_000L

    /** La señal: [cuadros] cuadros de video (PID 0x100) y un pedazo de sonido cada 2 cuadros (PID 0x101). */
    private fun senal(cuadros: Int, distinta: Boolean): Pair<ByteArray, IntArray> {
        val out = ByteArrayOutputStream()
        val cc = IntArray(0x2000) { if (distinta) 5 else 0 }
        val inicioDe = IntArray(cuadros)
        var paquetes = 0
        fun paquete(p: ByteArray) {
            out.write(p)
            paquetes++
            // (la «distinta» trae paquetes de relleno entre medio: mismas horas, otros bytes)
            if (distinta && paquetes % 3 == 0) {
                val nulo = ByteArray(188) { 0xFF.toByte() }
                nulo[0] = 0x47
                nulo[1] = 0x1F
                nulo[2] = 0xFF.toByte()
                nulo[3] = 0x10
                out.write(nulo)
            }
        }
        for (i in 0 until cuadros) {
            inicioDe[i] = out.size()
            val dts = base + i * cuadro
            val clave = i % 50 == 0
            val carga = ByteArray(700) { (i and 0xFF).toByte() }
            val nal = if (clave) byteArrayOf(0, 0, 0, 1, 9, 0x10, 0, 0, 0, 1, 0x67) else byteArrayOf(0, 0, 0, 1, 9, 0x30, 0, 0, 0, 1, 0x41)
            System.arraycopy(nal, 0, carga, 0, nal.size)
            pes(0x100, 0xE0, dts + 2 * cuadro, dts, carga, cc, ::paquete)
            if (i % 2 == 0) pes(0x101, 0xC0, dts, null, ByteArray(300) { 7 }, cc, ::paquete)
        }
        return out.toByteArray() to inicioDe
    }

    private fun pes(pid: Int, sid: Int, pts: Long, dts: Long?, carga: ByteArray, cc: IntArray, poner: (ByteArray) -> Unit) {
        val h = ByteArrayOutputStream()
        // (el sonido dice cuánto mide su pedazo; el video no, como en la tele de verdad)
        val largo = if (Ts.esVideo(sid)) 0 else 3 + (if (dts != null) 10 else 5) + carga.size
        h.write(byteArrayOf(0, 0, 1, sid.toByte(), (largo shr 8).toByte(), largo.toByte(), 0x80.toByte()))
        h.write(if (dts != null) 0xC0 else 0x80)
        h.write(if (dts != null) 10 else 5)
        h.write(hora(if (dts != null) 3 else 2, pts))
        if (dts != null) h.write(hora(1, dts))
        h.write(carga)
        val datos = h.toByteArray()
        var i = 0
        var primero = true
        while (i < datos.size) {
            val p = ByteArray(188) { 0xFF.toByte() }
            val queda = datos.size - i
            p[0] = 0x47
            p[1] = (((if (primero) 0x40 else 0) or (pid shr 8))).toByte()
            p[2] = (pid and 0xFF).toByte()
            val c = cc[pid]
            cc[pid] = (c + 1) and 0xF
            if (queda >= 184) {
                p[3] = (0x10 or c).toByte()
                System.arraycopy(datos, i, p, 4, 184)
                i += 184
            } else {
                // (lo que falta no llena el paquete: relleno en el campo de adaptación)
                p[3] = (0x30 or c).toByte()
                val af = 183 - queda
                p[4] = af.toByte()
                if (af > 0) p[5] = 0
                System.arraycopy(datos, i, p, 5 + af, queda)
                i += queda
            }
            primero = false
            poner(p)
        }
    }

    private fun hora(marca: Int, t: Long): ByteArray = byteArrayOf(
        ((marca shl 4) or (((t shr 30) and 7).toInt() shl 1) or 1).toByte(),
        (t shr 22).toByte(),
        ((((t shr 15) and 0x7F).toInt() shl 1) or 1).toByte(),
        (t shr 7).toByte(),
        (((t and 0x7F).toInt() shl 1) or 1).toByte(),
    )

    private class Tramo(val src: ByteArray, val desde: Int, val hasta: Int, val error: Boolean)

    private class ConMentira(val tramos: List<Tramo>, val rechazos: List<Int>) : ConexionVivo {
        var actual = 0
        var pos = tramos[0].desde
        var abierta = true
        var rechazados = 0
        val rnd = Random(7)

        override fun abrir() {
            check(!abierta) { "dos conexiones a la vez" }
            val sig = actual + 1
            if (rechazados < rechazos.getOrElse(sig - 1) { 0 }) {
                rechazados++
                throw IOException("403")
            }
            if (sig >= tramos.size) throw IOException("ya no hay")
            rechazados = 0
            actual = sig
            pos = tramos[sig].desde
            abierta = true
        }

        override fun leer(b: ByteArray, o: Int, n: Int): Int {
            check(abierta)
            val t = tramos[actual]
            if (pos >= t.hasta) {
                if (t.error) throw IOException("se cayó")
                return -1
            }
            val c = minOf(n, 1 + rnd.nextInt(20_000), t.hasta - pos)
            System.arraycopy(t.src, pos, b, o, c)
            pos += c
            return c
        }

        override fun cerrar() {
            abierta = false
        }
    }

    private class Resultado(val bytes: ByteArray, val cortes: List<CorteVivo>, val error: IOException?)

    private fun correr(tramos: List<Tramo>, rechazos: List<Int> = emptyList(), hasta: Int = Int.MAX_VALUE): Resultado {
        var ahora = 0L
        val cortes = mutableListOf<CorteVivo>()
        val lector = LectorVivo(ConMentira(tramos, rechazos), reserva = { 35_000L }, alCortar = { cortes += it }, reloj = { ahora }, dormir = { ahora += it })
        val out = ByteArrayOutputStream()
        val buf = ByteArray(9_000)
        val rnd = Random(3)
        try {
            while (out.size() < hasta) {
                val r = lector.leer(buf, 0, 1 + rnd.nextInt(buf.size - 1))
                if (r < 0) break
                out.write(buf, 0, r)
            }
        } catch (e: IOException) {
            return Resultado(out.toByteArray(), cortes, e)
        }
        return Resultado(out.toByteArray(), cortes, null)
    }

    /**
     * Las horas de cada PES de un PID, en orden, como las vería el reproductor: si el contador de paquetes brinca,
     * el pedazo que iba a medias se tira (el de video siempre está a medias hasta que empieza el siguiente).
     */
    private fun horas(b: ByteArray, pid: Int): List<Long> {
        val r = mutableListOf<Long?>()
        var cc = -1
        var pendiente = -1
        var falta = 0
        val p = Paquetes { x, o ->
            if (Ts.pid(x, o) != pid || x[o + 3].toInt() and 0x10 == 0) return@Paquetes
            val c = x[o + 3].toInt() and 0xF
            if (cc >= 0 && c != cc && c != ((cc + 1) and 0xF) && pendiente >= 0) {
                r[pendiente] = null
                pendiente = -1
            }
            cc = c
            val afc = (x[o + 3].toInt() shr 4) and 3
            val carga = 184 - (if (afc and 2 != 0) 1 + (x[o + 4].toInt() and 0xFF) else 0)
            val h = Ts.hora(x, o)
            if (h >= 0) {
                r += h
                pendiente = r.size - 1
                val ini = o + 188 - carga
                val largo = ((x[ini + 4].toInt() and 0xFF) shl 8) or (x[ini + 5].toInt() and 0xFF)
                falta = if (largo == 0) Int.MAX_VALUE else largo + 6 - carga
            } else if (pendiente >= 0 && falta != Int.MAX_VALUE) {
                falta -= carga
            }
            if (falta <= 0) pendiente = -1
        }
        p.meter(b, 0, b.size)
        return r.filterNotNull()
    }

    private fun sinRepetirNiFaltar(h: List<Long>, paso: Long, desde: Long, cuantos: Int) {
        for (i in 1 until h.size) assertTrue("hacia atrás o repetido en $i: ${h[i - 1]} → ${h[i]}", h[i] > h[i - 1])
        assertEquals("cuántos", cuantos, h.size)
        assertEquals(desde, h.first())
        for (i in 1 until h.size) assertEquals("falta algo después de ${h[i - 1]}", paso, h[i] - h[i - 1])
    }

    @Test
    fun mismosBytesSigueJustoDondeIba() {
        val (a, ini) = senal(1000, false)
        val corte = ini[400] + 1000
        val r = correr(listOf(Tramo(a, 0, corte, true), Tramo(a, ini[300], a.size, false)), hasta = a.size)
        assertArrayEquals(a, r.bytes.copyOf(a.size))
        assertTrue(r.cortes.first().empatado)
        assertEquals("siguió justo donde iba", r.cortes.first().como)
    }

    @Test
    fun empaquetadoDistintoSiguePorLaHora() {
        val (a, iniA) = senal(1000, false)
        val (b, iniB) = senal(1000, true)
        val corte = iniA[400] + 1000 // a la mitad de un paquete
        val r = correr(listOf(Tramo(a, 0, corte, true), Tramo(b, iniB[300], b.size, false)))
        sinRepetirNiFaltar(horas(r.bytes, 0x100), cuadro, base, 1000)
        sinRepetirNiFaltar(horas(r.bytes, 0x101), 2 * cuadro, base, 500)
        assertTrue(r.cortes.first().empatado)
        assertEquals("siguió por la hora del video", r.cortes.first().como)
    }

    @Test
    fun siNoDejaEntrarReintenta() {
        val (a, iniA) = senal(1000, false)
        val (b, iniB) = senal(1000, true)
        val r = correr(listOf(Tramo(a, 0, iniA[400] + 1000, true), Tramo(b, iniB[300], b.size, false)), rechazos = listOf(3))
        sinRepetirNiFaltar(horas(r.bytes, 0x100), cuadro, base, 1000)
        val c = r.cortes.first()
        assertTrue(c.empatado)
        assertEquals(4, c.intentos)
        assertEquals(6_400L, c.esperaMs) // 0.4 + 1 + 2 + 3 s
    }

    @Test
    fun conHuecoArrancaEnCuadroClave() {
        val (a, iniA) = senal(1000, false)
        val (b, iniB) = senal(1000, true)
        // se cortó a la mitad del cuadro 400 (ese se tira) y lo nuevo empieza en el 430: el siguiente cuadro
        // clave es el 450
        val r = correr(listOf(Tramo(a, 0, iniA[400] + 1000, false), Tramo(b, iniB[430], b.size, false)))
        val h = horas(r.bytes, 0x100)
        val i = h.indexOf(base + 399 * cuadro)
        assertTrue(i >= 0)
        assertEquals(base + 450 * cuadro, h[i + 1])
        for (k in 1 until h.size) assertTrue(h[k] > h[k - 1])
        assertTrue(r.cortes.first().como.startsWith("siguió por la hora del video (se brincó 2 s)"))
    }

    @Test
    fun siNuncaDejaEntrarHaceLoDeAntes() {
        val (a, iniA) = senal(1000, false)
        val r = correr(listOf(Tramo(a, 0, iniA[400], true), Tramo(a, iniA[300], a.size, false)), rechazos = listOf(1000))
        if (r.error == null) fail("debía avisar el error para que el reproductor vuelva a abrir el canal")
        assertTrue(!r.cortes.first().empatado)
        assertTrue(r.cortes.first().esperaMs <= 33_000L) // lo que alcanza la reserva (35 s − 2 s)
    }
}

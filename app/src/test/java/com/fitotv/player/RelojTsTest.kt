package com.fitotv.player

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RelojTsTest {
    private fun reloj(t: Long, prefijo: Int): ByteArray = byteArrayOf(
        ((prefijo shl 4) or (((t shr 30) and 7).toInt() shl 1) or 1).toByte(),
        ((t shr 22) and 0xFF).toByte(),
        ((((t shr 15) and 0x7F).toInt() shl 1) or 1).toByte(),
        ((t shr 7) and 0xFF).toByte(),
        (((t and 0x7F).toInt() shl 1) or 1).toByte(),
    )

    /** Un paquete de 188 bytes: si [dts] >= 0 empieza un cuadro de video con ese reloj. */
    private fun paquete(pid: Int, cc: Int, dts: Long = -1, marca: Boolean = false, nal: Int = -1, soloPts: Boolean = false): ByteArray {
        val p = ByteArray(188) { 0xFF.toByte() }
        p[0] = 0x47
        p[1] = (((if (dts >= 0) 0x40 else 0)) or ((pid shr 8) and 0x1F)).toByte()
        p[2] = (pid and 0xFF).toByte()
        var i = 4
        if (marca) {
            p[3] = (0x30 or (cc and 0xF)).toByte()
            p[4] = 1
            p[5] = 0x40
            i = 6
        } else p[3] = (0x10 or (cc and 0xF)).toByte()
        if (dts >= 0) {
            val enc = byteArrayOf(0, 0, 1, 0xE0.toByte(), 0, 0, 0x80.toByte())
            System.arraycopy(enc, 0, p, i, enc.size)
            i += enc.size
            if (soloPts) {
                p[i++] = 0x80.toByte(); p[i++] = 5
                reloj(dts, 2).copyInto(p, i); i += 5
            } else {
                p[i++] = 0xC0.toByte(); p[i++] = 10
                reloj(dts + 3003, 3).copyInto(p, i); i += 5
                reloj(dts, 1).copyInto(p, i); i += 5
            }
            if (nal >= 0) {
                byteArrayOf(0, 0, 0, 1, 0x09, 0xF0.toByte(), 0, 0, 0, 1, nal.toByte(), 0x88.toByte()).copyInto(p, i)
            }
        }
        return p
    }

    @Test
    fun leeElRelojDelCuadro() {
        assertEquals(900_000L, PaquetesTs.relojDeCuadro(paquete(0x100, 0, dts = 900_000), 0))
        assertEquals(123_456L, PaquetesTs.relojDeCuadro(paquete(0x100, 0, dts = 123_456, soloPts = true), 0))
        assertEquals(-1L, PaquetesTs.relojDeCuadro(paquete(0x100, 1), 0))
        // un reloj grande (más de 2^32)
        assertEquals(0x1F0000001L, PaquetesTs.relojDeCuadro(paquete(0x100, 0, dts = 0x1F0000001L, marca = true), 0))
    }

    @Test
    fun cuadrosClave() {
        assertTrue(PaquetesTs.esClave(paquete(0x100, 0, dts = 1, marca = true), 0))
        assertFalse(PaquetesTs.esClave(paquete(0x100, 0, dts = 1), 0))
        assertTrue(PaquetesTs.traeClave(paquete(0x100, 0, dts = 1, nal = 0x67), 0)) // SPS de H.264
        assertTrue(PaquetesTs.traeClave(paquete(0x100, 0, dts = 1, nal = 0x65), 0)) // IDR de H.264
        assertFalse(PaquetesTs.traeClave(paquete(0x100, 0, dts = 1, nal = 0x41), 0)) // cuadro normal
    }

    @Test
    fun elRelojDaLaVuelta() {
        assertTrue(PaquetesTs.despues(10, 5))
        assertFalse(PaquetesTs.despues(5, 10))
        assertFalse(PaquetesTs.despues(7, 7))
        assertTrue(PaquetesTs.despues(3, 0x1FFFFFFF0L))
    }

    @Test
    fun siguePedazosDeCualquierTamano() {
        val s = java.io.ByteArrayOutputStream()
        for (k in 0 until 40) s.write(paquete(0x100, k, dts = if (k % 4 == 0) 1000L * k else -1))
        val todo = s.toByteArray()
        val r = RelojTs()
        var i = 0
        val tams = intArrayOf(1, 187, 200, 7, 1000, 376, 50)
        var t = 0
        while (i < todo.size) {
            val n = minOf(tams[t++ % tams.size], todo.size - i)
            r.ver(todo, i, n)
            i += n
        }
        assertEquals(36_000L, r.ultimo)
    }

    @Test
    fun encuentraElSiguienteCuadroClave() {
        val s = java.io.ByteArrayOutputStream()
        // cuadros cada 4 paquetes; clave en 0 y 20 (el 20 trae la marca, el 32 solo el SPS)
        for (k in 0 until 40) {
            val inicio = k % 4 == 0
            s.write(paquete(0x100, k, dts = if (inicio) 1000L * k else -1, marca = k == 0 || k == 20, nal = if (k == 32) 0x67 else -1))
        }
        val todo = s.toByteArray()
        // ya se vio hasta el cuadro 8000: el siguiente cuadro clave es el del paquete 20
        val b = BuscaClave(8_000)
        assertNull(b.ver(todo, 0, 188 * 20 + 100))
        val h = b.ver(todo, 188 * 20 + 100, todo.size - (188 * 20 + 100))
        assertNotNull(h)
        assertArrayEquals(todo.copyOfRange(188 * 20, 188 * 20 + 100), h!!.previo)
        assertEquals(188 * 20 + 100, h.desde)
        // ya se vio hasta el 20000: el siguiente es el del paquete 32 (sin marca, con SPS)
        val b2 = BuscaClave(20_000)
        val h2 = b2.ver(todo, 0, todo.size)
        assertNotNull(h2)
        assertNull(h2!!.previo)
        assertEquals(188 * 32, h2.desde)
    }
}

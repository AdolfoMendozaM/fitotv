package com.fitotv.player

import org.junit.Assert.assertEquals
import org.junit.Test

/** Correr la hora de una señal .ts (para seguir con la señal atrasada sin que el reproductor se atore). */
class ReRelojTsTest {

    private fun hora(marca: Int, t: Long): ByteArray = byteArrayOf(
        ((marca shl 4) or (((t shr 30) and 7).toInt() shl 1) or 1).toByte(),
        (t shr 22).toByte(),
        ((((t shr 15) and 0x7F).toInt() shl 1) or 1).toByte(),
        (t shr 7).toByte(),
        (((t and 0x7F).toInt() shl 1) or 1).toByte(),
    )

    /** Un paquete de video con PCR, PTS y DTS. */
    private fun paquete(pcr: Long, pts: Long, dts: Long): ByteArray {
        val p = ByteArray(188) { 0xFF.toByte() }
        p[0] = 0x47
        p[1] = 0x41 // inicio de pedazo, PID 0x100
        p[2] = 0x00
        p[3] = 0x30 // campo de adaptación y carga
        p[4] = 7 // largo del campo de adaptación
        p[5] = 0x10 // trae PCR
        p[6] = (pcr shr 25).toByte()
        p[7] = (pcr shr 17).toByte()
        p[8] = (pcr shr 9).toByte()
        p[9] = (pcr shr 1).toByte()
        p[10] = (((pcr and 1).toInt() shl 7) or 0x7E).toByte()
        p[11] = 0
        val pes = byteArrayOf(0, 0, 1, 0xE0.toByte(), 0, 0, 0x80.toByte(), 0xC0.toByte(), 10) + hora(3, pts) + hora(1, dts)
        System.arraycopy(pes, 0, p, 12, pes.size)
        return p
    }

    @Test
    fun correLaHoraDeTodo() {
        val p = paquete(1_000_000, 1_003_003, 1_000_000)
        ReRelojTs.correr(p, 0, 242L * 90_000)
        assertEquals(1_000_000 + 242L * 90_000, ReRelojTs.leerPcr(p, 6))
        assertEquals(1_003_003 + 242L * 90_000, ReRelojTs.leerHora(p, 12 + 9))
        assertEquals(1_000_000 + 242L * 90_000, ReRelojTs.leerHora(p, 12 + 14))
        // (la extensión del PCR y las marcas no se tocan)
        assertEquals(0x7E, p[10].toInt() and 0x7F)
    }

    @Test
    fun daLaVueltaAlReloj() {
        val casiFin = 0x1FFFFFFFFL - 100
        val p = paquete(casiFin, casiFin, casiFin)
        ReRelojTs.correr(p, 0, 1_000)
        assertEquals(899L, ReRelojTs.leerHora(p, 12 + 14))
        assertEquals(899L, ReRelojTs.leerPcr(p, 6))
    }

    @Test
    fun entregaSoloPaquetesCompletos() {
        val dos = paquete(10, 20, 30) + paquete(40, 50, 60)
        val r = Reescritor()
        r.desfase = 90_000
        val sal = ByteArray(1_000)
        assertEquals(0, r.pasar(dos, 0, 100, sal)) // (a medias: se guarda)
        assertEquals(188, r.pasar(dos, 100, 200, sal)) // completa el primero
        assertEquals(30 + 90_000L, ReRelojTs.leerHora(sal, 12 + 14))
        assertEquals(188, r.pasar(dos, 300, 76, sal))
        assertEquals(60 + 90_000L, ReRelojTs.leerHora(sal, 12 + 14))
    }
}

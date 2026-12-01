package com.fitotv.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** Guías con dos horarios revueltos del mismo canal (pasaba con TNT, Discovery y TLNovelas). */
class UntangleTest {
    private val m = 60_000L
    private fun p(a: Int, b: Int, t: String) = Programme(a * m, b * m, t, "")

    @Test
    fun sinEncimadosQuedaIgual() {
        val l = listOf(p(0, 30, "A"), p(30, 60, "B"), p(60, 90, "C"))
        assertEquals(l, EpgRepository.untangle(l, now = 40 * m))
    }

    @Test
    fun dosHorariosRevueltosSeQuedaElQueTraeLoDeAhoraYCubreMas() {
        // Tira 1: Mad Max 0–110, 2012 110–275, Batman 275–400. Tira 2 (otra señal, corrida 12 min): 2012 -12–150, Madagascar 150–240.
        val l = listOf(
            p(0, 110, "Mad Max"), p(-12, 150, "2012"), p(110, 275, "2012"),
            p(150, 240, "Madagascar 2"), p(275, 400, "Batman"),
        )
        val r = EpgRepository.untangle(l, now = 120 * m)
        assertEquals(listOf("Mad Max", "2012", "Batman"), r.map { it.title })
    }

    @Test
    fun unRenglonRepetidoPartidoEnPedazosNoCuentaComoEncimado() {
        val l = listOf(p(0, 38, "Hollywood"), p(38, 52, "Hollywood"), p(52, 68, "Hollywood"), p(68, 111, "Hollywood"))
        assertEquals(4, EpgRepository.untangle(l, now = 10 * m).size)
    }
}

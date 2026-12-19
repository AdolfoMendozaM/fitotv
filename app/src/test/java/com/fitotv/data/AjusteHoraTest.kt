package com.fitotv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AjusteHoraTest {
    private val a = 1_797_724_800_000L
    private val min = 60_000L
    private fun p(ini: Long, fin: Long, t: String) = Programme(ini, fin, t, "")

    // Warner, 19 dic: la guía elegida decía 15:11 y 18:37; el proveedor 13:21 y 16:47 → −1 h 50
    @Test
    fun warnerSeMueveSola() {
        val guia = listOf(
            p(a - 60 * min, a + 30 * min, "Dune: Part Two"),
            p(a + 30 * min, a + 236 * min, "El señor de los anillos: La comunidad del anillo"),
            p(a + 236 * min, a + 440 * min, "El Señor de los Anillos: Las dos Torres"),
        )
        val prov = listOf(
            p(a - 80 * min, a + 126 * min, "El señor de los anillos la comunidad del anillo"),
            p(a + 126 * min, a + 330 * min, "El señor de los anillos: Las dos torres"),
        )
        assertEquals(110 * min, -AjusteHora.alinear(guia, prov, a)!!)
    }

    @Test
    fun seriesRepetidasNoAdivina() {
        val guia = listOf(p(a, a + 20 * min, "The Big Bang Theory"), p(a + 20 * min, a + 40 * min, "The Big Bang Theory"), p(a + 40 * min, a + 60 * min, "Friends"))
        val prov = listOf(p(a + 10 * min, a + 30 * min, "The Big Bang Theory"), p(a + 30 * min, a + 50 * min, "The Big Bang Theory"), p(a + 50 * min, a + 70 * min, "Friends"))
        assertNull(AjusteHora.alinear(guia, prov, a))
    }

    @Test
    fun conUnSoloProgramaNoAdivina() {
        val guia = listOf(p(a, a + 90 * min, "Duna"), p(a + 90 * min, a + 200 * min, "Otra"))
        assertNull(AjusteHora.alinear(guia, listOf(p(a + 30 * min, a + 120 * min, "Duna")), a))
    }

    @Test
    fun yaCoincide() {
        val guia = listOf(p(a, a + 90 * min, "Duna"), p(a + 90 * min, a + 200 * min, "Otra película"))
        val prov = listOf(p(a + 20_000, a + 90 * min, "duna"), p(a + 90 * min + 20_000, a + 200 * min, "OTRA PELICULA"))
        assertEquals(0L, AjusteHora.alinear(guia, prov, a))
    }

    @Test
    fun aManoDespuesManda() {
        assertTrue(AjusteHora.seAcomodaSola(GuideFix("x", -110, AjusteHora.INICIO - 1000)))
        assertFalse(AjusteHora.seAcomodaSola(GuideFix("x", -60, AjusteHora.INICIO + 1000)))
        assertTrue(AjusteHora.seAcomodaSola(GuideFix("x", 0, AjusteHora.INICIO + 1000)))
    }
}

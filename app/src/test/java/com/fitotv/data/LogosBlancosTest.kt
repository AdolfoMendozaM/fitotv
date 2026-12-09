package com.fitotv.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** La clave y el código del nombre deben salir igual que en GitHub (logos_blancos.py) y en el Roku. */
class LogosBlancosTest {

    @Test
    fun claveComoEnGitHub() {
        assertEquals("sony", LogosBlancos.clave("MX | Sony HD"))
        assertEquals("wb", LogosBlancos.clave("WB HD"))
        assertEquals("cinecanal", LogosBlancos.clave("Cinecanal FHD"))
        assertEquals("canal 5", LogosBlancos.clave("Canal 5"))
        assertEquals("telemundo enfasis", LogosBlancos.clave("Telemundo Énfasis"))
        assertEquals("ae", LogosBlancos.clave("A&E"))
        assertEquals("discovery hh", LogosBlancos.clave("Discovery H&H"))
        assertEquals("", LogosBlancos.clave("4K"))
    }

    @Test
    fun codigoComoEnGitHub() {
        assertEquals("587d392b6c7680ec", LogosBlancos.codigo("MX | Sony HD"))
        assertEquals("3b45022ab36728cd", LogosBlancos.codigo("WB HD"))
        assertEquals("60aa94e158d9c846", LogosBlancos.codigo("Canal 5"))
        assertEquals("99f51c792ab52b8a", LogosBlancos.codigo("Telemundo Énfasis"))
        assertEquals("", LogosBlancos.codigo("4K"))
    }
}

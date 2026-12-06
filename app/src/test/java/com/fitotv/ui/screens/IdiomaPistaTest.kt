package com.fitotv.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IdiomaPistaTest {
    @Test
    fun idiomaDeLaPista() {
        assertEquals("Español latino", idiomaCorto("es-419", null))
        assertEquals("Español latino", idiomaCorto("spa", "Latino"))
        assertEquals("Español latino", idiomaCorto("es", "Español (LAT)"))
        assertEquals("Español de España", idiomaCorto("spa", "Castellano"))
        assertEquals("Español de España", idiomaCorto("es-ES", null))
        assertEquals("Español", idiomaCorto("spa", null))
        assertEquals("Inglés", idiomaCorto("eng", null))
        assertEquals("Inglés", idiomaCorto("en-US", "English 5.1"))
        assertNull(idiomaCorto("und", null))
        assertNull(idiomaCorto(null, null))
    }

    @Test
    fun idiomaPorElNombre() {
        assertEquals("Español latino", idiomaPorNombre("Clayface (2026) LAT"))
        assertEquals("Español latino", idiomaPorNombre("Películas Audio Latino"))
        assertEquals("Español de España", idiomaPorNombre("Hechizo [Castellano]"))
        assertNull(idiomaPorNombre("Latitud cero"))
        assertNull(idiomaPorNombre("Película número 200"))
    }
}

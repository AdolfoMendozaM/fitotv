package com.fitotv.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AjusteCuadrosTest {
    @Test
    fun velocidadEstandar() {
        assertEquals(50f, AjusteCuadros.estandar(49.6f))
        assertEquals(25f, AjusteCuadros.estandar(25.3f))
        assertEquals(59.94f, AjusteCuadros.estandar(59.9f))
        assertEquals(23.976f, AjusteCuadros.estandar(23.9f))
        assertNull(AjusteCuadros.estandar(40f))
    }

    @Test
    fun cuandoHaceFalta() {
        assertTrue(AjusteCuadros.compatible(60f, 59.94f))
        assertTrue(AjusteCuadros.compatible(60f, 30f))
        assertTrue(AjusteCuadros.compatible(50f, 25f))
        assertFalse(AjusteCuadros.compatible(60f, 50f))
        assertFalse(AjusteCuadros.compatible(60f, 25f))
        assertFalse(AjusteCuadros.compatible(60f, 23.976f))
    }
}

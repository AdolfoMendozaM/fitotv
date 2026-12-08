package com.fitotv.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NovedadesImagenTest {
    private fun color(r: Int, g: Int, b: Int, a: Int = 255) = (a shl 24) or (r shl 16) or (g shl 8) or b

    @Test
    fun logoOscuroSeNota() {
        // Negros y grises oscuros: sí (se ponen blancos)
        assertTrue(esOscuro(IntArray(50) { color(20, 18, 40) }))
        assertTrue(esOscuro(IntArray(50) { color(60, 60, 60) }))
        assertTrue(esOscuro(IntArray(50) { color(0, 0, 0) }))
        // Los de color se quedan como son, aunque sean oscuros (un rojo oscuro, un rojo, un azul marino)
        assertFalse(esOscuro(IntArray(50) { color(110, 20, 20) }))
        assertFalse(esOscuro(IntArray(50) { color(200, 30, 30) }))
        assertFalse(esOscuro(IntArray(50) { color(20, 30, 100) }))
        assertFalse(esOscuro(IntArray(50) { color(243, 217, 166) }))
        assertFalse(esOscuro(IntArray(50) { color(200, 60, 50) }))
        // Lo transparente no cuenta: un logo claro con mucho fondo transparente negro sigue siendo claro.
        assertFalse(esOscuro(IntArray(50) { if (it < 40) color(0, 0, 0, 0) else color(240, 240, 240) }))
        assertFalse(esOscuro(IntArray(50) { color(0, 0, 0, 0) }))
    }

    @Test
    fun promediarSuavizaSinCambiarLoParejo() {
        val w = 20
        val h = 10
        val parejo = IntArray(w * h) { color(100, 150, 200) }
        promediar(parejo, w, h, 3)
        assertTrue(parejo.all { it == color(100, 150, 200) })
        // Una orilla dura (negro | blanco) queda en degradado: al centro, valores intermedios.
        val orilla = IntArray(w * h) { if (it % w < w / 2) color(0, 0, 0) else color(255, 255, 255) }
        promediar(orilla, w, h, 3)
        val medio = (orilla[5 * w + w / 2] shr 16) and 255
        assertTrue(medio in 100..200)
        assertEquals(0, (orilla[5 * w] shr 16) and 255)
        assertEquals(255, (orilla[5 * w + w - 1] shr 16) and 255)
    }
}

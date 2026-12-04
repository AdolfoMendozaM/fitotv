package com.fitotv.ui

import com.fitotv.ui.components.LogoEnBlanco
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Los logos salen siempre en blanco y bien: sin bloques blancos lisos ni colores. */
class LogoEnBlancoTest {
    private val W = 120
    private val H = 60
    private fun argb(a: Int, r: Int, g: Int, b: Int) = (a shl 24) or (r shl 16) or (g shl 8) or b
    private fun alfa(out: IntArray, x: Int, y: Int) = (out[y * W + x] ushr 24)
    private fun todoBlanco(out: IntArray) = out.all { (it and 0xFFFFFF) == 0xFFFFFF }
    private fun dibuja(f: (Int, Int) -> Int) = IntArray(W * H) { f(it % W, it / W) }
    private fun enCirculo(x: Int, y: Int, cx: Int, cy: Int, r: Int) = (x - cx) * (x - cx) + (y - cy) * (y - cy) <= r * r
    /** Un «9» de juguete: una barra vertical gruesa. */
    private fun enMarca(x: Int, y: Int) = x in 56..63 && y in 18..41

    @Test fun insigniaRedondaQuedaOrillaYNumero() {
        val px = dibuja { x, y -> when { enMarca(x, y) -> argb(255, 255, 255, 255); enCirculo(x, y, 60, 30, 26) -> argb(255, 255, 138, 31); else -> 0 } }
        val out = LogoEnBlanco.convertir(px, W, H)
        assertTrue(todoBlanco(out))
        assertTrue("el número queda", alfa(out, 60, 30) > 200)
        assertTrue("el relleno naranja se quita", alfa(out, 45, 30) < 40)
        assertTrue("la orilla queda", alfa(out, 35, 30) > 200)
    }

    @Test fun cuadroConLetrasQuedaSoloLasLetras() {
        val px = dibuja { x, y -> when { enMarca(x, y) -> argb(255, 255, 255, 255); x in 10..109 && y in 6..53 -> argb(255, 215, 38, 61); else -> 0 } }
        val out = LogoEnBlanco.convertir(px, W, H)
        assertTrue(alfa(out, 60, 30) > 200)
        assertTrue("sin el cuadro", alfa(out, 20, 30) < 40)
        assertTrue("sin su orilla", alfa(out, 11, 30) < 40)
    }

    @Test fun fondoDegradadoQuedaLoQueResalta() {
        val px = dibuja { x, y -> if (enMarca(x, y)) argb(255, 255, 255, 255) else argb(255, 120 + x / 2, 20, 90 + y) }
        val out = LogoEnBlanco.convertir(px, W, H)
        assertTrue(todoBlanco(out))
        assertTrue(alfa(out, 60, 30) > 200)
        assertTrue("el degradado se quita", alfa(out, 10, 10) < 40)
    }

    @Test fun letrasDeColoresSalenBlancas() {
        val px = dibuja { x, y -> if (y in 20..40 && x % 12 in 0..5) argb(255, if (x < 60) 46 else 255, 184, 79) else 0 }
        val out = LogoEnBlanco.convertir(px, W, H)
        assertTrue(todoBlanco(out))
        assertEquals(255, alfa(out, 12, 30))
        assertEquals(0, alfa(out, 8, 30))
    }

    @Test fun letrasDelgadasNoSeQuedanDeColor() {
        // Muy poquito visible (antes se dejaba como venía, a color).
        val px = dibuja { x, y -> if (y == 30 && x in 40..60) argb(255, 200, 30, 30) else 0 }
        val out = LogoEnBlanco.convertir(px, W, H)
        assertTrue(todoBlanco(out))
        assertEquals(255, alfa(out, 50, 30))
    }

    @Test fun insigniaLisaQuedaSuSilueta() {
        val px = dibuja { x, y -> if (enCirculo(x, y, 60, 30, 26)) argb(255, 30, 120, 220) else 0 }
        val out = LogoEnBlanco.convertir(px, W, H)
        assertTrue(todoBlanco(out))
        assertEquals(255, alfa(out, 60, 30))
        assertEquals(0, alfa(out, 2, 2))
    }

    @Test fun fondoParejoSeQuita() {
        val px = dibuja { x, y -> if (enMarca(x, y)) argb(255, 20, 20, 30) else argb(255, 255, 255, 255) }
        val out = LogoEnBlanco.convertir(px, W, H)
        assertTrue(alfa(out, 60, 30) > 200)
        assertTrue(alfa(out, 5, 5) < 40)
    }
}

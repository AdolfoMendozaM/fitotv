package com.fitotv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Las direcciones de la fuente de la cuenta se guardan sin la contraseña y se arman al abrir. */
class FuenteUrlsTest {
    private val vivo = "http://srv.test:8080/live/ana.prueba/clave-7Q/123.ts"

    @Test
    fun seGuardaSinContrasena() {
        val g = FuenteUrls.ocultar(vivo, "ana.prueba", "clave-7Q")
        assertEquals("http://srv.test:8080/live/~fitou~/~fitop~/123.ts", g)
        assertFalse(g.contains("clave-7Q"))
        assertTrue(FuenteUrls.oculta(g))
    }

    @Test
    fun seArmaConLosDatosVigentes() {
        val g = FuenteUrls.ocultar(vivo, "ana.prueba", "clave-7Q")
        // Fito renovó la contraseña: lo guardado sigue sirviendo con la nueva.
        assertEquals("http://srv.test:8080/live/ana.prueba/otra-9Z/123.ts", FuenteUrls.mostrar(g, "ana.prueba", "otra-9Z"))
    }

    @Test
    fun peliculasEpisodiosYM3u() {
        for (u in listOf(
            "http://srv.test:8080/movie/ana.prueba/clave-7Q/55.mp4",
            "http://srv.test:8080/series/ana.prueba/clave-7Q/77.mkv",
            "http://srv.test:8080/ana.prueba/clave-7Q/123",
        )) {
            val g = FuenteUrls.ocultar(u, "ana.prueba", "clave-7Q")
            assertFalse(u, g.contains("clave-7Q"))
            assertEquals(u, FuenteUrls.mostrar(g, "ana.prueba", "clave-7Q"))
        }
    }

    @Test
    fun loDemasNoSeToca() {
        val otra = "http://otro.test/live/pepe/1234/9.ts"
        assertEquals(otra, FuenteUrls.ocultar(otra, "ana.prueba", "clave-7Q"))
        assertEquals(otra, FuenteUrls.mostrar(otra, "ana.prueba", "clave-7Q"))
        // Solo el tramo exacto «/usuario/contraseña/»: un nombre parecido en otra parte no cambia.
        val parecida = "http://srv.test:8080/live/ana.prueba2/clave-7Q/1.ts"
        assertEquals(parecida, FuenteUrls.ocultar(parecida, "ana.prueba", "clave-7Q"))
        assertEquals(vivo, FuenteUrls.ocultar(vivo, "", ""))
    }

    @Test
    fun mismoServidor() {
        assertTrue(FuenteUrls.mismoServidor(vivo, "http://srv.test:8080"))
        assertTrue(FuenteUrls.mismoServidor("http://srv.test/live/a/b/1.ts", "http://SRV.test:80/"))
        assertFalse(FuenteUrls.mismoServidor(vivo, "http://srv.test:8081"))
        assertFalse(FuenteUrls.mismoServidor("https://srv.test:8080/x", "http://srv.test:8080"))
        assertFalse(FuenteUrls.mismoServidor("no es url", "http://srv.test"))
    }
}

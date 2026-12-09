package com.fitotv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GuiaAjenaTest {
    private val t0 = System.currentTimeMillis() / 3600_000L * 3600_000L
    private fun progs(vararg t: Pair<String, String>) = t.mapIndexed { i, (a, b) -> Programme(t0 + i * 3600_000L, t0 + (i + 1) * 3600_000L, a, b) }
    private fun canal(nombre: String, grupo: String = "Deportes") = Channel("x$nombre", 1, nombre, "http://x/$nombre", group = grupo)

    @Test
    fun tudnXtraConPeliculasOConEspnEnIngles() {
        val peliculas = progs("Meet the Fockers" to "Now that Greg Focker is in with his soon-to-be in-laws", "My Favorite Murder" to "Karen and Georgia dig into the hate crime murders of a stylist",
            "Oobah: Scams for a Better Tomorrow" to "The story of a man who", "Shrek" to "An ogre and his donkey")
        val espn = progs("Pardon the Interruption" to "The debate is the story in this fast-paced, half-hour series hosted by former Washington Post sportswriters Tony Kornheiser and Michael Wilbon. The pair engage in high-energy discussions",
            "The Hoop Collective" to "Brian Windhorst and the crew talk about the latest in the NBA with their insiders", "SportsCenter" to "The latest sports news and highlights from around the world with the anchors")
        assertNull(GuiaAjena.filtrar(canal("TUDN Xtra 1"), peliculas))
        assertNull(GuiaAjena.filtrar(canal("TUDN Xtra 2"), espn))
        // ESPN en inglés en un canal de ESPN sí es suya
        assertEquals(espn, GuiaAjena.filtrar(canal("ESPN"), espn))
    }

    @Test
    fun guiasBuenas() {
        val tudn = progs("Monterrey vs. Tijuana" to "Partido de la Liga MX", "Línea de cuatro" to "Análisis del fútbol mexicano con los expertos de TUDN",
            "Fútbol Central" to "Lo mejor de la jornada", "TUDN Noticias" to "Las noticias del deporte")
        assertEquals(tudn, GuiaAjena.filtrar(canal("TUDN"), tudn))
        val novela = progs("La rosa de Guadalupe" to "Una historia de fe", "Noticiero" to "Las noticias del día", "Película" to "Una película de acción")
        assertEquals(novela, GuiaAjena.filtrar(canal("Las Estrellas", "Locales"), novela))
        assertFalse(GuiaAjena.canalDeDeportes("Canal 5", "Locales"))
        assertTrue(GuiaAjena.canalDeDeportes("Fox Sports 2", ""))
    }

    @Test
    fun claveDeNombreComoEnGitHub() {
        // guias_listas.py: clave_nombre("Liga Colombia: Llaneros vs Fortaleza CEIF") y clave_nombre("Fórmula 1: Gran Premio")
        assertEquals("n:b44736b48973110f89e1", EpgRepository.nameReadyKey(Channel("a", 1, "Liga Colombia: Llaneros vs Fortaleza CEIF", "http://x/1")))
        assertEquals("n:64fb2bdba1a8c94dc175", EpgRepository.nameReadyKey(Channel("b", 1, "Fórmula 1: Gran Premio", "http://x/2")))
    }
}

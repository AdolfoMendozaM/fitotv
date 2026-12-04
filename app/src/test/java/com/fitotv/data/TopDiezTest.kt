package com.fitotv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TopDiezTest {
    private fun peli(id: String, nombre: String, anio: String = "", tmdb: String = "") =
        Channel(id = id, num = 0, name = nombre, url = "http://x/$id.mp4", kind = ContentKind.MOVIE, anio = anio, tmdb = tmdb)

    @Test
    fun limpiaIgualQueElPortal() {
        assertEquals("marea alta" to "2026", TopDiez.limpio("ES| Marea alta (2026) 4K"))
        assertEquals("ruta al sur" to "", TopDiez.limpio("LAT: Ruta al Sur"))
        assertEquals("la ultima funcion" to "2025", TopDiez.limpio("La Última Función 2025"))
        assertEquals("rapido y furioso" to "", TopDiez.limpio("Rápido & Furioso [HD]"))
        assertEquals("csi miami" to "", TopDiez.limpio("CSI: Miami"))
        assertEquals("pinocho" to "", TopDiez.limpio("Pinocho Latino HD"))
        assertEquals("el nino" to "", TopDiez.limpio("El Niño"))
    }

    @Test
    fun encuentraLosDeLaListaEnOrden() {
        val lista = listOf(
            peli("a", "Marea Alta", "2026"),
            peli("b", "Tres veranos (2025)"),
            peli("c", "Noches de puerto", tmdb = "777"),
            peli("d", "Marea alta 4K", "2026"),
        )
        val top = listOf(
            TopDiez.Titulo(t = "no esta", anio = "2026", origen = "familia", perfiles = 5),
            TopDiez.Titulo(t = "marea alta", anio = "2026", origen = "familia", perfiles = 3),
            TopDiez.Titulo(t = "otro nombre", o = "", anio = "2024", tmdb = 777, origen = "tendencia"),
            TopDiez.Titulo(t = "tres veranos", anio = "2026", origen = "tendencia"),
            TopDiez.Titulo(t = "marea alta", anio = "2026", origen = "tendencia"),
        )
        val r = TopDiez.enLista(top, lista) { it.tmdb.toLongOrNull() ?: 0 }
        assertEquals(listOf("a", "c", "b"), r.map { it.ch.id })
        assertEquals(listOf(1, 2, 3), r.map { it.n })
        assertEquals(3, r[0].titulo.perfiles)
    }

    @Test
    fun otroAnioNoEsLaMisma() {
        val lista = listOf(peli("a", "Mujeres asesinas", "2005"))
        val top = listOf(TopDiez.Titulo(t = "mujeres asesinas", anio = "2022", origen = "tendencia"))
        assertTrue(TopDiez.enLista(top, lista) { 0 }.isEmpty())
        val cerca = listOf(TopDiez.Titulo(t = "mujeres asesinas", anio = "2006", origen = "tendencia"))
        assertEquals(1, TopDiez.enLista(cerca, lista) { 0 }.size)
    }

    @Test
    fun porNombreOriginal() {
        val lista = listOf(peli("a", "The Batman", "2022"))
        val top = listOf(TopDiez.Titulo(t = "batman", o = "the batman", anio = "2022", origen = "tendencia"))
        assertEquals("a", TopDiez.enLista(top, lista) { 0 }.single().ch.id)
    }

    @Test
    fun maximoDiez() {
        val lista = (1..15).map { peli("$it", "Pelicula numero $it") }
        val top = (1..15).map { TopDiez.Titulo(t = "pelicula numero $it", origen = "tendencia") }
        assertEquals(10, TopDiez.enLista(top, lista) { 0 }.size)
    }

    @Test
    fun loQueDiceArriba() {
        assertEquals("La vieron 4 de tu familia esta semana", TopDiez.porque(TopDiez.Titulo(origen = "familia", perfiles = 4), serie = false))
        assertEquals("La ven 2 de tu familia esta semana", TopDiez.porque(TopDiez.Titulo(origen = "familia", perfiles = 2), serie = true))
        assertEquals("Tendencia esta semana", TopDiez.porque(TopDiez.Titulo(origen = "tendencia"), serie = false))
    }
}

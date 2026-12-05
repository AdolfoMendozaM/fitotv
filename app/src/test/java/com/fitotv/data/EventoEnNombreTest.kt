package com.fitotv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class EventoEnNombreTest {

    private val mx = TimeZone.getTimeZone("America/Mexico_City")
    private fun a(h: Int, m: Int) = Calendar.getInstance(mx).apply { set(2026, Calendar.DECEMBER, 5, h, m, 0) }.timeInMillis
    private fun leer(n: String) = EventosEnNombre.leer(n, mx, a(12, 0))

    @Test
    fun agendaSportsDelProveedor() {
        assertEquals(EventoEnNombre("Chelsea vs Liverpool", 6 * 60 + 30), leer("6: 06:30 | Chelsea vs Liverpool"))
        assertEquals(EventoEnNombre("Bolton vs Blackburn", 6 * 60 + 30), leer("5: 06:30 | Bolton vs Blackburn"))
        assertEquals(EventoEnNombre("Real Madrid vs Girona", 13 * 60), leer("12: 13:00 | Real Madrid vs Girona"))
    }

    @Test
    fun otrasFormasDeEscribirlo() {
        assertEquals(EventoEnNombre("Liga MX | América vs Chivas", 19 * 60), leer("Liga MX | 19:00 | América vs Chivas"))
        assertEquals(EventoEnNombre("UFC 310", 21 * 60), leer("UFC 310 (21:00)"))
        assertEquals(EventoEnNombre("PSG vs Lyon", 20 * 60 + 30), leer("20h30 - PSG vs Lyon"))
        assertEquals(EventoEnNombre("Boca vs River", 15 * 60), leer("#3 - 15:00 - Boca vs River"))
        assertEquals(EventoEnNombre("Premier League | Chelsea vs Liverpool", 6 * 60 + 30), leer("Premier League 12/05 06:30 Chelsea vs Liverpool"))
    }

    @Test
    fun horaDeOtroLadoSeConvierte() {
        // 7:30 PM de Nueva York = 6:30 PM en México (diciembre).
        assertEquals(EventoEnNombre("NBA: Lakers vs Celtics", 18 * 60 + 30), leer("NBA: Lakers vs Celtics @ 7:30 PM ET"))
        assertEquals(EventoEnNombre("EVENTO 7 | Box: Canelo vs Crawford", 19 * 60), leer("EVENTO 7 | 8PM ET | Box: Canelo vs Crawford"))
    }

    @Test
    fun canalesNormalesNoSonEvento() {
        listOf("PPV 1 - UFC", "Canal 22", "TUDN 24/7", "ESPN 2 HD", "Azteca 7.1", "Fox Sports 2", "Disney XD 1:30", "13: 06:30 |")
            .forEach { assertNull(it, leer(it)) }
    }

    @Test
    fun cuandoEmpiezaOEmpezo() {
        val e = EventoEnNombre("Chelsea vs Liverpool", 6 * 60 + 30)
        assertEquals("Desde las 6:30", e.cuando(a(7, 9), mx))
        assertEquals("Empieza a las 6:30", e.cuando(a(6, 0), mx))
        assertEquals("A las 6:30", e.cuando(a(18, 0), mx))
        assertEquals("Empieza a la 1:00", EventoEnNombre("Monza vs Como", 60).cuando(a(0, 15), mx))
        assertEquals("Empieza a las 0:30", EventoEnNombre("Final", 30).cuando(a(23, 0), mx))
    }

    @Test
    fun soloCanalesEnVivo() {
        val peli = Channel(id = "p", num = 0, name = "6: 06:30 | Algo vs Otro", url = "http://x/p", kind = ContentKind.MOVIE)
        assertNull(EventosEnNombre.de(peli))
        assertEquals("6: 06:30 | Algo vs Otro", peli.nombreVisible)
        val vivo = peli.copy(id = "v", kind = ContentKind.LIVE)
        assertEquals("Algo vs Otro", vivo.nombreVisible)
    }

    @Test
    fun ningunaClaseEmpiezaConDosPuntos() {
        // En Android (ICU) «[:» abre «[:alpha:]» y el patrón truena al abrir la pantalla; en la compu no se nota.
        val fuente = java.io.File("src/main/java/com/fitotv/data/EventoEnNombre.kt").readText()
        val malos = Regex("""(?<!\\)\[:""").findAll(fuente).map { m -> fuente.substring(m.range.first, (m.range.first + 12).coerceAtMost(fuente.length)) }.toList()
        assertEquals(emptyList<String>(), malos)
    }
}

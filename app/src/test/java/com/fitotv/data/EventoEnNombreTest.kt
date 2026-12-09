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
    fun sinHoraElPartidoYLaLiga() {
        // «Deportes por Evento»: la lista no trae la hora; el partido y la liga sí.
        assertEquals(EventoEnNombre("Real Betis vs Como", null, "UEFA Champions League"), leer("UEFA Champions League: Real Betis vs Como"))
        assertEquals(EventoEnNombre("América vs Chivas", null, "Liga MX"), leer("6: Liga MX | América vs Chivas"))
        assertEquals(EventoEnNombre("Lakers vs. Celtics", null, null), leer("Lakers vs. Celtics"))
        assertEquals(EventoEnNombre("Lakers @ Celtics", null, "NBA"), leer("NBA: Lakers @ Celtics"))
        assertEquals(EventoEnNombre("Lakers at Celtics", null, null), leer("Lakers at Celtics"))
        assertEquals(EventoEnNombre("Gran Premio de Abu Dhabi", null, "Fórmula 1"), leer("Fórmula 1: Gran Premio de Abu Dhabi"))
        assertEquals("UEFA Champions League", leer("UEFA Champions League: Real Betis vs Como")!!.cuando(a(15, 32), mx))
        assertNull(leer("Real Betis vs Como")!!.cuando(a(15, 32), mx))
        assertNull(leer("UEFA Champions League: Real Betis vs Como")!!.fase(a(15, 32), mx))
    }

    @Test
    fun canales247() {
        fun ch(nombre: String, grupo: String) = Channel(id = nombre, num = 1, name = nombre, url = "http://x/1", group = grupo, kind = ContentKind.LIVE)
        assertEquals(EventoEnNombre("1000 MANERAS DE MORIR", null, "Todo el día · 24/7"), EventosEnNombre.de(ch("1000 MANERAS DE MORIR", "24/7")))
        assertEquals(EventoEnNombre("Avengers", null, "Todo el día · 24/7"), EventosEnNombre.de(ch("Avengers 24/7", "Cine")))
        assertNull(EventosEnNombre.de(ch("Canal 5", "Locales")))
        assertNull(EventosEnNombre.de(ch("Fox 247", "Deportes")))
    }

    @Test
    fun canalesNormalesNoSonEvento() {
        listOf("PPV 1 - UFC", "Canal 22", "TUDN 24/7", "ESPN 2 HD", "Azteca 7.1", "Fox Sports 2", "Disney XD 1:30", "13: 06:30 |", "Canal X", "Canal V", "VSN", "Contracorriente TV", "UEFA vs", "MX: Canal 5", "VIP: ESPN 2", "LATAM: Warner Channel", "Beat FM", "Batman")
            .forEach { assertNull(it, leer(it)) }
    }

    @Test
    fun cuandoEmpiezaOEmpezo() {
        val e = EventoEnNombre("Chelsea vs Liverpool", 6 * 60 + 30)
        assertEquals("Desde las 6:30", e.cuando(a(7, 9), mx))
        assertEquals("Empieza a las 6:30", e.cuando(a(6, 0), mx))
        assertEquals("Fue a las 6:30", e.cuando(a(18, 0), mx))
        // A las 18:37 el de las 6:30 ya fue (en la tele de Fito decía «Empieza a las 6:30», 5 dic).
        assertEquals("Fue a las 6:30", e.cuando(a(18, 37), mx))
        assertEquals(EventoEnNombre.Fase.DESPUES, e.fase(a(23, 50), mx))
        // A las 22:00, el de la 1:00 es de esta noche; a las 18:37 todavía no se sabe (se toma como de hoy en la madrugada).
        assertEquals("Empieza a la 1:00", EventoEnNombre("Japón vs Corea", 60).cuando(a(22, 0), mx))
        assertEquals("Fue a la 1:00", EventoEnNombre("Japón vs Corea", 60).cuando(a(18, 37), mx))
        // Pasada la medianoche, el de las 23:00 de anoche va en vivo.
        assertEquals("Desde las 23:00", EventoEnNombre("Final", 23 * 60).cuando(a(0, 30), mx))
        assertEquals("Empieza a la 1:00", EventoEnNombre("Monza vs Como", 60).cuando(a(0, 15), mx))
        assertEquals("Empieza a las 0:30", EventoEnNombre("Final", 30).cuando(a(23, 0), mx))
    }

    @Test
    fun elGrupoSeAcomodaPorLoQueVaEnVivo() {
        fun ch(n: Int, nombre: String) = Channel(id = "c$n", num = n, name = nombre, url = "http://x/$n", kind = ContentKind.LIVE)
        val grupo = listOf(
            ch(1, "5: 06:30 | Bolton vs Blackburn"),
            ch(2, "6: 06:30 | Chelsea vs Liverpool"),
            ch(3, "ESPN"),
            ch(4, "20: 18:30 | Monza vs Como"),
            ch(5, "18: 15:00 | Betis vs Sevilla"),
            ch(6, "19: 16:00 | Racing vs Deportivo"),
        )
        // A las 15:32: en vivo el de las 15:00, luego los que siguen por hora, el canal normal y al final los de la mañana.
        val ahora = a(15, 32)
        val orden = grupo.sortedWith(compareBy({ EventosEnNombre.lugar(it, ahora, mx).first }, { EventosEnNombre.lugar(it, ahora, mx).second }, { it.num }))
        assertEquals(listOf(5, 6, 4, 3, 1, 2), orden.map { it.num })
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

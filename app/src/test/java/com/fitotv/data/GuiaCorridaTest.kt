package com.fitotv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GuiaCorridaTest {
    private val min = 60_000L
    private val ahora = 1_800_000_000_000L

    // La señal sin correr: Las dos Torres 10:12–13:20 y el Retorno del Rey 13:20–16:40 (en minutos desde «ahora»).
    private fun senal(corrido: Long) = listOf(
        Programme(ahora - 160 * min + corrido, ahora - 30 * min + corrido, "El Señor de los Anillos: Las dos Torres"),
        Programme(ahora - 30 * min + corrido, ahora + 170 * min + corrido, "El Señor de los Anillos: El Retorno del Rey"),
        Programme(ahora + 170 * min + corrido, ahora + 290 * min + corrido, "Dune"),
    )

    @Test
    fun githubYaLaTraeCorrida() {
        // GitHub ya le sumó los 50 min: la tele no debe volver a sumarlos
        assertEquals(50 * min, GuiaCorrida.yaCorrido(senal(50 * min), senal(0), ahora))
    }

    @Test
    fun githubTodaviaNoSeEntera() {
        assertEquals(0L, GuiaCorrida.yaCorrido(senal(0), senal(0), ahora))
    }

    @Test
    fun conTitulosEscritosDistinto() {
        val cruda = senal(0).map { it.copy(title = "  " + it.title.uppercase() + " ") }
        assertEquals(-15 * min, GuiaCorrida.yaCorrido(senal(-15 * min), cruda, ahora))
    }

    @Test
    fun sinProgramasEnComunNoSeSabe() {
        assertNull(GuiaCorrida.yaCorrido(senal(0), listOf(Programme(ahora, ahora + 60 * min, "Otra cosa")), ahora))
        assertNull(GuiaCorrida.yaCorrido(senal(0), null, ahora))
    }
}

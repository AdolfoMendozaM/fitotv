package com.fitotv.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** Los nombres de los programas sin «[NEW]» ni etiquetas así. */
class TituloGuiaTest {
    @Test
    fun quitaLasEtiquetas() {
        assertEquals("First Take", EpgRepository.tituloLimpio("First Take [NEW]"))
        assertEquals("Noticias", EpgRepository.tituloLimpio("Noticias (EN VIVO)"))
        assertEquals("La rosa de Guadalupe", EpgRepository.tituloLimpio("La rosa de Guadalupe (R)"))
        assertEquals("SportsCenter", EpgRepository.tituloLimpio("[Nuevo] SportsCenter"))
        assertEquals("Criminal Minds", EpgRepository.tituloLimpio("Criminal Minds ᴺᵉʷ"))
    }

    @Test
    fun dejaLoQueEsDelNombre() {
        assertEquals("40 y 20", EpgRepository.tituloLimpio("40 y 20"))
        assertEquals("Madagascar 2", EpgRepository.tituloLimpio("Madagascar 2"))
        assertEquals("CSI: Miami (Temporada 3)", EpgRepository.tituloLimpio("CSI: Miami (Temporada 3)"))
        assertEquals("[NEW]", EpgRepository.tituloLimpio("[NEW]"))
    }
}

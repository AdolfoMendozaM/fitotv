package com.fitotv.data

import org.junit.Assert.assertEquals
import org.junit.Test

class IdsTest {
    private fun c(nombre: String, tvg: String) = Channel("x$nombre", 1, nombre, "http://x/$nombre", tvgId = tvg)

    @Test
    fun idDeRellenoNoValeParaNinguno() {
        val r = Ids.limpiar(listOf(c("Telemundo Las Vegas", "464745"), c("TUDN Xtra 3", "464745"), c("Univision Houston", "464745"), c("ESPN", "espn.us")))
        assertEquals(listOf("", "", "", "espn.us"), r.map { it.tvgId })
    }

    @Test
    fun enDosNombresValeParaElQueMasLoTrae() {
        val r = Ids.limpiar(listOf(c("TUDN", "tudn.mx"), c("TUDN HD", "tudn.mx"), c("Canal 5", "tudn.mx")))
        // «TUDN» y «TUDN HD» son el mismo nombre corto (2 de 3): para ellos sí; para Canal 5 no
        assertEquals(listOf("tudn.mx", "tudn.mx", ""), r.map { it.tvgId })
    }
}

package com.fitotv.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** Un id de guía que comparten canales distintos se quita; las versiones del mismo canal lo conservan. */
class IdsRepetidosTest {
    private fun vivo(id: String, nombre: String, tvg: String) = Channel(id = id, num = 0, name = nombre, url = "http://x/$id.ts", tvgId = tvg)

    @Test
    fun canalesDistintosConElMismoId() {
        val r = quitarIdsRepetidos(listOf(
            vivo("1", "ESPN 2", "ESPN2.us"),
            vivo("2", "Concert Channel", "ESPN2.us"),
            vivo("3", "Gourmet HD", "ESPN2.us"),
            vivo("4", "Warner TV", "WarnerTV.mx"),
        ))
        assertEquals(listOf("", "", "", "WarnerTV.mx"), r.map { it.tvgId })
    }

    @Test
    fun versionesDelMismoCanal() {
        val l = listOf(
            vivo("1", "ESPN 2 HD", "ESPN2.mx"),
            vivo("2", "ESPN 2 FHD", "ESPN2.mx"),
            vivo("3", "ESPN 2 Sur", "ESPN2.mx"),
            vivo("4", "Canal 5 Monterrey", "Canal5.mx"),
            vivo("5", "Canal 5", "Canal5.mx"),
        )
        assertEquals(l.map { it.tvgId }, quitarIdsRepetidos(l).map { it.tvgId })
    }

    @Test
    fun losDeFitoConFirstTake() {
        assertEquals(true, EpgNames.sinNadaEnComun(listOf("Telemundo Chicago", "Univision", "Caracol TV", "Concert Channel")))
        assertEquals(true, EpgNames.sinNadaEnComun(listOf("Telemundo Chicago", "Telemundo Miami", "Univision")))
        assertEquals(false, EpgNames.sinNadaEnComun(listOf("Telemundo Chicago", "Telemundo Miami")))
        assertEquals(false, EpgNames.sinNadaEnComun(listOf("Canal 5", "Canal 5 HD")))
    }
}

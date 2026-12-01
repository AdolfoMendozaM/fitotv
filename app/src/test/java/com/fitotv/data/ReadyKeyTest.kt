package com.fitotv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** La tele y GitHub (guias_listas.py) tienen que sacar el mismo código para cada canal. */
class ReadyKeyTest {
    private fun ch(url: String, tvg: String = "") = Channel(id = "x", num = 1, name = "Canal", url = url, tvgId = tvg)

    @Test
    fun conIdDeGuiaVaPorSuId() {
        assertEquals("i:canalonce.mx", EpgRepository.readyKey(ch("http://ejemplo.test/a.m3u8", "CanalOnce.mx")))
    }

    @Test
    fun sinIdVaPorUnCodigoDeSuDireccionNuncaLaDireccion() {
        // El mismo valor que da guias_listas.py: sha-256 de la dirección sin .ts, primeros 20.
        val k = EpgRepository.readyKey(ch("http://ejemplo.test/live/a/b/123.ts?x=1"))
        assertEquals("h:71b725c1287ae1462ddb", k)
        assertTrue(!k.contains("ejemplo.test"))
    }

    @Test
    fun conOSinTsEsElMismoCanal() {
        assertEquals(
            EpgRepository.readyKey(ch("http://ejemplo.test/live/a/b/123.ts?x=1")),
            EpgRepository.readyKey(ch("http://ejemplo.test/live/a/b/123?x=1")),
        )
    }
}

package com.fitotv.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** La otra dirección de un canal de Xtream (.m3u8 ↔ .ts), con direcciones de ejemplo. */
class OtraExtensionTest {
    @Test fun deM3u8ATs() = assertEquals("http://ejemplo.test:8080/live/u/p/123.ts", otraExtension("http://ejemplo.test:8080/live/u/p/123.m3u8"))
    @Test fun deTsAM3u8() = assertEquals("http://ejemplo.test/live/u/p/9.m3u8", otraExtension("http://ejemplo.test/live/u/p/9.ts"))
    @Test fun conDatosDespues() = assertEquals("http://e.test/live/u/p/7.ts?x=1", otraExtension("http://e.test/live/u/p/7.m3u8?x=1"))
    @Test fun mayusculas() = assertEquals("http://e.test/live/u/p/7.m3u8", otraExtension("http://e.test/live/u/p/7.TS"))
    @Test fun peliculasNo() = assertNull(otraExtension("http://e.test/movie/u/p/7.mp4"))
    @Test fun sinNumeroNo() = assertNull(otraExtension("http://e.test/hls/canal/index.m3u8"))
    @Test fun sinExtensionNo() = assertNull(otraExtension("http://e.test/u/p/7"))
}

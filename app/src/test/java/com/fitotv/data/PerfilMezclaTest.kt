package com.fitotv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Dos teles con el mismo perfil: lo que hizo cada una se conserva y gana lo más nuevo de cada cosa. */
class PerfilMezclaTest {
    private val now = 1_000_000_000L
    private fun rec(id: String, at: Long, pos: Long = 0, kind: ContentKind = ContentKind.MOVIE) =
        RecentItem(id, "l1", kind, at, pos, 100_000)

    @Test
    fun cadaTeleConservaLoSuyo() {
        val sala = ProfileData(recents = listOf(rec("a", 10)), favorites = listOf("x"), favAt = mapOf("x" to 5L), updatedAt = 10)
        val cuarto = ProfileData(recents = listOf(rec("b", 20)), favorites = listOf("y"), favAt = mapOf("y" to 6L), updatedAt = 20)
        val m = PerfilMezcla.mezclar(sala, cuarto, now)
        assertEquals(listOf("b", "a"), m.recents.map { it.channelId })
        assertEquals(listOf("y", "x"), m.favorites)
        assertEquals(20L, m.updatedAt)
    }

    @Test
    fun elProgresoMasNuevoGana() {
        val sala = ProfileData(recents = listOf(rec("a", 10, pos = 30_000)))
        val cuarto = ProfileData(recents = listOf(rec("a", 50, pos = 61_000)))
        assertEquals(61_000L, PerfilMezcla.mezclar(sala, cuarto, now).recents.single().positionMs)
        assertEquals(61_000L, PerfilMezcla.mezclar(cuarto, sala, now).recents.single().positionMs)
    }

    @Test
    fun unFavoritoQuitadoNoRegresa() {
        // La sala lo quitó a las 30; el cuarto todavía lo tiene (agregado a las 5).
        val sala = ProfileData(favorites = emptyList(), quitados = mapOf(PerfilMezcla.quitadoFavorito("x") to 30L))
        val cuarto = ProfileData(favorites = listOf("x"), favAt = mapOf("x" to 5L))
        assertTrue(PerfilMezcla.mezclar(sala, cuarto, now).favorites.isEmpty())
        // Si después se vuelve a agregar, sí queda.
        val otraVez = cuarto.copy(favAt = mapOf("x" to 40L))
        assertEquals(listOf("x"), PerfilMezcla.mezclar(sala, otraVez, now).favorites)
    }

    @Test
    fun favoritosDeVersionesAnterioresSeQuedan() {
        val vieja = ProfileData(favorites = listOf("x", "y"))
        val nueva = ProfileData(favorites = listOf("z"), favAt = mapOf("z" to 9L))
        assertEquals(listOf("z", "x", "y"), PerfilMezcla.mezclar(vieja, nueva, now).favorites)
    }

    @Test
    fun loTerminadoSaleDeSeguirViendoAunqueOtraTeleLoTengaAMedias() {
        val sala = ProfileData(vistos = mapOf(PerfilMezcla.clave("l1", "ep1") to 50L))
        val cuarto = ProfileData(recents = listOf(rec("ep1", 40, pos = 20_000, kind = ContentKind.SERIES)))
        val m = PerfilMezcla.mezclar(sala, cuarto, now)
        assertTrue(m.recents.isEmpty())
        assertEquals(50L, m.vistos[PerfilMezcla.clave("l1", "ep1")])
        // Si lo vuelve a ver después de terminarlo, regresa.
        val deNuevo = ProfileData(recents = listOf(rec("ep1", 60, pos = 5_000, kind = ContentKind.SERIES)))
        assertEquals(1, PerfilMezcla.mezclar(sala, deNuevo, now).recents.size)
    }

    @Test
    fun recientesYMiListaQuitadosNoRegresan() {
        val sala = ProfileData(
            quitados = mapOf(PerfilMezcla.quitadoReciente("l1", "a") to 30L, PerfilMezcla.quitadoMiLista("l1", "p") to 30L),
        )
        val cuarto = ProfileData(
            recents = listOf(rec("a", 10)),
            miLista = listOf(MiListaItem("p", "l1", ContentKind.MOVIE, 20)),
        )
        val m = PerfilMezcla.mezclar(sala, cuarto, now)
        assertTrue(m.recents.isEmpty())
        assertTrue(m.miLista.isEmpty())
    }

    @Test
    fun idiomaDelPerfilGanaElMasNuevo() {
        val sala = ProfileData(prefs = TrackPrefs("spa", "off", 10))
        val cuarto = ProfileData(prefs = TrackPrefs("eng", "spa", 20))
        assertEquals("eng", PerfilMezcla.mezclar(sala, cuarto, now).prefs?.audioLang)
        assertEquals("eng", PerfilMezcla.mezclar(cuarto, sala, now).prefs?.audioLang)
    }

    @Test
    fun loQuitadoHaceMuchoSeOlvida() {
        val viejo = now - PerfilMezcla.RECUERDA_QUITADOS_MS - 1
        val sala = ProfileData(quitados = mapOf(PerfilMezcla.quitadoFavorito("x") to viejo, PerfilMezcla.quitadoFavorito("y") to now - 10))
        assertEquals(setOf(PerfilMezcla.quitadoFavorito("y")), PerfilMezcla.mezclar(sala, ProfileData(), now).quitados.keys)
    }

    @Test
    fun siLaOtraTeleNoTraeNadaNuevoNoHayQueSubir() {
        val remoto = ProfileData(
            recents = listOf(rec("a", 10), rec("b", 5)),
            favorites = listOf("x", "y"),
            favAt = mapOf("x" to 3L),
            updatedAt = 10,
        )
        val local = remoto.copy(recents = listOf(rec("b", 5)), updatedAt = 4)
        val base = PerfilMezcla.mezclar(remoto, ProfileData(), now)
        assertTrue(PerfilMezcla.mismoContenido(base, PerfilMezcla.mezclar(remoto, local, now)))
        val conAlgoNuevo = local.copy(recents = listOf(rec("c", 30)))
        assertFalse(PerfilMezcla.mismoContenido(base, PerfilMezcla.mezclar(remoto, conAlgoNuevo, now)))
    }

    @Test
    fun noCreceSinLimite() {
        val muchos = ProfileData(recents = (1..90).map { rec("c$it", it.toLong()) })
        assertEquals(PerfilMezcla.MAX_RECIENTES, PerfilMezcla.mezclar(muchos, ProfileData(), now).recents.size)
        assertEquals("c90", PerfilMezcla.mezclar(muchos, ProfileData(), now).recents.first().channelId)
    }
}

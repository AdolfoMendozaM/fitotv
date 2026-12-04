package com.fitotv.data

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** «nombre» e «imagen» en Mi lista y Seguir viendo (para Mi cuenta): van en los datos y no rompen los de antes. */
class MiCuentaCamposTest {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    @Test
    fun vanEnLosDatosDelPerfil() {
        val pd = ProfileData(
            recents = listOf(RecentItem("e1", "l1", ContentKind.SERIES, 10, 5_000, 60_000, nombre = "Ruta al sur", imagen = "https://img.test/ruta.jpg")),
            miLista = listOf(MiListaItem("m1", "l1", ContentKind.MOVIE, 20, nombre = "Marea alta", imagen = "https://img.test/marea.jpg")),
        )
        val s = json.encodeToString(ProfileData.serializer(), pd)
        assertTrue(s.contains("\"nombre\":\"Ruta al sur\"") && s.contains("\"imagen\":\"https://img.test/marea.jpg\""))
        assertEquals(pd, json.decodeFromString(ProfileData.serializer(), s))
    }

    @Test
    fun sinNombreNoSeEscribe() {
        val s = json.encodeToString(ProfileData.serializer(), ProfileData(miLista = listOf(MiListaItem("m1", "fito", ContentKind.MOVIE, 20))))
        assertFalse(s.contains("nombre") || s.contains("imagen"))
    }

    @Test
    fun losDatosDeAntesSiguenAbriendo() {
        val viejo = """{"recents":[{"channelId":"a","listId":"l","kind":"MOVIE","at":1}],"miLista":[{"channelId":"b","listId":"l","kind":"SERIES","at":2}]}"""
        val pd = json.decodeFromString(ProfileData.serializer(), viejo)
        assertEquals("", pd.recents.single().nombre)
        assertEquals("", pd.miLista.single().imagen)
    }
}

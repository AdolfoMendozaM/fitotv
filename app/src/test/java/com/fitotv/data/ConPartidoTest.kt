package com.fitotv.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ConPartidoTest {
    private fun t(title: String, sub: String = "", desc: String = "") = EpgRepository.conPartido(title, sub, desc).first

    @Test
    fun elPartidoPasaATitulo() {
        assertEquals("Athletic Club vs. Real Madrid", t("LaLiga EA Sports", desc = "Jornada 15: Athletic Club - Real Madrid. Partido desde San Mamés."))
        assertEquals("Athletic Club vs. Real Madrid", t("LaLiga EA Sports", sub = "Athletic Club - Real Madrid"))
        assertEquals("Bayern de Múnich vs. Paderborn", t("Bundesliga", desc = "Bayern de Múnich vs. Paderborn"))
        assertEquals("Flamengo vs. Palmeiras", t("Copa Libertadores", sub = "Flamengo x Palmeiras"))
        // La competencia se va a la descripción.
        assertEquals("LaLiga EA Sports · Jornada 15: Athletic Club - Real Madrid", EpgRepository.conPartido("LaLiga EA Sports", "", "Jornada 15: Athletic Club - Real Madrid").second)
    }

    @Test
    fun loDemasSeQuedaIgual() {
        // No es competencia.
        assertEquals("Noticias", t("Noticias", desc = "Juan Pérez - María López conducen."))
        // Ya trae el partido.
        assertEquals("AC Milan vs. Parma", t("AC Milan vs. Parma", desc = "Serie A"))
        // La descripción no trae partido.
        assertEquals("LaLiga EA Sports", t("LaLiga EA Sports", desc = "Lo mejor del fútbol español en directo."))
        assertEquals("NFL Countdown", t("NFL Countdown", desc = "Análisis previo de la jornada."))
    }
}

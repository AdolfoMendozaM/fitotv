package com.fitotv.data

import java.text.Normalizer

/**
 * Canales conocidos (los más vistos en México y los grandes de paga). Sirven para acomodar cada
 * grupo de la Fuente Autorizada: primero los conocidos con guía, luego los demás con guía, luego
 * los conocidos sin guía y al final los demás.
 */
object Conocidos {
    private val nombres = listOf(
        // TV abierta y noticias
        "las estrellas", "canal 2", "canal 5", "azteca uno", "azteca 1", "azteca 7", "imagen tv", "imagen television",
        "adn 40", "adn40", "a+", "milenio", "foro tv", "forotv", "n+", "nmas", "canal 22", "canal 11", "once",
        "canal 14", "multimedios", "telediario", "teleformula", "excelsior", "el financiero", "heraldo",
        "tv unam", "ingenio tv", "capital 21", "canal 6", "televisa", "tv azteca", "azteca",
        // Deportes
        "tudn", "espn", "fox sports", "claro sports", "azteca deportes", "sky sports", "bein", "dazn",
        "nfl", "nba", "mlb", "f1", "gol", "afizzionados", "univision", "telemundo",
        // Cine y series
        "hbo", "max", "warner", "tnt", "space", "sony", "universal", "studio universal", "fx", "fxm", "amc",
        "cinemax", "golden", "cinecanal", "tcm", "star", "paramount", "axn", "a&e", "lifetime", "comedy central",
        "de pelicula", "cine latino", "cinema dinamita", "distrito comedia", "tlnovelas", "unicable", "bandamax",
        "telehit", "mtv", "e!", "tlc", "food network", "hgtv", "dhe", "history", "h2", "discovery", "nat geo",
        "national geographic", "animal planet", "investigation discovery", "id ", "cnn", "bbc", "dw",
        // Infantiles
        "disney", "cartoon", "nick", "nickelodeon", "discovery kids", "baby tv", "boomerang", "cartoonito",
        "tooncast", "dreamworks", "canal once ninos",
    )
    private val claves by lazy { nombres.map { limpiar(it) } }

    // Se arman una sola vez (armarlas en cada nombre hacía lenta la entrada a TV con miles de canales).
    private val marcas = Regex("\\p{M}+")
    private val otros = Regex("[^a-z0-9+&! ]")
    private val espacios = Regex("\\s+")

    fun limpiar(s: String): String =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(marcas, "").replace(otros, " ").replace(espacios, " ").trim()

    private val conEspacios by lazy { claves.map { " $it " } }

    /** ¿Es un canal conocido? Compara por palabras completas («canal 5» no confunde a «canal 51»). */
    fun es(nombre: String): Boolean = esLimpio(limpiar(nombre))

    /** Igual que [es], con el nombre ya limpio. */
    fun esLimpio(limpio: String): Boolean {
        val n = " $limpio "
        return conEspacios.any { k -> n.contains(k) }
    }
}

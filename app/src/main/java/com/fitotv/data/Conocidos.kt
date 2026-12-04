package com.fitotv.data

import java.text.Normalizer

/**
 * Canales conocidos (los más vistos en México y los grandes de paga). Sirven para acomodar cada
 * grupo de la Fuente Autorizada: primero los que traen guía (los de más demanda hasta arriba, luego
 * los conocidos y luego los demás, por nombre y número) y al final los que no traen guía.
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

    /**
     * Los de más demanda en México, del más visto al menos (TV abierta primero: Las Estrellas y Canal 5
     * son los más vistos aun entre quienes tienen TV de paga; luego deportes, infantiles y cine). Van
     * hasta arriba de cada grupo, en este orden; sus variantes («ESPN 2», «TNT Series») junto a ellos.
     */
    private val demanda = listOf(
        "las estrellas", "canal 5", "azteca uno", "azteca 1", "azteca 7", "imagen tv", "imagen television",
        "tudn", "espn", "fox sports", "disney", "discovery kids", "cartoon network", "cartoon",
        "golden", "tnt", "warner", "space", "universal", "sony", "axn", "history", "discovery",
        "nat geo", "national geographic", "distrito comedia", "unicable", "tlnovelas", "telehit", "bandamax",
        "de pelicula", "hbo", "star channel", "fx", "cinecanal", "foro tv", "forotv", "n+", "milenio", "adn 40", "adn40",
        "telemundo", "univision", "nickelodeon", "nick", "a&e", "investigation discovery", "lifetime", "paramount",
        "cinemax", "amc", "comedy central", "mtv", "claro sports", "azteca deportes", "sky sports", "canal 2",
    )
    private val demandaEsp by lazy { demanda.map { " ${limpiar(it)} " } }

    /** Qué tan arriba va por demanda en México (0 es el más visto); los demás, [Int.MAX_VALUE]. */
    fun demandaLimpio(limpio: String): Int {
        val n = " $limpio "
        val i = demandaEsp.indexOfFirst { n.contains(it) }
        return if (i < 0) Int.MAX_VALUE else i
    }

    /** Orden por nombre con los números como números («Canal 2» antes que «Canal 11»). */
    val natural: Comparator<String> = Comparator { a, b ->
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val ca = a[i]
            val cb = b[j]
            if (ca.isDigit() && cb.isDigit()) {
                var fi = i
                while (fi < a.length && a[fi].isDigit()) fi++
                var fj = j
                while (fj < b.length && b[fj].isDigit()) fj++
                val na = a.substring(i, fi).trimStart('0')
                val nb = b.substring(j, fj).trimStart('0')
                if (na.length != nb.length) return@Comparator na.length - nb.length
                val c = na.compareTo(nb)
                if (c != 0) return@Comparator c
                i = fi
                j = fj
            } else {
                if (ca != cb) return@Comparator ca - cb
                i++
                j++
            }
        }
        (a.length - i) - (b.length - j)
    }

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

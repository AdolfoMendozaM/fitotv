package com.fitotv.data

import java.util.concurrent.ConcurrentHashMap

/**
 * Para encontrar un canal en una guía por su nombre: "HBO Family SD", "HBO Family HD" y
 * "HBO FAMILY" quedan como "hbo family"; "Warner FHD" y "Warner Channel" como "warner".
 */
object EpgNames {
    /** Palabras que no ayudan a distinguir un canal: calidad, "canal", región de la señal. */
    private val noise = setOf(
        "hd", "fhd", "uhd", "sd", "4k", "8k", "hevc", "h265", "h264", "fullhd", "1080p", "720p", "1080", "720", "480p",
        "channel", "canal", "latino", "latin", "latinoamerica", "latam", "lat", "la", "mexico", "mx", "en",
        "east", "west", "este", "oeste", "feed", "central", "panregional", "tv", "network", "senal",
    )
    private val quality = setOf("hd", "fhd", "uhd", "sd", "4k", "8k", "hevc", "fullhd")
    private val split = Regex("[^a-z0-9+]+")
    private val cache = ConcurrentHashMap<String, String>()

    /** Clave para comparar nombres; vacía si el nombre no sirve para buscar (solo números, por ejemplo). */
    fun key(name: String): String = cache.getOrPut(name) { compute(name) }

    private fun compute(name: String): String {
        val words = Fold.fold(NameText.deobfuscate(name)).replace("&", "").split(split).filter { it.isNotEmpty() }
        var kept = words.filter { it !in noise }
        // "Canal 5" no debe quedar como "5": si solo quedan números, se respetan las palabras.
        if (kept.none { w -> w.any { it.isLetter() } }) kept = words.filter { it !in quality }
        if (kept.none { w -> w.any { it.isLetter() } }) return ""
        return kept.joinToString(" ")
    }

    /** Clave con la que se guarda en la guía lo que viene de una guía pública. */
    private val genericas = setOf("canal", "channel", "tv", "television", "tele", "the", "los", "las", "del", "network", "plus", "live", "vivo")

    /**
     * Si estos nombres de canal no tienen ninguna palabra en común (sin las de relleno): no son el mismo canal
     * («Telemundo Chicago», «Univision», «Concert Channel»). Si a alguno no le queda ninguna palabra («Canal 5»),
     * no se puede saber y se toma como que sí son el mismo.
     */
    fun sinNadaEnComun(nombres: List<String>): Boolean {
        val palabras = nombres.map { key(it) }.filter { it.isNotEmpty() }.distinct()
            .map { n -> n.split(' ').filter { it.length >= 3 && it !in genericas }.toSet() }
        if (palabras.size < 2 || palabras.any { it.isEmpty() }) return false
        return palabras.reduce { a, b -> a intersect b }.isEmpty()
    }

    fun mapKey(name: String): String {
        val k = key(name)
        return if (k.isEmpty()) "" else "n:$k"
    }

    // ----- Búsqueda mejorada (más formas de escribir el mismo canal) -----

    /** País por sus siglas o su nombre (sin acentos). */
    val countries: Map<String, String> = mapOf(
        "mx" to "mx", "mex" to "mx", "mexico" to "mx", "pe" to "pe", "peru" to "pe", "cl" to "cl", "chile" to "cl",
        "ar" to "ar", "arg" to "ar", "argentina" to "ar", "co" to "co", "col" to "co", "colombia" to "co",
        "ec" to "ec", "ecuador" to "ec", "ve" to "ve", "venezuela" to "ve", "us" to "us", "usa" to "us", "eeuu" to "us",
        "es" to "es", "esp" to "es", "espana" to "es", "uy" to "uy", "uruguay" to "uy", "py" to "py", "paraguay" to "py",
        "bo" to "bo", "bolivia" to "bo", "cr" to "cr", "gt" to "gt", "guatemala" to "gt", "hn" to "hn", "honduras" to "hn",
        "sv" to "sv", "pa" to "pa", "panama" to "pa", "do" to "do", "rd" to "do", "dominicana" to "do", "pr" to "pr",
        "ni" to "ni", "nicaragua" to "ni",
    )
    private val countryNames = "mexico|peru|chile|argentina|colombia|ecuador|venezuela|espana|bolivia|uruguay|paraguay|guatemala|honduras|el salvador|nicaragua|costa rica|panama|puerto rico|republica dominicana|cuba|estados unidos"
    private val phrases = listOf(
        Regex("\\b(latin america|america latina|latinoamerica|latam)( (north|south|pacific|andes|atlantic|central|mexico|panregional|norte|sur|pacifico))*\\b"),
        Regex("\\bpan ?regional\\b"),
        Regex("\\bde ($countryNames)\\b"),
        Regex("\\b($countryNames)$"),
    )
    private val brackets = Regex("[(\\[][^)\\]]*[)\\]]")
    private val symbols = Regex("[^a-z0-9+ ]+")
    private val spaces = Regex("\\s+")
    private val timeshift = Regex("\\s*\\+\\s*\\d\\b")
    private val noise2 = noise + countries.keys + setOf(
        "backup", "alt", "op", "opcion", "opc", "vip", "lq", "hq", "fhd50", "50fps", "60fps", "uhd4k", "hdr",
        "dolby", "live", "envivo", "vivo", "nacional",
    )
    private val articles = setOf("el", "la", "los", "las", "de", "del", "the")

    /** Cambios de nombre conocidos de canales de paga (la guía puede traer el nombre viejo o el nuevo). */
    private val aliases = mapOf(
        "warner" to "warner tv", "warner tv" to "warner", "warner bros" to "warner", "warnerbros" to "warner",
        "wb" to "warner", "wbtv" to "warner", "fox" to "star", "fox premium" to "star premium",
        "telemundo 51" to "telemundo miami", "wscv" to "telemundo miami", "telemundo51" to "telemundo miami",
        "telemundo 51" to "telemundo miami", "telemundo 51 miami" to "telemundo miami", "wscv" to "telemundo miami",
        "universal" to "universal tv", "universal tv" to "universal", "national geographic" to "nat geo",
        "nat geo" to "national geographic", "natgeo" to "nat geo", "history 2" to "h2", "h2" to "history 2",
        "azteca 13" to "azteca uno", "azteca uno" to "azteca 13", "forotv" to "foro", "foro" to "forotv",
        "chilevision" to "chv", "chv" to "chilevision", "discovery" to "discovery channel", "discovery channel" to "discovery",
        "cnn espanol" to "cnn en espanol", "cnn en espanol" to "cnn espanol", "investigation discovery" to "id",
        "nu9ve" to "canal 9", "e" to "e entertainment",
    )
    private val cache2 = ConcurrentHashMap<String, String>()

    /** Clave mejorada: sin región ("Latin America", "de México"), país, "+1" ni lo que va entre paréntesis. */
    fun key2(name: String): String = cache2.getOrPut(name) {
        var n = Fold.fold(NameText.deobfuscate(name)).replace("&", " ")
        n = n.replace(brackets, " ").replace(symbols, " ").replace(spaces, " ").trim()
        for (rx in phrases) n = n.replace(rx, " ").trim()
        n = n.replace(timeshift, " ").replace(spaces, " ").trim()
        val words = n.split(split).filter { it.isNotEmpty() }
        var kept = words.filter { it !in noise2 }
        if (kept.none { w -> w.any { it.isLetter() } }) kept = words.filter { it !in quality && it !in countries }
        if (kept.none { w -> w.any { it.isLetter() } }) kept = words.filter { it !in quality }
        if (kept.none { w -> w.any { it.isLetter() } }) "" else kept.joinToString(" ")
    }

    private fun noArticle(k: String): String {
        var w = k.split(' ')
        while (w.size > 1 && w[0] in articles) w = w.drop(1)
        return w.joinToString(" ")
    }

    /**
     * Todas las formas con que se puede buscar un nombre, de la más exacta a la más suelta
     * (el número es qué tan suelta: 0 igual, 1 sin espacios, 2 sin artículo, 3 por nombre conocido).
     */
    fun variants(name: String): List<Pair<String, Int>> {
        val out = ArrayList<Pair<String, Int>>(5)
        val k1 = key(name)
        if (k1.isNotEmpty()) out.add(k1 to 0)
        val k2 = key2(name)
        if (k2.isNotEmpty()) {
            if (k2 != k1) out.add(k2 to 0)
            out.add(k2.replace(" ", "") to 1)
            noArticle(k2).takeIf { it != k2 }?.let { out.add(it to 2) }
            aliases[k2]?.let { out.add(it to 3) }
        }
        return out.distinctBy { it.first }
    }

    /** Un id de guía comparable: "Azteca7.mx@SD", "azteca7.mx" y "Azteca 7.MX" quedan igual. */
    fun normId(id: String): String = Fold.fold(id.substringBefore('@')).filter { it.isLetterOrDigit() }

    private val idCountry = Regex("\\.([a-z]{2})(?:@|$)")

    /** Países escritos completos en los ids de guía ("WarnerTvMexico@gatotv", "WarnerChannel.us@Mexico"). */
    private val countryWords = listOf(
        "republicadominicana" to "do", "costarica" to "cr", "elsalvador" to "sv", "puertorico" to "pr",
        "estadosunidos" to "us", "mexico" to "mx", "peru" to "pe", "chile" to "cl", "argentina" to "ar",
        "colombia" to "co", "ecuador" to "ec", "venezuela" to "ve", "espana" to "es", "uruguay" to "uy",
        "paraguay" to "py", "bolivia" to "bo", "guatemala" to "gt", "honduras" to "hn", "nicaragua" to "ni",
        "panama" to "pa", "brasil" to "br",
        // Señales para toda Latinoamérica.
        "panregional" to "latam", "latam" to "latam", "latinoamerica" to "latam", "sur" to "latam", "south" to "latam",
    )

    /**
     * El país que trae un id de guía: "Latina.pe@SD" → pe, "WarnerChannel.us@Mexico" → mx,
     * "WarnerTvMexico@gatotv" → mx, "…@Panregional" → latam (para toda Latinoamérica).
     */
    fun countryOfId(id: String): String? {
        val low = Fold.fold(id)
        val after = low.substringAfter('@', "").filter { it.isLetter() }
        countryWords.firstOrNull { it.first == after }?.let { return it.second }
        idCountry.find(id.lowercase())?.let { return it.groupValues[1] }
        val head = low.substringBefore('@').filter { it.isLetter() }
        // En el nombre solo países (no "sur" ni "latam": "CanalSur" es de España).
        return countryWords.firstOrNull { it.second != "latam" && head.length > it.first.length + 2 && head.endsWith(it.first) }?.second
    }

    private val leadTag = Regex("^\\s*([A-Za-z]{2,6})\\s*[|:│┃»\\-]+")

    /** El país de un canal: por su id, por las siglas al inicio del nombre o por su grupo. */
    fun countryOf(ch: Channel): String? {
        countryOfId(ch.tvgId)?.let { if (it in countries.values) return it }
        leadTag.find(ch.name)?.let { m -> countries[Fold.fold(m.groupValues[1])]?.let { return it } }
        // En el grupo: el nombre del país ("Perú", "Chile") o sus siglas en mayúsculas ("Deportes PE").
        for (w in ch.group.split(Regex("[^\\p{L}]+"))) {
            if (w.isEmpty()) continue
            val f = Fold.fold(w)
            val c = countries[f] ?: continue
            if (f.length > 2 || w == w.uppercase()) return c
        }
        return null
    }

    /** Nombre del país para "Señal de México". */
    fun countryName(code: String?): String? = when (code) {
        "mx" -> "México"; "pe" -> "Perú"; "cl" -> "Chile"; "ar" -> "Argentina"; "co" -> "Colombia"
        "ec" -> "Ecuador"; "ve" -> "Venezuela"; "us" -> "Estados Unidos"; "es" -> "España"; "uy" -> "Uruguay"
        "py" -> "Paraguay"; "bo" -> "Bolivia"; "cr" -> "Costa Rica"; "gt" -> "Guatemala"; "hn" -> "Honduras"
        "sv" -> "El Salvador"; "pa" -> "Panamá"; "do" -> "República Dominicana"; "pr" -> "Puerto Rico"
        "ni" -> "Nicaragua"; "br" -> "Brasil"; "ca" -> "Canadá"; "uk", "gb" -> "Reino Unido"; "nl" -> "Países Bajos"
        "latam" -> "Latinoamérica"
        else -> null
    }

    /**
     * El país de quien ve (por la zona horaria de la tele): cuando un canal no dice de qué país es,
     * se prefiere la señal de ese país. Si no se reconoce, México.
     */
    fun homeCountry(tz: String = java.util.TimeZone.getDefault().id): String = when {
        tz.startsWith("America/Argentina") || tz == "America/Buenos_Aires" -> "ar"
        else -> when (tz) {
            "America/Lima" -> "pe"
            "America/Santiago", "America/Punta_Arenas" -> "cl"
            "America/Bogota" -> "co"
            "America/Guayaquil" -> "ec"
            "America/Caracas" -> "ve"
            "America/Montevideo" -> "uy"
            "America/Asuncion" -> "py"
            "America/La_Paz" -> "bo"
            "America/Costa_Rica" -> "cr"
            "America/Guatemala" -> "gt"
            "America/Tegucigalpa" -> "hn"
            "America/El_Salvador" -> "sv"
            "America/Panama" -> "pa"
            "America/Santo_Domingo" -> "do"
            "America/Puerto_Rico" -> "pr"
            "America/Managua" -> "ni"
            "Europe/Madrid", "Atlantic/Canary" -> "es"
            "America/New_York", "America/Chicago", "America/Denver", "America/Los_Angeles", "America/Phoenix",
            "America/Anchorage", "America/Detroit", "Pacific/Honolulu" -> "us"
            else -> "mx"
        }
    }
}

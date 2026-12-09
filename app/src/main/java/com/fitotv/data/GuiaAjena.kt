package com.fitotv.data

import java.util.Collections
import java.util.IdentityHashMap

/**
 * La guía de otro canal puesta en uno nuestro (el proveedor le pone a TUDN Xtra la de un canal de ESPN o de
 * películas): mejor sin guía que con una equivocada. Dos señales, las mismas que en GitHub (eventos_hora.py)
 * y en el Roku:
 *  - un canal de deportes cuya guía casi no trae deportes;
 *  - un canal de una marca de México (TUDN, Televisa, Azteca…) cuya guía viene en inglés.
 */
object GuiaAjena {
    private val marcasDeporte = setOf("tudn", "espn", "dazn", "bein", "sportv", "eurosport", "tyc", "afizzionados", "fanatiz", "gol")
    private val raicesCanal = listOf("sport", "deport", "futbol", "football", "soccer", "nba", "nfl", "mlb", "nhl", "wwe", "ufc", "beisbol", "baseball")
    private val deporte = setOf("futbol", "soccer", "liga", "copa", "champions", "uefa", "premier", "serie", "bundesliga", "ligue", "laliga",
        "mls", "nba", "nfl", "mlb", "nhl", "wnba", "ncaa", "box", "boxeo", "ufc", "wwe", "tenis", "atp", "wta", "f1",
        "formula", "premio", "nascar", "indycar", "motogp", "golf", "pga", "rugby", "beisbol", "basquetbol",
        "baloncesto", "hockey", "jornada", "partido", "final", "semifinal", "cuartos", "octavos", "concacaf",
        "conmebol", "libertadores", "sudamericana", "mundial", "fifa", "europa", "conference", "eredivisie",
        "primeira", "superliga", "playoffs", "temporada", "torneo", "clausura", "apertura", "vivo", "gol", "vs", "contra")
    private val raicesDeporte = listOf("sport", "deport", "futbol", "football", "soccer", "beisbol", "baseball", "basket", "basquet", "tenis",
        "tennis", "boxeo", "boxing", "lucha", "wrestl", "golf", "nba", "nfl", "mlb", "nhl", "liga", "copa", "golazo", "goles", "match",
        "partido", "fight", "ufc", "wwe", "formula", "nascar", "rally", "moto", "champions", "uefa", "jornada", "torneo", "mundial",
        "olimp", "atlet", "ciclismo", "ncaa", "mls", "concacaf", "conmebol")
    // (solo marcas de México, cuya guía siempre viene en español; las de EE. UU. —Univision, Telemundo— a veces
    // traen la descripción en inglés)
    private val marcasEspanol = setOf("tudn", "televisa", "azteca", "multimedios", "telehit", "bandamax", "afizzionados")
    private val ingles = setOf("the", "and", "of", "with", "is", "his", "her", "for", "to", "their", "who", "from", "this", "that", "they", "an")
    private val espanol = setOf("el", "la", "los", "las", "de", "del", "con", "que", "en", "y", "un", "una", "para", "por", "su", "sus")
    private val noPalabra = Regex("[^a-z0-9]+")

    private fun palabras(s: String) = Fold.fold(s).split(noPalabra).filter { it.isNotEmpty() }

    fun canalDeDeportes(nombre: String, grupo: String): Boolean =
        (palabras(nombre) + palabras(grupo)).any { w -> w in marcasDeporte || raicesCanal.any { w.startsWith(it) } }

    private fun marcaEnEspanol(nombre: String): Boolean = palabras(nombre).any { it in marcasEspanol }

    /** Lo de las próximas 24 h (y lo que va ahora). */
    private fun cerca(progs: List<Programme>, ahora: Long) =
        progs.filter { it.stop > ahora - 2 * 3600_000L && it.start < ahora + 24 * 3600_000L }

    fun guiaDeDeportes(progs: List<Programme>, ahora: Long = System.currentTimeMillis()): Boolean {
        val c = cerca(progs, ahora)
        if (c.size < 3) return true
        val dep = c.count { p -> palabras(p.title + " " + p.desc).any { w -> w in deporte || raicesDeporte.any { w.startsWith(it) } } }
        return dep * 100 >= 15 * c.size
    }

    fun guiaEnIngles(progs: List<Programme>, ahora: Long = System.currentTimeMillis()): Boolean {
        var en = 0
        var es = 0
        for (p in cerca(progs, ahora)) for (w in palabras(p.title + " " + p.desc)) {
            if (w in ingles) en++ else if (w in espanol) es++
        }
        return en >= 8 && en > 3 * es
    }

    fun ajena(ch: Channel, progs: List<Programme>, ahora: Long = System.currentTimeMillis()): Boolean =
        (canalDeDeportes(ch.name, ch.group) && !guiaDeDeportes(progs, ahora)) ||
            (marcaEnEspanol(ch.name) && guiaEnIngles(progs, ahora))

    // Lo decidido por canal y guía (la lista de programas es la misma mientras no cambie la guía).
    private val decidido: MutableMap<List<Programme>, MutableMap<String, Boolean>> = Collections.synchronizedMap(IdentityHashMap())

    /** La guía, o null si es de otro canal. */
    fun filtrar(ch: Channel, progs: List<Programme>): List<Programme>? {
        if (progs.isEmpty()) return progs
        val porCanal = decidido.getOrPut(progs) { java.util.concurrent.ConcurrentHashMap() }
        val es = porCanal.getOrPut(ch.name + "\u0001" + ch.group) { ajena(ch, progs) }
        if (decidido.size > 4000) decidido.clear()
        return if (es) null else progs
    }
}

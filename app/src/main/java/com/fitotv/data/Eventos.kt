package com.fitotv.data

/** Un partido o evento importante que sale en la guía de tus canales (o que Fito agregó en el portal). */
data class Evento(
    val titulo: String,
    val canal: Channel,
    val inicio: Long,
    val fin: Long,
    val manual: Boolean = false,
    /** Casilla ② del portal: también en grande en Novedades. */
    val destacado: Boolean = false,
    /** Casilla ① del portal: en la fila «En vivo y más tarde». Los automáticos siempre van. */
    val enFila: Boolean = true,
    /** Imagen de la casilla ①, 16:9 (1920 × 1080): la tarjeta de la fila. */
    val imagenFila: String = "",
    /** Imagen de la casilla ②, alargada (3200 × 900): Novedades. Si falta, se usa la de la fila completa. */
    val imagenNovedades: String = "",
    /** Uno de Fito cuyo canal no está en las listas de esta tele: se muestra, pero OK no puede abrirlo. */
    val sinCanal: Boolean = false,
    /** El id que le dio el portal (para que su clave no cambie si cambia el canal). */
    val idPortal: String = "",
) {
    fun enVivo(ahora: Long) = inicio <= ahora && ahora < fin
    val clave: String get() = if (idPortal.isNotEmpty()) "p:$idPortal" else canal.id + "@" + inicio
}

/**
 * Encuentra solo los eventos importantes en la guía: partidos, finales, peleas, carreras,
 * conciertos y galas. Se descartan noticieros, resúmenes, previas y repeticiones.
 */
object DetectorEventos {
    // Palabras que por sí solas ya dicen «evento».
    private val si = Regex(
        "(^| )(vs|clasico|liga mx|liga bbva|champions|premier league|laliga|la liga|bundesliga|" +
            "nfl|super bowl|nba|mlb|serie mundial|formula 1|f1|gran premio|boxeo|ufc|wwe|seleccion mexicana|seleccion nacional|" +
            "copa del mundo|copa oro|libertadores|concachampions|concierto|premios|teleton)( |$)"
    )
    // Palabras que solo cuentan con otra de deporte al lado («Enfoque Final» o «Desafío: The Box» no son eventos).
    private val debil = Regex("\\b(final|semifinal|cuartos de final|mundial|box|pelea|gala|ceremonia)\\b")
    private val contexto = Regex("(^| )(vs|liga|copa|partido|futbol|torneo|campeonato|titulo|estelar|funcion|en vivo|seleccion|jornada|round)( |$)")
    private val no = Regex("(^| )(noticias|noticiero|resumen|resumenes|repeticion|highlights|previa|post partido|postpartido|analisis|programa|magazine|informativo|enfoque|reality)( |$)")

    fun esEvento(titulo: String): Boolean {
        val t = Conocidos.limpiar(titulo)
        if (no.containsMatchIn(t)) return false
        if (si.containsMatchIn(t)) return true
        // «Final: …», «Box: …» o «Gala …» al principio, dos de estas juntas («La final del mundial») o con contexto de deporte.
        val debiles = debil.findAll(t).toList()
        if (debiles.isEmpty()) return false
        return contexto.containsMatchIn(t) || debiles.first().range.first == 0 || debiles.map { it.value }.toSet().size >= 2
    }

    /**
     * Lo que está en vivo y lo de los próximos [dias] días, sin repetir el mismo evento en varios
     * canales (se queda el canal conocido, o el de número más bajo). Ordenado: en vivo primero.
     */
    fun buscar(canales: List<Channel>, epg: Map<String, List<Programme>>, ahora: Long, dias: Int = 3, max: Int = 12): List<Evento> {
        if (epg.isEmpty()) return emptyList()
        val hasta = ahora + dias * 86_400_000L
        val vistos = HashMap<String, Evento>()
        for (ch in canales) {
            val progs = EpgRepository.programmesOf(epg, ch) ?: continue
            for (p in progs) {
                if (p.stop <= ahora || p.start > hasta) continue
                if (p.stop - p.start < 45 * 60_000L || !esEvento(p.title)) continue
                val clave = Conocidos.limpiar(p.title) + "@" + (p.start / (15 * 60_000L))
                val nuevo = Evento(p.title.trim(), ch, p.start, p.stop)
                val antes = vistos[clave]
                if (antes == null || mejor(ch, antes.canal)) vistos[clave] = nuevo
            }
        }
        return vistos.values
            .sortedWith(compareBy<Evento>({ if (it.enVivo(ahora)) 0 else 1 }, { if (it.enVivo(ahora)) it.fin else it.inicio }))
            .take(max)
    }

    /** Los que Fito agregó en el portal, cada uno con el canal de esta tele que se llama como él dijo. */
    fun deFito(portal: List<EventoPortal>, canales: List<Channel>, ahora: Long): List<Evento> =
        portal.filter { it.fin > ahora && it.fin > it.inicio }.map { p ->
            val ch = canalPorNombre(p.canal, canales)
            Evento(
                titulo = p.titulo,
                canal = ch ?: Channel(id = "evento:" + p.id, num = 0, name = p.canal, url = ""),
                inicio = p.inicio,
                fin = p.fin,
                manual = true,
                destacado = p.enNovedades,
                enFila = p.enFila,
                imagenFila = p.imagenFila,
                imagenNovedades = p.imagenNovedades,
                sinCanal = ch == null,
                idPortal = p.id,
            )
        }

    /**
     * Los de Fito primero; de los que la app encontró sola, se quitan los que Fito ya agregó (mismo canal o
     * mismo nombre, a la misma hora) para que no salgan dos veces. En vivo primero y luego por hora.
     */
    fun combinar(auto: List<Evento>, fito: List<Evento>, ahora: Long, max: Int = 12): List<Evento> {
        val quedan = auto.filter { a -> fito.none { f -> mismo(a, f) } }.take(max)
        return (fito + quedan).sortedWith(compareBy<Evento>({ if (it.enVivo(ahora)) 0 else 1 }, { if (it.enVivo(ahora)) it.fin else it.inicio }))
    }

    private fun mismo(a: Evento, f: Evento): Boolean {
        if (!(a.inicio < f.fin && f.inicio < a.fin)) return false
        if (!f.sinCanal && a.canal.id == f.canal.id) return true
        val ta = Conocidos.limpiar(a.titulo)
        val tf = Conocidos.limpiar(f.titulo)
        return ta.isNotEmpty() && tf.isNotEmpty() && (ta == tf || ta.contains(tf) || tf.contains(ta))
    }

    private val etiquetas = Regex("\\b(hd|fhd|uhd|4k|sd|hevc|h265|\\d{3,4}p|mx|mex|mexico|latino|lat)\\b")
    private fun base(s: String) = etiquetas.replace(Conocidos.limpiar(s), " ").replace(Regex("\\s+"), " ").trim()

    /** «Canal 5» encuentra «MX| CANAL 5 HD»; primero el nombre igual, luego el que lo contiene completo (el más corto). */
    fun canalPorNombre(nombre: String, canales: List<Channel>): Channel? {
        val q = base(nombre)
        if (q.isEmpty()) return null
        canales.firstOrNull { base(it.name) == q }?.let { return it }
        return canales.filter { (" " + base(it.name) + " ").contains(" $q ") }.minByOrNull { it.name.length }
    }

    private fun mejor(a: Channel, b: Channel): Boolean {
        val ka = Conocidos.es(a.name)
        val kb = Conocidos.es(b.name)
        if (ka != kb) return ka
        return (a.num.takeIf { it > 0 } ?: Int.MAX_VALUE) < (b.num.takeIf { it > 0 } ?: Int.MAX_VALUE)
    }
}

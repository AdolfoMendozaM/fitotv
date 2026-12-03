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
) {
    fun enVivo(ahora: Long) = inicio <= ahora && ahora < fin
    val clave: String get() = canal.id + "@" + inicio
}

/**
 * Encuentra solo los eventos importantes en la guía: partidos, finales, peleas, carreras,
 * conciertos y galas. Se descartan noticieros, resúmenes, previas y repeticiones.
 */
object DetectorEventos {
    private val si = Regex(
        "(^| )(vs|contra|final|semifinal|cuartos de final|clasico|liga mx|liga bbva|champions|premier league|laliga|la liga|serie a|bundesliga|" +
            "nfl|super bowl|nba|mlb|serie mundial|formula 1|f1|gran premio|box|boxeo|pelea|ufc|wwe|seleccion mexicana|seleccion nacional|mundial|" +
            "copa del mundo|copa oro|libertadores|concachampions|concierto|gala|premios|teleton|ceremonia)( |$)"
    )
    private val no = Regex("(^| )(noticias|noticiero|resumen|resumenes|repeticion|highlights|previa|post partido|postpartido|analisis|programa|magazine|informativo)( |$)")

    fun esEvento(titulo: String): Boolean {
        val t = Conocidos.limpiar(titulo)
        return si.containsMatchIn(t) && !no.containsMatchIn(t)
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

    private fun mejor(a: Channel, b: Channel): Boolean {
        val ka = Conocidos.es(a.name)
        val kb = Conocidos.es(b.name)
        if (ka != kb) return ka
        return (a.num.takeIf { it > 0 } ?: Int.MAX_VALUE) < (b.num.takeIf { it > 0 } ?: Int.MAX_VALUE)
    }
}

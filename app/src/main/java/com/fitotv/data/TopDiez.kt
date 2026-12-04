package com.fitotv.data

import kotlinx.serialization.Serializable

/**
 * El Top 10 en FitoTV que calcula el portal cada mañana: primero lo que más vio la familia esta semana
 * (al menos 2 perfiles) y, para completar, lo que es tendencia esta semana. El portal manda hasta 30 de
 * cada uno y cada tele muestra los primeros 10 que tenga en su lista.
 */
object TopDiez {
    /** Un título del Top: [t] su nombre limpio (igual que lo limpia el portal), [o] el original, [anio] y su número de TMDB. */
    @Serializable
    data class Titulo(
        val t: String = "",
        val o: String = "",
        val anio: String = "",
        val tmdb: Long = 0,
        /** «familia» (lo vieron al menos 2 perfiles) o «tendencia». */
        val origen: String = "",
        /** Cuántos perfiles de la familia lo vieron esta semana. */
        val perfiles: Int = 0,
    ) {
        val deLaFamilia: Boolean get() = origen == "familia"
    }

    @Serializable
    data class Lista(val dia: Long = 0, val calculado: Long = 0, val peliculas: List<Titulo> = emptyList(), val series: List<Titulo> = emptyList())

    /** Un lugar del Top en esta tele: [n] del 1 al 10, la película o serie de la lista y lo que dijo el portal. */
    data class Puesto(val n: Int, val ch: Channel, val titulo: Titulo)

    // Lo mismo que limpiarTitulo() y plano() del portal (tmdb.js): así un título se llama igual aquí y allá.
    private val PREFIJO = Regex("""^\s*(?:[A-Z]{2,4}\s*\|\s*|(?:ES|EN|LAT|LATAM|LA|MX|US|UK|SUB|SUBS|CAST|ESP|ENG|SPA|DUAL|VOSE|VO|4K|HD|FHD|UHD)\s*[:\-–]\s*)""")
    private val CORCHETES = Regex("""\[[^\]]*]""")
    private val ANIO_PAR = Regex("""\((19\d\d|20\d\d)\)""")
    private val ANIO_FIN = Regex("""\b(19\d\d|20\d\d)\s*$""")
    private val CALIDAD = Regex("""\b(4k|uhd|fhd|hd|sd|hdr|1080p|720p|2160p|latino|castellano|subtitulad[ao]|sub|dual|cam|ts)\b""", RegexOption.IGNORE_CASE)
    private val MARCAS = Regex("""[̀-ͯ]""")
    private val NO_LETRA = Regex("""[^a-z0-9ñ]+""")
    private val ANIO_OK = Regex("""(19|20)\d\d""")

    fun plano(s: String): String =
        java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replace(MARCAS, "").lowercase()
            .replace("&", " y ").replace(NO_LETRA, " ").trim()

    /** «ES| Marea alta (2026) 4K» → («marea alta», «2026»). */
    fun limpio(nombre: String): Pair<String, String> {
        var t = PREFIJO.replaceFirst(nombre, "").replace(CORCHETES, " ")
        val anio = ANIO_PAR.find(t)?.groupValues?.get(1) ?: ANIO_FIN.find(t)?.groupValues?.get(1) ?: ""
        t = t.replace(ANIO_PAR, " ").replaceFirst(ANIO_FIN, " ").replace(CALIDAD, " ")
        return plano(t) to anio
    }

    /** El año de un título: el que trae la lista o, si no, el de su nombre. */
    fun anioDe(ch: Channel): String = ch.anio.takeIf { ANIO_OK.matches(it) } ?: limpio(ch.name).second

    /**
     * Los primeros 10 del Top que hay en [items] (películas, o series completas, de la lista de esta tele),
     * en el orden del portal. Se encuentran por su número de TMDB ([tmdbDe]) o por el nombre y el año.
     */
    fun enLista(top: List<Titulo>, items: List<Channel>, tmdbDe: (Channel) -> Long): List<Puesto> {
        if (top.isEmpty() || items.isEmpty()) return emptyList()
        val porNombre = HashMap<String, MutableList<Pair<Channel, String>>>(items.size * 2)
        val porTmdb = HashMap<Long, Channel>()
        for (ch in items) {
            val (t, a) = limpio(ch.name)
            val anio = ch.anio.takeIf { ANIO_OK.matches(it) } ?: a
            if (t.length >= 2) porNombre.getOrPut(t) { ArrayList(1) }.add(ch to anio)
            val id = tmdbDe(ch)
            if (id > 0) porTmdb.putIfAbsent(id, ch)
        }
        val usados = HashSet<String>()
        val out = ArrayList<Puesto>(10)
        for (x in top) {
            if (out.size >= 10) break
            val ch = (if (x.tmdb > 0) porTmdb[x.tmdb] else null)
                ?: elegir(porNombre[x.t], x.anio)
                ?: x.o.takeIf { it.length >= 2 }?.let { elegir(porNombre[it], x.anio) }
                ?: continue
            if (!usados.add(ch.id)) continue
            out.add(Puesto(out.size + 1, ch, x))
        }
        return out
    }

    /** Entre los que se llaman igual: el del mismo año; si no, uno sin año o de un año de diferencia (el más nuevo de la lista). */
    private fun elegir(c: List<Pair<Channel, String>>?, anio: String): Channel? {
        if (c.isNullOrEmpty()) return null
        val y = anio.toIntOrNull() ?: return c.first().first
        c.firstOrNull { it.second == anio }?.let { return it.first }
        return c.firstOrNull { (_, a) -> a.isEmpty() || (a.toIntOrNull()?.let { kotlin.math.abs(it - y) <= 1 } ?: true) }?.first
    }

    /** Lo que dice el cuadrito de arriba: «La vieron 4 de tu familia esta semana» o «Tendencia esta semana». */
    fun porque(x: Titulo, serie: Boolean): String = when {
        x.deLaFamilia && serie -> "La ven ${x.perfiles} de tu familia esta semana"
        x.deLaFamilia -> "La vieron ${x.perfiles} de tu familia esta semana"
        else -> "Tendencia esta semana"
    }
}

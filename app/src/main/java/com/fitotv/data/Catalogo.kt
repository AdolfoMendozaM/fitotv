package com.fitotv.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

// ----- Películas y Series del portal de FitoTV (GET /api/catalogo, con la sesión de la tele) -----

@Serializable
data class CatCategoria(val id: String, val nombre: String, val orden: Int = 0, val infantil: Boolean = false)

@Serializable
data class CatPelicula(
    val id: String,
    val titulo: String,
    val anio: Int? = null,
    val duracion: Int? = null,
    val sinopsis: String = "",
    val categoria: String? = null,
    val generos: List<String> = emptyList(),
    val portada: String = "",
    val fondo: String = "",
    val video: String,
    /** Cuándo se agregó (segundos): para «Películas recién añadidas». */
    val agregado: Long = 0,
    /** Etiqueta en la portada («nuevo»), hasta cuándo dura (segundos) y calidad («HD» o «4K»). */
    val etiqueta: String? = null,
    @SerialName("etiqueta_hasta") val etiquetaHasta: Long? = null,
    val calidad: String? = null,
)

@Serializable
data class CatSerie(
    val id: String,
    val titulo: String,
    val anio: Int? = null,
    @SerialName("anio_fin") val anioFin: Int? = null,
    val sinopsis: String = "",
    val categoria: String? = null,
    val generos: List<String> = emptyList(),
    val portada: String = "",
    val fondo: String = "",
    val temporadas: Int = 0,
    /** Cuándo se agregó su último episodio (segundos): las series con capítulos nuevos salen primero. */
    val agregado: Long = 0,
    /** Etiqueta en la portada («nuevo» o «episodio»), hasta cuándo dura (segundos) y calidad («HD» o «4K»). */
    val etiqueta: String? = null,
    @SerialName("etiqueta_hasta") val etiquetaHasta: Long? = null,
    val calidad: String? = null,
)

@Serializable
data class Catalogo(
    val version: Long = 0,
    val categorias: List<CatCategoria> = emptyList(),
    val peliculas: List<CatPelicula> = emptyList(),
    val series: List<CatSerie> = emptyList(),
)

@Serializable
data class CatEpisodio(
    val id: String,
    val numero: Int,
    val titulo: String = "",
    val descripcion: String = "",
    val duracion: Int? = null,
    val imagen: String = "",
    val video: String,
)

@Serializable
data class CatTemporada(val numero: Int, val nombre: String = "", val anio: Int? = null, val portada: String = "", val episodios: List<CatEpisodio> = emptyList())

@Serializable
data class CatSerieInfo(val id: String, val temporadas: List<CatTemporada> = emptyList())

/**
 * Convierte el catálogo del portal a lo que ya usan las pantallas (Películas, Series, Inicio, Buscar y
 * la portada abierta). Cada título llega marcado como película o serie: nunca se adivina por el nombre
 * y nunca sale en TV ni en la Guía. Los ids no cambian aunque se edite el título, el video o la imagen,
 * así que «Sigue viendo» y lo que cada quien lleva visto se conservan.
 */
/** Lo que se pinta en la portada: la etiqueta («Estreno», «Nuevo episodio»…) y el sello de calidad. */
data class EtiquetaPortada(val cinta: String?, val episodio: Boolean, val calidad: String?)

object CatalogoFito {
    /** Los recientes de películas y series del portal se guardan con esta lista, para que no dependan de la lista abierta. */
    const val LISTA = "fitotv-catalogo"

    private const val PELI = "fp"
    private const val SERIE = "fs"
    private const val EPISODIO = "fe"
    private const val SERIE_ID = "f:"

    val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    fun esDelCatalogo(ch: Channel): Boolean =
        ch.id.startsWith(PELI) || ch.id.startsWith(SERIE) || ch.id.startsWith(EPISODIO) || ch.seriesId.startsWith(SERIE_ID)

    /**
     * Para avisarle al portal cómo se vio: ("pelicula", id) o ("episodio", id); null si no es del portal.
     * La película tiene que estar en el catálogo (así un canal de otra lista con un id parecido no cuenta).
     */
    fun portalDe(ch: Channel, c: Catalogo?): Pair<String, String>? = when {
        ch.kind == ContentKind.MOVIE && ch.id.startsWith(PELI) && c?.peliculas?.any { it.id == ch.id.removePrefix(PELI) } == true ->
            "pelicula" to ch.id.removePrefix(PELI)
        ch.kind == ContentKind.SERIES && ch.id.startsWith(EPISODIO) && ch.seriesId.startsWith(SERIE_ID) -> "episodio" to ch.id.removePrefix(EPISODIO)
        else -> null
    }

    /** Etiqueta y calidad tal como vienen del portal; [ahora] dice qué se pinta en este momento. */
    data class Etiqueta(val etiqueta: String?, val hasta: Long?, val calidad: String?) {
        fun ahora(segundos: Long): EtiquetaPortada? {
            val cinta = when (etiqueta) {
                "nuevo" -> "Recién agregada"
                "estreno" -> "Estreno"
                "serie" -> "Nueva serie"
                "temporada" -> "Nueva temporada"
                "episodio" -> "Nuevo episodio"
                else -> null
            }?.takeIf { hasta == null || hasta > segundos } // se quita sola a las 2 semanas
            val q = calidad?.trim()?.takeIf { it.isNotEmpty() }
            return if (cinta == null && q == null) null else EtiquetaPortada(cinta, etiqueta == "episodio" || etiqueta == "temporada", q)
        }
    }

    /** Etiquetas de las películas y series del catálogo, por id de canal. */
    fun etiquetas(c: Catalogo): Map<String, Etiqueta> {
        val out = HashMap<String, Etiqueta>()
        c.peliculas.forEach { p -> if (p.etiqueta != null || p.calidad != null) out[PELI + p.id] = Etiqueta(p.etiqueta, p.etiquetaHasta, p.calidad) }
        c.series.forEach { s -> if (s.etiqueta != null || s.calidad != null) out[SERIE + s.id] = Etiqueta(s.etiqueta, s.etiquetaHasta, s.calidad) }
        return out
    }

    fun esSerie(ch: Channel) = ch.seriesId.startsWith(SERIE_ID)
    fun serieId(ch: Channel) = ch.seriesId.removePrefix(SERIE_ID)

    /** Películas y series para la biblioteca, en el orden del portal. En perfiles infantiles, solo las categorías «Para niños». */
    fun canales(c: Catalogo, kids: Boolean): List<Channel> {
        val cats = c.categorias.associateBy { it.id }
        fun visible(cat: String?) = !kids || (cat != null && cats[cat]?.infantil == true)
        fun grupo(cat: String?) = cats[cat]?.nombre ?: "Otras"
        val out = ArrayList<Channel>(c.peliculas.size + c.series.size)
        c.peliculas.filter { visible(it.categoria) && it.video.isNotBlank() }.forEach { p ->
            out += Channel(
                id = PELI + p.id, num = 0, name = p.titulo, url = p.video, logo = p.portada,
                group = grupo(p.categoria), kind = ContentKind.MOVIE, added = p.agregado,
            )
        }
        c.series.filter { visible(it.categoria) }.forEach { s ->
            out += Channel(
                id = SERIE + s.id, num = 0, name = s.titulo, url = "", logo = s.portada,
                group = grupo(s.categoria), kind = ContentKind.SERIES, seriesId = SERIE_ID + s.id, added = s.agregado,
            )
        }
        return out
    }

    /** Lo que muestra la portada abierta de una película: fondo, sinopsis, año, duración y género. */
    fun detallesPelicula(c: Catalogo, ch: Channel): VodDetails? {
        val p = c.peliculas.firstOrNull { PELI + it.id == ch.id } ?: return null
        return VodDetails(
            backdrop = p.fondo,
            plot = p.sinopsis,
            year = p.anio?.toString().orEmpty(),
            durationMin = p.duracion ?: 0,
            genre = p.generos.firstOrNull().orEmpty(),
            previewUrl = p.video,
        )
    }

    /** Temporadas y episodios (se piden al abrir la serie) con los datos de la serie para su portada. */
    fun serieInfo(c: Catalogo?, info: CatSerieInfo, show: Channel): XtreamApi.SeriesInfo {
        val s = c?.series?.firstOrNull { it.id == info.id }
        val seasons = info.temporadas.filter { it.episodios.isNotEmpty() }.map { t ->
            XtreamApi.Season(
                t.numero,
                t.nombre.ifBlank { "Temporada ${t.numero}" },
                t.episodios.map { e ->
                    Channel(
                        id = EPISODIO + e.id, num = 0,
                        name = e.titulo.ifBlank { "${show.name} T${t.numero} E${e.numero}" },
                        url = e.video,
                        logo = e.imagen.ifBlank { s?.fondo.orEmpty().ifBlank { show.logo } },
                        group = show.name, kind = ContentKind.SERIES, seriesId = show.seriesId,
                        season = t.numero, episode = e.numero,
                    )
                },
            )
        }
        val plot = s?.sinopsis.orEmpty()
        val year = s?.anio?.toString().orEmpty()
        return XtreamApi.SeriesInfo(
            plot = plot,
            cover = s?.portada.orEmpty().ifBlank { show.logo },
            year = year,
            seasons = seasons,
            details = VodDetails(
                backdrop = s?.fondo.orEmpty(),
                plot = plot,
                year = year,
                genre = s?.generos?.firstOrNull().orEmpty(),
                seasons = seasons.size,
                previewUrl = seasons.firstOrNull()?.episodes?.firstOrNull()?.url.orEmpty(),
            ),
        )
    }
}

/** Copia del catálogo en la tele, para abrir al instante y sin internet. */
class CatalogoGuardado(dir: File) {
    private val file = File(dir, "catalogo.json")

    fun load(): Catalogo? = try {
        if (file.exists()) CatalogoFito.json.decodeFromString(Catalogo.serializer(), file.readText()) else null
    } catch (e: Exception) {
        null
    }

    fun save(texto: String) {
        val tmp = File(file.parentFile, "catalogo.json.tmp")
        tmp.writeText(texto)
        tmp.renameTo(file)
    }

    fun clear() {
        file.delete()
    }
}

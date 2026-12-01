package com.fitotv.ui

import com.fitotv.data.Channel
import com.fitotv.data.ContentKind
import com.fitotv.data.Fold

/** Películas o series con sus categorías, listas para pintar sin volver a recorrer la lista. */
class Catalog(val items: List<Channel>, val cats: List<String>, val byCat: Map<String, List<Channel>>) {
    companion object {
        val EMPTY = Catalog(emptyList(), emptyList(), emptyMap())

        fun of(items: List<Channel>): Catalog {
            val byCat = LinkedHashMap<String, MutableList<Channel>>()
            items.forEach { byCat.getOrPut(it.group) { ArrayList() }.add(it) }
            return Catalog(items, byCat.keys.toList(), byCat)
        }
    }
}

/**
 * Todo lo que las pantallas necesitan de la lista activa, calculado una sola vez fuera del
 * hilo de la pantalla. Antes cada pantalla recorría la lista completa (cientos de miles de
 * elementos en algunas listas) y la interfaz se trababa.
 */
class Library private constructor(
    /** Lo que el perfil puede ver (en perfiles infantiles, solo los grupos infantiles). */
    val all: List<Channel>,
    val byId: Map<String, Channel>,
    val live: List<Channel>,
    val groups: List<Group>,
    val liveByGroup: Map<String, List<Channel>>,
    val movies: Catalog,
    /** Una entrada por serie (no por episodio). */
    val shows: Catalog,
    /** Episodios de las series que llegaron sueltos en la lista M3U, ya en orden. */
    val episodesByShow: Map<String, List<Channel>>,
    private val searchItems: List<Channel>,
    private val searchKeys: Array<String>,
) {
    /** Hasta [limit] resultados; primero los que empiezan con lo que escribiste. */
    fun search(query: String, limit: Int = 60, kind: ContentKind? = null): List<Channel> {
        val q = Fold.fold(query.trim())
        if (q.length < 2) return emptyList()
        val starts = ArrayList<Channel>()
        val contains = ArrayList<Channel>()
        for (i in searchKeys.indices) {
            if (kind != null && searchItems[i].kind != kind) continue
            val k = searchKeys[i]
            if (k.startsWith(q)) {
                starts.add(searchItems[i])
                if (starts.size >= limit) break
            } else if (contains.size < limit && k.contains(q)) {
                contains.add(searchItems[i])
            }
        }
        return (starts + contains).take(limit)
    }

    companion object {
        val EMPTY = build(emptyList(), kids = false)

        /**
         * Qué tan nuevo es: la fecha que da el proveedor; si no la da, el número del video en su
         * servidor (los proveedores numeran en orden, así que un número más alto es más reciente).
         */
        fun recency(c: Channel): Long {
            if (c.added > 0) return c.added
            val tail = (if (c.url.isNotEmpty()) c.url.substringBefore('?').substringAfterLast('/') else c.seriesId.substringAfter(':'))
                .substringBefore('.')
            return if (tail.isNotEmpty() && tail.length <= 12 && tail.all { it.isDigit() }) tail.toLong() else 0L
        }

        /**
         * [extra]: películas y series del portal de FitoTV. Ya vienen filtradas para perfiles infantiles
         * y en el orden que se les dio en el portal; van antes que las de la lista.
         */
        fun build(raw: List<Channel>, kids: Boolean, extra: List<Channel> = emptyList()): Library {
            val visible = if (kids) raw.filter { Fold.isKidsGroup(it.group) } else raw
            val live = ArrayList<Channel>()
            val liveByGroup = LinkedHashMap<String, MutableList<Channel>>()
            val movies = ArrayList<Channel>()
            val shows = ArrayList<Channel>()
            val episodes = LinkedHashMap<String, MutableList<Channel>>()
            // Un id repetido haría que la pantalla se cierre (las listas de Compose piden claves únicas).
            val seen = HashSet<String>(visible.size * 2)
            for (ch in visible) {
                if (!seen.add(ch.id)) continue
                when (ch.kind) {
                    ContentKind.LIVE -> {
                        live.add(ch)
                        liveByGroup.getOrPut(ch.group) { ArrayList() }.add(ch)
                    }
                    ContentKind.MOVIE -> movies.add(ch)
                    ContentKind.SERIES -> when {
                        ch.isShow -> shows.add(ch)
                        ch.seriesId.isNotEmpty() -> {
                            val eps = episodes[ch.seriesId]
                            if (eps == null) {
                                episodes[ch.seriesId] = arrayListOf(ch)
                                // La serie toma el nombre, la imagen y la categoría de su primer episodio.
                                shows.add(
                                    Channel(
                                        id = "show:" + ch.seriesId,
                                        num = 0,
                                        name = ch.seriesId.removePrefix("m:"),
                                        url = "",
                                        logo = ch.logo,
                                        group = ch.group,
                                        kind = ContentKind.SERIES,
                                        seriesId = ch.seriesId,
                                    )
                                )
                            } else eps.add(ch)
                        }
                        else -> shows.add(ch)
                    }
                }
            }
            episodes.values.forEach { it.sortWith(compareBy<Channel>({ c -> c.season }, { c -> c.episode })) }
            // De lo más nuevo a lo más viejo (en "Todas" y dentro de cada categoría).
            val showRecency = HashMap<String, Long>()
            episodes.forEach { (key, eps) -> showRecency[key] = eps.maxOf { recency(it) } }
            // La clave se calcula una vez por elemento (no en cada comparación): con 100 mil películas se nota.
            val moviesByDate = movies.map { it to recency(it) }.sortedByDescending { it.second }.map { it.first }
            val showsByDate = shows.map { s ->
                s to (if (s.isShow && s.seriesId.startsWith("m:")) showRecency[s.seriesId] ?: 0L else recency(s))
            }.sortedByDescending { it.second }.map { it.first }
            val extraMovies = extra.filter { it.kind == ContentKind.MOVIE && seen.add(it.id) }
            val extraShows = extra.filter { it.kind == ContentKind.SERIES && it.isShow && seen.add(it.id) }
            val allMovies = extraMovies + moviesByDate
            val allShows = extraShows + showsByDate
            val byId = HashMap<String, Channel>(visible.size + shows.size + extra.size)
            visible.forEach { byId[it.id] = it }
            shows.forEach { byId[it.id] = it }
            extraMovies.forEach { byId[it.id] = it }
            extraShows.forEach { byId[it.id] = it }
            val searchItems = ArrayList<Channel>(live.size + allMovies.size + allShows.size)
            searchItems.addAll(live)
            searchItems.addAll(allMovies)
            searchItems.addAll(allShows)
            val keys = Array(searchItems.size) { Fold.fold(searchItems[it].name) }
            return Library(
                all = visible,
                byId = byId,
                live = live,
                groups = liveByGroup.map { Group(it.key, it.value.size) },
                liveByGroup = liveByGroup,
                movies = Catalog.of(allMovies),
                shows = Catalog.of(allShows),
                episodesByShow = episodes,
                searchItems = searchItems,
                searchKeys = keys,
            )
        }
    }
}

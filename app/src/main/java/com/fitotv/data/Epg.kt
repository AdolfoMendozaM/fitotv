package com.fitotv.data

import android.util.Log
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap

/** Guía de programación (XMLTV). Solo guardamos lo que va de una hora atrás a 30 horas adelante. */
class EpgRepository(private val store: Store) {

    private val cache = ConcurrentHashMap<String, Map<String, List<Programme>>>()

    suspend fun load(listId: String): Map<String, List<Programme>> = withContext(Dispatchers.IO) {
        cache[listId] ?: store.loadEpg(listId)?.also { cache[listId] = it } ?: emptyMap()
    }

    fun cached(listId: String): Map<String, List<Programme>> = cache[listId] ?: emptyMap()

    private val altCache = ConcurrentHashMap<String, Map<String, List<GuideAlt>>>()

    /** Las otras señales de cada canal (para "Corregir guía"), por clave de guía del canal. */
    suspend fun loadAlts(listId: String): Map<String, List<GuideAlt>> = withContext(Dispatchers.IO) {
        altCache[listId] ?: decodeAlts(store.loadEpg("$listId.alt")).also { altCache[listId] = it }
    }

    fun cachedAlts(listId: String): Map<String, List<GuideAlt>> = altCache[listId] ?: emptyMap()

    private fun encodeAlts(alts: Map<String, List<GuideAlt>>): Map<String, List<Programme>> {
        val out = HashMap<String, List<Programme>>()
        for ((store, list) in alts) for (a in list) {
            out[listOf(store, a.key, a.name, a.country.orEmpty(), a.score.toString(), if (a.used) "1" else "0").joinToString(SEP)] = a.progs
        }
        return out
    }

    private fun decodeAlts(raw: Map<String, List<Programme>>?): Map<String, List<GuideAlt>> {
        if (raw.isNullOrEmpty()) return emptyMap()
        val out = HashMap<String, MutableList<GuideAlt>>()
        for ((k, progs) in raw) {
            val f = k.split(SEP)
            if (f.size < 6) continue
            out.getOrPut(f[0]) { ArrayList() }.add(GuideAlt(f[1], f[2], f[3].ifEmpty { null }, f[4].toIntOrNull() ?: 0, f[5] == "1", progs))
        }
        for (l in out.values) l.sortByDescending { it.score }
        return out
    }

    fun savedAt(listId: String): Long = store.epgSavedAt(listId)

    fun guideUrl(p: Playlist): String = when {
        p.kind == ListKind.XTREAM -> Xtream.epgUrl(p.server, p.user, p.pass)
        else -> p.epgUrl
    }

    /**
     * Lo que le falta guía a un canal. [store] es donde se guardan sus programas: su id de guía
     * (si lo trae) o la clave de su nombre, que es donde los busca la pantalla.
     */
    private class Want(val ch: Channel, val store: String, val country: String?, val pref: String?) {
        /** Ya tiene guía que cubre ahora: de las demás guías solo se juntan otras señales. */
        var resolved = false
        /** Canales de la guía que se está leyendo que también sirven (por si el mejor viene vacío). */
        val candidates = HashMap<String, Int>()
        fun offer(id: String, score: Int) {
            val prev = candidates[id]
            if (prev == null || score > prev) candidates[id] = score
        }
    }

    /** Una guía: de dónde se baja y de qué país es (null: de varios). */
    /** Una guía; [mirror] es otra dirección con el mismo archivo, por si la primera falla. */
    private data class Source(val label: String, val url: String, val country: String?, val mirror: String? = null)

    /** Si en la última actualización no se pudo bajar alguna de las guías principales. */
    @Volatile
    var lastPartial = false
        private set

    /**
     * Baja la guía y busca la de cada canal en este orden, hasta que ya no falte ninguno:
     * 1. La del proveedor (por el id del canal y por su nombre).
     * 2. La guía de FitoTV (canales de Perú, Chile, Argentina, Colombia, México…).
     * 3. La guía en español de EPGTalk (canales de paga de México y Latinoamérica).
     * 4. Guías por país de epgshare01, solo de los países de los canales que siguen sin guía.
     * Cada canal se busca por su id, por su nombre y por otras formas de escribirlo ("Latin
     * America", "de México", "HD", "+1", artículos…), y si una misma señal está en varios países se
     * prefiere la del país del canal. Con [providerGuide] en false (listas enormes que piden la
     * guía canal por canal) se salta la del proveedor.
     */
    suspend fun refresh(
        p: Playlist,
        channels: List<Channel>,
        providerGuide: Boolean = true,
        /** Lo que elegiste en "Corregir guía": clave del canal → señal ("url|id"). */
        prefs: Map<String, String> = emptyMap(),
    ): Boolean = withContext(Background) {
        val live = channels.filter { it.kind == ContentKind.LIVE }
        if (live.isEmpty()) return@withContext false
        val map = HashMap<String, List<Programme>>()
        var ok = false
        val t0 = System.currentTimeMillis()
        val home = EpgNames.homeCountry()

        // Uno por canal (los repetidos con el mismo nombre comparten).
        val wants = LinkedHashMap<String, Want>()
        for (c in live) {
            val store = storeKey(c)
            if (store.isEmpty() || store in wants) continue
            wants[store] = Want(c, store, EpgNames.countryOf(c), prefs[store])
        }
        val pending = LinkedHashMap(wants)
        // Las señales de cada canal en todas las guías, y cuál se está usando.
        val alts = HashMap<String, MutableList<GuideAlt>>()
        val used = HashMap<String, String>()
        val read = HashSet<String>()

        val failed = ArrayList<String>()

        suspend fun use(src: Source, force: Boolean = false) {
            if (pending.isEmpty() && !force) return
            read.add(src.url)
            try {
                val t = System.currentTimeMillis()
                val found = try {
                    Http.open(src.url) { match(it, wants.values.toList(), src.url, src.country, home) }
                } catch (e: Exception) {
                    // Si GitHub no la dio (por ejemplo, por pedirla muy seguido), la misma guía de otro lado.
                    val m = src.mirror ?: throw e
                    Log.w("FitoEPG", "${src.label}: ${e.message}; probando la copia")
                    Http.open(m) { match(it, wants.values.toList(), src.url, src.country, home) }
                }
                val now = System.currentTimeMillis()
                val liteFrom = now - 60 * 60_000L
                val liteTo = now + 6 * 3600_000L
                for ((store, cands) in found) {
                    val w = wants[store] ?: continue
                    val list = alts.getOrPut(store) { ArrayList() }
                    for (cd in cands) {
                        val key = src.url + "|" + cd.id
                        // Las otras señales se guardan cortitas desde ya (lo de ahora y unas horas), para no llenar la memoria.
                        if (list.size < 8 && list.none { it.key == key }) {
                            val short = cd.progs.filter { it.stop > liteFrom && it.start < liteTo }.map { if (it.desc.isEmpty()) it else it.copy(desc = "") }
                            list.add(GuideAlt(key, cd.name, cd.country, cd.score, false, short))
                        }
                    }
                    // La señal que elegiste manda.
                    if (w.pref != null) {
                        val mine = cands.firstOrNull { src.url + "|" + it.id == w.pref }
                        if (mine != null && mine.full) {
                            map[store] = mine.progs
                            used[store] = w.pref
                            pending.remove(store)
                            w.resolved = true
                            continue
                        }
                        if (used[store] == w.pref) continue
                    }
                    if (w.resolved) continue
                    val best = cands.firstOrNull { it.full } ?: continue
                    // Si lo encontrado no trae lo que pasa ahora (guía de otro horario o vieja),
                    // se guarda por si acaso pero se sigue buscando en las demás guías.
                    val covers = best.progs.any { it.start <= now + 30 * 60_000L && it.stop > now }
                    if (map[store] == null || covers) {
                        map[store] = best.progs
                        used[store] = src.url + "|" + best.id
                    }
                    if (covers) {
                        pending.remove(store)
                        w.resolved = true
                    }
                }
                ok = true
                Log.i("FitoEPG", "${src.label}: ${found.size} canales en ${System.currentTimeMillis() - t} ms; faltan ${pending.size}")
            } catch (e: Exception) {
                failed.add(src.label)
                Log.w("FitoEPG", "${src.label} no disponible: ${e.message}")
            }
        }

        val url = if (providerGuide) guideUrl(p) else ""
        if (url.isNotBlank()) use(Source("guía del proveedor", url, null))
        // Estas dos se leen siempre: aunque ya no falte guía, de aquí salen las otras señales de
        // cada canal para "Corregir guía".
        use(Source("guía FitoTV", FITO_GUIDE, null, FITO_GUIDE_CDN), force = true)
        use(Source("guía pública", PUBLIC_GUIDE, null, PUBLIC_GUIDE_CDN), force = true)
        // Guías por país: solo las de los países que siguen sin guía (y la de tu país para los que no dicen).
        if (pending.isNotEmpty()) {
            val byCountry = pending.values.groupingBy { it.country ?: "?" }.eachCount()
            val extra = ArrayList<Source>()
            for ((c, file) in COUNTRY_GUIDES) {
                val n = byCountry[c] ?: 0
                if (n >= 2) extra.add(Source("guía $c", "$SHARE/epg_ripper_$file.xml.gz", c))
            }
            if ((byCountry["?"] ?: 0) >= 3) {
                val mine = COUNTRY_GUIDES.firstOrNull { it.first == home } ?: COUNTRY_GUIDES.first()
                if (extra.none { it.country == mine.first }) extra.add(Source("guía ${mine.first}", "$SHARE/epg_ripper_${mine.second}.xml.gz", mine.first))
                if (extra.none { it.country == "mx" }) extra.add(Source("guía mx", "$SHARE/epg_ripper_MX1.xml.gz", "mx"))
                extra.add(Source("guía de cable", "$SHARE/epg_ripper_SV1.xml.gz", null))
            }
            if ((byCountry["us"] ?: 0) >= 5) extra.add(Source("guía us", US_GUIDE, "us", US_GUIDE_CDN))
            for (s in extra) use(s)
        }
        // Señales que elegiste en guías que esta vez no hizo falta leer.
        val missing = wants.values.mapNotNull { w -> w.pref?.takeIf { used[w.store] != it }?.substringBefore('|') }
            .filter { it !in read && it.startsWith("http") }
            .distinct()
        for (u in missing) use(Source("guía elegida", u, COUNTRY_GUIDES.firstOrNull { u.endsWith("_${it.second}.xml.gz") }?.first), force = true)

        // (La pantalla busca primero por id y luego por nombre: más abajo se guarda en los dos.)
        if (!ok) return@withContext false
        lastPartial = "guía FitoTV" in failed || "guía pública" in failed
        // Si alguna guía no se pudo bajar esta vez, los canales que se quedarían sin guía conservan
        // la que ya tenían (mientras siga sirviendo), y sus otras señales también.
        val now = System.currentTimeMillis()
        val old = cache[p.id] ?: store.loadEpg(p.id).orEmpty()
        val oldAlts = altCache[p.id] ?: decodeAlts(store.loadEpg("${p.id}.alt"))
        var kept = 0
        for (w in wants.values) {
            if (map[w.store] != null) continue
            val prev = old[w.store] ?: continue
            if (prev.any { it.stop > now }) {
                map[w.store] = prev
                kept++
            }
        }
        for (w in wants.values) {
            val progs = map[w.store] ?: continue
            val byName = EpgNames.mapKey(w.ch.name)
            if (byName.isNotEmpty() && byName != w.store) map.putIfAbsent(byName, progs)
        }
        Log.i("FitoEPG", "listo: ${map.size} canales con guía, ${pending.size} sin guía, $kept conservados, ${System.currentTimeMillis() - t0} ms" +
            if (failed.isEmpty()) "" else "; no se pudo: ${failed.joinToString()}")
        store.saveEpg(p.id, map)
        cache[p.id] = map
        val keep = HashMap<String, List<GuideAlt>>()
        for ((st, prev) in oldAlts) if (st !in alts && map[st] != null) keep[st] = prev
        for ((st, list) in alts) {
            val u = used[st]
            keep[st] = list.sortedByDescending { it.score }.take(6).map { a ->
                a.copy(
                    used = a.key == u,
                    progs = a.progs.filter { it.stop > now - 60 * 60_000L && it.start < now + 6 * 3600_000L }.map { it.copy(desc = "") },
                )
            }
        }
        store.saveEpg("${p.id}.alt", encodeAlts(keep))
        altCache[p.id] = keep
        true
    }

    fun forget(listId: String) {
        cache.remove(listId)
    }

    /** Un canal de una guía que le sirve a uno de los nuestros. [full]: trae todo (no solo unas horas). */
    private class Cand(val id: String, val name: String, val country: String?, val score: Int, val progs: List<Programme>, val full: Boolean)

    /**
     * Lee una guía y devuelve, por canal nuestro, los canales de la guía que le sirven (el mejor
     * primero). Los canales de la guía vienen antes que los programas: al leer cada canal se ve a
     * quién le sirve; los programas solo se guardan de esos. Para los canales que ya tienen guía
     * solo se guardan unas horas (sirven para mostrar otras señales en "Corregir guía").
     */
    private fun match(input: InputStream, wants: List<Want>, srcUrl: String, guideCountry: String?, home: String): Map<String, List<Cand>> {
        val byId = HashMap<String, MutableList<Want>>()
        val byName = HashMap<String, MutableList<Pair<Want, Int>>>()
        for (w in wants) {
            w.candidates.clear()
            if (w.ch.tvgId.isNotBlank()) {
                byId.getOrPut(w.ch.tvgId.lowercase()) { ArrayList() }.add(w)
                byId.getOrPut("~" + EpgNames.normId(w.ch.tvgId)) { ArrayList() }.add(w)
            }
            for ((k, loose) in EpgNames.variants(w.ch.name)) byName.getOrPut(k) { ArrayList() }.add(w to loose)
        }
        val keep = HashSet<String>()
        val full = HashSet<String>()
        val names = HashMap<String, String>()
        // Nombres de cada canal de la guía, para la última búsqueda (el nombre del canal dentro
        // del nombre de uno solo de la guía: "Chilevisión" en "Chilevisión CHV").
        val guideKeys = HashMap<String, String>()
        var containmentDone = false
        val leading = Regex("^\\d+\\s+")

        fun offer(w: Want, id: String, score: Int) {
            w.offer(id, score)
            keep.add(id)
            if (!w.resolved || w.pref == "$srcUrl|$id") full.add(id)
        }

        fun onChannel(id: String, display: List<String>) {
            if (id.isEmpty()) return
            display.firstOrNull { it.isNotBlank() }?.let { names[id] = it }
            val country = EpgNames.countryOfId(id) ?: guideCountry
            byId[id.lowercase()]?.forEach { offer(it, id, 1000) }
            byId["~" + EpgNames.normId(id)]?.forEach { offer(it, id, 900) }
            for (raw in display) {
                if (raw.all { it.isDigit() || it.isWhitespace() }) continue
                for (n in listOf(raw, raw.replace(leading, ""))) {
                    for ((k, looseG) in EpgNames.variants(n)) {
                        guideKeys.putIfAbsent(k, id)
                        val hits = byName[k] ?: continue
                        for ((w, looseC) in hits) {
                            var score = 500 - 40 * maxOf(looseG, looseC)
                            // Una señal para toda Latinoamérica no suma ni resta.
                            if (w.country != null && country != null && country != "latam") score += if (w.country == country) 60 else -80
                            // Si el canal no dice su país, la señal de tu país va primero.
                            else if (w.country == null && country == home) score += 25
                            offer(w, id, score)
                        }
                    }
                }
            }
        }

        /** Con todos los canales de la guía leídos: los que siguen sin nada se buscan "dentro". */
        fun containment() {
            if (containmentDone) return
            containmentDone = true
            // Índice por palabra para no comparar cada canal contra toda la guía.
            val byWord = HashMap<String, MutableList<String>>()
            for (k in guideKeys.keys) for (word in k.split(' ')) byWord.getOrPut(word) { ArrayList() }.add(k)
            for (w in wants) {
                if (w.candidates.isNotEmpty() || w.resolved) continue
                val k = EpgNames.key2(w.ch.name)
                if (k.replace(" ", "").length < 4) continue
                val words = k.split(' ')
                val pool = byWord[words.maxByOrNull { it.length } ?: continue] ?: continue
                if (pool.size > 40) continue
                val target = " $k "
                val hits = pool.filter { " $it ".contains(target) }.mapTo(HashSet()) { guideKeys[it] }
                if (hits.size == 1) {
                    val id = hits.first() ?: continue
                    offer(w, id, 200)
                }
            }
        }

        val progs = readXmltv(input, onChannel = ::onChannel, beforeProgrammes = ::containment, lite = { it !in full }) { ch -> ch.takeIf { it in keep } }
        // Una página de error (en lugar de la guía) no trae canales: no se cuenta como guía bajada.
        if (names.isEmpty() && guideKeys.isEmpty()) throw java.io.IOException("no llegó una guía")

        val out = HashMap<String, List<Cand>>()
        val now = System.currentTimeMillis()
        fun covers(id: String): Int = if (progs[id]?.any { it.start <= now + 30 * 60_000L && it.stop > now } == true) 1 else 0
        for (w in wants) {
            // El mejor puntaje primero; empate: el que traiga lo de ahora y luego el que traiga más.
            val list = w.candidates.entries
                .filter { it.value >= 0 && !progs[it.key].isNullOrEmpty() }
                .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenByDescending { covers(it.key) }.thenByDescending { progs[it.key]?.size ?: 0 })
                .map { e ->
                    val id = e.key
                    Cand(id, names[id] ?: id, EpgNames.countryOfId(id) ?: guideCountry, e.value, progs[id]!!.sortedBy { it.start }, id in full)
                }
            if (list.isNotEmpty()) out[w.store] = list
        }
        return out
    }

    /**
     * Lee un XMLTV de principio a fin sin cargarlo completo. [onChannel] recibe cada canal con
     * sus nombres; [beforeProgrammes] se llama una vez al llegar al primer programa; [bucket] dice
     * de qué canales guardar programas (null: no interesa).
     */
    private fun readXmltv(
        input: InputStream,
        onChannel: (String, List<String>) -> Unit,
        beforeProgrammes: () -> Unit,
        lite: (String) -> Boolean = { false },
        bucket: (String) -> String?,
    ): Map<String, MutableList<Programme>> {
        val now = System.currentTimeMillis()
        val from = now - 60 * 60 * 1000L
        val to = now + 30 * 60 * 60 * 1000L
        val liteTo = now + 6 * 60 * 60 * 1000L
        var short = false
        val out = HashMap<String, MutableList<Programme>>()
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(input, null)

        var channelId: String? = null
        val names = ArrayList<String>(4)
        var key: String? = null
        var start = 0L
        var stop = 0L
        var title = ""
        var desc = ""
        var inProgramme = false
        var programmesStarted = false
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "channel" -> {
                        channelId = parser.getAttributeValue(null, "id")
                        names.clear()
                    }
                    "display-name" -> if (channelId != null) names.add(parser.nextText().trim())
                    "programme" -> {
                        if (!programmesStarted) {
                            programmesStarted = true
                            beforeProgrammes()
                        }
                        channelId = null
                        val ch = parser.getAttributeValue(null, "channel")
                        val k = ch?.let(bucket)
                        if (k != null) {
                            start = parseTime(parser.getAttributeValue(null, "start"))
                            stop = parseTime(parser.getAttributeValue(null, "stop"))
                            short = lite(k)
                            if (stop > from && start < (if (short) liteTo else to) && start > 0) {
                                inProgramme = true
                                key = k
                                title = ""
                                desc = ""
                            }
                        }
                    }
                    "title" -> if (inProgramme && title.isEmpty()) title = parser.nextText().trim()
                    "desc" -> if (inProgramme && !short && desc.isEmpty()) desc = parser.nextText().trim()
                }
                XmlPullParser.END_TAG -> when (parser.name) {
                    "channel" -> {
                        channelId?.let { onChannel(it, names.toList()) }
                        channelId = null
                    }
                    "programme" -> if (inProgramme) {
                        val k = key
                        if (k != null) {
                            out.getOrPut(k) { ArrayList() }.add(Programme(start, stop, title.ifEmpty { "Sin título" }, desc.take(400)))
                        }
                        inProgramme = false
                        key = null
                    }
                }
            }
            event = parser.next()
        }
        if (!programmesStarted) beforeProgrammes()
        // Algunas guías repiten un programa (dos fuentes del mismo canal): uno por hora de inicio.
        for ((k, list) in out) {
            if (list.size < 2) continue
            val seen = HashSet<Long>()
            out[k] = list.filterTo(ArrayList()) { seen.add(it.start) }
        }
        return out
    }

    private val formats = listOf("yyyyMMddHHmmss Z", "yyyyMMddHHmmssZ", "yyyyMMddHHmmss")

    private fun parseTime(raw: String?): Long {
        if (raw.isNullOrBlank()) return 0
        val s = raw.trim()
        for (f in formats) {
            try {
                val fmt = SimpleDateFormat(f, Locale.US)
                if (!f.contains('Z')) fmt.timeZone = TimeZone.getTimeZone("UTC")
                val t = fmt.parse(s)?.time
                if (t != null) return t
            } catch (e: Exception) {
                // probamos el siguiente formato
            }
        }
        return 0
    }

    companion object {
        private const val SEP = "\u0001"

        /** Dónde se guardan los programas de un canal: su id de guía o la clave de su nombre. */
        fun storeKey(ch: Channel): String = if (ch.tvgId.isNotBlank()) ch.tvgId.lowercase() else EpgNames.mapKey(ch.name)

        /**
         * Guía propia de FitoTV: se arma cada día en GitHub con la programación de mi.tv y gatotv
         * (Perú, Chile, Argentina, Colombia, México, Centroamérica…), los canales que las otras
         * guías públicas casi no traen.
         */
        const val FITO_GUIDE = "https://raw.githubusercontent.com/AdolfoMendozaM/fitotv/guia/fitotv.xml.gz"

        /** Las mismas guías desde jsDelivr, por si GitHub no las da (las sirve de otro lado). */
        const val FITO_GUIDE_CDN = "https://cdn.jsdelivr.net/gh/AdolfoMendozaM/fitotv@guia/fitotv.xml.gz"
        const val PUBLIC_GUIDE_CDN = "https://cdn.jsdelivr.net/gh/acidjesuz/EPGTalk@master/Latino_guide.xml.gz"
        const val US_GUIDE_CDN = "https://cdn.jsdelivr.net/gh/acidjesuz/EPGTalk@master/US_guide.xml.gz"

        /**
         * Guía pública en español con los canales de cable de México y Latinoamérica (HBO, Warner,
         * TNT, Star, A&E, ESPN, canales abiertos…), de EPGTalk.
         */
        const val PUBLIC_GUIDE = "https://raw.githubusercontent.com/acidjesuz/EPGTalk/master/Latino_guide.xml.gz"

        /** Canales nacionales de Estados Unidos (EPGTalk). */
        const val US_GUIDE = "https://raw.githubusercontent.com/acidjesuz/EPGTalk/master/US_guide.xml.gz"

        /** Guías por país de epgshare01 (se usan solo para los países que siguen sin guía). */
        const val SHARE = "https://epgshare01.online/epgshare01"
        val COUNTRY_GUIDES = listOf(
            "mx" to "MX1", "ar" to "AR1", "cl" to "CL1", "co" to "CO1", "pe" to "PE1", "ec" to "EC1",
            "es" to "ES1", "uy" to "UY1", "cr" to "CR1", "pa" to "PA1", "do" to "DO1", "sv" to "SV1",
        )

        /** Los programas de un canal: por su id de guía y, si no, por su nombre. */
        fun programmesOf(epg: Map<String, List<Programme>>, ch: Channel): List<Programme>? {
            if (ch.tvgId.isNotBlank()) epg[ch.tvgId.lowercase()]?.takeIf { it.isNotEmpty() }?.let { return it }
            val k = EpgNames.mapKey(ch.name)
            return if (k.isEmpty()) null else epg[k]
        }

        /** Lo que está pasando ahora y lo que sigue. */
        fun nowNext(list: List<Programme>?, now: Long = System.currentTimeMillis()): Pair<Programme?, Programme?> {
            if (list.isNullOrEmpty()) return null to null
            val idx = list.indexOfFirst { it.start <= now && it.stop > now }
            if (idx < 0) return null to list.firstOrNull { it.start > now }
            return list[idx] to list.getOrNull(idx + 1)
        }
    }
}

/**
 * Otra señal del mismo canal en alguna guía, para "Corregir guía": [key] es "dirección de la
 * guía|id del canal en ella", [used] si es la que se está usando.
 */
data class GuideAlt(
    val key: String,
    val name: String,
    val country: String?,
    val score: Int,
    val used: Boolean,
    val progs: List<Programme>,
)

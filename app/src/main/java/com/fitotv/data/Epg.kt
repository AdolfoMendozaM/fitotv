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

    fun savedAt(listId: String): Long = store.epgSavedAt(listId)

    fun guideUrl(p: Playlist): String = when {
        p.kind == ListKind.XTREAM -> Xtream.epgUrl(p.server, p.user, p.pass)
        else -> p.epgUrl
    }

    /**
     * Lo que le falta guía a un canal. [store] es donde se guardan sus programas: su id de guía
     * (si lo trae) o la clave de su nombre, que es donde los busca la pantalla.
     */
    private class Want(val ch: Channel, val store: String, val country: String?) {
        var bestId: String? = null
        var bestScore = -1
        /** Otros canales de la misma guía que también sirven (por si el mejor viene vacío). */
        val candidates = HashMap<String, Int>()
        fun offer(id: String, score: Int) {
            val prev = candidates[id]
            if (prev == null || score > prev) candidates[id] = score
        }
    }

    /** Una guía: de dónde se baja y de qué país es (null: de varios). */
    private data class Source(val label: String, val url: String, val country: String?)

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
    suspend fun refresh(p: Playlist, channels: List<Channel>, providerGuide: Boolean = true): Boolean = withContext(Background) {
        val live = channels.filter { it.kind == ContentKind.LIVE }
        if (live.isEmpty()) return@withContext false
        val map = HashMap<String, List<Programme>>()
        var ok = false
        val t0 = System.currentTimeMillis()

        // Un pendiente por canal (los repetidos con el mismo nombre comparten).
        val pending = LinkedHashMap<String, Want>()
        for (c in live) {
            val store = if (c.tvgId.isNotBlank()) c.tvgId.lowercase() else EpgNames.mapKey(c.name)
            if (store.isEmpty() || store in pending) continue
            pending[store] = Want(c, store, EpgNames.countryOf(c))
        }

        suspend fun use(src: Source, exactIdsOnly: Boolean = false) {
            if (pending.isEmpty()) return
            try {
                val t = System.currentTimeMillis()
                val found = Http.open(src.url) { match(it, pending.values.toList(), src.country, exactIdsOnly) }
                val now = System.currentTimeMillis()
                for ((store, progs) in found) {
                    if (progs.isEmpty()) continue
                    // Si lo encontrado no trae lo que pasa ahora (guía de otro horario o vieja),
                    // se guarda por si acaso pero se sigue buscando en las demás guías.
                    val covers = progs.any { it.start <= now + 30 * 60_000L && it.stop > now }
                    val had = map[store]
                    if (had == null || covers) map[store] = progs
                    if (covers) pending.remove(store)
                }
                ok = true
                Log.i("FitoEPG", "${src.label}: ${found.size} canales en ${System.currentTimeMillis() - t} ms; faltan ${pending.size}")
            } catch (e: Exception) {
                Log.w("FitoEPG", "${src.label} no disponible: ${e.message}")
            }
        }

        val url = if (providerGuide) guideUrl(p) else ""
        if (url.isNotBlank()) use(Source("guía del proveedor", url, null))
        use(Source("guía FitoTV", FITO_GUIDE, null))
        use(Source("guía pública", PUBLIC_GUIDE, null))
        // Guías por país: solo las de los países que siguen sin guía (y la de México para los que no dicen).
        if (pending.isNotEmpty()) {
            val byCountry = pending.values.groupingBy { it.country ?: "?" }.eachCount()
            val extra = ArrayList<Source>()
            for ((c, file) in COUNTRY_GUIDES) {
                val n = byCountry[c] ?: 0
                if (n >= 2) extra.add(Source("guía $c", "$SHARE/epg_ripper_$file.xml.gz", c))
            }
            if ((byCountry["?"] ?: 0) >= 3) {
                if (extra.none { it.country == "mx" }) extra.add(Source("guía mx", "$SHARE/epg_ripper_MX1.xml.gz", "mx"))
                extra.add(Source("guía de cable", "$SHARE/epg_ripper_SV1.xml.gz", null))
            }
            if ((byCountry["us"] ?: 0) >= 5) extra.add(Source("guía us", US_GUIDE, "us"))
            for (s in extra) use(s)
        }
        Log.i("FitoEPG", "listo: ${map.size} canales con guía, ${pending.size} sin guía, ${System.currentTimeMillis() - t0} ms")
        if (!ok) return@withContext false
        store.saveEpg(p.id, map)
        cache[p.id] = map
        true
    }

    fun forget(listId: String) {
        cache.remove(listId)
    }

    /**
     * Lee una guía y devuelve los programas de los canales que buscamos, por dónde se guardan.
     * Los canales de la guía vienen antes que los programas: al leer cada canal se ve a quién le
     * sirve; los programas solo se guardan de esos canales.
     */
    private fun match(input: InputStream, wants: List<Want>, guideCountry: String?, exactIdsOnly: Boolean): Map<String, List<Programme>> {
        val byId = HashMap<String, MutableList<Want>>()
        val byName = HashMap<String, MutableList<Pair<Want, Int>>>()
        for (w in wants) {
            if (w.ch.tvgId.isNotBlank()) {
                byId.getOrPut(w.ch.tvgId.lowercase()) { ArrayList() }.add(w)
                byId.getOrPut("~" + EpgNames.normId(w.ch.tvgId)) { ArrayList() }.add(w)
            }
            if (exactIdsOnly) continue
            for ((k, loose) in EpgNames.variants(w.ch.name)) byName.getOrPut(k) { ArrayList() }.add(w to loose)
        }
        val keep = HashSet<String>()
        // Nombres de cada canal de la guía, para la última búsqueda (el nombre del canal dentro
        // del nombre de uno solo de la guía: "Chilevisión" en "Chilevisión CHV").
        val guideKeys = HashMap<String, String>()
        var containmentDone = false
        val leading = Regex("^\\d+\\s+")

        fun onChannel(id: String, names: List<String>) {
            if (id.isEmpty()) return
            val country = EpgNames.countryOfId(id) ?: guideCountry
            byId[id.lowercase()]?.forEach { it.offer(id, 1000); keep.add(id) }
            byId["~" + EpgNames.normId(id)]?.forEach { it.offer(id, 900); keep.add(id) }
            if (exactIdsOnly) return
            for (raw in names) {
                if (raw.all { it.isDigit() || it.isWhitespace() }) continue
                for (n in listOf(raw, raw.replace(leading, ""))) {
                    for ((k, looseG) in EpgNames.variants(n)) {
                        guideKeys.putIfAbsent(k, id)
                        val hits = byName[k] ?: continue
                        for ((w, looseC) in hits) {
                            var score = 500 - 40 * maxOf(looseG, looseC)
                            if (w.country != null && country != null) score += if (w.country == country) 60 else -80
                            w.offer(id, score)
                            keep.add(id)
                        }
                    }
                }
            }
        }

        /** Con todos los canales de la guía leídos: los que siguen sin nada se buscan "dentro". */
        fun containment() {
            if (containmentDone || exactIdsOnly) return
            containmentDone = true
            // Índice por palabra para no comparar cada canal contra toda la guía.
            val byWord = HashMap<String, MutableList<String>>()
            for (k in guideKeys.keys) for (word in k.split(' ')) byWord.getOrPut(word) { ArrayList() }.add(k)
            for (w in wants) {
                if (w.candidates.isNotEmpty()) continue
                val k = EpgNames.key2(w.ch.name)
                if (k.replace(" ", "").length < 4) continue
                val words = k.split(' ')
                val pool = byWord[words.maxByOrNull { it.length } ?: continue] ?: continue
                if (pool.size > 40) continue
                val target = " $k "
                val hits = pool.filter { " $it ".contains(target) }.mapTo(HashSet()) { guideKeys[it] }
                if (hits.size == 1) {
                    val id = hits.first() ?: continue
                    w.offer(id, 200)
                    keep.add(id)
                }
            }
        }

        val progs = readXmltv(input, onChannel = ::onChannel, beforeProgrammes = ::containment) { ch -> ch.takeIf { it in keep } }

        val out = HashMap<String, List<Programme>>()
        val now = System.currentTimeMillis()
        fun covers(id: String): Int = if (progs[id]?.any { it.start <= now + 30 * 60_000L && it.stop > now } == true) 1 else 0
        for (w in wants) {
            // El de mejor puntaje que sí traiga programas; empate: el que traiga lo de ahora y luego el que traiga más.
            val best = w.candidates.entries
                .filter { !progs[it.key].isNullOrEmpty() }
                .maxWithOrNull(compareBy<Map.Entry<String, Int>>({ it.value }, { covers(it.key) }, { progs[it.key]?.size ?: 0 }))
                ?: continue
            if (best.value < 0) continue
            out[w.store] = progs[best.key]!!.sortedBy { it.start }
            // La pantalla busca primero por id y luego por nombre: que esté en los dos.
            val byNameKey = EpgNames.mapKey(w.ch.name)
            if (byNameKey.isNotEmpty() && byNameKey != w.store) out.putIfAbsent(byNameKey, out[w.store]!!)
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
        bucket: (String) -> String?,
    ): Map<String, MutableList<Programme>> {
        val now = System.currentTimeMillis()
        val from = now - 60 * 60 * 1000L
        val to = now + 30 * 60 * 60 * 1000L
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
                            if (stop > from && start < to && start > 0) {
                                inProgramme = true
                                key = k
                                title = ""
                                desc = ""
                            }
                        }
                    }
                    "title" -> if (inProgramme && title.isEmpty()) title = parser.nextText().trim()
                    "desc" -> if (inProgramme && desc.isEmpty()) desc = parser.nextText().trim()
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
        /**
         * Guía propia de FitoTV: se arma cada día en GitHub con la programación de mi.tv y gatotv
         * (Perú, Chile, Argentina, Colombia, México, Centroamérica…), los canales que las otras
         * guías públicas casi no traen.
         */
        const val FITO_GUIDE = "https://raw.githubusercontent.com/AdolfoMendozaM/fitotv/guia/fitotv.xml.gz"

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

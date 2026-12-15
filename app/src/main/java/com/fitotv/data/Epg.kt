package com.fitotv.data

import android.util.JsonReader
import android.util.Log
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.io.InputStreamReader
import java.security.MessageDigest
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

    /** Cuándo armó GitHub la guía que se está usando (0 si se armó aquí). */
    fun readyAt(listId: String): Long = store.readyAt(listId)

    fun guideUrl(p: Playlist): String = when {
        p.kind == ListKind.XTREAM -> Xtream.epgUrl(p.server, p.user, FuenteCuenta.claveDe(p))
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
        // Lo primero: la guía ya preparada en GitHub para esta lista (un archivo chiquito con
        // todas las guías de todos los países ya revisadas). Si no la hay, se arma aquí como antes.
        if (useReady(p, wants)) return@withContext true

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
        if (url.isNotBlank()) {
            use(Source("guía del proveedor", url, null))
            dudosasDelProveedor(map, used, wants, pending)
        }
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
        store.saveReadyAt(p.id, 0L)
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

    /**
     * Si la guía del proveedor le da exactamente los mismos programas a varios canales que no son el mismo
     * («First Take» y «NBA Today» de ESPN en Telemundo, Univision, Caracol, Concert Channel…), esa guía no se
     * usa en ellos: vuelven a quedar pendientes y se buscan por su nombre en las demás guías. Lo que eligió
     * alguien en «Corregir guía» se respeta.
     */
    private fun dudosasDelProveedor(
        map: HashMap<String, List<Programme>>,
        used: HashMap<String, String>,
        wants: Map<String, Want>,
        pending: LinkedHashMap<String, Want>,
    ) {
        val now = System.currentTimeMillis()
        val porHuella = HashMap<String, MutableList<String>>()
        for ((st, progs) in map) {
            val huella = progs.asSequence().filter { it.stop > now }.take(3).joinToString("|") { "${it.start}:${it.title}" }
            if (huella.isNotEmpty()) porHuella.getOrPut(huella) { ArrayList(2) }.add(st)
        }
        var quitados = 0
        for (stores in porHuella.values) {
            if (stores.size < 2) continue
            val ws = stores.mapNotNull { wants[it] }
            if (!EpgNames.sinNadaEnComun(ws.map { it.ch.name })) continue
            for (w in ws) {
                if (w.pref != null) continue
                map.remove(w.store)
                used.remove(w.store)
                w.resolved = false
                pending[w.store] = w
                quitados++
            }
        }
        if (quitados > 0) Log.i("FitoEPG", "guía del proveedor: $quitados canales tenían la guía de otro canal; se buscan por su nombre")
    }

    /** El código con que se busca la guía preparada de una lista (el mismo que usa guias_listas.py). */
    fun readyCode(p: Playlist): String? {
        val src = when (p.kind) {
            ListKind.URL -> p.url.trim()
            ListKind.XTREAM -> Xtream.m3uUrl(p.server, p.user, FuenteCuenta.claveDe(p))
            else -> ""
        }
        if (src.isEmpty()) return null
        val digest = MessageDigest.getInstance("SHA-256").digest(src.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(24)
    }

    private class ReadyAlt(val key: String, val name: String, val country: String?, val score: Int, val used: Boolean, val progs: List<Programme>)
    private class ReadyCh(val progs: List<Programme>, val alts: List<ReadyAlt>)

    /**
     * Usa la guía preparada en GitHub si existe y es reciente. Devuelve false para armarla aquí.
     * Solo se leen los canales de esta lista; el archivo se lee de corrido, sin cargarlo completo.
     */
    private fun useReady(p: Playlist, wants: Map<String, Want>): Boolean {
        val code = readyCode(p) ?: return false
        val t0 = System.currentTimeMillis()
        // En el archivo cada canal va por su id de guía ("i:…") o por un código de su dirección ("h:…";
        // la dirección nunca va en el archivo, que es público). Los archivos viejos traían "u:" + la dirección.
        // Varios canales pueden compartir guía (mismo nombre): se busca por cada uno.
        val byReady = HashMap<String, Want>()
        for (w in wants.values) {
            byReady.putIfAbsent(readyKey(w.ch), w)
            if (w.ch.tvgId.isBlank()) {
                byReady.putIfAbsent(oldReadyKey(w.ch), w)
                // (también por su nombre: hay listas que cambian la dirección de cada canal en cada descarga)
                byReady.putIfAbsent(nameReadyKey(w.ch), w)
            }
        }
        var at = 0L
        val found = HashMap<String, ReadyCh>()
        fun read(input: InputStream) {
            found.clear()
            val r = JsonReader(InputStreamReader(input, Charsets.UTF_8))
            r.beginObject()
            while (r.hasNext()) when (r.nextName()) {
                "at" -> at = r.nextLong()
                "canales" -> {
                    r.beginObject()
                    while (r.hasNext()) {
                        val k = r.nextName()
                        if (k in byReady) found[k] = readReadyChannel(r) else r.skipValue()
                    }
                    r.endObject()
                }
                else -> r.skipValue()
            }
            r.endObject()
        }
        val base = readyOverride
        val ok = runCatching {
            if (base != null) Http.open("$base$code.json.gz", ::read)
            else try {
                Http.open("$READY_BASE$code.json.gz", ::read)
            } catch (e: Exception) {
                Http.open("$READY_CDN$code.json.gz", ::read)
            }
        }
        if (ok.isFailure) {
            Log.i("FitoEPG", "sin guía preparada para esta lista (${ok.exceptionOrNull()?.message}); se arma aquí")
            return false
        }
        val now = System.currentTimeMillis()
        // GitHub la arma cada hora y trae 36 h de programas: aunque se haya saltado varias vueltas sigue
        // sirviendo. Solo si ya tiene más de 30 h (o no trae nada) se arma aquí, que tarda mucho más.
        if (at < now - 30 * 3600_000L || found.isEmpty()) {
            Log.w("FitoEPG", "guía preparada vieja o vacía (${(now - at) / 3600_000L} h, ${found.size} canales); se arma aquí")
            return false
        }
        val map = HashMap<String, List<Programme>>()
        val alts = HashMap<String, List<GuideAlt>>()
        // La guía del proveedor viene como "proveedor|id" (sin usuario ni contraseña): aquí lleva su dirección.
        val provider = guideUrl(p)
        fun fixKey(k: String) = if (k.startsWith("proveedor|")) provider + k.removePrefix("proveedor") else k
        for ((rk, raw) in found) {
            val ch = ReadyCh(raw.progs, raw.alts.map { ReadyAlt(fixKey(it.key), it.name, it.country, it.score, it.used, it.progs) })
            val w = byReady[rk] ?: continue
            // La señal que elegiste en "Corregir guía" manda.
            val mine = w.pref?.let { pref -> ch.alts.firstOrNull { it.key == pref && it.progs.isNotEmpty() } }
            val usedKey = mine?.key ?: ch.alts.firstOrNull { it.used }?.key
            if (mine != null) map[w.store] = mine.progs
            else if (ch.progs.isNotEmpty()) map[w.store] = ch.progs
            alts[w.store] = ch.alts.map { a ->
                GuideAlt(a.key, a.name, a.country, a.score, a.key == usedKey,
                    a.progs.filter { it.stop > now - 60 * 60_000L && it.start < now + 6 * 3600_000L })
            }
        }
        // Los que no vienen en el archivo conservan la guía que ya tenían, mientras sirva.
        val old = cache[p.id] ?: store.loadEpg(p.id).orEmpty()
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
        // Si la guía preparada ya tiene unas horas, se vuelve a revisar pronto.
        lastPartial = at < now - 3 * 3600_000L
        store.saveReadyAt(p.id, at)
        store.saveEpg(p.id, map)
        cache[p.id] = map
        store.saveEpg("${p.id}.alt", encodeAlts(alts))
        altCache[p.id] = alts
        Log.i("FitoEPG", "guía preparada: ${found.size} canales de ${wants.size}, $kept conservados, armada hace ${(now - at) / 60_000L} min, ${System.currentTimeMillis() - t0} ms")
        Log.i("FitoEPG", "listo: ${map.size} canales con guía (preparada)")
        return true
    }

    private fun readReadyChannel(r: JsonReader): ReadyCh {
        var progs: List<Programme> = emptyList()
        val alts = ArrayList<ReadyAlt>()
        r.beginObject()
        while (r.hasNext()) when (r.nextName()) {
            "g" -> progs = readReadyProgs(r)
            "a" -> {
                r.beginArray()
                while (r.hasNext()) {
                    var k = ""
                    var n = ""
                    var c: String? = null
                    var sc = 0
                    var u = false
                    var ps: List<Programme> = emptyList()
                    r.beginObject()
                    while (r.hasNext()) when (r.nextName()) {
                        "k" -> k = r.nextString()
                        "n" -> n = r.nextString()
                        "c" -> if (r.peek() == android.util.JsonToken.NULL) r.nextNull() else c = r.nextString()
                        "s" -> sc = r.nextInt()
                        "u" -> u = r.nextInt() == 1
                        "p" -> ps = readReadyProgs(r)
                        else -> r.skipValue()
                    }
                    r.endObject()
                    if (k.isNotEmpty()) alts.add(ReadyAlt(k, n, c, sc, u, ps))
                }
                r.endArray()
            }
            else -> r.skipValue()
        }
        r.endObject()
        return ReadyCh(progs, alts)
    }

    /**
     * La guía de la Fuente que arma GitHub (la misma que usa el Roku): fuente-<código>/todo.json.gz, por número
     * de canal (stream). Regresa canal ("xl" + stream) → programas, o null si no se pudo bajar. Los canales que
     * GitHub deja con la del proveedor («Corregir guía» → del proveedor) no vienen: siguen con la de aquí. Los que
     * GitHub deja sin guía a propósito van con la lista vacía.
     */
    fun fuenteGithub(codigo: String): Map<String, List<Programme>>? {
        val out = HashMap<String, List<Programme>>()
        fun read(input: InputStream) {
            out.clear()
            val r = JsonReader(InputStreamReader(input, Charsets.UTF_8))
            r.beginObject()
            while (r.hasNext()) when (r.nextName()) {
                "c" -> {
                    r.beginObject()
                    while (r.hasNext()) {
                        val sid = r.nextName()
                        if (r.peek() == android.util.JsonToken.BEGIN_ARRAY) readReadyProgs(r).takeIf { it.isNotEmpty() }?.let { out["xl$sid"] = it }
                        else if (r.peek() == android.util.JsonToken.BEGIN_OBJECT) {
                            // {"n":1}: sin guía a propósito (la que traía era de otro canal: TUDN Xtra con la de
                            // TUDN México); no se le busca otra aquí, que encontraría la misma.
                            var sin = false
                            r.beginObject()
                            while (r.hasNext()) if (r.nextName() == "n" && r.peek() == android.util.JsonToken.NUMBER) sin = r.nextInt() == 1 else r.skipValue()
                            r.endObject()
                            if (sin) out["xl$sid"] = emptyList()
                        } else r.skipValue()
                    }
                    r.endObject()
                }
                else -> r.skipValue()
            }
            r.endObject()
        }
        val camino = "fuente-$codigo/todo.json.gz"
        val ok = runCatching {
            try { Http.open("$READY_BASE$camino", ::read) } catch (e: Exception) { Http.open("$READY_CDN$camino", ::read) }
        }.onFailure { Log.i("FitoEPG", "guía de la Fuente (GitHub): ${it.javaClass.simpleName}") }.isSuccess
        if (ok) Log.i("FitoEPG", "guía de la Fuente (GitHub): ${out.size} canales")
        return if (ok) out else null
    }

    /** Programas como [inicio, fin, título, descripción], con las horas en segundos. */
    private fun readReadyProgs(r: JsonReader): List<Programme> {
        val out = ArrayList<Programme>()
        r.beginArray()
        while (r.hasNext()) {
            r.beginArray()
            val start = r.nextLong() * 1000
            val stop = r.nextLong() * 1000
            val title = r.nextString()
            val desc = if (r.hasNext()) r.nextString() else ""
            while (r.hasNext()) r.skipValue()
            r.endArray()
            val (t, d) = conPartido(tituloLimpio(title), "", desc)
            out.add(Programme(start, stop, t, d))
        }
        r.endArray()
        return untangle(out)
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
        var sub = ""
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
                                sub = ""
                            }
                        }
                    }
                    "title" -> if (inProgramme && title.isEmpty()) title = parser.nextText().trim()
                    "desc" -> if (inProgramme && !short && desc.isEmpty()) desc = parser.nextText().trim()
                    "sub-title" -> if (inProgramme && sub.isEmpty()) sub = parser.nextText().trim()
                }
                XmlPullParser.END_TAG -> when (parser.name) {
                    "channel" -> {
                        channelId?.let { onChannel(it, names.toList()) }
                        channelId = null
                    }
                    "programme" -> if (inProgramme) {
                        val k = key
                        if (k != null) {
                            val (t, d) = conPartido(tituloLimpio(title).ifEmpty { "Sin título" }, sub, desc)
                            out.getOrPut(k) { ArrayList() }.add(Programme(start, stop, t, d.take(400)))
                        }
                        inProgramme = false
                        key = null
                    }
                }
            }
            event = parser.next()
        }
        if (!programmesStarted) beforeProgrammes()
        // Algunas guías repiten un programa (dos fuentes del mismo canal): uno por hora de inicio. Y si
        // traen dos horarios revueltos, se queda uno solo.
        for ((k, list) in out) {
            if (list.size < 2) continue
            val seen = HashSet<Long>()
            out[k] = ArrayList(untangle(list.filterTo(ArrayList()) { seen.add(it.start) }))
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
         * Lo que algunas guías le pegan al nombre del programa: «First Take [NEW]», «Noticias (EN VIVO)»,
         * «Serie (R)». Se quita para que solo quede el nombre.
         */
        private val ETIQUETA = Regex(
            """\s*[\[(](?:NEW|NUEVO|NUEVA|ESTRENO|EST|N|R|REP|REPETICI[OÓ]N|HD|SD|UHD|4K|CC|AD|LIVE|EN VIVO|VIVO|DIRECTO|EN DIRECTO|STEREO|SUB|SUBT|SUBTITULADO|DOB|DOBLADO)[\])]""",
            RegexOption.IGNORE_CASE,
        )

        /** Títulos de la guía que son una competencia (no un programa): «LaLiga EA Sports», «NFL», «Copa…». */
        private val COMPETENCIA = Regex(
            "(?i)\\b(laliga|liga|premier|serie a|bundesliga|ligue|champions|europa league|conference league|copa|cup|nfl|nba|mlb|nhl|mls|" +
                "f[úu]tbol|football|soccer|eredivisie|primeira|libertadores|sudamericana|concacaf|uefa|fifa|partido|jornada|matchday|" +
                "rugby|baloncesto|basketball|hockey|ncaa|college)\\b",
        )
        private val YA_TRAE_PARTIDO = Regex("(?i)\\bvs\\.?(\\s|$)|\\s[-–]\\s|\\sx\\s")
        private val JORNADA = Regex("^(?i)(jornada|matchday|fecha|semana|week|j)\\s*\\d+\\s*[.:,-]?\\s*")
        private val PARTIDO = Regex(
            "([\\p{Lu}0-9][\\p{L}0-9.'’&\\- ]{1,34}?)\\s+(?:vs\\.?|v\\.|-|–|contra|x)\\s+([\\p{Lu}0-9][\\p{L}0-9.'’& ]{1,34}?)" +
                "(?=\\s*(?:[.,:;(\\[|]|$|\\s[-–]\\s|\\sen\\s|\\sdesde\\s))",
        )

        /**
         * Cuando la guía pone de título solo la competencia («LaLiga EA Sports») y el partido viene en el subtítulo
         * o al principio de la descripción («Jornada 15: Athletic Club - Real Madrid»), el título pasa a ser el partido
         * («Athletic Club vs. Real Madrid») y la competencia se va al principio de la descripción. Si no viene, igual.
         */
        fun conPartido(title: String, sub: String, desc: String): Pair<String, String> {
            if (!COMPETENCIA.containsMatchIn(title) || YA_TRAE_PARTIDO.containsMatchIn(title)) return title to desc
            for (t in listOf(sub, desc.lineSequence().firstOrNull().orEmpty().take(160))) {
                val m = PARTIDO.find(t.trim().replace(JORNADA, "")) ?: continue
                val a = m.groupValues[1].trim()
                val b = m.groupValues[2].trim()
                if (a.length < 3 || b.length < 3 || a.equals(b, ignoreCase = true)) continue
                return "$a vs. $b" to listOf(title, desc).filter { it.isNotBlank() }.joinToString(" · ").take(400)
            }
            return title to desc
        }

        fun tituloLimpio(t: String): String {
            if ('[' !in t && '(' !in t && 'ᴺ' !in t) return t
            val limpio = t.replace(ETIQUETA, "").replace("ᴺᵉʷ", "").replace(Regex("""\s{2,}"""), " ").trim()
            return limpio.ifEmpty { t }
        }

        private const val SEP = "\u0001"

        /**
         * Algunas guías traen dos horarios del mismo canal revueltos (dos señales con el mismo id) y en la
         * tele salen programas encimados. Se separan en tiras sin encimarse (cada programa va a la tira que
         * termina más cerca de donde él empieza) y se queda la que trae lo de ahora y cubre más tiempo.
         */
        fun untangle(list: List<Programme>, now: Long = System.currentTimeMillis()): List<Programme> {
            if (list.size < 2) return list
            val sorted = list.sortedWith(compareBy<Programme>({ it.start }, { it.stop }))
            var overlap = false
            for (i in 1 until sorted.size) if (sorted[i].start < sorted[i - 1].stop - 120_000L) { overlap = true; break }
            if (!overlap) return sorted
            val tiras = ArrayList<ArrayList<Programme>>()
            for (p in sorted) {
                var best: ArrayList<Programme>? = null
                var gap = Long.MAX_VALUE
                for (t in tiras) {
                    val d = p.start - t.last().stop
                    if (d >= -120_000L && kotlin.math.abs(d) < gap) {
                        best = t
                        gap = kotlin.math.abs(d)
                    }
                }
                if (best == null) tiras.add(arrayListOf(p)) else best.add(p)
            }
            return tiras.maxWithOrNull(compareBy<ArrayList<Programme>>(
                { t -> if (t.any { it.start <= now && it.stop > now }) 1 else 0 },
                { t -> t.sumOf { it.stop - it.start } },
            )) ?: sorted
        }

        /** Dónde se guardan los programas de un canal: su id de guía o la clave de su nombre. */
        fun storeKey(ch: Channel): String = if (ch.tvgId.isNotBlank()) ch.tvgId.lowercase() else EpgNames.mapKey(ch.name)

        /**
         * Cómo viene cada canal en la guía preparada: por su id de guía o, si no trae, por un código
         * (sha-256) de su dirección sin .ts ni .m3u8. La dirección no va en el archivo: es público.
         */
        fun readyKey(ch: Channel): String {
            if (ch.tvgId.isNotBlank()) return "i:" + ch.tvgId.lowercase()
            val d = MessageDigest.getInstance("SHA-256").digest(urlBase(ch.url).toByteArray(Charsets.UTF_8))
            return "h:" + d.joinToString("") { "%02x".format(it) }.take(20)
        }

        /** Por su nombre limpio (sin acentos ni mayúsculas, solo letras y números), como clave_nombre en guias_listas.py. */
        fun nameReadyKey(ch: Channel): String {
            val plano = Fold.fold(ch.name).replace(noAlnum, " ").trim()
            val d = MessageDigest.getInstance("SHA-256").digest(plano.toByteArray(Charsets.UTF_8))
            return "n:" + d.joinToString("") { "%02x".format(it) }.take(20)
        }
        private val noAlnum = Regex("[^a-z0-9]+")

        /** Como venía en los archivos de antes (con la dirección); solo mientras GitHub los vuelve a armar. */
        fun oldReadyKey(ch: Channel): String = "u:" + urlBase(ch.url)

        /** La dirección sin .ts ni .m3u8 (lo demás igual), como la toma GitHub (guias_listas.py). */
        private fun urlBase(url: String): String {
            var base = url.substringBefore('?')
            val query = url.substring(base.length)
            for (ext in listOf(".m3u8", ".ts")) if (base.endsWith(ext, ignoreCase = true)) {
                base = base.dropLast(ext.length)
                break
            }
            return base + query
        }

        /**
         * Guías ya preparadas, una por lista (las arma GitHub cada 3 horas con todas las guías de
         * todos los países; ver .github/scripts/guias_listas.py).
         */
        const val READY_BASE = "https://raw.githubusercontent.com/AdolfoMendozaM/fitotv/guias-listas/"
        const val READY_CDN = "https://cdn.jsdelivr.net/gh/AdolfoMendozaM/fitotv@guias-listas/"

        /** Solo para pruebas en el emulador: otra dirección de donde bajar las guías preparadas. */
        @Volatile
        var readyOverride: String? = null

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
            // Venezuela (Fito, 14 dic 2026: muchos canales venezolanos sin «Señal de Venezuela» en «Corregir guía»).
            "ve" to "VE1",
        )

        /** Los programas de un canal: por su id de guía y, si no, por su nombre. */
        /**
         * La guía de la Fuente que arma GitHub, por canal ("xl" + stream): va primero, para que la onn enseñe lo
         * mismo que el Roku (la de aquí empataba a veces canales con la guía de otro).
         */
        @Volatile var fuenteGithub: Map<String, List<Programme>> = emptyMap()

        fun programmesOf(epg: Map<String, List<Programme>>, ch: Channel): List<Programme>? {
            fuenteGithub[ch.id]?.let { return filtrar(ch, it) }
            if (ch.tvgId.isNotBlank()) epg[ch.tvgId.lowercase()]?.takeIf { it.isNotEmpty() }?.let { return filtrar(ch, it) }
            val k = EpgNames.mapKey(ch.name)
            return if (k.isEmpty()) null else epg[k]?.let { filtrar(ch, it) }
        }

        /** Los canales (id) que alguien corrigió en «Corregir guía»: lo que se eligió no se filtra. */
        @Volatile var elegidos: Set<String> = emptySet()

        private fun filtrar(ch: Channel, progs: List<Programme>): List<Programme>? =
            if (ch.id in elegidos) progs else GuiaAjena.filtrar(ch, progs)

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

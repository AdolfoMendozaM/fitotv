package com.fitotv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.UnknownHostException
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap

sealed interface RefreshResult {
    /** [remap]: canales que cambiaron de id (por ejemplo al pasar del M3U a la API de Xtream). */
    data class Ok(val count: Int, val newLive: Int, val remap: Map<String, String> = emptyMap()) : RefreshResult
    data class Failed(val message: String, val hasSavedCopy: Boolean, val savedAt: Long) : RefreshResult
}

/** Descarga, lee y guarda las listas. Si una lista no responde, seguimos con la copia guardada. */
class PlaylistRepository(private val store: Store) {

    private val cache = ConcurrentHashMap<String, List<Channel>>()
    /** Una sola lectura por lista a la vez: si la precarga de «¿Quién va a ver?» ya va leyendo, se espera a esa. */
    private val leyendo = ConcurrentHashMap<String, kotlinx.coroutines.sync.Mutex>()

    suspend fun channels(listId: String): List<Channel> = withContext(Dispatchers.IO) {
        cache[listId]?.let { return@withContext it }
        leyendo.getOrPut(listId) { kotlinx.coroutines.sync.Mutex() }.withLock {
            cache[listId]?.let { return@withLock it }
            val t0 = android.os.SystemClock.elapsedRealtime()
            leer(listId).also { android.util.Log.i("SAGA-carga", "leer lista: ${android.os.SystemClock.elapsedRealtime() - t0} ms, ${it.size} canales") }
        }
    }

    /** La lista precargada que al final no se usó (se eligió un perfil con otra): se suelta de la memoria. */
    fun soltar(listId: String) {
        cache.remove(listId)
    }

    private fun leer(listId: String): List<Channel> {
        val binary = store.hasChannels(listId)
        var list = store.loadChannels(listId) ?: return emptyList()
        // Copia de una versión anterior: los nombres se limpian con las reglas de ahora y se guarda.
        val version = store.data.value.playlists.firstOrNull { it.id == listId }?.namesVersion ?: NAMES_VERSION
        if (!binary || version < NAMES_VERSION) {
            list = cleanNames(list)
            store.saveChannels(listId, list)
            store.update { d -> d.copy(playlists = d.playlists.map { if (it.id == listId) it.copy(namesVersion = NAMES_VERSION) else it }) }
        }
        list = sinIdsRepetidos(store.data.value.playlists.firstOrNull { it.id == listId }, list)
        cache[listId] = list
        return list
    }

    fun cached(listId: String): List<Channel>? = cache[listId]

    /**
     * Revisa una lista nueva antes de guardarla. Devuelve los canales o un mensaje claro.
     * [soloVivo]: solo los canales en vivo (la fuente de la cuenta los baja más seguido que el resto).
     */
    suspend fun fetch(p: Playlist, background: Boolean = false, soloVivo: Boolean = false): M3uParser.Result = withContext(if (background) Background else Dispatchers.IO) {
        try {
            val clave = FuenteCuenta.claveDe(p)
            val raw = when (p.kind) {
                ListKind.XTREAM -> if (soloVivo) XtreamApi.load(XtreamApi.Creds(p.server, p.user, clave), soloVivo = true)
                else viaApi(XtreamApi.Creds(p.server, p.user, clave)) {
                    Http.open(Xtream.m3uUrl(p.server, p.user, clave)) { M3uParser.parse(it.bufferedReader(), p.id) }
                }
                ListKind.URL -> {
                    val m3u = { Http.open(p.url) { M3uParser.parse(it.bufferedReader(), p.id) } }
                    // Un enlace get.php de Xtream: mejor por la API (series por temporadas y mucho más ligero).
                    val creds = XtreamApi.credsFromUrl(p.url)
                    if (creds != null) viaApi(creds, m3u) else m3u()
                }
                ListKind.FILE -> {
                    val f = store.listFile(p.id)
                    if (!f.exists()) throw IOException("No encontramos el archivo de la lista")
                    f.bufferedReader().use { M3uParser.parse(it, p.id) }
                }
            }
            val limpio = raw.copy(channels = cleanNames(raw.channels))
            // La fuente de la cuenta: lo que se guarda no lleva la contraseña (se pone al abrir cada video).
            if (FuenteCuenta.esFuente(p)) limpio.copy(
                channels = limpio.channels.map { it.copy(url = FuenteUrls.ocultar(it.url, p.user, clave)) },
                epgUrl = "",
            ) else limpio
        } catch (e: UnknownHostException) {
            throw IOException("No encontramos esa dirección. Revisa que esté bien escrita y que la tele tenga internet")
        } catch (e: SocketTimeoutException) {
            throw IOException("El servidor de la lista tardó demasiado en responder")
        } catch (e: IllegalArgumentException) {
            throw IOException("Esa dirección no parece un enlace válido")
        }
    }

    /** Primero la API de Xtream; si el servidor no la tiene (o falla), el M3U de siempre. */
    private fun viaApi(creds: XtreamApi.Creds, m3u: () -> M3uParser.Result): M3uParser.Result =
        try {
            XtreamApi.load(creds)
        } catch (e: XtreamApi.AccountProblem) {
            throw e
        } catch (e: UnknownHostException) {
            throw e
        } catch (e: Exception) {
            try {
                m3u()
            } catch (m: IOException) {
                // Ni la API ni el M3U: casi siempre es el proveedor (caído, cuenta con problema o
                // un bloqueo temporal por muchas peticiones). Se dice así en lugar de "no existe".
                if (m.message?.startsWith("No encontramos la lista") == true || m.message?.contains("no está respondiendo") == true) {
                    throw IOException("Tu proveedor no entregó la lista. Puede estar fallando o tu cuenta tener un problema; prueba en un rato o pregúntale.")
                }
                throw m
            }
        }

    /**
     * Nombres limpios solo en los canales en vivo ("≡P2 - Canal 5" → "Canal 5"). En películas y
     * series no se tocan: ahí "E05" o "(2019)" son parte del nombre. Se guarda ya limpio para no
     * repetir el trabajo cada vez que se abre la app.
     */
    private fun cleanNames(all: List<Channel>): List<Channel> {
        val idx = all.indices.filter { all[it].kind == ContentKind.LIVE }
        val out = all.toMutableList()
        if (idx.isNotEmpty()) {
            val cleaned = ChannelNames.clean(idx.map { all[it] })
            idx.forEachIndexed { j, i -> out[i] = cleaned[j] }
        }
        // Grupos y categorías sin emojis ni estrellas ("⭐CINE PREMIUM" → "Cine Premium").
        val groups = HashMap<String, String>()
        for (i in out.indices) {
            val g = out[i].group
            if (g.isEmpty()) continue
            val clean = groups.getOrPut(g) { NameText.cleanGroup(g) }
            if (clean != g) out[i] = out[i].copy(group = clean)
        }
        return out
    }

    companion object {
        /** Sube cuando mejora la limpieza de nombres: las listas guardadas se limpian otra vez al abrir. */
        const val NAMES_VERSION = 2
    }

    /** Temporadas de una serie de Xtream (se piden al abrirla y se recuerdan un rato). */
    private val seriesCache = ConcurrentHashMap<String, Pair<Long, XtreamApi.SeriesInfo>>()

    suspend fun seriesInfo(p: Playlist, show: Channel): XtreamApi.SeriesInfo = withContext(Dispatchers.IO) {
        val key = p.id + "|" + show.seriesId
        seriesCache[key]?.let { (at, info) -> if (System.currentTimeMillis() - at < 30 * 60_000L) return@withContext info }
        val creds = if (p.kind == ListKind.XTREAM) XtreamApi.Creds(p.server, p.user, FuenteCuenta.claveDe(p)) else XtreamApi.credsFromUrl(p.url)
            ?: throw IOException("Esta lista no trae las temporadas de la serie")
        try {
            val info = XtreamApi.seriesInfo(creds, show).let { i ->
                // Fuente de la cuenta: los episodios también se guardan sin la contraseña (van a «Seguir viendo»
                // y de ahí al portal).
                if (!FuenteCuenta.esFuente(p)) i else {
                    val o = { u: String -> FuenteUrls.ocultar(u, creds.user, creds.pass) }
                    i.copy(
                        seasons = i.seasons.map { s -> s.copy(episodes = s.episodes.map { it.copy(url = o(it.url)) }) },
                        details = i.details.copy(previewUrl = o(i.details.previewUrl)),
                    )
                }
            }
            info.also { seriesCache[key] = System.currentTimeMillis() to it }
        } catch (e: UnknownHostException) {
            throw IOException("No pudimos conectarnos con tu proveedor. Revisa el internet de la tele")
        } catch (e: SocketTimeoutException) {
            throw IOException("Tu proveedor tardó demasiado en responder. Intenta otra vez")
        } catch (e: XtreamApi.NotXtream) {
            throw IOException("Tu proveedor no mandó las temporadas de esta serie")
        }
    }

    /** Guarda los canales de una lista que ya revisamos ([soloVivo]: películas y series siguen como estaban). */
    suspend fun commit(p: Playlist, result: M3uParser.Result, soloVivo: Boolean = false) = withContext(Dispatchers.IO) {
        store.saveChannels(p.id, result.channels)
        cache[p.id] = sinIdsRepetidos(p, result.channels)
        val now = System.currentTimeMillis()
        store.update { d ->
            d.copy(playlists = d.playlists.map {
                if (it.id == p.id) it.copy(
                    updatedAt = now,
                    vodUpdatedAt = if (soloVivo) it.vodUpdatedAt else now,
                    channelCount = result.channels.size,
                    epgUrl = it.epgUrl.ifBlank { result.epgUrl },
                    lastError = null,
                    namesVersion = NAMES_VERSION,
                ).withAccount(result.account) else it
            })
        }
    }

    /**
     * Vuelve a bajar la lista. [soloVivo] (fuente de la cuenta): solo los canales; las películas y
     * series guardadas se quedan como están hasta su propia actualización.
     */
    suspend fun refresh(p: Playlist, soloVivo: Boolean = false): RefreshResult = withContext(Dispatchers.IO) {
        val old = channels(p.id)
        try {
            val parcial = soloVivo && old.any { it.kind != ContentKind.LIVE }
            val bajada = fetch(p, background = true, soloVivo = parcial)
            val result = if (parcial) bajada.copy(channels = bajada.channels + old.filter { it.kind != ContentKind.LIVE }) else bajada
            if (result.channels.isEmpty()) throw IOException("La lista llegó sin canales")
            val oldIds = old.mapTo(HashSet()) { it.id }
            val remap = remap(old, result.channels, conServidor = FuenteCuenta.esFuente(p))
            val newLive = if (old.isEmpty()) 0 else result.channels.count {
                it.kind == ContentKind.LIVE && it.id !in oldIds && it.id !in remap.values
            }
            commit(p, result, soloVivo = parcial)
            RefreshResult.Ok(result.channels.size, newLive, remap)
        } catch (e: Exception) {
            val msg = e.message ?: "No pudimos actualizar la lista"
            store.update { d -> d.copy(playlists = d.playlists.map { if (it.id == p.id) it.copy(lastError = msg) else it }) }
            RefreshResult.Failed(msg, old.isNotEmpty(), p.updatedAt)
        }
    }

    /**
     * Si un canal cambió de id pero es el mismo, se avisa para que favoritos, "Continuar viendo" y
     * el canal que estás viendo lo sigan encontrando. Se reconoce por el número de stream del
     * proveedor o, en listas M3U cuya dirección cambia seguido (llaves que vencen), por su nombre.
     */
    private fun remap(old: List<Channel>, new: List<Channel>, conServidor: Boolean = false): Map<String, String> {
        if (old.isEmpty()) return emptyMap()
        val newIds = new.mapTo(HashSet()) { it.id }
        // Fuente de la cuenta: si cambió de servidor, sus números ya no dicen nada (otro servidor, otros
        // números) y solo vale el nombre ("Película (2019)" lleva el año en el nombre).
        val streamKey = { c: Channel -> streamKey(c)?.let { if (conServidor) it + "@" + FuenteUrls.origen(c.url).orEmpty() else it } }
        val byKey = HashMap<String, String>()
        new.forEach { c -> streamKey(c)?.let { byKey.putIfAbsent(it, c.id) } }
        val byGroupName = uniqueIds(new, ::groupNameKey)
        val byName = uniqueIds(new, ::nameKey)
        val out = HashMap<String, String>()
        old.forEach { o ->
            if (o.id in newIds) return@forEach
            val id = streamKey(o)?.let { byKey[it] } ?: byGroupName[groupNameKey(o)] ?: byName[nameKey(o)]
            if (id != null) out[o.id] = id
        }
        return out
    }

    private fun nameKey(c: Channel): String = c.kind.name + "|" + c.name.trim().lowercase()
    private fun groupNameKey(c: Channel): String = nameKey(c) + "|" + c.group.trim().lowercase()

    /** Solo los nombres que no se repiten: con dos canales iguales no se puede saber cuál es cuál. */
    private fun uniqueIds(list: List<Channel>, key: (Channel) -> String): Map<String, String> {
        val out = HashMap<String, String>()
        val twice = HashSet<String>()
        list.forEach { c ->
            val k = key(c)
            if (k in twice) return@forEach
            if (out.put(k, c.id) != null) {
                out.remove(k)
                twice.add(k)
            }
        }
        return out
    }

    private fun streamKey(c: Channel): String? {
        val last = c.url.substringBefore('?').substringAfterLast('/').substringBefore('.')
        if (last.isEmpty() || !last.all { it.isDigit() }) return null
        return c.kind.name + ":" + last
    }

    /** Vencimiento y pantallas de la cuenta, si la lista es de usuario y contraseña. */
    suspend fun account(p: Playlist): AccountInfo? = withContext(Dispatchers.IO) {
        val creds = credsOf(p) ?: return@withContext null
        val info = try {
            XtreamApi.account(creds)
        } catch (e: Exception) {
            return@withContext null
        }
        store.update { d -> d.copy(playlists = d.playlists.map { if (it.id == p.id) it.withAccount(info) else it }) }
        info
    }

    fun credsOf(p: Playlist): XtreamApi.Creds? = when (p.kind) {
        ListKind.XTREAM -> XtreamApi.Creds(p.server, p.user, FuenteCuenta.claveDe(p))
        ListKind.URL -> XtreamApi.credsFromUrl(p.url)
        ListKind.FILE -> null
    }

    private fun Playlist.withAccount(a: AccountInfo?): Playlist = if (a == null) this else copy(
        expiresAt = a.expiresAt,
        maxScreens = a.maxScreens,
        accountStatus = a.status,
        trial = a.trial,
        accountCheckedAt = System.currentTimeMillis(),
    )

    fun forget(listId: String) {
        cache.remove(listId)
        store.deleteListFiles(listId)
    }
}

/**
 * Algunos proveedores le ponen el mismo id de guía a muchos canales distintos: todos salían con la guía de
 * ese canal («First Take» de ESPN en canales que no son ESPN). En la fuente de la cuenta (su guía se arma en
 * la tele), si un id lo comparten canales cuyos nombres no tienen nada en común, a esos se les quita y su
 * guía se busca por su nombre. Las versiones del mismo canal (HD, FHD, +1, regiones) sí lo conservan.
 */
internal fun sinIdsRepetidos(p: Playlist?, list: List<Channel>): List<Channel> {
    if (!FuenteCuenta.esFuente(p)) return list
    val r = quitarIdsRepetidos(list)
    if (r !== list) android.util.Log.i("FitoEPG", "canales con id de guía de otro canal: ${r.indices.count { r[it].tvgId != list[it].tvgId }} (buscan su guía por nombre)")
    return r
}

internal fun quitarIdsRepetidos(list: List<Channel>): List<Channel> {
    val porId = list.filter { it.kind == ContentKind.LIVE && it.tvgId.isNotBlank() }.groupBy { it.tvgId.lowercase() }
    val malos = HashSet<String>()
    for ((id, chs) in porId) {
        if (chs.size >= 2 && EpgNames.sinNadaEnComun(chs.map { it.name })) malos.add(id)
    }
    if (malos.isEmpty()) return list
    return list.map { if (it.kind == ContentKind.LIVE && it.tvgId.lowercase() in malos) it.copy(tvgId = "") else it }
}


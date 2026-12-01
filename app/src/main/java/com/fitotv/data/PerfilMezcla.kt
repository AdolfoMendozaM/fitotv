package com.fitotv.data

/**
 * Los datos de un perfil que llegan de dos teles se mezclan elemento por elemento y gana lo más
 * nuevo de cada uno (antes ganaba la tele que guardó al último y se podía perder lo de la otra).
 * Lo que se quitó en una tele queda anotado en [ProfileData.quitados] con la hora: así la otra tele
 * no lo regresa al mezclar.
 */
object PerfilMezcla {
    const val MAX_RECIENTES = 60
    const val MAX_MI_LISTA = 200
    const val MAX_VISTOS = 500

    /** Lo quitado se recuerda 90 días; para entonces todas las teles ya se enteraron. */
    const val RECUERDA_QUITADOS_MS = 90L * 24 * 3600_000L

    fun clave(listId: String, channelId: String): String = "$listId|$channelId"
    fun quitadoFavorito(channelId: String): String = "f:$channelId"
    fun quitadoReciente(listId: String, channelId: String): String = "r:" + clave(listId, channelId)
    fun quitadoMiLista(listId: String, channelId: String): String = "m:" + clave(listId, channelId)

    fun mezclar(a: ProfileData, b: ProfileData, now: Long = System.currentTimeMillis()): ProfileData {
        val quitados = HashMap<String, Long>()
        for (m in listOf(a.quitados, b.quitados)) {
            for ((k, t) in m) if (now - t < RECUERDA_QUITADOS_MS && (quitados[k] ?: Long.MIN_VALUE) < t) quitados[k] = t
        }
        val vistos = ultimos(maximos(a.vistos, b.vistos), MAX_VISTOS)

        // Recientes y «Seguir viendo»: por canal, el más nuevo (y con el mismo momento, el que va más adelante).
        val porClave = LinkedHashMap<String, RecentItem>()
        for (r in a.recents + b.recents) {
            val k = clave(r.listId, r.channelId)
            val o = porClave[k]
            if (o == null || r.at > o.at || (r.at == o.at && r.positionMs > o.positionMs)) porClave[k] = r
        }
        val recents = porClave.values
            .filter { r ->
                val k = clave(r.listId, r.channelId)
                (quitados["r:$k"] ?: Long.MIN_VALUE) < r.at && (vistos[k] ?: Long.MIN_VALUE) < r.at
            }
            .sortedByDescending { it.at }
            .take(MAX_RECIENTES)

        // Favoritos: los de las dos teles, menos los que se quitaron después de agregarse.
        val favAt = maximos(a.favAt, b.favAt)
        val ids = LinkedHashSet<String>().apply { addAll(a.favorites); addAll(b.favorites) }
        val favorites = ids
            .filter { (quitados[quitadoFavorito(it)] ?: Long.MIN_VALUE) < (favAt[it] ?: 0L) }
            .sortedByDescending { favAt[it] ?: 0L }

        val mis = LinkedHashMap<String, MiListaItem>()
        for (m in a.miLista + b.miLista) {
            val k = clave(m.listId, m.channelId)
            val o = mis[k]
            if (o == null || m.at > o.at) mis[k] = m
        }
        val miLista = mis.values
            .filter { (quitados["m:" + clave(it.listId, it.channelId)] ?: Long.MIN_VALUE) < it.at }
            .sortedByDescending { it.at }
            .take(MAX_MI_LISTA)

        val (vieja, nueva) = if (a.updatedAt >= b.updatedAt) b to a else a to b
        val prefs = listOfNotNull(a.prefs, b.prefs).maxByOrNull { it.at }
        return ProfileData(
            recents = recents,
            favorites = favorites,
            miLista = miLista,
            lastGroup = vieja.lastGroup + nueva.lastGroup,
            updatedAt = maxOf(a.updatedAt, b.updatedAt),
            vistos = vistos,
            favAt = favAt.filterKeys { it in favorites },
            quitados = quitados,
            prefs = prefs,
        )
    }

    /** Lo mismo, sin contar cuándo cambió: para saber si una tele trae algo que la otra no tiene. */
    fun mismoContenido(a: ProfileData, b: ProfileData): Boolean = a.copy(updatedAt = 0) == b.copy(updatedAt = 0)

    private fun maximos(x: Map<String, Long>, y: Map<String, Long>): Map<String, Long> {
        val out = HashMap<String, Long>(x)
        for ((k, t) in y) if ((out[k] ?: Long.MIN_VALUE) < t) out[k] = t
        return out
    }

    private fun ultimos(m: Map<String, Long>, n: Int): Map<String, Long> =
        if (m.size <= n) m else m.entries.sortedByDescending { it.value }.take(n).associate { it.key to it.value }
}

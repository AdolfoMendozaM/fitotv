package com.fitotv.data

/**
 * Los ids de guía que el proveedor repite (como en GitHub, guias_listas.py: id_que_vale).
 *  - Un id en 3 o más canales distintos es de relleno: le pone el mismo a Telemundo, Univision y TUDN Xtra. No vale
 *    para ninguno: cada canal se busca por su nombre, y lo que se corrige en «Corregir guía» se queda en ese canal
 *    (antes, elegir ESPNEWS en TUDN Xtra 3 lo ponía en 28 canales).
 *  - En 2 nombres: vale solo para el que más lo trae (si hay empate, para ninguno).
 * Solo en la Fuente (las listas M3U siguen con su id, como en GitHub).
 */
object Ids {
    private fun corto(nombre: String) = EpgNames.key2(nombre).ifEmpty { EpgNames.key(nombre) }.replace(" ", "")

    fun limpiar(canales: List<Channel>): List<Channel> {
        val porId = HashMap<String, HashMap<String, Int>>()
        for (c in canales) {
            if (c.kind != ContentKind.LIVE || c.tvgId.isBlank()) continue
            porId.getOrPut(c.tvgId.lowercase()) { HashMap() }.merge(corto(c.name), 1, Int::plus)
        }
        // id → el nombre corto que lo conserva ("" ninguno); solo los ids repetidos en nombres distintos
        val vale = HashMap<String, String>()
        for ((id, cuenta) in porId) {
            if (cuenta.size <= 1) continue
            if (cuenta.size >= 3) { vale[id] = ""; continue }
            val mayor = cuenta.values.max()
            vale[id] = cuenta.filterValues { it == mayor }.keys.singleOrNull() ?: ""
        }
        if (vale.isEmpty()) return canales
        return canales.map { c ->
            val due = if (c.kind == ContentKind.LIVE && c.tvgId.isNotBlank()) vale[c.tvgId.lowercase()] else null
            if (due != null && due != corto(c.name)) c.copy(tvgId = "") else c
        }
    }
}
